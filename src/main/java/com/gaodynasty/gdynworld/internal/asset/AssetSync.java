package com.gaodynasty.gdynworld.internal.asset;

import com.gaodynasty.gdynworld.GdynWorld;
import com.mojang.logging.LogUtils;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 外置资源（服务端分发）：放在 {@code <游戏目录>/gdynworld/packs/local/assets/} 下，ID 是 {@code local:相对路径}（不带扩展名）：
 * <ul>
 *   <li>皮肤 {@code skins/名字.png} → {@code local:skins/名字}；</li>
 *   <li>模型 {@code models/名字.geo.json}（Blockbench 导出的 Bedrock 几何体）→ {@code local:models/名字}，
 *       同名的 {@code models/名字.png} 是它的贴图（没有就用 NPC 的皮肤）。</li>
 *   <li>音效 {@code sounds/名字.ogg} → {@code local:sounds/名字}（见 {@code Sounds}）；</li>
 *   <li>粒子贴图 {@code particles/名字.png} → {@code local:particles/名字}（见 {@code Particles.sprite}）；</li>
 *   <li>效果图标 {@code icons/名字.png} → {@code local:icons/名字}（见 {@code EffectScript.icon}）；</li>
 *   <li>脚本物品、方块（{@code ScriptItem} / {@code ScriptBlock}）{@code items/}、{@code blocks/}：贴图 {@code .png}（动画 {@code .png.mcmeta}）、
 *       Java 模型 {@code .json}、OBJ {@code .obj} + {@code .mtl}、几何体 {@code .geo.json}。</li>
 * </ul>
 * 看文件、读文件、算哈希都在后台线程（{@code Workers.io}），换清单和发包回到主线程。
 * 扫描是增量的：按「文件 + 修改时间 + 大小」记住上次的结果，没变的文件不重读、不重算哈希。
 * 服务端不常驻文件内容，只记元数据；客户端来要时在后台按需读出切片（最近读过的整份用软引用缓存几份），
 * 读的时候文件已经变了（时间、大小或哈希对不上）就不发，并让监听重新扫一遍、发新清单。
 * 只发目录：玩家进服时发一份「ID → 内容哈希」的清单，之后每秒看一次文件，改了的只发那一条。客户端要画的时候缺这个哈希才来要
 * （{@link Request}），按哈希缓存在本机（重连、换服都不用再下同一份）。内置资源（原版、各模组的资源包）不走这里，客户端按 ID 直接读。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class AssetSync {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 外置素材的命名空间（脚本包 ID）。清单里的路径是 {@code 包ID/相对路径}。 */
    public static boolean external(String namespace) {
        return com.gaodynasty.gdynworld.internal.pack.Packs.externalNamespace(namespace);
    }

    /** 外置素材 ID 在清单里的路径（不带扩展名）。 */
    public static String key(ResourceLocation id) {
        return id.getNamespace() + "/" + id.getPath();
    }
    /** 一个文件最多多大（字节）。 */
    public static final int MAX_GLB = 16 * 1024 * 1024;
    public static final int MAX_PNG = 4 * 1024 * 1024;
    /** Chunk size stays below the packet limit, even for larger files. */
    public static final int MAX_BYTES = 960 * 1024;
    /** 音效文件最多多大。 */
    public static final int MAX_SOUND_BYTES = 8 * 1024 * 1024;
    private static final int WATCH_INTERVAL = 20;

    public static int limit(String path) {
        if (path.endsWith(".glb")) return MAX_GLB;
        if (path.endsWith(".png")) return MAX_PNG;
        return path.endsWith(".ogg") || path.endsWith(".wav") ? MAX_SOUND_BYTES : MAX_BYTES;
    }

    /** Validate dimensions before passing any server-supplied image to a native decoder. */
    public static boolean validPng(byte[] data) {
        if (data.length<33 || data.length>MAX_PNG) return false;
        var b=java.nio.ByteBuffer.wrap(data);
        if (b.getLong()!=0x89504e470d0a1a0aL || b.getInt()!=13 || b.getInt()!=0x49484452) return false;
        int width=b.getInt(), height=b.getInt();
        return width>0 && width<=2048 && height>0 && height<=2048;
    }

    /**
     * 一个外置资源的元数据：ID（{@code 包ID/skins/x.png} 这样带扩展名的相对路径）、内容哈希（{@code null} = 文件不合格，不进清单）、
     * 文件、修改时间（毫秒）、大小。不存内容。
     */
    record Asset(String path, String hash, Path file, long mtime, long size, @org.jetbrains.annotations.Nullable Problem problem) {
        Asset(String path, String hash, Path file, long mtime, long size) {
            this(path, hash, file, mtime, size, null);
        }
    }

    /** 被跳过的文件为什么被跳过。{@code stamp} 用来判断文件改没改（没改就不重复报）。 */
    public enum Reason { NAME, SIZE, PNG }

    record Problem(String file, Reason reason, long size, int limit, long stamp) {}

    /** 一次扫描的结果：进清单的素材和被跳过的文件。 */
    private record Scan(Map<String, Asset> assets, List<Problem> problems) {}

    /** 当前没解决的问题（文件 → 问题），只在主线程读写。 */
    private static Map<String, Problem> problems = Map.of();

    /** 一份清单最多几条；超过时服务端分几个包发（第一个是整份，后面的是追加）。 */
    public static final int INDEX_BATCH = 4096;

    /** 相对路径（带扩展名）→ 资源（只在主线程读写）。 */
    private static final Map<String, Asset> CURRENT = new LinkedHashMap<>();

    /** Read only on the server thread, after the asset index has been published. */
    public static boolean indexed(ResourceLocation file) {
        return CURRENT.containsKey(key(file));
    }
    /** 增量扫描用：文件 → 上次读的结果（只在扫描线程用，扫描不会并发）。 */
    private static final Map<Path, Asset> SCANNED = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile Map<Path, Long> lastStamp = Map.of();
    /** 上一次后台扫描还没做完就不再开新的。 */
    private static final java.util.concurrent.atomic.AtomicBoolean SCANNING = new java.util.concurrent.atomic.AtomicBoolean();

    private AssetSync() {}

    private static final com.gaodynasty.gdynworld.internal.pack.Packs.Watcher WATCH = com.gaodynasty.gdynworld.internal.pack.Packs.watcher();

    private static com.gaodynasty.gdynworld.internal.pack.Packs.Watcher watch() {
        return WATCH;
    }

    private static boolean wanted(String file) {
        return file.endsWith(".png") || file.endsWith(".json") || file.endsWith(".ogg") || file.endsWith(".wav") || file.endsWith(".mcmeta")
                || file.endsWith(".obj") || file.endsWith(".mtl") || file.endsWith(".glb");
    }

    private static Map<Path, Long> stamp() {
        Map<Path, Long> out = new HashMap<>();
        for (var r : com.gaodynasty.gdynworld.internal.pack.Packs.roots(com.gaodynasty.gdynworld.internal.pack.Packs.ASSETS, true)) {
        try (var walk = Files.walk(r.dir())) {
            for (Path p : (Iterable<Path>) walk::iterator) {
                if (wanted(p.getFileName().toString())) {
                    out.put(p, Files.getLastModifiedTime(p).toMillis() * 31 + Files.size(p));
                }
            }
        } catch (IOException e) {
            LOGGER.warn("Could not scan external assets", e);
        }
        }
        out.put(Path.of("packs"), (long) com.gaodynasty.gdynworld.internal.pack.Packs.active().hashCode());
        return out;
    }

    /** 读一遍目录（后台线程）：时间和大小没变的文件直接用上次的结果。 */
    private static Scan read() {
        Map<String, Asset> now = new LinkedHashMap<>();
        List<Problem> issues = new ArrayList<>();
        java.util.Set<Path> seen = new java.util.HashSet<>();
        for (var r : com.gaodynasty.gdynworld.internal.pack.Packs.roots(com.gaodynasty.gdynworld.internal.pack.Packs.ASSETS, true)) {
            Path root = r.dir();
            try (var walk = Files.walk(root)) {
                for (Path p : (Iterable<Path>) walk::iterator) {
                    if (!Files.isRegularFile(p) || !wanted(p.getFileName().toString())) {
                        continue;
                    }
                    String raw = r.namespace() + "/" + root.relativize(p).toString().replace('\\', '/');
                    String rel = raw.toLowerCase(Locale.ROOT);
                    if (!ResourceLocation.isValidPath(rel)) {
                        LOGGER.warn("External asset {} has an invalid name (use a-z 0-9 _ - / .)", raw);
                        long size = Files.size(p);
                        issues.add(new Problem(raw, Reason.NAME, size, 0, Files.getLastModifiedTime(p).toMillis() * 31 + size));
                        continue;
                    }
                    seen.add(p);
                    long mtime = Files.getLastModifiedTime(p).toMillis(), size = Files.size(p);
                    Asset last = SCANNED.get(p);
                    if (last == null || last.mtime() != mtime || last.size() != size || !last.path().equals(rel)) {
                        last = scan(p, rel, mtime, size);
                        SCANNED.put(p, last);
                    }
                    if (last.hash() != null) {
                        now.put(rel, last);
                    } else if (last.problem() != null) {
                        issues.add(last.problem());
                    }
                }
            } catch (IOException e) {
                LOGGER.warn("Could not read external assets", e);
            }
        }
        SCANNED.keySet().retainAll(seen);
        return new Scan(now, issues);
    }

    /** 真读一个文件：查大小、PNG 尺寸，算哈希。不合格的也记下来（哈希为 {@code null}），没改就不再读、不再报。 */
    private static Asset scan(Path p, String rel, long mtime, long size) throws IOException {
        int limit = limit(rel);
        if (size > limit) {
            LOGGER.warn("External asset {} is larger than {} bytes and is skipped", rel, limit);
            return new Asset(rel, null, p, mtime, size, new Problem(rel, Reason.SIZE, size, limit, mtime * 31 + size));
        }
        byte[] data = Files.readAllBytes(p);
        if (data.length > limit) {
            LOGGER.warn("External asset {} is larger than {} bytes and is skipped", rel, limit);
            return new Asset(rel, null, p, mtime, size, new Problem(rel, Reason.SIZE, data.length, limit, mtime * 31 + size));
        }
        if (rel.endsWith(".png") && !validPng(data)) {
            LOGGER.warn("Skipping {} (invalid PNG, expected at most 2048 x 2048)", rel);
            return new Asset(rel, null, p, mtime, size, new Problem(rel, Reason.PNG, size, 0, mtime * 31 + size));
        }
        // 读的过程中文件又被改了：按读到的内容记，时间和大小对不上下次会再读一遍
        return new Asset(rel, hashOf(data), p, mtime, data.length);
    }

    /** 换成新读的那份（主线程），返回变了的（删掉的哈希是空串）。 */
    private static List<Entry> swap(Map<String, Asset> now) {
        List<Entry> changed = new ArrayList<>();
        for (Asset a : now.values()) {
            Asset old = CURRENT.get(a.path());
            if (old == null || !old.hash().equals(a.hash())) {
                changed.add(new Entry(a.path(), a.hash()));
            }
        }
        for (String old : CURRENT.keySet()) {
            if (!now.containsKey(old)) {
                changed.add(new Entry(old, ""));
            }
        }
        CURRENT.clear();
        CURRENT.putAll(now);
        return changed;
    }

    /** 把清单分成每包最多 {@link #INDEX_BATCH} 条发出去。{@code full} 时只有第一包是整份，后面的是追加。 */
    private static void sendIndex(java.util.function.Consumer<Index> send, List<Entry> entries, boolean full) {
        if (entries.size() <= INDEX_BATCH) {
            send.accept(new Index(entries, full));
            return;
        }
        LOGGER.warn("External asset index has {} entries; sending it in batches of {}", entries.size(), INDEX_BATCH);
        for (int i = 0; i < entries.size(); i += INDEX_BATCH) {
            send.accept(new Index(List.copyOf(entries.subList(i, Math.min(entries.size(), i + INDEX_BATCH))), full && i == 0));
        }
    }

    // ---- 按需读内容 ----

    /** 最近读过的整份（哈希 → 内容），软引用，最多几份；多人要同一份、大文件逐片要时不用每片重读。 */
    private static final int CONTENT_CACHE = 8;
    private static final Map<String, java.lang.ref.SoftReference<byte[]>> CONTENT = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, java.lang.ref.SoftReference<byte[]>> eldest) {
            return size() > CONTENT_CACHE;
        }
    };

    /** 后台线程：读出这一份的整份内容并核对，文件已经变了（时间、大小或哈希对不上）返回 {@code null}。 */
    @org.jetbrains.annotations.Nullable
    private static byte[] content(Asset a) {
        synchronized (CONTENT) {
            var ref = CONTENT.get(a.hash());
            byte[] cached = ref == null ? null : ref.get();
            if (cached != null) {
                return cached;
            }
        }
        try {
            if (Files.getLastModifiedTime(a.file()).toMillis() != a.mtime() || Files.size(a.file()) != a.size()) {
                return null;
            }
            byte[] data = Files.readAllBytes(a.file());
            if (data.length != a.size() || !a.hash().equals(hashOf(data))) {
                return null;
            }
            synchronized (CONTENT) {
                CONTENT.put(a.hash(), new java.lang.ref.SoftReference<>(data));
            }
            return data;
        } catch (IOException e) {
            return null;
        }
    }

    /** 正在后台读的整份（哈希 → 读的任务）：同一份的并发切片请求只读一次盘。 */
    private static final Map<String, java.util.concurrent.CompletableFuture<byte[]>> READS = new java.util.concurrent.ConcurrentHashMap<>();

    /** 主线程：取这一份的整份内容（缓存命中直接给，正在读就跟着同一个任务）。 */
    private static java.util.concurrent.CompletableFuture<byte[]> load(Asset a) {
        synchronized (CONTENT) {
            var ref = CONTENT.get(a.hash());
            byte[] cached = ref == null ? null : ref.get();
            if (cached != null) {
                return java.util.concurrent.CompletableFuture.completedFuture(cached);
            }
        }
        var f = READS.computeIfAbsent(a.hash(), h -> com.gaodynasty.gdynworld.internal.concurrent.Workers.io(() -> content(a)));
        f.whenComplete((d, e) -> READS.remove(a.hash(), f));
        return f;
    }

    public static String hashOf(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(data);
            return HexFormat.of().formatHex(d);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @SubscribeEvent
    static void onStarted(ServerStartedEvent event) {
        lastStamp = stamp();   // 开服时同步读一次：玩家进来前清单要齐
        synchronized (CONTENT) {
            CONTENT.clear();
        }
        Scan scan = read();
        swap(scan.assets());
        problems = byFile(scan.problems());
        problems.values().forEach(pr -> LOGGER.warn("External asset {} skipped: {}", pr.file(), pr.reason()));
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            List<Entry> all = new ArrayList<>();
            CURRENT.values().forEach(a -> all.add(new Entry(a.path(), a.hash())));
            sendIndex(i -> PacketDistributor.sendToPlayer(player, i), all, true);
            if (!problems.isEmpty() && player.hasPermissions(2)) {
                report(List.of(player), problems.values());
            }
        }
    }

    private static Map<String, Problem> byFile(List<Problem> list) {
        Map<String, Problem> out = new LinkedHashMap<>();
        list.forEach(p -> out.put(p.file(), p));
        return out;
    }

    /** 主线程：换上这次扫描的问题，新出现的（新文件、或文件改了又不合格）发给在线 OP。 */
    private static void updateProblems(net.minecraft.server.MinecraftServer server, List<Problem> list) {
        Map<String, Problem> now = byFile(list);
        List<Problem> fresh = new ArrayList<>();
        for (Problem p : now.values()) {
            if (!p.equals(problems.get(p.file()))) {
                fresh.add(p);
            }
        }
        problems = now;
        if (fresh.isEmpty()) {
            return;
        }
        List<ServerPlayer> ops = server.getPlayerList().getPlayers().stream().filter(pl -> pl.hasPermissions(2)).toList();
        if (!ops.isEmpty()) {
            report(ops, fresh);
        }
    }

    /** 最多列几条，其余只报个数。 */
    private static final int REPORT_LINES = 5;

    private static void report(List<ServerPlayer> to, java.util.Collection<Problem> list) {
        List<net.minecraft.network.chat.Component> lines = new ArrayList<>();
        lines.add(net.minecraft.network.chat.Component.translatable("message.gdynworld.asset.skipped.header", list.size()));
        int i = 0;
        for (Problem p : list) {
            if (i++ >= REPORT_LINES) {
                break;
            }
            lines.add(switch (p.reason()) {
                case NAME -> net.minecraft.network.chat.Component.translatable("message.gdynworld.asset.skipped.name", p.file());
                case SIZE -> net.minecraft.network.chat.Component.translatable("message.gdynworld.asset.skipped.size", p.file(), bytes(p.size()), bytes(p.limit()));
                case PNG -> net.minecraft.network.chat.Component.translatable("message.gdynworld.asset.skipped.png", p.file());
            });
        }
        if (list.size() > REPORT_LINES) {
            lines.add(net.minecraft.network.chat.Component.translatable("message.gdynworld.asset.skipped.more", list.size() - REPORT_LINES));
        }
        for (ServerPlayer pl : to) {
            for (var line : lines) {
                com.gaodynasty.gdynworld.api.script.Notices.send(pl, com.gaodynasty.gdynworld.api.script.Notices.ASSETS, line.copy().withStyle(net.minecraft.ChatFormatting.RED));
            }
        }
    }

    private static String bytes(long n) {
        return n >= 1024 * 1024 ? String.format(Locale.ROOT, "%.1f MB", n / 1048576.0) : String.format(Locale.ROOT, "%d KB", (n + 1023) / 1024);
    }

    private static boolean refreshRequested;

    public static void requestRefresh() {
        refreshRequested = true;
    }

    /**
     * 主线程：包 {@code pack} 里当前被跳过的素材，每个一行（和给 OP 的红字同样的语言键）。
     * {@link #requestRefresh} 之后、那次扫描还没做完时返回 {@code null}，调用方每刻再问，拿到的就是新扫描的结果。
     */
    @org.jetbrains.annotations.Nullable
    public static List<net.minecraft.network.chat.Component> skipped(String pack) {
        if (refreshRequested || SCANNING.get()) {
            return null;
        }
        String prefix = pack + "/";
        List<net.minecraft.network.chat.Component> out = new ArrayList<>();
        for (Problem p : problems.values()) {
            if (!p.file().startsWith(prefix)) {
                continue;
            }
            out.add(switch (p.reason()) {
                case NAME -> net.minecraft.network.chat.Component.translatable("message.gdynworld.asset.skipped.name", p.file());
                case SIZE -> net.minecraft.network.chat.Component.translatable("message.gdynworld.asset.skipped.size", p.file(), bytes(p.size()), bytes(p.limit()));
                case PNG -> net.minecraft.network.chat.Component.translatable("message.gdynworld.asset.skipped.png", p.file());
            });
        }
        return out;
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % WATCH_INTERVAL != 11 || SCANNING.get() || (!refreshRequested && !watch().changed())) {
            return;   // 系统通知目录变了才看（上一次还在读时先不取标记）
        }
        boolean forced = refreshRequested;
        var server = event.getServer();
        refreshRequested = false;
        SCANNING.set(true);
        com.gaodynasty.gdynworld.internal.concurrent.Workers.io(() -> {
            Map<Path, Long> now = stamp();
            if (!forced && now.equals(lastStamp)) {
                return null;
            }
            lastStamp = now;
            return read();
        }).whenComplete((read, err) -> {
            if (read == null) {
                SCANNING.set(false);
                return;
            }
            com.gaodynasty.gdynworld.internal.concurrent.Workers.onServer(() -> {
                SCANNING.set(false);
                List<Entry> changed = swap(read.assets());
                updateProblems(server, read.problems());
                if (!changed.isEmpty()) {
                    LOGGER.info("External assets changed: {}", changed.stream().map(Entry::path).toList());
                    sendIndex(PacketDistributor::sendToAllPlayers, changed, false);
                }
            });
        });
    }

    /** 清单的一条：相对路径（带扩展名）、哈希（空 = 删了）。 */
    public record Entry(String path, String hash) {}

    /** 服务端 → 客户端：清单（{@code full} = 进服时的整份，客户端先清空）。 */
    public record Index(List<Entry> entries, boolean full) implements CustomPacketPayload {
        public static final Type<Index> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "asset_index"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Index> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBoolean(p.full);
                    buf.writeVarInt(p.entries.size());
                    for (Entry e : p.entries) {
                        buf.writeUtf(e.path(), 256);
                        buf.writeUtf(e.hash(), 64);
                    }
                },
                buf -> {
                    boolean full = buf.readBoolean();
                    int n = buf.readVarInt();
                    if (n < 0 || n > INDEX_BATCH) {   // 服务端按批发，超过说明两边版本对不上：报错，不静默截断
                        LOGGER.warn("External asset index packet has {} entries (at most {})", n, INDEX_BATCH);
                        throw new io.netty.handler.codec.DecoderException("Asset index batch too large: " + n);
                    }
                    List<Entry> list = new ArrayList<>(n);
                    for (int i = 0; i < n; i++) {
                        list.add(new Entry(buf.readUtf(256), buf.readUtf(64)));
                    }
                    return new Index(list, full);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Index p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.asset.ClientAssets.onIndex(p.entries(), p.full()));
        }
    }

    /** 客户端 → 服务端：要一份（按路径和哈希）。 */
    public record Request(String path, String hash, int offset) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "asset_request"));
        public static final StreamCodec<FriendlyByteBuf, Request> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeUtf(p.path, 256);
                    buf.writeUtf(p.hash, 64);
                    buf.writeVarInt(p.offset);
                },
                buf -> new Request(buf.readUtf(256), buf.readUtf(64), buf.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Request p, IPayloadContext context) {
            context.enqueueWork(() -> {
                Asset a = CURRENT.get(p.path);
                if (a == null || !a.hash().equals(p.hash) || !(context.player() instanceof ServerPlayer player)) {
                    return;
                }
                int start = p.offset(), length = (int) a.size();
                if (start < 0 || start % MAX_BYTES != 0 || (start > 0 && start >= length)) {
                    return;
                }
                load(a).whenComplete((data, err) ->
                        com.gaodynasty.gdynworld.internal.concurrent.Workers.onServer(() -> {
                            if (data == null) {
                                if (err == null) {   // 文件在清单之后变了：不发旧清单里对不上的内容，重新扫一遍发新清单
                                    LOGGER.info("External asset {} changed on disk since it was listed; rescanning", a.path());
                                    requestRefresh();
                                }
                                return;
                            }
                            if (player.hasDisconnected()) {
                                return;
                            }
                            var chunk = length <= MAX_BYTES ? data : java.util.Arrays.copyOfRange(data, start, Math.min(length, start + MAX_BYTES));
                            PacketDistributor.sendToPlayer(player, new Data(a.path(), a.hash(), start, length, chunk));
                        }));
            });
        }
    }

    /** 服务端 → 客户端：一份的内容。 */
    public record Data(String path, String hash,int offset,int total,byte[] data) implements CustomPacketPayload {
        public static final Type<Data> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "asset_data"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Data> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeUtf(p.path, 256);
                    buf.writeUtf(p.hash, 64);
                    buf.writeVarInt(p.offset);
                    buf.writeVarInt(p.total);
                    buf.writeByteArray(p.data);
                },
                buf -> new Data(buf.readUtf(256), buf.readUtf(64),buf.readVarInt(),buf.readVarInt(),buf.readByteArray(MAX_BYTES)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Data p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.asset.ClientAssets.onData(p.path(),p.hash(),p.offset(),p.total(),p.data()));
        }
    }
}
