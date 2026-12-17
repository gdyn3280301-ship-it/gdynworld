package com.gaodynasty.lordera.creation.sync;

import com.gaodynasty.gdynworld.api.script.ScriptImport;
import com.gaodynasty.gdynworld.api.script.ScriptImport.Entry;
import com.gaodynasty.lordera.creation.sync.OpSyncFiles.FileMeta;
import com.gaodynasty.lordera.creation.sync.OpSyncFiles.Key;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

final class OpSyncHistory {
    static int keep() { return OpSyncConfig.historyKeep(); }
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();

    record Version(int rev, long timestampMs, String authorName, int summaryCount, String action, String clientVersion) {
        String shortVersion() {
            return clientVersion == null || clientVersion.length() < 10 ? "-" : clientVersion.substring(0, 10);
        }
    }
    record Index(int rev, List<Version> history) {}
    record Outcome(boolean ok, int rev, String code, List<String> errors) {
        static Outcome error(int rev, String detail) {
            return new Outcome(false, rev, detail, List.of());
        }
    }

    private OpSyncHistory() {}

    private static Path directory() {
        return OpSyncFiles.gameRoot().resolve(".op_sync_history");
    }

    static Index index() throws IOException {
        byte[] data = OpSyncFiles.read(directory().resolve("index.json"), 64 * 1024);
        if (data == null) return new Index(0, List.of());
        Index index = JSON.fromJson(new String(data, StandardCharsets.UTF_8), Index.class);
        if (index == null || index.rev() < 0 || index.history() == null || index.history().size() > Math.max(64, keep())
                || (index.rev() > 0 && (index.history().isEmpty() || index.history().getFirst().rev() != index.rev()))) {
            throw new IOException("Invalid sync history index");
        }
        return index;
    }

    static Outcome push(MinecraftServer server, List<OpSyncNetwork.PushChange> changes, String author, OpSyncJournal.Tx tx)
            throws IOException {
        Index index = index();
        Path live = OpSyncFiles.gameRoot();
        Map<Key, FileMeta> manifest = OpSyncFiles.scan(live);
        var destinations = new java.util.HashSet<Path>();
        var byPath = new java.util.HashMap<Path, FileMeta>();
        manifest.values().forEach(meta -> byPath.put(OpSyncFiles.file(live, meta.key()), meta));
        var conflicts = new ArrayList<String>();
        var entries = new ArrayList<Entry>();
        for (var change : changes) {
            Key key = change.key();
            Path file = OpSyncFiles.file(live, key);
            if (!destinations.add(file)) throw new IOException("Duplicate push destination: " + key);
            OpSyncFiles.check(file, false);
            FileMeta current = byPath.get(file);
            if (current != null && !key.equals(current.key())) {
                throw new IOException("Path casing must match the server file: " + current.key());
            }
            String hash = current == null ? null : current.sha256();
            if (!java.util.Objects.equals(hash, change.expectedServerHash())) {
                conflicts.add(key.toString());
            }
            entries.add(new Entry(key.root(), key.path(), change.content()));
        }
        if (!conflicts.isEmpty()) {
            return new Outcome(false, index.rev(), "conflict", conflicts);
        }
        return commit(server, index, OpSyncFiles.snapshot(live, manifest), entries, author, "push", tx);
    }

    static Outcome rollback(MinecraftServer server, int targetRev, String author, OpSyncJournal.Tx tx) throws IOException {
        Index index = index();
        if (targetRev < Math.max(0, index.rev() - keep() + 1) || targetRev > index.rev()) {
            return Outcome.error(index.rev(), "missing_revision");
        }
        Path snapshot = directory().resolve("rev_" + targetRev);
        if (!OpSyncFiles.check(snapshot, true)) return Outcome.error(index.rev(), "missing_revision");
        byte[] checksum = OpSyncFiles.read(snapshot.resolve(".manifest"), 64);
        Map<Key, FileMeta> archived = OpSyncFiles.scan(snapshot);
        if (checksum == null || !OpSyncFiles.manifestHash(archived).equals(new String(checksum, StandardCharsets.US_ASCII))) {
            throw new IOException("Snapshot #" + targetRev + " is incomplete or damaged");
        }
        Path live = OpSyncFiles.gameRoot();
        var before = OpSyncFiles.snapshot(live, OpSyncFiles.scan(live));
        var wanted = OpSyncFiles.snapshot(snapshot, archived);
        List<Entry> changes = difference(before, wanted);
        long bytes = changes.stream().filter(e -> e.content() != null).mapToLong(e -> e.content().length).sum();
        if (changes.size() > OpSyncTransfers.maxUploadFiles() || bytes > OpSyncTransfers.maxUploadBytes()) {
            return Outcome.error(index.rev(), "rollback_large");
        }
        return commit(server, index, before, changes, author, "rollback", tx);
    }

    private static List<Entry> difference(Map<Key, byte[]> before, Map<Key, byte[]> wanted) {
        var keys = new TreeSet<>(before.keySet());
        keys.addAll(wanted.keySet());
        var entries = new ArrayList<Entry>();
        for (Key key : keys) {
            byte[] target = wanted.get(key);
            if (!Arrays.equals(before.get(key), target)) entries.add(new Entry(key.root(), key.path(), target));
        }
        return entries;
    }

    private static Outcome commit(MinecraftServer server, Index index, Map<Key, byte[]> before, List<Entry> changes,
                                  String author, String action, OpSyncJournal.Tx tx) throws IOException {
        int previous = index.rev();
        int rev = Math.incrementExact(previous);
        var expected = new LinkedHashMap<>(before);
        for (Entry change : changes) {
            var key = new Key(change.root(), change.path());
            if (change.content() == null) expected.remove(key);
            else expected.put(key, change.content());
        }
        Path old = directory().resolve("rev_" + previous);
        Path next = directory().resolve("rev_" + rev);
        var versions = new ArrayList<Version>();
        var clientSources = new java.util.TreeMap<String, String>();
        expected.forEach((key, bytes) -> {
            if (key.root() == ScriptImport.Root.CLIENT_SCRIPTS)
                clientSources.put(key.path(), new String(bytes, StandardCharsets.UTF_8));
        });
        String clientVersion = com.gaodynasty.gdynworld.internal.script.ClientManifest.of(clientSources).version();
        versions.add(new Version(rev, System.currentTimeMillis(), author, difference(before, expected).size(), action, clientVersion));
        versions.addAll(index.history().stream().limit(keep() - 1).toList());

        // Reserve and verify history storage before changing live files.
        boolean initial = !OpSyncFiles.check(old, true);
        if (initial) saveSnapshot(old, before);
        removeSnapshot(next);
        saveSnapshot(next, expected);
        var journal = new OpSyncJournal(OpSyncFiles.gameRoot());
        byte[] newIndex = JSON.toJson(new Index(rev, versions)).getBytes(StandardCharsets.UTF_8);
        journal.prepare(tx, rev, newIndex, before, expected);
        ScriptImport.Result result;
        try {
            result = ScriptImport.apply(server, changes, () -> journal.publish(newIndex));
        } finally {
            // 同一恢复逻辑处理正常结束、导入异常以及下次启动。恢复失败时保留日志，拒绝后续写入。
            journal.recover();
        }
        if (!result.ok()) return new Outcome(false, previous, "", result.errors());
        prune(rev);
        return new Outcome(true, rev, result.errors().isEmpty() ? "" : "distribution_failed", result.errors());
    }

    private static void saveSnapshot(Path path, Map<Key, byte[]> files) throws IOException {
        if (files.size() > OpSyncFiles.maxFiles() || files.values().stream().mapToLong(data -> data.length).sum() > OpSyncFiles.maxTreeBytes()) {
            throw new IOException("Revision snapshot exceeds the history size limit");
        }
        Path root = path.getParent();
        OpSyncFiles.check(root, true);
        Files.createDirectories(root);
        Path staged = Files.createTempDirectory(root, ".snapshot-");
        try {
            var manifest = new LinkedHashMap<Key, FileMeta>();
            for (var file : files.entrySet()) {
                Key key = file.getKey();
                byte[] data = file.getValue();
                OpSyncFiles.write(OpSyncFiles.file(staged, key), data);
                manifest.put(key, new FileMeta(key, OpSyncFiles.hash(data), data.length));
            }
            OpSyncFiles.write(staged.resolve(".manifest"), OpSyncFiles.manifestHash(manifest).getBytes(StandardCharsets.US_ASCII));
            Files.move(staged, path, ATOMIC_MOVE);
        } finally {
            cleanup(staged);
        }
    }

    private static void prune(int rev) {
        try (var paths = Files.list(directory())) {
            for (Path path : (Iterable<Path>) paths::iterator) {
                String name = path.getFileName().toString();
                if (name.matches("rev_[0-9]{1,10}") && Long.parseLong(name.substring(4)) <= rev - keep()) {
                    cleanup(path);
                }
            }
        } catch (IOException e) {
            LogUtils.getLogger().warn("Could not prune OP sync history", e);
        }
    }

    private static void cleanup(Path path) {
        try {
            removeSnapshot(path);
        } catch (IOException e) {
            LogUtils.getLogger().warn("Could not clean up OP sync snapshot {}", path, e);
        }
    }

    private static void removeSnapshot(Path path) throws IOException {
        Path root = directory();
        if (!root.equals(path.getParent()) || !OpSyncFiles.check(path, true)) return;
        try (var walk = Files.walk(path)) {
            var paths = walk.sorted(Comparator.reverseOrder()).toList();
            // Reject a redirected child before removing anything from the snapshot.
            for (Path item : paths) {
                OpSyncFiles.check(item, Files.isDirectory(item, LinkOption.NOFOLLOW_LINKS));
            }
            for (Path item : paths) Files.delete(item);
        }
    }
}
