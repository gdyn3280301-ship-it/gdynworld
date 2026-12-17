package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.asset.AssetSync;
import com.gaodynasty.gdynworld.api.script.ScriptMaterial;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import com.gaodynasty.gdynworld.internal.client.fx.RenderProfile;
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
 *   <li><b>外置</b>（{@code local:} 开头）：服务端 {@code gdynworld/packs/local/assets/} 下的文件。进服只拿清单（路径 → 哈希），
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
    private static final Map<String, ResourceLocation> MATERIAL_MAPS = new HashMap<>();
    // Only the render thread touches these sets. Workers hold immutable bytes and their own image.
    private static final Set<String> DECODING = new HashSet<>();
    private static final Set<String> MISSING_MAPS = new HashSet<>();
    private static final Set<String> INVALID_PNG = new HashSet<>();
    /** 模型：外置按哈希、内置按 ID（没有这个模型也记下，免得每帧去找）。 */
    private static final Map<String, Optional<GeoModel>> MODELS = new HashMap<>();

    private static final Map<String,Optional<GlbModel>> GLB=new HashMap<>();
    private static final Set<String> LOADING=new HashSet<>();
    private static final Map<String,java.nio.ByteBuffer> INCOMING=new HashMap<>();
    private static long epoch;

    private static void loadMesh(String path,String hash) {
        if (PENDING.contains(hash) || (!DATA.containsKey(hash) && INCOMING.size()+LOADING.size()>=4) || LOADING.size()>=2 || !LOADING.add(hash)) return;
        if(!hash.matches("[0-9a-f]{40}")) {
            LOADING.remove(hash);
            GLB.put(hash,Optional.empty());
            return;
        }
        long session=epoch;
        byte[] source=DATA.get(hash);
        Path cache=cacheDir().resolve(hash);
        var mc=Minecraft.getInstance();
        java.util.concurrent.CompletableFuture.supplyAsync(()->{
            byte[] data=source;
            if (data==null) {
                try {
                    if (Files.size(cache)>AssetSync.MAX_GLB) return null;
                    data=Files.readAllBytes(cache);
                } catch (IOException ex) { return null; }
            }
            if (!hash.equals(AssetSync.hashOf(data))) return null;
            if (source!=null) try {
                Files.createDirectories(cache.getParent());
                Files.write(cache,data);
            } catch(IOException ex) { LOGGER.warn("Could not cache {}",path); }
            return new GlbModel(data);
        },com.gaodynasty.gdynworld.internal.concurrent.Workers.background()).whenCompleteAsync((model,error)->{
            if (session!=epoch) return;
            LOADING.remove(hash);
            DATA.remove(hash);
            if (!hash.equals(INDEX.get(path))) return;
            if (error!=null) {
                LOGGER.warn("Cannot load GLB {}",path,error);
                GLB.put(hash,Optional.empty());
            } else if (model==null) {
                if (PENDING.add(hash)) PacketDistributor.sendToServer(new AssetSync.Request(path,hash,0));
            } else GLB.put(hash,Optional.of(model));
        },mc);
    }

    private static final Map<String,GlbLod> LEVELS=new HashMap<>();

    private static GlbModel selectMesh(String path,double distanceSquared,double scale,GlbDebug.Row debug) {
        var lod=LEVELS.computeIfAbsent(path,GlbLod::new);
        var options=lod.order(distanceSquared,scale,
                RenderProfile.lodDistance(com.gaodynasty.gdynworld.internal.config.GdynClientConfig.lodMedium()),
                RenderProfile.lodDistance(com.gaodynasty.gdynworld.internal.config.GdynClientConfig.lodFar()));
        if(debug!=null) {
            if(debug.forced()>=0) options=lod.order(debug.forced());
            debug.requested=lod.tier(options[0]);
            debug.path="missing";
        }
        boolean requested=false;
        for(String candidate:options) {
            String hash=INDEX.get(candidate);
            if(hash==null || hash.length()!=40) continue;
            var mesh=GLB.get(hash);
            if(mesh==null && !requested) {
                loadMesh(candidate,hash);
                requested=true;
            } else if(mesh!=null && mesh.isPresent()) {
                if(debug!=null) debug.actual=lod.tier(candidate);
                return mesh.get();
            }
            if(debug!=null) debug.path=requested?"loading":"invalid";
        }
        return null;
    }

    public static boolean drawGlb(com.gaodynasty.gdynworld.api.script.ScriptModel def,
            com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buffers,int light,double distanceSquared,net.minecraft.world.entity.LivingEntity entity,net.minecraft.client.model.HumanoidModel<?> model) {
        var id=ResourceLocation.parse(def.geometry());
        if (!AssetSync.external(id.getNamespace())) return false;
        String path=AssetSync.key(id);
        if(buffers instanceof SecondaryBuffers view) {
            // Prefer at least LOD1 at secondary resolutions, falling back to an available tier.
            double middle=RenderProfile.lodDistance(com.gaodynasty.gdynworld.internal.config.GdynClientConfig.lodMedium())*def.scale();
            distanceSquared=Math.max(view.distanceSquared(),middle*middle+1);
        }
        var debug=buffers instanceof SecondaryBuffers?null:GlbDebug.begin(entity,def.id());
        var mesh=selectMesh(path,distanceSquared,def.scale(),debug);
        if(mesh==null) return false;
        String ref=def.texture();
        if (ref.isEmpty() && exists(path.substring(0,path.length()-4)+".png"))
            ref=def.geometry().substring(0,def.geometry().length()-4);
        var override=ref.isEmpty()?null:texture(ref);
        if (!ref.isEmpty() && override==null) {
            if(debug!=null) debug.path="texture";
            return false;
        }
        mesh.draw(pose,buffers,light,override,def,entity,model,debug);
        return true;
    }

    static ResourceLocation glbTexture(byte[] png) {
        String key=png==null?"white":AssetSync.hashOf(png);
        return TEXTURES.computeIfAbsent("glb_"+key,k->{
            var loc=ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID,"external/"+k);
            try {
                var image=png==null ? new NativeImage(1,1,false) : NativeImage.read(new ByteArrayInputStream(png));
                if (png==null) image.setPixelRGBA(0,0,-1);
                Minecraft.getInstance().getTextureManager().register(loc,new DynamicTexture(image));
                return loc;
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("Invalid GLB texture {}",key);
                return net.minecraft.client.renderer.texture.MissingTextureAtlasSprite.getLocation();
            }
        });
    }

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
            if (!e.hash().matches("[0-9a-f]{40}")) {
                INDEX.remove(e.path());
            } else {
                INDEX.put(e.path(), e.hash());
            }
        }
        var live=new HashSet<>(INDEX.values());
        MATERIAL_MAPS.clear();
        MISSING_MAPS.clear();
        INVALID_PNG.retainAll(live);
        PENDING.retainAll(live);
        INCOMING.keySet().retainAll(live);
        GLB.entrySet().removeIf(entry->{
            if(live.contains(entry.getKey())) return false;
            entry.getValue().ifPresent(GlbModel::close);
            return true;
        });
        LEVELS.clear();
        var usedTextures=new HashSet<ResourceLocation>();
        GLB.values().forEach(m->m.ifPresent(model->{
            model.collectTextures(usedTextures);
            model.clearEmissionLayers();
        }));
        TEXTURES.entrySet().removeIf(e->{
            if(e.getKey().startsWith("glb_") ? usedTextures.contains(e.getValue()) : live.contains(e.getKey())) return false;
            if(!e.getValue().equals(net.minecraft.client.renderer.texture.MissingTextureAtlasSprite.getLocation()))
                Minecraft.getInstance().getTextureManager().release(e.getValue());
            return true;
        });
        DATA.keySet().retainAll(live);
        if (!full && !entries.isEmpty()) {
            com.gaodynasty.gdynworld.internal.client.slot.SlotAssets.markDirty();   // 服务端改了文件：脚本物品、方块可能用到（没变化时什么都不做）
        }
    }

    public static void onData(String path,String hash,int offset,int total,byte[] data) {
        if (!PENDING.contains(hash)) return;
        boolean glb=path.endsWith(".glb");
        if (!hash.equals(INDEX.get(path)) || total<=0 || total>AssetSync.limit(path)
                || offset<0 || offset>=total || offset%AssetSync.MAX_BYTES!=0
                || data.length!=Math.min(AssetSync.MAX_BYTES,total-offset)) {
            INCOMING.remove(hash);
            PENDING.remove(hash);
            return;
        }
        if (total>AssetSync.MAX_BYTES) {
            if (offset==0 && (INCOMING.size()>=4 || INCOMING.containsKey(hash))) {
                INCOMING.remove(hash);
                PENDING.remove(hash);
                return;
            }
            if (offset==0) INCOMING.put(hash,java.nio.ByteBuffer.allocate(total));
            var buf=INCOMING.get(hash);
            if (buf==null || buf.capacity()!=total || buf.position()!=offset) {
                INCOMING.remove(hash);
                PENDING.remove(hash);
                return;
            }
            buf.put(data);
            if (buf.hasRemaining()) {
                PacketDistributor.sendToServer(new AssetSync.Request(path,hash,buf.position()));
                return;
            }
            data=buf.array();
            INCOMING.remove(hash);
        }
        if (glb) {
            PENDING.remove(hash);
            DATA.put(hash,data);
            loadMesh(path,hash);
            return;
        }
        PENDING.remove(hash);
        if (!hash.equals(AssetSync.hashOf(data))) {
            LOGGER.warn("External asset {} arrived with a wrong hash, ignored", path);
            return;
        }
        if (path.endsWith(".png") && !AssetSync.validPng(data)) {
            LOGGER.warn("Invalid external PNG or dimensions over 2048 x 2048: {}",path);
            INVALID_PNG.add(hash);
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
        if (hash == null || INVALID_PNG.contains(hash)) {
            return null;
        }
        byte[] d = DATA.get(hash);
        if (d != null) {
            return d.length<=AssetSync.limit(path) && (!path.endsWith(".png") || AssetSync.validPng(d)) ? d : null;
        }
        Path cached = cacheDir().resolve(hash);
        if (Files.isRegularFile(cached)) {
            try {
                if (Files.size(cached)>AssetSync.limit(path)) throw new IOException("Oversized cached asset");
                d = Files.readAllBytes(cached);
                if (d.length<=AssetSync.limit(path) && hash.equals(AssetSync.hashOf(d))) {
                    if (path.endsWith(".png") && !AssetSync.validPng(d)) {
                        INVALID_PNG.add(hash);
                        return null;
                    }
                    DATA.put(hash, d);
                    return d;
                }
            } catch (IOException ignored) {
                // 坏了就重新下载
            }
        }
        if (path.endsWith(".png") && PENDING.size()>=4) return null;
        if (PENDING.add(hash)) {
            PacketDistributor.sendToServer(new AssetSync.Request(path, hash,0));
        }
        return null;
    }

    // ---- 查询 ----

    static ResourceLocation materialMap(ScriptMaterial style,ScriptMaterial.Channel channel) {
        if(style==null || style.maps().isEmpty()) return null;
        var ref=style.maps().get(channel);
        if(ref==null) return null;
        var ready=MATERIAL_MAPS.get(ref);
        if(ready!=null) return ready;
        if(MISSING_MAPS.contains(ref)) return null;
        var rl=ResourceLocation.parse(ref);
        ResourceLocation resolved;
        if(AssetSync.external(rl.getNamespace())) {
            String path=AssetSync.key(rl);
            if(!path.endsWith(".png")) path+=".png";
            String hash=INDEX.get(path);
            if(hash==null || INVALID_PNG.contains(hash)) {
                if(MISSING_MAPS.size()<2048) MISSING_MAPS.add(ref);
                return null;
            }
            resolved=TEXTURES.get(hash);
            if(resolved==null) {
                if(DECODING.size()<2 && !PENDING.contains(hash) && !DECODING.contains(hash)) {
                    byte[] data=bytes(path);
                    if(data!=null) decodeMap(path,hash,data);
                }
                return null;
            }
        } else resolved=texture(ref);
        if(resolved!=null && MATERIAL_MAPS.size()<2048) MATERIAL_MAPS.put(ref,resolved);
        return resolved;
    }

    private static void decodeMap(String path,String hash,byte[] data) {
        long session=epoch;
        DECODING.add(hash);
        java.util.concurrent.CompletableFuture.supplyAsync(()->{
            try { return NativeImage.read(new ByteArrayInputStream(data)); }
            catch(IOException e) { throw new java.util.concurrent.CompletionException(e); }
        },com.gaodynasty.gdynworld.internal.concurrent.Workers.background()).whenCompleteAsync((image,error)->{
            if(session==epoch) DECODING.remove(hash);
            if(session!=epoch || !hash.equals(INDEX.get(path)) || TEXTURES.containsKey(hash)) {
                if(image!=null) image.close();
                return;
            }
            if(error!=null) {
                INVALID_PNG.add(hash);
                LOGGER.warn("Failed to decode GLB material {}",path,error);
                return;
            }
            try {
                var loc=ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID,"external/"+hash);
                Minecraft.getInstance().getTextureManager().register(loc,new DynamicTexture(image));
                TEXTURES.put(hash,loc);
            } catch(RuntimeException e) {
                image.close();
                INVALID_PNG.add(hash);
                LOGGER.warn("Failed to upload GLB material {}",path,e);
            }
        },Minecraft.getInstance());
    }

    /** 一张贴图：内置的直接是资源 ID，外置的下载好后注册成动态贴图。还没好返回 null。 */
    @Nullable
    public static ResourceLocation texture(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) {
            return null;
        }
        if (!AssetSync.external(rl.getNamespace())) {
            return rl.getPath().endsWith(".png") ? rl : rl.withPath("textures/" + rl.getPath() + ".png");
        }
        String path = rl.getPath().endsWith(".png") ? AssetSync.key(rl) : AssetSync.key(rl) + ".png";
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
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("External texture {} is not a valid PNG", path, e);
            INVALID_PNG.add(hash);
            return null;
        }
    }

    /** 外置资源有没有这个文件（不下载）。 */
    public static boolean exists(String path) {
        return INDEX.containsKey(path);
    }

    /** 一个几何体模型：外置 {@code local:models/x}，内置 {@code 命名空间:x}（资源包的 {@code lordera_models/x.geo.json}）。没有或还没下载好返回 null。 */
    @Nullable
    public static GeoModel model(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) {
            return null;
        }
        if (AssetSync.external(rl.getNamespace())) {
            String path = AssetSync.key(rl) + ".geo.json";
            String hash = INDEX.get(path);
            if (hash == null) {
                return null;
            }
            String modelKey = id + "#" + hash + "#" + exists(AssetSync.key(rl) + ".png");
            Optional<GeoModel> m = MODELS.get(modelKey);
            if (m == null) {
                byte[] d = bytes(path);
                if (d == null) {
                    return null;   // 下载中
                }
                String tex = AssetSync.key(rl) + ".png";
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
                com.mojang.blaze3d.systems.RenderSystem.recordRenderCall(()->{
                    MODELS.clear();
                    GLB.values().forEach(m->m.ifPresent(GlbModel::close));
                }));
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        INDEX.clear();
        PENDING.clear();
        DATA.clear();   // 本机缓存目录还在
        MODELS.clear();
        GLB.values().forEach(m->m.ifPresent(GlbModel::close));
        GLB.clear();
        LEVELS.clear();
        epoch++;
        LOADING.clear();
        INCOMING.clear();
        var tm = Minecraft.getInstance().getTextureManager();
        TEXTURES.values().stream().filter(t->!t.equals(net.minecraft.client.renderer.texture.MissingTextureAtlasSprite.getLocation())).forEach(tm::release);
        TEXTURES.clear();
        MATERIAL_MAPS.clear();
        MISSING_MAPS.clear();
        DECODING.clear();
        INVALID_PNG.clear();
    }
}
