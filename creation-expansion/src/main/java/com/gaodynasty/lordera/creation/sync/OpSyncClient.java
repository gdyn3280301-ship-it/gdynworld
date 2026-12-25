package com.gaodynasty.lordera.creation.sync;

import com.gaodynasty.gdynworld.api.script.client.ClientNotices;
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
public final class OpSyncClient {
    private static final String LANG = "message.lordera_creation.sync.";
    /** 右上角小窗里的那一行。 */
    private static final String SOURCE = "notice.lordera_creation.sync";
    private static final int PULL_PAGE = 12;
    // 在途上传分片数（约 1.8 MB）。收到服务端回执才发下一片，发送缓冲不会堵住原版 KeepAlive
    private static final int PUSH_WINDOW = 2;
    private static final Map<Path, OpSyncFiles.ManifestHashes> MIRROR_HASHES = new java.util.HashMap<>();
    private static final OpSyncFiles.ManifestHashes UPLOAD_HASHES = new OpSyncFiles.ManifestHashes();
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static int nextId;
    private static Operation pending;

    enum Action { STATUS, PULL, PUSH, LOG, ROLLBACK, RESULT, UPLOAD, VIEW, READ }

    record Task(Map<String,String> hashes,Map<String,String> bases,Map<String,com.google.gson.JsonObject> additions,
                java.util.concurrent.CompletableFuture<OpSyncSandbox.Receipt> ack) {}

    static final class Operation {
        int id;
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
        List<PushReq> parts;
        int sent;
        int acked;
        int rev = -1;
        int pageEnd;
        long lastPacket = System.nanoTime();
        // 按包上传（sync upload）：本机包目录直接读，按服务端清单分批推送
        String pack;
        Path base;
        Map<Key, FileMeta> local;
        List<List<Key>> batches;
        int batch;
        int batchFiles;
        long batchBytes;
        int uploadedFiles;
        long uploadedBytes;
        int kept;
        long started;
        java.util.concurrent.CompletableFuture<OpSyncSandbox.Receipt> ack;
        // 「文件与同步」界面用：只动勾选的文件；seen 是界面上看到的服务端哈希（"-" 是没有），变了就停，不盖掉别人刚推的
        java.util.Set<Key> only;
        Map<Key, String> seen;
        java.util.function.Consumer<Operation> done;
        LogResp history;

        Operation(String server, Action action, boolean force, boolean delete, String prefix) {
            this.id = (++nextId & (OpSyncNetwork.UPLOAD - 1)) | (action == Action.UPLOAD ? OpSyncNetwork.UPLOAD : 0);
            this.server = server;
            this.action = action;
            this.force = force;
            this.delete = delete;
            this.prefix = prefix;
        }

        void finish(String code) {
            if (task!=null) task.ack().complete(new OpSyncSandbox.Receipt(false,0,code,List.of()));
            if (ack!=null) ack.complete(new OpSyncSandbox.Receipt(false,0,code,List.of()));
        }

        boolean includes(Key key) {
            if (only!=null) return only.contains(key);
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
        return start(action,force,delete,input,targetRev,null,null);
    }

    static int start(Action action, boolean force, boolean delete, String input, int targetRev, Task task) {
        return start(action,force,delete,input,targetRev,task,null);
    }

    /** 客户端线程提交拉取，返回本次操作的独立回执。 */
    public static java.util.concurrent.CompletableFuture<OpSyncSandbox.Receipt> pullAsync(boolean force, String prefix) {
        var ack = new java.util.concurrent.CompletableFuture<OpSyncSandbox.Receipt>();
        start(Action.PULL, force, false, prefix == null ? "" : prefix, 0, null, ack);
        return ack;
    }

    /** 客户端线程提交回滚，返回本次操作的独立回执。 */
    public static java.util.concurrent.CompletableFuture<OpSyncSandbox.Receipt> rollbackAsync(int targetRev) {
        var ack = new java.util.concurrent.CompletableFuture<OpSyncSandbox.Receipt>();
        start(Action.ROLLBACK, false, false, "", targetRev, null, ack);
        return ack;
    }

    private static int start(Action action, boolean force, boolean delete, String input, int targetRev, Task task,
                             @org.jetbrains.annotations.Nullable java.util.concurrent.CompletableFuture<OpSyncSandbox.Receipt> ack) {
        return start(action, force, delete, input, targetRev, task, ack, op -> {});
    }

    /** 界面发起的操作：都带按包上传那一位，语言文件也在清单里，包所有者也能用。 */
    static java.util.concurrent.CompletableFuture<OpSyncSandbox.Receipt> desk(Action action, boolean force, boolean delete,
                                                                               java.util.function.Consumer<Operation> setup) {
        var ack = new java.util.concurrent.CompletableFuture<OpSyncSandbox.Receipt>();
        start(action, force, delete, "", 0, null, ack, op -> {
            op.id |= OpSyncNetwork.UPLOAD;
            setup.accept(op);
        });
        return ack;
    }

    static boolean busy() { return pending != null; }

    /** 做到几成。没在做是 -1。 */
    static float progress() {
        Operation op = pending;
        if (op == null) return -1;
        int all = op.batches == null ? 1 : op.batches.size();
        if (op.parts != null) return (op.batch + op.acked / (float) Math.max(1, op.parts.size())) / all;
        return op.wanted.isEmpty() ? op.batch / (float) all : (op.pageEnd - op.offsets.size()) / (float) op.wanted.size();
    }

    private static int start(Action action, boolean force, boolean delete, String input, int targetRev, Task task,
                             @org.jetbrains.annotations.Nullable java.util.concurrent.CompletableFuture<OpSyncSandbox.Receipt> ack,
                             java.util.function.Consumer<Operation> setup) {
        var minecraft = Minecraft.getInstance();
        String key = OpSyncState.serverKey(minecraft);
        if (key == null || minecraft.getConnection() == null) {
            say(ChatFormatting.RED, "offline");
            if (ack != null) ack.complete(new OpSyncSandbox.Receipt(false, -1, "offline", List.of()));
            return 0;
        }
        if (pending != null && System.nanoTime() - pending.lastPacket < OpSyncConfig.transferTimeoutNanos()) {
            say(ChatFormatting.YELLOW, "busy");
            if (ack != null) ack.complete(new OpSyncSandbox.Receipt(false, -1, "busy", List.of()));
            return 0;
        }
        String prefix = input.replace('\\', '/');
        if (!validPrefix(prefix)) {
            say(ChatFormatting.RED, "bad_prefix", input);
            if (ack != null) ack.complete(new OpSyncSandbox.Receipt(false, -1, "bad_prefix", List.of()));
            return 0;
        }
        if (pending!=null) pending.finish("timeout");
        var op = new Operation(key, action, force, delete, prefix);
        op.task=task;
        op.ack=ack;
        op.taskHashes=task==null ? null : task.hashes();
        setup.accept(op);
        pending = op;
        try {
            if (new OpSyncPull(OpSyncState.mirror()).recover()) say(ChatFormatting.YELLOW, "pull_recovered");
            if (action == Action.RESULT || action == Action.ROLLBACK || action == Action.PUSH || action == Action.PULL || action == Action.UPLOAD) {
                var last = OpSyncState.ticket(key);
                if (action == Action.RESULT || (last != null && last.pending())) {
                    if (last == null) {
                        pending = null;
                        say(ChatFormatting.YELLOW, "tx_none");
                        return 0;
                    }
                    // A previous transaction's receipt must never approve the current draft.
                    op.finish("previous_pending");
                    op.task = null;
                    op.ack = null;
                    op.ticket = last;
                    if (action != Action.RESULT) say(ChatFormatting.YELLOW, "tx_check");
                    PacketDistributor.sendToServer(new ResultReq(op.id, last.id(), last.digest()));
                    return 1;
                }
            }
            switch (action) {
                case LOG -> PacketDistributor.sendToServer(new LogReq(op.id));
                case READ -> requestPage(op, 0);
                case UPLOAD -> prepareFiles(op, () -> UPLOAD_HASHES.scan(op.base, op.only::contains), files -> {
                    op.local = files;
                    PacketDistributor.sendToServer(new ManifestReq(op.id));
                });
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
            op.finish("failed");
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

    /**
     * {@code sync upload <包> [delete]}：直接读本机全局包目录 {@code packs/<包>/}，不经过镜像，也不动镜像和它的基线。
     * 以本机为准覆盖服务端（每个文件带当前清单里的服务端哈希，服务端仍按它防并发覆盖），超过单次上限自动分批，
     * 每批确认后重新要清单再发下一批。
     */
    static int upload(String packId, boolean delete) {
        return upload(packId, delete, null);
    }

    /** 客户端线程提交分片上传，文件扫描与分片在后台执行。 */
    public static java.util.concurrent.CompletableFuture<OpSyncSandbox.Receipt> uploadPack(String packId, boolean delete) {
        var ack = new java.util.concurrent.CompletableFuture<OpSyncSandbox.Receipt>();
        upload(packId, delete, ack);
        return ack;
    }

    private static int upload(String packId, boolean delete, @org.jetbrains.annotations.Nullable java.util.concurrent.CompletableFuture<OpSyncSandbox.Receipt> ack) {
        var minecraft = Minecraft.getInstance();
        String key = OpSyncState.serverKey(minecraft);
        if (key == null || minecraft.getConnection() == null) {
            say(ChatFormatting.RED, "offline");
            if (ack != null) ack.complete(new OpSyncSandbox.Receipt(false, -1, "offline", List.of()));
            return 0;
        }
        if (pending != null && System.nanoTime() - pending.lastPacket < OpSyncConfig.transferTimeoutNanos()) {
            say(ChatFormatting.YELLOW, "busy");
            if (ack != null) ack.complete(new OpSyncSandbox.Receipt(false, -1, "busy", List.of()));
            return 0;
        }
        if (!com.gaodynasty.gdynworld.internal.pack.Packs.ID.matcher(packId).matches()) {
            say(ChatFormatting.RED, "upload_bad_pack", packId);
            if (ack != null) ack.complete(new OpSyncSandbox.Receipt(false, -1, "upload_bad_pack", List.of()));
            return 0;
        }
        Path packs = com.gaodynasty.gdynworld.internal.pack.Packs.globalRoot().toAbsolutePath().normalize();
        Path dir = packs.resolve(packId);
        if (!java.nio.file.Files.isDirectory(dir)) {
            if (java.nio.file.Files.isRegularFile(packs.resolve(packId + ".zip"))) {
                say(ChatFormatting.RED, "upload_zipped", packId);
                if (ack != null) ack.complete(new OpSyncSandbox.Receipt(false, -1, "upload_zipped", List.of()));
            } else {
                say(ChatFormatting.RED, "upload_missing", packId, dir.toString());
                if (ack != null) ack.complete(new OpSyncSandbox.Receipt(false, -1, "upload_missing", List.of()));
            }
            return 0;
        }
        if (!java.nio.file.Files.isRegularFile(dir.resolve("pack.json"))) {
            say(ChatFormatting.RED, "upload_missing", packId, dir.toString());
            if (ack != null) ack.complete(new OpSyncSandbox.Receipt(false, -1, "upload_missing", List.of()));
            return 0;
        }
        if (pending != null) pending.finish("timeout");
        var op = new Operation(key, Action.UPLOAD, true, delete, "");
        op.pack = packId;
        op.base = packs.getParent();
        op.ack = ack;
        pending = op;
        try {
            // 上一次推送（含上传）的结果还没确认：先查结果，不开始新的上传
            var last = OpSyncState.ticket(key);
            if (last != null && last.pending()) {
                op.finish("previous_pending");
                op.ack = null;
                op.ticket = last;
                say(ChatFormatting.YELLOW, "tx_check");
                PacketDistributor.sendToServer(new ResultReq(op.id, last.id(), last.digest()));
                return 1;
            }
            prepareFiles(op, () -> UPLOAD_HASHES.scanPack(op.base, packId), files -> {
                op.local = files;
                PacketDistributor.sendToServer(new ManifestReq(op.id));
            });
            return 1;
        } catch (IOException | RuntimeException e) {
            pending = null;
            op.finish("failed");
            fail(e);
            return 0;
        }
    }

    @FunctionalInterface
    private interface Commit<T> { void apply(T result) throws IOException; }

    // Never send a packet or publish an old worker result after logout, timeout or replacement.
    private static <T> void prepareFiles(Operation op, java.util.concurrent.Callable<T> read, Commit<T> commit) {
        var minecraft = Minecraft.getInstance();
        var connection = minecraft.getConnection();
        java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try { return read.call(); }
            catch (Exception e) { throw new java.util.concurrent.CompletionException(e); }
        }, net.minecraft.Util.ioPool()).whenCompleteAsync((value, failure) -> {
            if (pending != op) return;
            try {
                if (connection != minecraft.getConnection() || !op.server.equals(OpSyncState.serverKey(minecraft))) {
                    pending = null;
                    op.finish("offline");
                    return;
                }
                if (failure != null) throw new IOException("File preparation failed", failure);
                op.lastPacket = System.nanoTime();
                commit.apply(value);
            } catch (IOException | RuntimeException ex) {
                pending = null;
                op.finish("failed");
                fail(ex);
            }
        }, minecraft);
    }

    private static void planUpload(Operation op) throws IOException {
        var keys = new TreeSet<>(op.only != null ? op.only : op.local.keySet());
        if (op.only == null) for (Key key : op.remote.keySet()) {
            if (!OpSyncNetwork.packOf(key).equals(op.pack) || op.local.containsKey(key)) continue;
            if (op.delete) keys.add(key);
            else op.kept++;
        }
        int maxFiles = OpSyncTransfers.maxUploadFiles();
        long maxBytes = OpSyncTransfers.maxUploadBytes();
        var batches = new ArrayList<List<Key>>();
        var current = new ArrayList<Key>();
        long bytes = 0;
        for (Key key : keys) {
            FileMeta meta = op.local.get(key);
            if (Objects.equals(meta == null ? null : meta.sha256(), hash(op.remote, key))) continue;
            long size = meta == null ? 0 : meta.sizeBytes();
            if (size > maxBytes) {
                pending = null;
                op.finish("upload_file_large");
                say(ChatFormatting.RED, "upload_file_large", key.toString(), mb(maxBytes));
                return;
            }
            if (!current.isEmpty() && (current.size() >= maxFiles || bytes + size > maxBytes)) {
                batches.add(current);
                current = new ArrayList<>();
                bytes = 0;
            }
            current.add(key);
            bytes += size;
        }
        if (!current.isEmpty()) batches.add(current);
        if (batches.isEmpty()) {
            pending = null;
            if (op.ack != null) op.ack.complete(new OpSyncSandbox.Receipt(true, op.rev, "unchanged", List.of()));
            say(ChatFormatting.GRAY, "upload_empty", op.pack);
            if (op.kept > 0) say(ChatFormatting.YELLOW, "upload_kept", op.kept);
            return;
        }
        op.batches = batches;
        op.started = System.nanoTime();
        sendBatch(op);
    }

    /** 发第 {@code op.batch} 批。期望的服务端哈希取最新清单，本批里已经和服务端一样的跳过。 */
    private static void sendBatch(Operation op) {
        var player = Minecraft.getInstance().player.getUUID();
        var batch = op.batches.get(op.batch);
        // Only immutable metadata crosses the worker boundary. The expected hashes are
        // captured at this revision, then checked again by the server at commit.
        var expected = new LinkedHashMap<Key,String>();
        for (Key key : batch) {
            FileMeta meta = op.local.get(key);
            String there = hash(op.remote, key);
            if (!Objects.equals(meta == null ? null : meta.sha256(), there)) expected.put(key, there);
        }
        record Prepared(List<PushReq> packets, OpSyncState.Ticket ticket, long bytes) {}
        if (expected.isEmpty()) {
            op.batchFiles = 0;
            op.batchBytes = 0;
            batchDone(op);
            return;
        }
        var local = op.local;
        var base = op.base;
        prepareFiles(op, () -> {
            var changes = new ArrayList<PushChange>();
            long bytes = 0;
            for (var edit : expected.entrySet()) {
                var meta = local.get(edit.getKey());
                byte[] data = meta == null ? null : OpSyncFiles.readMatching(base, meta);
                if (data != null) bytes += data.length;
                changes.add(new PushChange(edit.getKey(), edit.getValue(), data));
            }
            var packets = OpSyncTransfers.split(op.id, true, changes);
            var tx = OpSyncJournal.push(player, packets.getFirst().transferId(), true, changes);
            return new Prepared(packets, new OpSyncState.Ticket(tx.id(), tx.digest(), Map.of(), true), bytes);
        }, prepared -> {
            op.batchFiles = expected.size();
            op.batchBytes = prepared.bytes();
            op.ticket = prepared.ticket();
            OpSyncState.saveTicket(op.server, op.ticket);
            op.parts = prepared.packets();
            op.sent = op.acked = 0;
            sendWindow(op);
        });
    }

    private static void batchDone(Operation op) {
        int total = op.batches.size();
        op.uploadedFiles += op.batchFiles;
        op.uploadedBytes += op.batchBytes;
        say(ChatFormatting.GRAY, "upload_batch", op.batch + 1, total, op.batchFiles, mb(op.batchBytes));
        op.batch++;
        if (op.batch < total) {
            // 下一批按新版本的清单算期望哈希
            op.remote.clear();
            op.rev = -1;
            op.parts = null;
            op.ticket = null;
            pending = op;
            PacketDistributor.sendToServer(new ManifestReq(op.id));
            return;
        }
        pending = null;
        double seconds = (System.nanoTime() - op.started) / 1e9;
        say(ChatFormatting.GREEN, "upload_done", op.pack, op.uploadedFiles, mb(op.uploadedBytes), total,
                String.format(java.util.Locale.ROOT, "%.1f", seconds));
        if (op.kept > 0) say(ChatFormatting.YELLOW, "upload_kept", op.kept);
        if (op.ack != null && !op.ack.isDone()) {
            op.ack.complete(new OpSyncSandbox.Receipt(true, op.rev, "ok", List.of()));
        }
    }

    private static void uploaded(Operation op, PushResp response) throws IOException {
        if (!response.ok()) {
            if (op.ticket != null && !response.code().equals("uncertain") && !response.code().equals("denied")
                    && !response.code().equals("tx_mismatch")) resolve(op);
            explain(response);
            say(ChatFormatting.RED, "upload_stopped", op.batch, op.batches.size());
            if (op.ack != null) op.ack.complete(new OpSyncSandbox.Receipt(false, response.rev(), response.code(), response.errors()));
            return;
        }
        if (op.ticket == null) throw new IOException("Unexpected transaction response");
        resolve(op);
        if (response.code().equals("distribution_failed")) say(ChatFormatting.RED, "distribution_failed");
        boolean lastBatch = op.batch + 1 >= op.batches.size();
        if (lastBatch && op.ack != null) {
            op.ack.complete(new OpSyncSandbox.Receipt(true, response.rev(), response.code(), response.errors()));
        }
        batchDone(op);
        if (lastBatch) {
            showReport(response);
        } else {
            showReportIssuesOnly(response);
        }
    }

    private static String mb(long bytes) {
        return String.format(java.util.Locale.ROOT, "%.2f", bytes / (1024.0 * 1024.0));
    }

    private static boolean working;

    @SubscribeEvent
    static void timeout(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        if (pending == null) {
            if (working) ClientNotices.done(SOURCE);
            working = false;
            return;
        }
        working = true;
        ClientNotices.busy(SOURCE, Component.translatable(LANG + "working." + pending.action.name().toLowerCase(java.util.Locale.ROOT)), progress());
        if (System.nanoTime() - pending.lastPacket >= OpSyncConfig.transferTimeoutNanos()) {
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
                case PushAck ack -> acknowledged(op, ack);
                case PushResp response -> {
                    boolean uploaded=op.ticket!=null;
                    pushed(op,response);
                    if (op.task!=null && uploaded) op.task.ack().complete(new OpSyncSandbox.Receipt(
                            response.ok(),response.rev(),response.code(),response.errors()));
                }
                case LogResp response when op.done != null -> {
                    pending = null;
                    op.history = response;
                    answered(op);
                }
                case LogResp response -> {
                    pending = null;
                    // 窗口里最新的在上面，所以倒着说
                    response.history().reversed().forEach(version -> say(ChatFormatting.GRAY, "log_entry", version.rev(),
                            DATE.format(Instant.ofEpochMilli(version.timestampMs()).atZone(ZoneId.systemDefault())),
                            version.authorName(), version.summaryCount(),
                            Component.translatable(LANG + ("rollback".equals(version.action()) ? "action_rollback" : "action_push")),
                            version.shortVersion()));
                    say(ChatFormatting.AQUA, "log", response.rev());
                    ClientNotices.open();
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

        if (op.action == Action.VIEW) {
            pending = null;
            answered(op);
            return;
        }
        if (op.seen != null && op.batches == null) {
            for (var entry : op.seen.entrySet()) {
                if (entry.getValue().equals(Objects.requireNonNullElse(hash(op.remote, entry.getKey()), "-"))) continue;
                pending = null;
                op.finish("conflict");
                say(ChatFormatting.RED, "changed_since", entry.getKey().toString());
                return;
            }
        }
        if (op.action == Action.UPLOAD) {
            if (op.batches == null) planUpload(op);
            else sendBatch(op);
            return;
        }
        if (op.action == Action.PULL) {
            scanForPull(op, local -> {
                op.wanted = op.remote.values().stream().filter(m -> op.includes(m.key()) && !m.sha256().equals(hash(local, m.key()))).toList();
                if (op.wanted.stream().mapToLong(FileMeta::sizeBytes).sum() > OpSyncFiles.maxTreeBytes()) {
                    pending = null;
                    op.finish("pull_large");
                    say(ChatFormatting.RED, "pull_large");
                } else if (op.wanted.isEmpty()) {
                    finishPull(op, OpSyncState.load(op.server), local);
                } else {
                    requestPage(op, 0);
                }
            });
            return;
        }
        var baseline = OpSyncState.load(op.server);
        var local = scanMirror(op);
        switch (op.action) {
            case STATUS -> status(op, baseline, local);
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

    private static void answered(Operation op) {
        op.done.accept(op);
        op.ack.complete(new OpSyncSandbox.Receipt(true, op.rev, "ok", List.of()));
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
        ClientNotices.open();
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
        if ((op.action != Action.PULL && op.action != Action.READ && !merging) || op.rev != response.rev()) {
            pending = null;
            op.finish("remote_changed");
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
        } else if (op.action == Action.READ) {
            pending = null;
            answered(op);
        } else if (merging) {
            preparePush(op, OpSyncState.load(op.server), scanMirror(op));
        } else {
            scanForPull(op, local -> finishPull(op, OpSyncState.load(op.server), local));
        }
    }

    private static void scanForPull(Operation op, Commit<Map<Key,FileMeta>> commit) throws IOException {
        var mirror = OpSyncState.mirror();
        var cache = MIRROR_HASHES.computeIfAbsent(mirror.toAbsolutePath().normalize(), path -> new OpSyncFiles.ManifestHashes());
        prepareFiles(op, () -> cache.scan(mirror, op::includes), commit);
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
        boolean complete = conflicts == 0 && op.prefix.isEmpty() && op.only == null;
        pull.commit(op.server, OpSyncState.encode(complete ? op.rev : baseline.baseRev(), hashes));
        pending = null;
        if (backup != null) say(ChatFormatting.YELLOW, "backup", backup.toString());
        say(conflicts == 0 ? ChatFormatting.GREEN : ChatFormatting.YELLOW, "pull_done", changed, conflicts);
        if (op.ack != null) {
            op.ack.complete(new OpSyncSandbox.Receipt(conflicts == 0, op.rev,
                    conflicts == 0 ? "pulled:" + changed : "conflicts:" + conflicts, List.of()));
        }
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
        if (op.only!=null) candidates.addAll(op.only);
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
                op.finish("push_large");
                say(ChatFormatting.RED, "push_large");
                return;
            }
            byte[] data = meta == null ? null : OpSyncFiles.readMatching(OpSyncState.mirror(), meta);
            changes.add(new PushChange(key, there, data));
        }
        if (changes.size()>OpSyncTransfers.maxUploadFiles() || total>OpSyncTransfers.maxUploadBytes()) {
            pending=null;
            op.finish("push_large");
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
            op.parts = packets;
            sendWindow(op);
        }
    }

    private static void sendWindow(Operation op) {
        while (op.sent < op.parts.size() && op.sent - op.acked < PUSH_WINDOW) {
            PacketDistributor.sendToServer(op.parts.get(op.sent++));
        }
    }

    private static void acknowledged(Operation op, PushAck ack) throws IOException {
        if (op.parts == null || !ack.transferId().equals(op.parts.getFirst().transferId())
                || ack.nextPart() <= op.acked || ack.nextPart() > op.sent) {
            throw new IOException("Unexpected upload acknowledgement");
        }
        op.acked = ack.nextPart();
        sendWindow(op);
    }

    /**
     * 镜像清单按 (mtime, size) 复用上次的哈希，只重读改过的文件。推送前 {@link OpSyncFiles#readMatching} 仍按实际字节校验；
     * 带锁的任务（AI 草稿按哈希加锁）范围很小，直接读实际文件。
     */
    private static Map<Key, FileMeta> scanMirror(Operation op) throws IOException {
        Path mirror = OpSyncState.mirror();
        if (op.taskHashes != null) return OpSyncFiles.scan(mirror, op::includes);
        return MIRROR_HASHES.computeIfAbsent(mirror.toAbsolutePath().normalize(), path -> new OpSyncFiles.ManifestHashes())
                .scan(mirror, op::includes);
    }

    private static void pushed(Operation op, PushResp response) throws IOException {
        pending = null;
        if (op.action == Action.UPLOAD && op.batches != null) {
            uploaded(op, response);
            return;
        }
        var ticket = op.ticket;
        if (!response.ok()) {
            if (ticket != null && !response.code().equals("uncertain") && !response.code().equals("denied")
                    && !response.code().equals("tx_mismatch")) resolve(op);
            explain(response);
            if (op.ack != null) op.ack.complete(new OpSyncSandbox.Receipt(false, response.rev(), response.code(), response.errors()));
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
        if (op.ack != null) op.ack.complete(new OpSyncSandbox.Receipt(true, response.rev(), response.code(), response.errors()));
        showReport(response);
    }

    private static void showReport(PushResp response) {
        if (response.errors().isEmpty()) return;
        int loaded = -1, errCount = 0, skipCount = 0;
        for (String line : response.errors()) {
            if (line.startsWith("SUMMARY|")) {
                String[] parts = line.split("\\|");
                if (parts.length == 4) {
                    try {
                        loaded = Integer.parseInt(parts[1]);
                        errCount = Integer.parseInt(parts[2]);
                        skipCount = Integer.parseInt(parts[3]);
                    } catch (NumberFormatException ignored) {}
                }
            }
        }
        if (loaded >= 0) {
            ChatFormatting color = (errCount == 0 && skipCount == 0) ? ChatFormatting.GREEN : ChatFormatting.YELLOW;
            say(color, "report_summary", loaded, errCount, skipCount);
        }
        showReportIssuesOnly(response);
    }

    private static void showReportIssuesOnly(PushResp response) {
        for (String line : response.errors()) {
            if (line.startsWith("ERR|")) {
                sayCopyable(ChatFormatting.RED, "report_error", line.substring(4));
            } else if (line.startsWith("SKIP|")) {
                sayCopyable(ChatFormatting.YELLOW, "report_skipped", line.substring(5));
            }
        }
    }

    private static void explain(PushResp response) {
        say(ChatFormatting.RED, "failed");
        switch (response.code()) {
            case "tx_missing", "tx_aborted", "tx_mismatch", "uncertain", "conflict", "denied", "missing_revision", "rollback_large",
                 "upload_invalid", "pack_missing" ->
                    say(ChatFormatting.RED, "response_" + response.code(), response.rev());
            case "remote_changed" -> say(ChatFormatting.YELLOW, "remote_changed");
            default -> { }
        }
        response.errors().forEach(error -> sayCopyable(ChatFormatting.GRAY, "detail", error));
        if (response.moreErrors() > 0) say(ChatFormatting.GRAY, "more_errors", response.moreErrors());
    }

    private static void sayCopyable(ChatFormatting color, String key, String raw) {
        OpSyncDesk.log(Component.translatable(LANG + key, raw).withStyle(color));
        ClientNotices.say(SOURCE, Component.translatable(LANG + key, raw).withStyle(color));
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
        var line = Component.translatable(LANG + key, args).withStyle(color);
        OpSyncDesk.log(line);
        ClientNotices.say(SOURCE, line);
    }
}
