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
 * 外置资源（服务端分发）：放在 {@code <游戏目录>/gdynworld/assets/} 下，ID 是 {@code server:相对路径}（不带扩展名）：
 * <ul>
 *   <li>皮肤 {@code skins/名字.png} → {@code server:skins/名字}；</li>
 *   <li>模型 {@code models/名字.geo.json}（Blockbench 导出的 Bedrock 几何体）→ {@code server:models/名字}，
 *       同名的 {@code models/名字.png} 是它的贴图（没有就用 NPC 的皮肤）。</li>
 *   <li>音效 {@code sounds/名字.ogg} → {@code server:sounds/名字}（见 {@code Sounds}）；</li>
 *   <li>粒子贴图 {@code particles/名字.png} → {@code server:particles/名字}（见 {@code Particles.sprite}）；</li>
 *   <li>效果图标 {@code icons/名字.png} → {@code server:icons/名字}（见 {@code EffectScript.icon}）；</li>
 *   <li>脚本物品、方块（{@code ScriptItem} / {@code ScriptBlock}）{@code items/}、{@code blocks/}：贴图 {@code .png}（动画 {@code .png.mcmeta}）、
 *       Java 模型 {@code .json}、OBJ {@code .obj} + {@code .mtl}、几何体 {@code .geo.json}。</li>
 * </ul>
 * 看文件、读文件、算哈希都在后台线程（{@code Workers.io}），换清单和发包回到主线程。
 * 只发目录：玩家进服时发一份「ID → 内容哈希」的清单，之后每秒看一次文件，改了的只发那一条。客户端要画的时候缺这个哈希才来要
 * （{@link Request}），按哈希缓存在本机（重连、换服都不用再下同一份）。内置资源（原版、各模组的资源包）不走这里，客户端按 ID 直接读。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class AssetSync {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String NAMESPACE = "server";
    /** 一个文件最多多大（字节）。 */
    public static final int MAX_GLB = 8 * 1024 * 1024;
    public static final int MAX_BYTES = 960 * 1024;
    /** 音效文件最多多大（一个包装得下）。 */
    public static final int MAX_SOUND_BYTES = 960 * 1024;
    private static final int WATCH_INTERVAL = 20;

    /** 一个外置资源：ID（{@code skins/x.png} 这样带扩展名的相对路径）、内容哈希、内容。 */
    record Asset(String path, String hash, byte[] data) {}

    /** 相对路径（带扩展名）→ 资源。 */
    private static final Map<String, Asset> CURRENT = new LinkedHashMap<>();
    private static volatile Map<Path, Long> lastStamp = Map.of();
    /** 上一次后台扫描还没做完就不再开新的。 */
    private static final java.util.concurrent.atomic.AtomicBoolean SCANNING = new java.util.concurrent.atomic.AtomicBoolean();

    private AssetSync() {}

    @org.jetbrains.annotations.Nullable
    private static com.gaodynasty.gdynworld.internal.concurrent.FileWatch watch;

    private static com.gaodynasty.gdynworld.internal.concurrent.FileWatch watch() {
        if (watch == null) {
            watch = com.gaodynasty.gdynworld.internal.concurrent.FileWatch.of("assets", root());
        }
        return watch;
    }

    public static Path root() {
        return FMLPaths.GAMEDIR.get().resolve("gdynworld").resolve("assets");
    }

    private static boolean wanted(String file) {
        return file.endsWith(".png") || file.endsWith(".json") || file.endsWith(".ogg") || file.endsWith(".mcmeta")
                || file.endsWith(".obj") || file.endsWith(".mtl") || file.endsWith(".glb");
    }

    private static Map<Path, Long> stamp() {
        Map<Path, Long> out = new HashMap<>();
        Path root = root();
        if (!Files.isDirectory(root)) {
            return out;
        }
        try (var walk = Files.walk(root)) {
            for (Path p : (Iterable<Path>) walk::iterator) {
                if (wanted(p.getFileName().toString())) {
                    out.put(p, Files.getLastModifiedTime(p).toMillis() * 31 + Files.size(p));
                }
            }
        } catch (IOException e) {
            LOGGER.warn("Could not scan external assets", e);
        }
        return out;
    }

    /** 读一遍目录（后台线程）。 */
    private static Map<String, Asset> read() {
        Map<String, Asset> now = new LinkedHashMap<>();
        Path root = root();
        if (Files.isDirectory(root)) {
            try (var walk = Files.walk(root)) {
                for (Path p : (Iterable<Path>) walk::iterator) {
                    if (!Files.isRegularFile(p) || !wanted(p.getFileName().toString())) {
                        continue;
                    }
                    String rel = root.relativize(p).toString().replace('\\', '/').toLowerCase(Locale.ROOT);
                    if (!ResourceLocation.isValidPath(rel)) {
                        LOGGER.warn("External asset {} has an invalid name (use a-z 0-9 _ - / .)", rel);
                        continue;
                    }
                    int limit = rel.endsWith(".glb") ? MAX_GLB : rel.endsWith(".ogg") ? MAX_SOUND_BYTES : MAX_BYTES;
                    if (Files.size(p) > limit) {
                        LOGGER.warn("External asset {} is larger than {} bytes and is skipped", rel, limit);
                        continue;
                    }
                    byte[] data = Files.readAllBytes(p);
                    now.put(rel, new Asset(rel, hashOf(data), data));
                }
            } catch (IOException e) {
                LOGGER.warn("Could not read external assets", e);
            }
        }
        return now;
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
        swap(read());
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            List<Entry> all = new ArrayList<>();
            CURRENT.values().forEach(a -> all.add(new Entry(a.path(), a.hash())));
            PacketDistributor.sendToPlayer(player, new Index(all, true));
        }
    }

    private static boolean refreshRequested;

    public static void requestRefresh() {
        refreshRequested = true;
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % WATCH_INTERVAL != 11 || SCANNING.get() || (!refreshRequested && !watch().changed())) {
            return;   // 系统通知目录变了才看（上一次还在读时先不取标记）
        }
        boolean forced = refreshRequested;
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
                List<Entry> changed = swap(read);
                if (!changed.isEmpty()) {
                    LOGGER.info("External assets changed: {}", changed.stream().map(Entry::path).toList());
                    PacketDistributor.sendToAllPlayers(new Index(changed, false));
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
                    int n = Math.min(buf.readVarInt(), 4096);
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
                if (a != null && a.hash().equals(p.hash) && context.player() instanceof ServerPlayer player) {
                    int start=p.offset(), length=a.data().length;
                    if (start<0 || start%MAX_BYTES!=0 || (start>0 && start>=length)) return;
                    var chunk=length<=MAX_BYTES ? a.data() : java.util.Arrays.copyOfRange(a.data(),start,Math.min(length,start+MAX_BYTES));
                    PacketDistributor.sendToPlayer(player, new Data(a.path(),a.hash(),start,length,chunk));
                }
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
