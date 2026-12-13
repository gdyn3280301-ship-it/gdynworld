package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.asset.AssetSync;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 客户端的皮肤和模型资源。按 ID 取，内置和外置的写法一样：
 * <ul>
 *   <li><b>内置</b>（原版、各模组、资源包）：直接按资源 ID 读。贴图 {@code minecraft:entity/player/wide/alex}
 *       （= {@code textures/entity/player/wide/alex.png}，写全路径 {@code xxx.png} 也行）；模型 {@code 命名空间:名字}
 *       = 资源包里的 {@code assets/命名空间/lordera_models/名字.geo.json}，贴图同名 {@code .png}。原版和其他模组的实体模型不用写文件，
 *       模型 ID 写实体类型 ID 就行（见 {@code ClientModels}）。</li>
 *   <li><b>外置</b>（{@code server:} 开头）：服务端 {@code gdynworld/assets/} 下的文件。进服只拿清单（路径 → 哈希），
 *       第一次要画时才下载，按哈希存在本机 {@code gdynworld/asset_cache/}，同一份内容以后不再下载。</li>
 * </ul>
 * 还没下载好时返回 null，调用方先画默认的。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientAssets {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** 外置：路径（带扩展名）→ 哈希。 */
    private static final Map<String, String> INDEX = new HashMap<>();
    /** 哈希 → 内容（内存里的）。 */
    private static final Map<String, byte[]> DATA = new HashMap<>();
    /** 已经发过请求的哈希（一份只要一次）。 */
    private static final Set<String> PENDING = new HashSet<>();
    /** 外置贴图：哈希 → 注册好的贴图。 */
    private static final Map<String, ResourceLocation> TEXTURES = new HashMap<>();
    /** 模型：外置按哈希、内置按 ID（没有这个模型也记下，免得每帧去找）。 */
    private static final Map<String, Optional<GeoModel>> MODELS = new HashMap<>();

    private ClientAssets() {}

    private static Path cacheDir() {
        return FMLPaths.GAMEDIR.get().resolve("gdynworld").resolve("asset_cache");
    }

    // ---- 网络 ----

    public static void onIndex(List<AssetSync.Entry> entries, boolean full) {
        if (full) {
            INDEX.clear();
        }
        for (AssetSync.Entry e : entries) {
            if (e.hash().isEmpty()) {
                INDEX.remove(e.path());
            } else {
                INDEX.put(e.path(), e.hash());
            }
        }
        if (!full && !entries.isEmpty()) {
            com.gaodynasty.gdynworld.internal.client.slot.SlotAssets.markDirty();   // 服务端改了文件：脚本物品、方块可能用到（没变化时什么都不做）
        }
    }

    public static void onData(String path, String hash, byte[] data) {
        PENDING.remove(hash);
        if (!hash.equals(AssetSync.hashOf(data))) {
            LOGGER.warn("External asset {} arrived with a wrong hash, ignored", path);
            return;
        }
        DATA.put(hash, data);
        com.gaodynasty.gdynworld.internal.client.slot.SlotAssets.onAssetArrived();   // 脚本物品、方块在等它
        try {
            Files.createDirectories(cacheDir());
            Files.write(cacheDir().resolve(hash), data);
        } catch (IOException e) {
            LOGGER.warn("Could not cache external asset {}", path, e);
        }
    }

    /** 外置资源的内容（没有这个文件、或者还在下载返回 null；缺了就去要）。路径带扩展名，比如 {@code sounds/boom.ogg}。 */
    @Nullable
    public static byte[] bytes(String path) {
        String hash = INDEX.get(path);
        if (hash == null) {
            return null;
        }
        byte[] d = DATA.get(hash);
        if (d != null) {
            return d;
        }
        Path cached = cacheDir().resolve(hash);
        if (Files.isRegularFile(cached)) {
            try {
                d = Files.readAllBytes(cached);
                if (hash.equals(AssetSync.hashOf(d))) {
                    DATA.put(hash, d);
                    return d;
                }
            } catch (IOException ignored) {
                // 坏了就重新下载
            }
        }
        if (PENDING.add(hash)) {
            PacketDistributor.sendToServer(new AssetSync.Request(path, hash));
        }
        return null;
    }

    // ---- 查询 ----

    /** 一张贴图：内置的直接是资源 ID，外置的下载好后注册成动态贴图。还没好返回 null。 */
    @Nullable
    public static ResourceLocation texture(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) {
            return null;
        }
        if (!rl.getNamespace().equals(AssetSync.NAMESPACE)) {
            return rl.getPath().endsWith(".png") ? rl : rl.withPath("textures/" + rl.getPath() + ".png");
        }
        String path = rl.getPath() + ".png";
        String hash = INDEX.get(path);
        if (hash == null) {
            return null;
        }
        ResourceLocation done = TEXTURES.get(hash);
        if (done != null) {
            return done;
        }
        byte[] d = bytes(path);
        if (d == null) {
            return null;
        }
        try {
            NativeImage image = NativeImage.read(new ByteArrayInputStream(d));
            ResourceLocation loc = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "external/" + hash);
            Minecraft.getInstance().getTextureManager().register(loc, new DynamicTexture(image));
            TEXTURES.put(hash, loc);
            return loc;
        } catch (IOException e) {
            LOGGER.warn("External texture {} is not a valid PNG", path, e);
            TEXTURES.put(hash, net.minecraft.client.resources.DefaultPlayerSkin.getDefaultTexture());
            return null;
        }
    }

    /** 外置资源有没有这个文件（不下载）。 */
    public static boolean exists(String path) {
        return INDEX.containsKey(path);
    }

    /** 一个几何体模型：外置 {@code server:models/x}，内置 {@code 命名空间:x}（资源包的 {@code lordera_models/x.geo.json}）。没有或还没下载好返回 null。 */
    @Nullable
    public static GeoModel model(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) {
            return null;
        }
        if (rl.getNamespace().equals(AssetSync.NAMESPACE)) {
            String path = rl.getPath() + ".geo.json";
            String hash = INDEX.get(path);
            if (hash == null) {
                return null;
            }
            String modelKey = id + "#" + hash + "#" + exists(rl.getPath() + ".png");
            Optional<GeoModel> m = MODELS.get(modelKey);
            if (m == null) {
                byte[] d = bytes(path);
                if (d == null) {
                    return null;   // 下载中
                }
                String tex = rl.getPath() + ".png";
                m = Optional.ofNullable(GeoModel.parse(path, new String(d, StandardCharsets.UTF_8),
                        exists(tex) ? id : null));
                MODELS.put(modelKey, m);
            }
            return m.orElse(null);
        }
        return MODELS.computeIfAbsent(id, k -> {
            var res = Minecraft.getInstance().getResourceManager().getResource(rl.withPath("lordera_models/" + rl.getPath() + ".geo.json"));
            if (res.isEmpty()) {
                return Optional.empty();
            }
            try (var in = res.get().open()) {
                String tex = rl.getNamespace() + ":lordera_models/" + rl.getPath() + ".png";
                boolean hasTex = Minecraft.getInstance().getResourceManager().getResource(ResourceLocation.parse(tex)).isPresent();
                return Optional.ofNullable(GeoModel.parse(id, new String(in.readAllBytes(), StandardCharsets.UTF_8), hasTex ? tex : null));
            } catch (IOException e) {
                LOGGER.warn("Could not read model {}", id, e);
                return Optional.empty();
            }
        }).orElse(null);
    }

    @SubscribeEvent
    static void onReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager ->
                MODELS.entrySet().removeIf(e -> e.getKey().contains(":")));   // 资源包重载：内置模型重新读
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        INDEX.clear();
        PENDING.clear();
        DATA.clear();   // 本机缓存目录还在
        MODELS.clear();
        var tm = Minecraft.getInstance().getTextureManager();
        TEXTURES.values().forEach(tm::release);
        TEXTURES.clear();
    }
}
