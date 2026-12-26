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
    private static final OpSyncFiles.ManifestHashes LIVE_CACHE = new OpSyncFiles.ManifestHashes();
    private static final java.util.concurrent.ExecutorService PRUNE_EXEC =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "lordera-opsync-prune");
                t.setDaemon(true);
                return t;
            });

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
        return push(server, changes, author, tx, true);
    }

    /** {@code remap} 为 false 时（按包上传）路径照原样写，不按旧客户端规则改道到 local 等包。 */
    static Outcome push(MinecraftServer server, List<OpSyncNetwork.PushChange> changes, String author, OpSyncJournal.Tx tx,
                        boolean remap) throws IOException {
        Index index = index();
        Path live = OpSyncFiles.gameRoot();
        Map<Key, FileMeta> manifest = LIVE_CACHE.scan(live);
        var destinations = new java.util.HashSet<Path>();
        var byPath = new java.util.HashMap<Path, FileMeta>();
        manifest.values().forEach(meta -> byPath.put(OpSyncFiles.file(live, meta.key()), meta));
        var conflicts = new ArrayList<String>();
        var entries = new ArrayList<Entry>();
        for (var change : changes) {
            Key rawKey = change.key();
            Key key = remap ? OpSyncFiles.resolveIncomingKey(rawKey) : rawKey;
            boolean remapped = !key.equals(rawKey);
            Path file = OpSyncFiles.file(live, key);
            if (!destinations.add(file)) throw new IOException("Duplicate push destination: " + key);
            OpSyncFiles.check(file, false);
            FileMeta current = byPath.get(file);
            if (current != null && !key.equals(current.key())) {
                throw new IOException("Path casing must match the server file: " + current.key());
            }
            String hash = current == null ? null : current.sha256();
            if (!(remapped && change.expectedServerHash() == null)
                    && !java.util.Objects.equals(hash, change.expectedServerHash())) {
                conflicts.add("版本冲突 " + key + "：服务器已有更新的版本（当前 #" + index.rev()
                        + "），请先执行 /lordera_creation sync pull 同步最新状态，或加 force 强制覆盖");
            }
            entries.add(new Entry(key.root(), key.path(), change.content()));
        }
        if (!conflicts.isEmpty()) {
            return new Outcome(false, index.rev(), "conflict", conflicts);
        }
        return commitIncremental(server, index, live, manifest, entries, author, "push", tx);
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
        // 先按 SHA-256 比对清单，只读快照里与现役不同的文件；删除项不读内容
        Map<Key, FileMeta> current = LIVE_CACHE.scan(live);
        var keys = new TreeSet<>(current.keySet());
        keys.addAll(archived.keySet());
        var changes = new ArrayList<Entry>();
        long bytes = 0;
        for (Key key : keys) {
            FileMeta now = current.get(key);
            FileMeta then = archived.get(key);
            if (now != null && then != null && now.sha256().equals(then.sha256())) continue;
            if (then != null) bytes += then.sizeBytes();
            if (changes.size() >= OpSyncTransfers.maxUploadFiles() || bytes > OpSyncTransfers.maxUploadBytes()) {
                return Outcome.error(index.rev(), "rollback_large");
            }
            changes.add(new Entry(key.root(), key.path(), then == null ? null : OpSyncFiles.readMatching(snapshot, then)));
        }
        return commitIncremental(server, index, live, current, changes, author, "rollback", tx);
    }

    /**
     * 增量推送提交：未改动的文件通过硬链接复用上一版快照 / 现役文件，仅读写本次变动的极少数文件，
     * 避免单次推 1 个文件却在服务器主线程全量读写 50+ MB 造成 10 秒卡顿与玩家拉回。
     */
    private static Outcome commitIncremental(MinecraftServer server, Index index, Path live, Map<Key, FileMeta> liveManifest,
                                             List<Entry> changes, String author, String action, OpSyncJournal.Tx tx) throws IOException {
        int previous = index.rev();
        int rev = Math.incrementExact(previous);
        var beforeChanged = new LinkedHashMap<Key, byte[]>();
        var afterChanged = new LinkedHashMap<Key, byte[]>();
        var nextMeta = new LinkedHashMap<Key, FileMeta>(liveManifest);

        for (Entry change : changes) {
            var key = new Key(change.root(), change.path());
            FileMeta curMeta = liveManifest.get(key);
            byte[] oldBytes = curMeta == null ? null : OpSyncFiles.readMatching(live, curMeta);
            beforeChanged.put(key, oldBytes);
            if (change.content() == null) {
                afterChanged.put(key, null);
                nextMeta.remove(key);
            } else {
                afterChanged.put(key, change.content());
                nextMeta.put(key, new FileMeta(key, OpSyncFiles.hash(change.content()), change.content().length));
            }
        }

        if (nextMeta.size() > OpSyncFiles.maxFiles()
                || nextMeta.values().stream().mapToLong(FileMeta::sizeBytes).sum() > OpSyncFiles.maxTreeBytes()) {
            throw new IOException("Revision snapshot exceeds the history size limit");
        }

        Path old = directory().resolve("rev_" + previous);
        Path next = directory().resolve("rev_" + rev);

        // 只读取客户端脚本（通常仅几十 KB）算客户端清单版本
        var clientSources = new java.util.TreeMap<String, String>();
        for (var entry : nextMeta.entrySet()) {
            Key key = entry.getKey();
            if (key.root() != ScriptImport.Root.CLIENT_SCRIPTS) continue;
            byte[] bytes = afterChanged.containsKey(key) ? afterChanged.get(key) : OpSyncFiles.readMatching(live, entry.getValue());
            if (bytes != null) clientSources.put(key.path(), new String(bytes, StandardCharsets.UTF_8));
        }
        String clientVersion = com.gaodynasty.gdynworld.internal.script.ClientManifest.of(clientSources).version();

        int actualChanges = 0;
        for (Key key : afterChanged.keySet()) {
            if (!Arrays.equals(beforeChanged.get(key), afterChanged.get(key))) actualChanges++;
        }
        var versions = new ArrayList<Version>();
        versions.add(new Version(rev, System.currentTimeMillis(), author, actualChanges, action, clientVersion));
        versions.addAll(index.history().stream().limit(keep() - 1).toList());

        boolean initial = !OpSyncFiles.check(old, true);
        if (!initial && OpSyncFiles.check(old.resolve(".copying"), false)
                && !OpSyncFiles.check(old.resolve(".manifest"), false)) {
            removeSnapshot(old);
            initial = true;
        }
        if (initial) saveIncrementalSnapshot(old, live, null, liveManifest, Map.of());
        removeSnapshot(next);
        saveIncrementalSnapshot(next, live, old, nextMeta, afterChanged);

        var journal = new OpSyncJournal(live);
        byte[] newIndex = JSON.toJson(new Index(rev, versions)).getBytes(StandardCharsets.UTF_8);
        journal.prepareIncremental(tx, rev, newIndex, beforeChanged, afterChanged);
        ScriptImport.Result result;
        try {
            result = ScriptImport.apply(server, changes, () -> journal.publish(newIndex));
        } finally {
            journal.recover();
        }
        if (!result.ok()) return new Outcome(false, previous, "", result.errors());
        for (Entry change : changes) {
            LIVE_CACHE.invalidate(OpSyncFiles.file(live, new Key(change.root(), change.path())));
        }
        pruneAsync(rev);
        return new Outcome(true, rev, result.errors().isEmpty() ? "" : "distribution_failed", result.errors());
    }

    private static void saveIncrementalSnapshot(Path target, Path live, @org.jetbrains.annotations.Nullable Path baseSnapshot,
                                                Map<Key, FileMeta> manifest, Map<Key, byte[]> overrides) throws IOException {
        Path root = target.getParent();
        OpSyncFiles.check(root, true);
        Files.createDirectories(root);
        Path staged = Files.createTempDirectory(root, ".snapshot-");
        try {
            if (OpSyncFiles.isPacksLayout(live)) {
                Files.createDirectories(staged.resolve("packs"));
            }
            for (var entry : manifest.entrySet()) {
                Key key = entry.getKey();
                Path dst = OpSyncFiles.file(staged, key);
                if (overrides.containsKey(key)) {
                    byte[] data = overrides.get(key);
                    if (data != null) OpSyncFiles.write(dst, data);
                } else {
                    Path src = null;
                    if (baseSnapshot != null) {
                        Path candidate = OpSyncFiles.file(baseSnapshot, key);
                        if (Files.isRegularFile(candidate)) src = candidate;
                    }
                    if (src == null) src = OpSyncFiles.file(live, key);
                    linkOrCopy(src, dst);
                }
            }
            OpSyncFiles.write(staged.resolve(".manifest"), OpSyncFiles.manifestHash(manifest).getBytes(StandardCharsets.US_ASCII));
            rename(staged, target);
        } finally {
            cleanup(staged);
        }
    }

    /** 杀毒、索引刚好在看新文件时，Windows 会拒绝改目录名，等一下就好。 */
    private static void rename(Path from, Path to) throws IOException {
        for (int left = 6; ; left--) {
            try {
                Files.move(from, to, ATOMIC_MOVE);
                return;
            } catch (java.nio.file.AccessDeniedException | java.nio.file.AtomicMoveNotSupportedException e) {
                if (Thread.currentThread().isInterrupted()) throw e;
                if (left == 0 || e instanceof java.nio.file.AtomicMoveNotSupportedException) {
                    try {
                        copySnapshot(from, to);
                    } catch (IOException failure) {
                        failure.addSuppressed(e);
                        throw failure;
                    }
                    return;
                }
                java.util.concurrent.locks.LockSupport.parkNanos(25_000_000L);
            }
        }
    }

    /** Windows 可能一直锁住目录名。只复制已封存的暂存内容，最后发布校验文件。 */
    private static void copySnapshot(Path from, Path to) throws IOException {
        Files.createDirectory(to);
        boolean published = false;
        try {
            Path marker = Files.createFile(to.resolve(".copying"));
            Path manifest = from.resolve(".manifest");
            try (var walk = Files.walk(from)) {
                for (Path src : (Iterable<Path>) walk::iterator) {
                    if (src.equals(from) || src.equals(manifest)) continue;
                    boolean dir = Files.isDirectory(src, LinkOption.NOFOLLOW_LINKS);
                    if (!OpSyncFiles.check(src, dir)) throw new java.nio.file.NoSuchFileException(src.toString());
                    Path dst = to.resolve(from.relativize(src));
                    if (dir) Files.createDirectory(dst);
                    else Files.copy(src, dst);
                }
            }
            byte[] hash = OpSyncFiles.read(manifest, 64);
            if (hash == null) throw new java.nio.file.NoSuchFileException(manifest.toString());
            OpSyncFiles.write(to.resolve(".manifest"), hash);
            Files.delete(marker);
            published = true;
        } finally {
            if (!published) cleanup(to);
        }
    }

    private static void linkOrCopy(Path src, Path dst) throws IOException {
        Files.createDirectories(dst.getParent());
        try {
            Files.createLink(dst, src);
        } catch (UnsupportedOperationException | IOException ignored) {
            Files.copy(src, dst, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void pruneAsync(int rev) {
        int keepCount = keep();
        PRUNE_EXEC.execute(() -> prune(rev, keepCount));
    }

    private static void prune(int rev, int keepCount) {
        try (var paths = Files.list(directory())) {
            for (Path path : (Iterable<Path>) paths::iterator) {
                String name = path.getFileName().toString();
                if (name.matches("rev_[0-9]{1,10}") && Long.parseLong(name.substring(4)) <= rev - keepCount) {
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
