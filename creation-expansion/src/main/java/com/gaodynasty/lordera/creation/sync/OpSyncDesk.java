package com.gaodynasty.lordera.creation.sync;

import com.gaodynasty.gdynworld.internal.pack.Packs;
import com.gaodynasty.lordera.creation.sync.OpSyncClient.Action;
import com.gaodynasty.lordera.creation.sync.OpSyncFiles.FileMeta;
import com.gaodynasty.lordera.creation.sync.OpSyncFiles.Key;
import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * 「文件与同步」界面背后的事：本机和服务端各有哪些文件、哪里不同，把勾选的推上去、拉下来或在服务端删掉。
 * 走 {@link OpSyncClient} 的同一套协议，权限和冲突由服务端再查一遍。都在客户端线程调。
 */
public final class OpSyncDesk {
    /** 本机这边看哪份：同步工作区（记得上次同步到哪，能分清是谁改的），还是游戏目录里的脚本包。 */
    public enum Place { WORK, PACKS }

    /** {@code MODIFIED} 以前的几种只有工作区分得清；脚本包只知道 {@code DIFFERENT}。 */
    public enum Change { SAME, ADDED, MODIFIED, DELETED, REMOTE, CONFLICT, DIFFERENT, REMOTE_ONLY }

    /** {@code here} / {@code there} 是两边内容的哈希，没有这个文件是 null。{@code path} 从包 ID 开始。 */
    public record Item(String id, String path, Change change, @Nullable String here, @Nullable String there, int hereSize, int thereSize) {
        public boolean canPush() { return here != null && change != Change.SAME && change != Change.REMOTE; }
        public boolean canPull() { return there != null && change != Change.SAME; }
        /** 本机没有，可以叫服务端也删掉。 */
        public boolean canDelete() { return here == null && there != null; }

        private Key key() { return Key.parse(id); }
    }

    public record Snapshot(Place place, int revision, int base, List<Item> items) {}

    public record Version(int revision, long millis, String author, int files, boolean rollback) {}

    private static final int LINES = 60, CACHE = 24;
    private static final OpSyncFiles.ManifestHashes HASHES = new OpSyncFiles.ManifestHashes();
    private static final ArrayDeque<Component> LOG = new ArrayDeque<>();
    /** 服务端文件内容按哈希留几份，来回点同一个文件不用重新要。 */
    private static final Map<String, byte[]> READ = new LinkedHashMap<>(32, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, byte[]> e) { return size() > CACHE; }
    };
    private static int logged;

    private OpSyncDesk() {}

    static void log(Component line) {
        LOG.addLast(line);
        if (LOG.size() > LINES) LOG.removeFirst();
        logged++;
    }

    public static List<Component> lines() { return List.copyOf(LOG); }
    /** 每多一行加一。 */
    public static int logged() { return logged; }
    public static boolean busy() { return OpSyncClient.busy(); }
    public static float progress() { return OpSyncClient.progress(); }
    public static boolean online() { return OpSyncState.serverKey(Minecraft.getInstance()) != null && Minecraft.getInstance().getConnection() != null; }
    public static boolean singleplayer() { return Minecraft.getInstance().hasSingleplayerServer(); }
    /** 历史和回滚只给 OP。服务端也会查。 */
    public static boolean operator() { return Minecraft.getInstance().player != null && Minecraft.getInstance().player.hasPermissions(2); }

    private static Path base(Place place) throws IOException { return place == Place.WORK ? OpSyncState.mirror() : OpSyncFiles.gameRoot(); }

    private static FileMeta meta(Key key, String hash, int size) { return new FileMeta(key, hash, size); }

    /** 两边重新比一遍。不行时给 null，原因在 {@link #lines}。 */
    public static CompletableFuture<Snapshot> refresh(Place place) {
        var out = new CompletableFuture<Snapshot>();
        OpSyncClient.desk(Action.VIEW, false, false, op -> op.done = o -> {
            try {
                Path base = base(place);
                var baseline = place == Place.WORK ? OpSyncState.load(o.server) : null;
                var remote = Map.copyOf(o.remote);
                background(() -> compare(place, o.rev, baseline, HASHES.scan(base), remote)).whenComplete((s, e) -> out.complete(s));
            } catch (IOException | RuntimeException e) {
                failed(e);
                out.complete(null);
            }
        }).thenAccept(r -> { if (!r.ok()) out.complete(null); });
        return out;
    }

    private static Snapshot compare(Place place, int revision, OpSyncState.@Nullable Baseline baseline, Map<Key, FileMeta> local, Map<Key, FileMeta> remote) {
        var keys = new TreeSet<>(local.keySet());
        keys.addAll(remote.keySet());
        var items = new ArrayList<Item>(keys.size());
        for (Key key : keys) {
            FileMeta a = local.get(key), b = remote.get(key);
            String here = a == null ? null : a.sha256(), there = b == null ? null : b.sha256();
            String p = key.path();
            int cut = p.indexOf('/');
            String dir = OpSyncFiles.kindDir(key.root());
            String path = cut < 0 ? dir + "/" + p : p.substring(0, cut) + "/" + dir + p.substring(cut);
            items.add(new Item(key.toString(), path, change(here, there, baseline == null ? null : Objects.requireNonNullElse(baseline.hash(key), "-")),
                    here, there, a == null ? 0 : a.sizeBytes(), b == null ? 0 : b.sizeBytes()));
        }
        items.sort(java.util.Comparator.comparing(Item::path));
        return new Snapshot(place, revision, baseline == null ? -1 : baseline.baseRev(), List.copyOf(items));
    }

    /** {@code saved} 是上次同步时的哈希，"-" 是那时没有；null 是不知道。 */
    static Change change(@Nullable String here, @Nullable String there, @Nullable String saved) {
        if (Objects.equals(here, there)) return Change.SAME;
        if (saved == null) return here == null ? Change.REMOTE_ONLY : there == null ? Change.ADDED : Change.DIFFERENT;
        boolean mine = !Objects.requireNonNullElse(here, "-").equals(saved), theirs = !Objects.requireNonNullElse(there, "-").equals(saved);
        if (mine && theirs) return Change.CONFLICT;
        if (theirs) return Change.REMOTE;
        return here == null ? Change.DELETED : there == null ? Change.ADDED : Change.MODIFIED;
    }

    /** 本机那份的内容。读不了或者刚被改过给 null。 */
    public static CompletableFuture<byte[]> local(Snapshot at, Item item) {
        if (item.here() == null) return CompletableFuture.completedFuture(null);
        return background(() -> OpSyncFiles.readMatching(base(at.place()), meta(item.key(), item.here(), item.hereSize())));
    }

    /** 服务端那份的内容。 */
    public static CompletableFuture<byte[]> remote(Snapshot at, Item item) {
        if (item.there() == null) return CompletableFuture.completedFuture(null);
        byte[] kept = READ.get(item.there());
        if (kept != null) return CompletableFuture.completedFuture(kept);
        return download(at, List.of(item)).thenApply(files -> {
            byte[] data = files == null ? null : files.get(item.key());
            if (data != null) READ.put(item.there(), data);
            return data;
        });
    }

    private static CompletableFuture<Map<Key, byte[]>> download(Snapshot at, List<Item> items) {
        var out = new CompletableFuture<Map<Key, byte[]>>();
        OpSyncClient.desk(Action.READ, false, false, op -> {
            op.rev = at.revision();
            items.forEach(i -> op.remote.put(i.key(), meta(i.key(), i.there(), i.thereSize())));
            op.wanted = List.copyOf(op.remote.values());
            op.done = o -> out.complete(o.received);
        }).thenAccept(r -> { if (!r.ok()) out.complete(null); });
        return out;
    }

    private static Map<Key, String> seen(List<Item> items) {
        return items.stream().collect(Collectors.toMap(Item::key, i -> Objects.requireNonNullElse(i.there(), "-")));
    }

    /** 把勾选的推上去，本机没有的在服务端删掉。冲突的以本机为准，所以界面要先问过。 */
    public static CompletableFuture<Boolean> push(Snapshot at, List<Item> items) {
        var seen = seen(items);
        boolean delete = items.stream().anyMatch(Item::canDelete);
        if (at.place() == Place.WORK) {
            boolean force = items.stream().anyMatch(i -> i.change() == Change.CONFLICT || i.change() == Change.REMOTE);
            return OpSyncClient.desk(Action.PUSH, force, delete, op -> {
                op.only = seen.keySet();
                op.seen = seen;
            }).thenApply(OpSyncSandbox.Receipt::ok);
        }
        return OpSyncClient.desk(Action.UPLOAD, true, delete, op -> {
            op.only = seen.keySet();
            op.seen = seen;
            op.base = OpSyncFiles.gameRoot();
            op.pack = seen.keySet().stream().map(OpSyncNetwork::packOf).distinct().sorted().collect(Collectors.joining(", "));
        }).thenApply(OpSyncSandbox.Receipt::ok);
    }

    /** 把勾选的拉下来盖掉本机的。本机改过的先备份。 */
    public static CompletableFuture<Boolean> pull(Snapshot at, List<Item> items) {
        if (at.place() == Place.WORK) {
            var seen = seen(items);
            return OpSyncClient.desk(Action.PULL, true, false, op -> {
                op.only = seen.keySet();
                op.seen = seen;
            }).thenApply(OpSyncSandbox.Receipt::ok);
        }
        return download(at, items).thenCompose(files -> files == null ? CompletableFuture.<Boolean>completedFuture(null)
                : background(() -> write(items, files))).thenApply(done -> done != null);
    }

    private static Boolean write(List<Item> items, Map<Key, byte[]> files) throws IOException {
        Path base = OpSyncFiles.gameRoot();
        var old = new LinkedHashMap<Key, byte[]>();
        // 先全查一遍再动手：看过以后又改了的，一个都不写
        for (Item i : items) {
            Key key = i.key();
            if (!files.containsKey(key)) throw new IOException("Missing download: " + i.path());
            if (i.here() != null) old.put(key, OpSyncFiles.readMatching(base, meta(key, i.here(), i.hereSize())));
            else if (Files.exists(OpSyncFiles.file(base, key))) throw new IOException("File changed: " + i.path());
        }
        Path backup = old.isEmpty() ? null : OpSyncState.backupFolder();
        for (var e : old.entrySet()) OpSyncFiles.write(OpSyncFiles.file(backup, e.getKey()), e.getValue());
        // 没有 pack.json 的目录不算包，拉下来也用不了
        for (String pack : items.stream().map(i -> OpSyncNetwork.packOf(i.key())).collect(Collectors.toSet()))
            if (!Files.exists(Packs.globalRoot().resolve(pack).resolve("pack.json"))) Packs.create(pack, pack, false, null);
        for (Item i : items) OpSyncFiles.write(OpSyncFiles.file(base, i.key()), files.get(i.key()));
        Minecraft.getInstance().execute(() -> {
            if (backup != null) log(Component.translatable("message.lordera_creation.sync.backup", backup.toString()));
            log(Component.translatable("message.lordera_creation.sync.pull_done", items.size(), 0));
        });
        return true;
    }

    public static CompletableFuture<List<Version>> history() {
        var out = new CompletableFuture<List<Version>>();
        OpSyncClient.desk(Action.LOG, false, false, op -> op.done = o -> out.complete(o.history.history().stream()
                .map(v -> new Version(v.rev(), v.timestampMs(), v.authorName(), v.summaryCount(), "rollback".equals(v.action())))
                .sorted(java.util.Comparator.comparingInt(Version::revision).reversed()).toList()))
                .thenAccept(r -> { if (!r.ok()) out.complete(null); });
        return out;
    }

    public static CompletableFuture<Boolean> rollback(int revision) { return OpSyncClient.rollbackAsync(revision).thenApply(OpSyncSandbox.Receipt::ok); }

    /** 用系统的文件管理器打开本机这份。工作区还没有就建一个。 */
    public static void openFolder(Place place) {
        try {
            if (place == Place.WORK) OpSyncFiles.init(OpSyncState.mirror());
            Path dir = place == Place.WORK ? OpSyncState.mirror() : Packs.globalRoot();
            Util.getPlatform().openFile(dir.toFile());
        } catch (IOException | RuntimeException e) {
            failed(e);
        }
    }

    private static void failed(Throwable e) {
        LogUtils.getLogger().warn("Sync view failed", e);
        log(Component.translatable("message.lordera_creation.sync.error", String.valueOf(e.getMessage())).withStyle(net.minecraft.ChatFormatting.RED));
    }

    private interface Work<T> { T run() throws IOException; }

    /** 后台读盘，结果回到客户端线程。出错记一行，给 null。 */
    private static <T> CompletableFuture<T> background(Work<T> work) {
        var out = new CompletableFuture<T>();
        CompletableFuture.supplyAsync(() -> {
            try { return work.run(); }
            catch (IOException e) { throw new java.util.concurrent.CompletionException(e); }
        }, Util.ioPool()).whenCompleteAsync((value, error) -> {
            if (error != null) failed(error.getCause() == null ? error : error.getCause());
            out.complete(value);
        }, Minecraft.getInstance());
        return out;
    }
}
