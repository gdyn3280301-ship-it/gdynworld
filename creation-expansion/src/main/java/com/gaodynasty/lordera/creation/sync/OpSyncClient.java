package com.gaodynasty.lordera.creation.sync;

import com.gaodynasty.gdynworld.api.script.ScriptImport.Root;
import com.gaodynasty.lordera.creation.CreationExpansion;
import com.gaodynasty.lordera.creation.sync.OpSyncFiles.FileMeta;
import com.gaodynasty.lordera.creation.sync.OpSyncFiles.Key;
import com.gaodynasty.lordera.creation.sync.OpSyncNetwork.*;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

@EventBusSubscriber(modid = CreationExpansion.MOD_ID, value = Dist.CLIENT)
final class OpSyncClient {
    private static final String LANG = "message.lordera_creation.sync.";
    private static final int PULL_PAGE = 12;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static int nextId;
    private static Operation pending;

    enum Action { STATUS, PULL, PUSH, LOG, ROLLBACK, RESULT }

    record Task(Map<String,String> hashes,Map<String,String> bases,Map<String,com.google.gson.JsonObject> additions,
                java.util.concurrent.CompletableFuture<OpSyncSandbox.Receipt> ack) {}

    private static final class Operation {
        final int id = ++nextId;
        final String server;
        final Action action;
        final boolean force;
        final boolean delete;
        final String prefix;
        Task task;
        Map<String,String> taskHashes;
        final Map<Key, FileMeta> remote = new LinkedHashMap<>();
        List<FileMeta> wanted = List.of();
        OpSyncState.Ticket ticket;
        final Map<Key, byte[]> received = new LinkedHashMap<>();
        final Map<Key, byte[]> mergedLang = new LinkedHashMap<>();
        final Map<Key, Integer> offsets = new LinkedHashMap<>();
        int rev = -1;
        int pageEnd;
        long lastPacket = System.nanoTime();

        Operation(String server, Action action, boolean force, boolean delete, String prefix) {
            this.server = server;
            this.action = action;
            this.force = force;
            this.delete = delete;
            this.prefix = prefix;
        }

        void finish(String code) {
            if (task!=null) task.ack().complete(new OpSyncSandbox.Receipt(false,0,code,List.of()));
        }

        boolean includes(Key key) {
            if (taskHashes==null && prefix.isEmpty()) return true;
            // LANG is nested under server_scripts in the mirror.
            String path = OpSyncFiles.directory(Path.of(""), key.root()).resolve(key.path()).toString().replace('\\', '/');
            if (taskHashes!=null) return taskHashes.containsKey(path);
            return path.equals(prefix) || path.startsWith(prefix.endsWith("/") ? prefix : prefix + "/");
        }
    }

    private OpSyncClient() {}

    static int init() {
        try {
            var mirror = OpSyncState.mirror();
            OpSyncFiles.init(mirror);
            String path = mirror.toString();
            var clickable = Component.literal(path).withStyle(style -> style.withUnderlined(true)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, path))
                    .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.translatable(LANG + "copy"))));
            say(ChatFormatting.GREEN, "init", clickable);
            return 1;
        } catch (IOException | RuntimeException e) {
            fail(e);
            return 0;
        }
    }

    static int start(Action action, boolean force, boolean delete, String input, int targetRev) {
        return start(action,force,delete,input,targetRev,null);
    }

    static int start(Action action, boolean force, boolean delete, String input, int targetRev, Task task) {
        var minecraft = Minecraft.getInstance();
        String key = OpSyncState.serverKey(minecraft);
        if (key == null || minecraft.getConnection() == null) {
            say(ChatFormatting.RED, "offline");
            return 0;
        }
        if (pending != null && System.nanoTime() - pending.lastPacket < java.util.concurrent.TimeUnit.SECONDS.toNanos(30)) {
            say(ChatFormatting.YELLOW, "busy");
            return 0;
        }
        String prefix = input.replace('\\', '/');
        if (!validPrefix(prefix)) {
            say(ChatFormatting.RED, "bad_prefix", input);
            return 0;
        }
        if (pending!=null) pending.finish("timeout");
        var op = new Operation(key, action, force, delete, prefix);
        op.task=task;
        op.taskHashes=task==null ? null : task.hashes();
        pending = op;
        try {
            if (new OpSyncPull(OpSyncState.mirror()).recover()) say(ChatFormatting.YELLOW, "pull_recovered");
            if (action == Action.RESULT || action == Action.ROLLBACK || action == Action.PUSH || action == Action.PULL) {
                var last = OpSyncState.ticket(key);
                if (action == Action.RESULT || (last != null && last.pending())) {
                    if (last == null) {
                        pending = null;
                        say(ChatFormatting.YELLOW, "tx_none");
                        return 0;
                    }
                    // A previous transaction's receipt must never approve the current draft.
                    if (op.task!=null) {
                        op.finish("previous_pending");
                        op.task=null;
                    }
                    op.ticket = last;
                    if (action != Action.RESULT) say(ChatFormatting.YELLOW, "tx_check");
                    PacketDistributor.sendToServer(new ResultReq(op.id, last.id(), last.digest()));
                    return 1;
                }
            }
            switch (action) {
                case LOG -> PacketDistributor.sendToServer(new LogReq(op.id));
                case ROLLBACK -> {
                    var tx = OpSyncJournal.rollback(Minecraft.getInstance().player.getUUID(), java.util.UUID.randomUUID(), targetRev);
                    op.ticket = new OpSyncState.Ticket(tx.id(), tx.digest(), Map.of(), true);
                    OpSyncState.saveTicket(key, op.ticket);
                    PacketDistributor.sendToServer(new RollbackReq(op.id, targetRev, tx.id()));
                }
                default -> PacketDistributor.sendToServer(new ManifestReq(op.id));
            }
            return 1;
        } catch (IOException | RuntimeException e) {
            pending = null;
            fail(e);
            return 0;
        }
    }

    private static boolean validPrefix(String prefix) {
        if (prefix.isEmpty()) return true;
        if (prefix.length() > OpSyncFiles.MAX_PATH || prefix.contains(":") || prefix.contains("//")) return false;
        if (Arrays.stream(prefix.split("/")).anyMatch(part -> part.isEmpty() || part.startsWith("."))) return false;
        return Arrays.stream(Root.values()).map(root -> OpSyncFiles.directory(Path.of(""), root).toString().replace('\\', '/'))
                .anyMatch(root -> prefix.equals(root) || prefix.startsWith(root + "/"));
    }

    @SubscribeEvent
    static void timeout(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        if (pending != null && System.nanoTime() - pending.lastPacket >= java.util.concurrent.TimeUnit.SECONDS.toNanos(30)) {
            var op = pending;
            pending = null;
            op.finish("timeout");
            say(ChatFormatting.YELLOW, op.ticket == null ? "timeout" : "timeout_tx");
        }
    }

    @SubscribeEvent
    static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        if (pending!=null) pending.finish("offline");
        pending = null;
    }

    static void receive(Message packet) {
        Operation op = pending;
        if (op == null || packet.id() != op.id || !op.server.equals(OpSyncState.serverKey(Minecraft.getInstance()))) return;
        op.lastPacket = System.nanoTime();
        try {
            switch (packet) {
                case ManifestResp response -> manifest(op, response);
                case PullResp response -> download(op, response);
                case PushResp response -> {
                    boolean uploaded=op.ticket!=null;
                    pushed(op,response);
                    if (op.task!=null && uploaded) op.task.ack().complete(new OpSyncSandbox.Receipt(
                            response.ok(),response.rev(),response.code(),response.errors()));
                }
                case LogResp response -> {
                    pending = null;
                    say(ChatFormatting.AQUA, "log", response.rev());
                    response.history().forEach(version -> say(ChatFormatting.GRAY, "log_entry", version.rev(),
                            DATE.format(Instant.ofEpochMilli(version.timestampMs()).atZone(ZoneId.systemDefault())),
                            version.authorName(), version.summaryCount(),
                            Component.translatable(LANG + ("rollback".equals(version.action()) ? "action_rollback" : "action_push")),
                            version.shortVersion()));
                }
                default -> throw new IOException("Unexpected sync message");
            }
        } catch (IOException | RuntimeException e) {
            pending = null;
            fail(e);
        } finally {
            if (pending!=op) op.finish("sync_failed");
        }
    }

    private static void manifest(Operation op, ManifestResp response) throws IOException {
        if (op.rev < 0) op.rev = response.rev();
        if (response.rev() != op.rev || op.remote.size() + response.files().size() > OpSyncFiles.maxFiles()) {
            throw new IOException("Inconsistent sync manifest");
        }
        for (var file : response.files()) {
            if (op.remote.putIfAbsent(file.key(), file) != null) throw new IOException("Duplicate manifest file: " + file.key());
        }
        if (!response.done()) return;

        var baseline = OpSyncState.load(op.server);
        var local = OpSyncFiles.scan(OpSyncState.mirror(), op::includes);
        switch (op.action) {
            case STATUS -> status(op, baseline, local);
            case PULL -> {
                op.wanted = op.remote.values().stream().filter(m -> op.includes(m.key()) && !m.sha256().equals(hash(local, m.key()))).toList();
                if (op.wanted.stream().mapToLong(FileMeta::sizeBytes).sum() > OpSyncFiles.maxTreeBytes()) {
                    pending = null;
                    say(ChatFormatting.RED, "pull_large");
                } else if (op.wanted.isEmpty()) {
                    finishPull(op, baseline, local);
                } else {
                    requestPage(op, 0);
                }
            }
            case PUSH -> {
                // A new multiplayer mirror has no base. Fetch only the affected
                // locales at this revision before adding the task's own keys.
                if (op.task!=null && !"local".equals(op.server)) {
                    op.wanted=op.remote.values().stream().filter(m -> m.key().root()==Root.LANG
                            && op.includes(m.key()) && !m.sha256().equals(hash(local,m.key()))
                            && !m.sha256().equals(baseline.hash(m.key()))).toList();
                    if (op.wanted.size()>OpSyncTransfers.maxUploadFiles()
                            || op.wanted.stream().mapToLong(FileMeta::sizeBytes).sum()>OpSyncTransfers.maxUploadBytes())
                        throw new IOException("Translation download too large");
                }
                if (op.wanted.isEmpty()) preparePush(op, baseline, local);
                else requestPage(op,0);
            }
            default -> throw new IOException("Unexpected sync manifest");
        }
    }

    private static void status(Operation op, OpSyncState.Baseline baseline, Map<Key, FileMeta> local) {
        pending = null;
        say(op.rev > baseline.baseRev() ? ChatFormatting.YELLOW : ChatFormatting.AQUA,
                op.rev > baseline.baseRev() ? "behind" : "revisions", op.rev, baseline.baseRev());
        int count = 0;
        var keys = tracked(local, baseline);
        keys.addAll(op.remote.keySet());
        for (Key key : keys) {
            String saved = baseline.hash(key);
            String here = hash(local, key);
            String there = hash(op.remote, key);
            if (Objects.equals(here, saved) && Objects.equals(here, there)) continue;
            if (Objects.equals(here, there)) {
                say(ChatFormatting.GRAY, "same", key.toString());
            } else if (!Objects.equals(here, saved) && !Objects.equals(there, saved)) {
                say(ChatFormatting.RED, "conflict", key.toString());
            } else if (!Objects.equals(there, saved)) {
                say(ChatFormatting.YELLOW, "remote_update", key.toString());
            } else if (here == null) {
                say(ChatFormatting.YELLOW, "missing", key.toString());
            } else {
                say(ChatFormatting.GREEN, saved == null ? "local_added" : "local_modified", key.toString());
            }
            count++;
        }
        say(ChatFormatting.GRAY, "status_total", count);
    }

    private static void requestPage(Operation op, int start) {
        op.pageEnd = Math.min(start + PULL_PAGE, op.wanted.size());
        List<FileMeta> page = op.wanted.subList(start, op.pageEnd);
        op.offsets.clear();
        page.forEach(file -> op.offsets.put(file.key(), 0));
        PacketDistributor.sendToServer(new PullReq(op.id, op.rev, page));
    }

    private static void download(Operation op, PullResp response) throws IOException {
        boolean merging=op.action==Action.PUSH && op.task!=null && !op.wanted.isEmpty() && op.ticket==null;
        if ((op.action != Action.PULL && !merging) || op.rev != response.rev()) {
            pending = null;
            say(ChatFormatting.YELLOW, "remote_changed");
            return;
        }
        for (var slice : response.slices()) {
            var meta = op.remote.get(slice.key());
            Integer offset = op.offsets.get(slice.key());
            if (meta == null || offset == null || offset != slice.offset()
                    || slice.content().length > meta.sizeBytes() - offset) {
                throw new IOException("Unexpected file slice: " + slice.key());
            }
            byte[] bytes = op.received.computeIfAbsent(slice.key(), key -> new byte[meta.sizeBytes()]);
            System.arraycopy(slice.content(), 0, bytes, offset, slice.content().length);
            int end = offset + slice.content().length;
            if (end == bytes.length) {
                if (!OpSyncFiles.hash(bytes).equals(meta.sha256())) throw new IOException("Downloaded hash differs: " + slice.key());
                op.offsets.remove(slice.key());
            } else {
                op.offsets.put(slice.key(), end);
            }
        }
        if (!response.done()) return;
        if (!op.offsets.isEmpty()) throw new IOException("Incomplete pull response");
        if (op.pageEnd < op.wanted.size()) {
            requestPage(op, op.pageEnd);
        } else if (merging) {
            preparePush(op, OpSyncState.load(op.server), OpSyncFiles.scan(OpSyncState.mirror(),op::includes));
        } else {
            finishPull(op, OpSyncState.load(op.server), OpSyncFiles.scan(OpSyncState.mirror(), op::includes));
        }
    }

    private record PullEdit(Key key, FileMeta local, byte[] data, boolean conflict) {}

    private static void finishPull(Operation op, OpSyncState.Baseline baseline, Map<Key, FileMeta> local) throws IOException {
        var mirror = OpSyncState.mirror();
        var hashes = new LinkedHashMap<>(baseline.hashes());
        var scope = tracked(op.remote, baseline);
        var edits = new ArrayList<PullEdit>();
        var resolved = new ArrayList<Key>();
        for (Key key : scope) {
            if (!op.includes(key)) continue;
            String here = hash(local, key);
            String there = hash(op.remote, key);
            if (Objects.equals(here, there)) {
                resolved.add(key);
                setHash(hashes, key, there);
                continue;
            }
            byte[] data = op.received.get(key);
            if (there != null && data == null) throw new IOException("Local file changed during pull: " + key);
            edits.add(new PullEdit(key, local.get(key), data, here != null && !here.equals(baseline.hash(key))));
        }

        var destinations = new java.util.HashSet<Path>();
        for (PullEdit edit : edits) {
            Path path = OpSyncFiles.file(mirror, edit.key());
            if (!destinations.add(path)) throw new IOException("Duplicate pull destination: " + edit.key());
            OpSyncFiles.check(path, false);
            OpSyncFiles.check(path.resolveSibling(path.getFileName() + ".remote"), false);
        }

        var pull = new OpSyncPull(mirror);

        Path backup = null;
        if (op.force) {
            for (PullEdit edit : edits) {
                if (edit.conflict()) {
                    if (backup == null) backup = OpSyncState.backupFolder();
                    OpSyncFiles.write(OpSyncFiles.file(backup, edit.key()), OpSyncFiles.readMatching(mirror, edit.local()));
                }
            }
        }
        int conflicts = 0;
        int changed = 0;
        for (PullEdit edit : edits) {
            Path path = OpSyncFiles.file(mirror, edit.key());
            Path compare = path.resolveSibling(path.getFileName() + ".remote");
            if (edit.conflict() && !op.force) {
                byte[] data = edit.data() != null ? edit.data()
                        : (Component.translatable(LANG + "remote_deleted").getString() + "\n").getBytes(StandardCharsets.UTF_8);
                pull.stage(edit.key(), true, null, data);
                say(ChatFormatting.RED, "kept", edit.key().toString(), compare.getFileName().toString());
                conflicts++;
            } else {
                pull.stage(edit.key(), false, edit.local() == null ? "-" : edit.local().sha256(), edit.data());
                pull.stage(edit.key(), true, null, null);
                setHash(hashes, edit.key(), hash(op.remote, edit.key()));
                changed++;
            }
        }
        for (Key key : resolved) pull.stage(key, true, null, null);
        boolean complete = conflicts == 0 && op.prefix.isEmpty();
        pull.commit(op.server, OpSyncState.encode(complete ? op.rev : baseline.baseRev(), hashes));
        pending = null;
        if (backup != null) say(ChatFormatting.YELLOW, "backup", backup.toString());
        say(conflicts == 0 ? ChatFormatting.GREEN : ChatFormatting.YELLOW, "pull_done", changed, conflicts);
    }

    static byte[] mergeTranslations(byte[] bytes,com.google.gson.JsonObject additions) {
        if (additions==null) return null;
        var json=com.google.gson.JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();
        int size=json.size();
        for (var entry:additions.entrySet()) {
            if (json.has(entry.getKey()) && !json.get(entry.getKey()).equals(entry.getValue())) return null;
            json.add(entry.getKey(),entry.getValue());
        }
        return json.size()==size ? bytes : (new com.google.gson.GsonBuilder().setPrettyPrinting()
                .disableHtmlEscaping().create().toJson(json)+"\n").getBytes(StandardCharsets.UTF_8);
    }

    private static void preparePush(Operation op, OpSyncState.Baseline baseline, Map<Key, FileMeta> local) throws IOException {
        if (op.task!=null && op.task.ack().isCancelled()) { pending=null; return; }
        if (op.taskHashes!=null) {
            var actual=new java.util.HashMap<String,String>();
            local.forEach((key,meta)->actual.put(OpSyncFiles.directory(Path.of(""),key.root())
                    .resolve(key.path()).toString().replace('\\','/'),meta.sha256()));
            op.taskHashes.forEach((path,hash)->{
                if (hash.equals("-")) actual.putIfAbsent(path,"-");
            });
            if (!actual.equals(op.taskHashes)) {
                pending=null;
                op.finish("conflict");
                say(ChatFormatting.RED,"push_conflict");
                return;
            }
        }
        var changes = new ArrayList<PushChange>();
        boolean conflict = false;
        int total = 0;
        var candidates=tracked(local,baseline);
        if (op.task!=null && op.delete) candidates.addAll(op.remote.keySet());
        for (Key key : candidates) {
            if (!op.includes(key)) continue;
            String saved = baseline.hash(key);
            String here = hash(local, key);
            String there = hash(op.remote, key);
            if (Objects.equals(here, there)) continue;
            if (op.task!=null && ("local".equals(op.server) || op.received.containsKey(key))) {
                String path=OpSyncFiles.file(Path.of(""),key).toString().replace('\\','/');
                saved=op.task.bases().getOrDefault(path,saved);
                if (key.root()==Root.LANG && there!=null) {
                    var remote=op.received.containsKey(key) ? op.received.get(key)
                            : OpSyncFiles.readMatching(OpSyncFiles.gameRoot(),op.remote.get(key));
                    var merged=mergeTranslations(remote,op.task.additions().get(path));
                    if (merged!=null && op.received.containsKey(key)) {
                        if (merged.length>OpSyncFiles.maxFile()) throw new IOException("Translation too large");
                        // Never discard a separate local edit or publish unrelated local keys.
                        var original=OpSyncFiles.readMatching(OpSyncState.mirror(),local.get(key));
                        if (containsLocalTranslations(merged,original)) op.mergedLang.put(key,merged);
                        else merged=null;
                    }
                    if (merged==null) {
                        say(ChatFormatting.RED,"conflict",key.toString());
                        conflict=true;
                    } else if (!Arrays.equals(merged,remote)) {
                        total+=merged.length;
                        changes.add(new PushChange(key,there,merged));
                    }
                    continue;
                }
            }
            if (here == null && !op.delete) {
                say(ChatFormatting.YELLOW, "delete_skipped", key.toString());
                continue;
            }
            if (op.taskHashes==null && here != null && here.equals(saved)) {
                say(ChatFormatting.YELLOW, "remote_update", key.toString());
                continue;
            }
            if (!op.force && !Objects.equals(there, saved)) {
                say(ChatFormatting.RED, "conflict", key.toString());
                conflict = true;
                continue;
            }
            FileMeta meta = local.get(key);
            total += meta == null ? 0 : meta.sizeBytes();
            if (changes.size() >= OpSyncTransfers.maxUploadFiles() || total > OpSyncTransfers.maxUploadBytes()) {
                pending = null;
                say(ChatFormatting.RED, "push_large");
                return;
            }
            byte[] data = meta == null ? null : OpSyncFiles.readMatching(OpSyncState.mirror(), meta);
            changes.add(new PushChange(key, there, data));
        }
        if (changes.size()>OpSyncTransfers.maxUploadFiles() || total>OpSyncTransfers.maxUploadBytes()) {
            pending=null;
            say(ChatFormatting.RED,"push_large");
        } else if (conflict) {
            pending = null;
            op.finish("conflict");
            say(ChatFormatting.RED, "push_conflict");
        } else if (changes.isEmpty()) {
            pending = null;
            op.finish("unchanged");
            say(ChatFormatting.GRAY, "push_empty");
        } else {
            var packets = OpSyncTransfers.split(op.id, op.force, changes);
            var tx = OpSyncJournal.push(Minecraft.getInstance().player.getUUID(), packets.getFirst().transferId(), op.force, changes);
            var edits = new LinkedHashMap<String, String>();
            for (var edit : changes)
                edits.put(edit.key().toString(), edit.content() == null ? "-" : OpSyncFiles.hash(edit.content()));
            op.ticket = new OpSyncState.Ticket(tx.id(), tx.digest(), edits, true);
            OpSyncState.saveTicket(op.server, op.ticket);
            for (var packet : packets) PacketDistributor.sendToServer(packet);
        }
    }

    private static void pushed(Operation op, PushResp response) throws IOException {
        pending = null;
        var ticket = op.ticket;
        if (!response.ok()) {
            if (ticket != null && !response.code().equals("uncertain") && !response.code().equals("denied")
                    && !response.code().equals("tx_mismatch")) resolve(op);
            say(ChatFormatting.RED, "failed");
            switch (response.code()) {
                case "tx_missing", "tx_aborted", "tx_mismatch", "uncertain", "conflict", "denied", "missing_revision", "rollback_large", "upload_invalid" ->
                        say(ChatFormatting.RED, "response_" + response.code(), response.rev());
                case "remote_changed" -> say(ChatFormatting.YELLOW, "remote_changed");
                default -> { }
            }
            response.errors().forEach(error -> say(ChatFormatting.GRAY, "detail", error));
            if (response.moreErrors() > 0) say(ChatFormatting.GRAY, "more_errors", response.moreErrors());
            return;
        }
        if (ticket == null) throw new IOException("Unexpected transaction response");
        if (ticket.pending() && !ticket.edits().isEmpty()) {
            var baseline = OpSyncState.load(op.server);
            if (baseline.baseRev() <= response.rev()) {
                var hashes = new LinkedHashMap<>(baseline.hashes());
                ticket.edits().forEach((path, hash) ->
                        setHash(hashes, Key.parse(path), hash.equals("-") ? null : hash));
                if (op.mergedLang.isEmpty()) OpSyncState.save(op.server, response.rev(), hashes);
                else {
                    var pull=new OpSyncPull(OpSyncState.mirror());
                    for (var entry:op.mergedLang.entrySet()) {
                        var key=entry.getKey();
                        String path=OpSyncFiles.file(Path.of(""),key).toString().replace('\\','/');
                        pull.stage(key,false,Objects.requireNonNull(op.taskHashes.get(path)),entry.getValue());
                        setHash(hashes,key,OpSyncFiles.hash(entry.getValue()));
                    }
                    pull.commit(op.server,OpSyncState.encode(response.rev(),hashes));
                }
            }
        }
        resolve(op);
        if (response.code().equals("replayed")) say(ChatFormatting.GREEN, "tx_committed", ticket.id(), response.rev());
        else if (op.action == Action.ROLLBACK) say(ChatFormatting.GREEN, "rollback_done", response.rev());
        else say(ChatFormatting.GREEN, "push_done", ticket.edits().size(), response.rev());
        if (response.code().equals("distribution_failed")) say(ChatFormatting.RED, "distribution_failed");
    }

    static boolean containsLocalTranslations(byte[] merged, byte[] original) {
        var result=com.google.gson.JsonParser.parseString(new String(merged,StandardCharsets.UTF_8)).getAsJsonObject();
        var local=com.google.gson.JsonParser.parseString(new String(original,StandardCharsets.UTF_8)).getAsJsonObject();
        return result.entrySet().containsAll(local.entrySet());
    }

    private static void resolve(Operation op) throws IOException {
        var t = op.ticket;
        if (t.pending()) OpSyncState.saveTicket(op.server, new OpSyncState.Ticket(t.id(), t.digest(), t.edits(), false));
    }

    private static TreeSet<Key> tracked(Map<Key, FileMeta> files, OpSyncState.Baseline baseline) {
        var keys = new TreeSet<>(files.keySet());
        baseline.hashes().keySet().forEach(key -> keys.add(Key.parse(key)));
        return keys;
    }

    private static String hash(Map<Key, FileMeta> files, Key key) {
        FileMeta file = files.get(key);
        return file == null ? null : file.sha256();
    }

    private static void setHash(Map<String, String> hashes, Key key, String hash) {
        if (hash == null) hashes.remove(key.toString());
        else hashes.put(key.toString(), hash);
    }

    private static void fail(Exception e) {
        say(ChatFormatting.RED, "error", String.valueOf(e.getMessage()));
    }

    private static void say(ChatFormatting color, String key, Object... args) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.displayClientMessage(Component.translatable(LANG + key, args).withStyle(color), false);
    }
}
