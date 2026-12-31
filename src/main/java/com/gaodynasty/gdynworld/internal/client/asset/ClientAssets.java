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
    /**
     * 哈希 → 内容（内存里的）。按最近使用排序，总量超过 {@link #DATA_BUDGET} 时放掉最久没用、已经落盘的；
     * 贴图上传成纹理、音效落盘后直接放掉，之后要用再从本机缓存后台读。
     */
    private static final Map<String, byte[]> DATA = new java.util.LinkedHashMap<>(16, 0.75f, true);
    private static final long DATA_BUDGET = 48L << 20;
    private static long dataBytes;
    /** 正在后台写本机缓存的哈希（写完前不放掉内容）。 */
    private static final Set<String> WRITING = new HashSet<>();
    /** 正在后台读本机缓存的哈希。 */
    private static final Set<String> READING = new HashSet<>();
    /** 本机缓存里没有（或坏了）的哈希：直接去要，不再读盘。 */
    private static final Set<String> NOT_CACHED = new HashSet<>();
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
    /** 正在后台解析的几何体模型（键同 {@link #MODELS}）→ 第几次要的；换了资源会重新要，先前那次的结果就不算了。 */
    private static final Map<String, Integer> PARSING = new HashMap<>();
    private static int parses;

    private static final Map<String,Optional<GlbModel>> GLB=new HashMap<>();
    private static final Set<String> LOADING=new HashSet<>();
    /**
     * 正在分片下载的大文件（哈希 → 进度）。一个文件同时最多 {@link #WINDOW} 片在途，收到一片补一片；
     * 片可以乱序到达，按 offset 写到对应位置。
     */
    private static final Map<String,Incoming> INCOMING=new HashMap<>();
    /** 名额满时先到的第一片（哈希 → 那一片），空出名额再接着下，不丢已下载的数据。 */
    private static final Map<String,Incoming> WAITING=new java.util.LinkedHashMap<>();
    /** 同时分片下载几个大文件。 */
    private static final int MAX_INCOMING=4;
    /** 一个文件同时最多几片在途。 */
    private static final int WINDOW=3;
    /** 已经在聊天栏报过的坏哈希（同一个只报一次）。 */
    private static final Set<String> REPORTED=new HashSet<>();
    private static long epoch;

    // ---- 热更新提示 ----
    /** 本客户端要过的外置路径（只对这些提示「已更新」）。 */
    private static final Set<String> USED = new HashSet<>();
    /** 服务端换了内容、等新内容加载好的路径 → 新哈希。 */
    private static final Map<String, String> WATCH = new HashMap<>();
    /** 进 {@link #WATCH} 的时刻（毫秒），超时就不等了。 */
    private static final Map<String, Long> WATCH_SINCE = new HashMap<>();
    private static final long WATCH_TIMEOUT = 120_000L;
    /** 非贴图、非 GLB 的内容已经下载落盘或从缓存核对过的哈希。 */
    private static final Set<String> SETTLED = new HashSet<>();

    private static final class Incoming {
        final String path;
        final int total;
        final byte[] bytes;
        final java.util.BitSet received;
        final int chunks;
        int count;
        int next;   // 下一片要请求的 offset

        Incoming(String path,int total) {
            this.path=path;
            this.total=total;
            this.bytes=new byte[total];
            this.chunks=(total+AssetSync.MAX_BYTES-1)/AssetSync.MAX_BYTES;
            this.received=new java.util.BitSet(chunks);
        }

        /** 写一片；重复的返回 false。 */
        boolean accept(int offset,byte[] data) {
            int index=offset/AssetSync.MAX_BYTES;
            if(received.get(index)) return false;
            System.arraycopy(data,0,bytes,offset,data.length);
            received.set(index);
            count++;
            return true;
        }

        boolean done() {
            return count==chunks;
        }

        /** 补请求到窗口满（在途 = 已请求 - 已收到）。 */
        void fill(String hash) {
            while(next<total && next/AssetSync.MAX_BYTES-count<WINDOW) {
                PacketDistributor.sendToServer(new AssetSync.Request(path,hash,next));
                next+=AssetSync.MAX_BYTES;
            }
        }
    }

    /** 有名额就把等着的第一片转成正式下载。 */
    private static void promote() {
        for(var it=WAITING.entrySet().iterator();it.hasNext() && INCOMING.size()<MAX_INCOMING;) {
            var e=it.next();
            it.remove();
            if(!PENDING.contains(e.getKey()) || !e.getKey().equals(INDEX.get(e.getValue().path))) continue;
            INCOMING.put(e.getKey(),e.getValue());
            e.getValue().fill(e.getKey());
        }
    }

    private static void abort(String hash) {
        INCOMING.remove(hash);
        WAITING.remove(hash);
        PENDING.remove(hash);
        promote();
    }

    /** 在右上角小窗给自己报一次，同一个哈希只报一次。 */
    private static void warnOnce(String hash,String key,String path) {
        if(!REPORTED.add(hash)) return;
        com.gaodynasty.gdynworld.api.script.client.ClientNotices.say(com.gaodynasty.gdynworld.api.script.Notices.ASSETS,com.gaodynasty.gdynworld.api.script.Notices.Level.WARN,net.minecraft.network.chat.Component.translatable(key,path));
    }

    /** 要到了还没到齐的几个，以及已经收到的比例加起来（一份大文件收了一半算半个）。 */
    static int waiting() { return PENDING.size(); }
    static float arrived() {
        float all=0;
        for(var in:INCOMING.values()) all+=in.received.cardinality()/(float)Math.max(1,in.received.size());
        return all;
    }

    /** loadMesh 里刚下载的数据哈希不对。 */
    private static final class HashMismatch extends RuntimeException {
        HashMismatch() { super(null,null,false,false); }
    }

    private static void loadMesh(String path,String hash) {
        USED.add(path);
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
            if (!hash.equals(AssetSync.hashOf(data))) {
                if (source!=null) throw new HashMismatch();   // 刚下载的就不对：再要一次也一样
                return null;
            }
            if (source!=null) try {
                Files.createDirectories(cache.getParent());
                Files.write(cache,data);
            } catch(IOException ex) { LOGGER.warn("Could not cache {}",path); }
            return new GlbModel(data);
        },com.gaodynasty.gdynworld.internal.concurrent.Workers.background()).whenCompleteAsync((model,error)->{
            if (session!=epoch) return;
            LOADING.remove(hash);
            dropData(hash);
            if (!hash.equals(INDEX.get(path))) return;
            if (error!=null) {
                if (error instanceof HashMismatch || error.getCause() instanceof HashMismatch) {
                    LOGGER.warn("External asset {} arrived with a wrong hash, ignored", path);
                    warnOnce(hash,"message.gdynworld.asset.skipped.client_hash",path);
                } else LOGGER.warn("Cannot load GLB {}",path,error);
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
        return resolveMesh(lod,options,debug);
    }

    private static GlbModel resolveMesh(GlbLod lod,String[] options,GlbDebug.Row debug) {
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

    // Preserve per-instance light and the normal resident-tier fallback. Never
    // combine unlike materials or reorder a translucent model.
    public static int drawInstances(com.gaodynasty.gdynworld.api.script.client.WorldDraw draw,
            com.gaodynasty.gdynworld.api.script.ScriptModel def,
            java.util.List<com.gaodynasty.gdynworld.api.script.client.WorldDraw.GlbInstance> copies,
            com.mojang.blaze3d.vertex.PoseStack.Pose pose,net.minecraft.client.renderer.MultiBufferSource buffers,
            net.minecraft.world.phys.Vec3 camera) {
        if(!GlbGpu.enabled(buffers) || !(def.scale()>0)) return -1;
        var level=net.minecraft.client.Minecraft.getInstance().level;
        if(level==null) return -1;
        var id=ResourceLocation.parse(def.geometry());
        if(!AssetSync.external(id.getNamespace())) return -1;
        String path=AssetSync.key(id);
        String ref=def.texture();
        if (ref.isEmpty() && exists(path.substring(0,path.length()-4)+".png"))
            ref=def.geometry().substring(0,def.geometry().length()-4);
        var override=ref.isEmpty()?null:texture(ref);
        if (!ref.isEmpty() && override==null) return -1;
        double batchSeconds=net.minecraft.Util.getMillis()*.001;
        var lod=LEVELS.computeIfAbsent(path,GlbLod::new);
        record Tier(GlbModel mesh,boolean supported) {}
        var tiers=lod.new Batch<Tier>(
                RenderProfile.lodDistance(com.gaodynasty.gdynworld.internal.config.GdynClientConfig.lodMedium()),
                RenderProfile.lodDistance(com.gaodynasty.gdynworld.internal.config.GdynClientConfig.lodFar()),
                options->{
                    var mesh=resolveMesh(lod,options,null);
                    return mesh==null?null:new Tier(mesh,mesh.canInstance());
                });
        record Batch(GlbModel model,int light) {}
        var groups=new java.util.LinkedHashMap<Batch,java.util.ArrayList<com.gaodynasty.gdynworld.api.script.client.WorldDraw.GlbInstance>>();
        for(var copy:copies) {
            var pos=net.minecraft.core.BlockPos.containing(copy.position());
            if(!level.hasChunkAt(pos)) continue;
            var tier=tiers.mesh(copy.position().distanceToSqr(camera)/(def.scale()*def.scale()));
            if(tier==null) continue;
            if(!tier.supported()) return -1;
            int light=com.gaodynasty.gdynworld.internal.client.physics.WorldLight.at(level,copy.position(),1);
            groups.computeIfAbsent(new Batch(tier.mesh(),light),k->new java.util.ArrayList<>()).add(copy);
        }
        int submitted=0;
        for(var group:groups.entrySet()) {
            var key=group.getKey();
            var instances=group.getValue();
            for(int i=0;i<instances.size();i+=256) {
                var batch=instances.subList(i,Math.min(i+256,instances.size()));
                if(batch.size()>1 && key.model.drawInstances(pose,key.light,def,batch,camera,batchSeconds,override)) submitted+=batch.size();
                else for(var copy:batch) draw.drawCopy(def,copy);
            }
        }
        return submitted;
    }

    public static boolean drawGlb(com.gaodynasty.gdynworld.api.script.ScriptModel def,
            com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buffers,int light,double distanceSquared,net.minecraft.world.entity.LivingEntity entity,net.minecraft.client.model.HumanoidModel<?> model, net.minecraft.client.renderer.RenderType damage) {
        return drawGlb(def,pose,buffers,light,distanceSquared,entity,model,damage,null);
    }

    public static boolean drawGlb(com.gaodynasty.gdynworld.api.script.ScriptModel def,
            com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buffers,int light,double distanceSquared,net.minecraft.world.entity.LivingEntity entity,net.minecraft.client.model.HumanoidModel<?> model, net.minecraft.client.renderer.RenderType damage,com.gaodynasty.gdynworld.api.script.client.WorldDraw.GlbInstance instance) {
        if (com.gaodynasty.gdynworld.internal.client.physics.LimbCapture.on) return false;   // 直接画到显卡上的抄不下来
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
        mesh.draw(pose,buffers,light,override,def,entity,model,debug,instance,distanceSquared,damage==null);
        if(damage!=null) mesh.damage(pose.last(),buffers.getBuffer(damage),light);
        return true;
    }

    static ResourceLocation glbTexture(byte[] png) {
        String key=png==null?"white":AssetSync.hashOf(png);
        return TEXTURES.computeIfAbsent("glb_"+key,k->{
            var loc=ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID,"external/"+k);
            try {
                var image=png==null ? new NativeImage(1,1,false) : NativeImage.read(new ByteArrayInputStream(png));
                if (png==null) image.setPixelRGBA(0,0,-1);
                Minecraft.getInstance().getTextureManager().register(loc,
                        png == null ? new DynamicTexture(image) : new GlbTexture(image));
                return loc;
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("Invalid GLB texture {}",key);
                return net.minecraft.client.renderer.texture.MissingTextureAtlasSprite.getLocation();
            }
        });
    }

    public static void refreshGlbTextureFiltering() {
        GlbTexture.refresh();
    }

    private ClientAssets() {}

    private static Path cacheDir() {
        return FMLPaths.GAMEDIR.get().resolve("gdynworld").resolve("asset_cache");
    }

    private static void putData(String hash, byte[] data) {
        byte[] old = DATA.put(hash, data);
        if (old != null) {
            dataBytes -= old.length;
        }
        dataBytes += data.length;
        if (dataBytes <= DATA_BUDGET) {
            return;
        }
        for (var it = DATA.entrySet().iterator(); it.hasNext() && dataBytes > DATA_BUDGET; ) {
            var e = it.next();
            if (e.getKey().equals(hash) || WRITING.contains(e.getKey()) || LOADING.contains(e.getKey())) {
                continue;
            }
            dataBytes -= e.getValue().length;
            it.remove();
        }
    }

    private static void dropData(String hash) {
        byte[] old = DATA.remove(hash);
        if (old != null) {
            dataBytes -= old.length;
        }
    }

    private static void retainData(Set<String> live) {
        DATA.keySet().retainAll(live);
        dataBytes = 0;
        for (byte[] d : DATA.values()) {
            dataBytes += d.length;
        }
    }

    // ---- 网络 ----

    public static void onIndex(List<AssetSync.Entry> entries, boolean full) {
        Map<String, String> before = full && !USED.isEmpty() ? new HashMap<>(INDEX) : INDEX;
        if (!USED.isEmpty()) {
            long now = net.minecraft.Util.getMillis();
            for (AssetSync.Entry e : entries) {
                String old = before.get(e.path());
                if (!e.hash().matches("[0-9a-f]{40}")) {
                    WATCH.remove(e.path());
                    WATCH_SINCE.remove(e.path());
                } else if (old != null && !old.equals(e.hash()) && USED.contains(e.path())) {
                    WATCH.put(e.path(), e.hash());
                    WATCH_SINCE.put(e.path(), now);
                }
            }
        }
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
        NOT_CACHED.retainAll(live);
        SETTLED.retainAll(live);
        PENDING.retainAll(live);
        INCOMING.keySet().retainAll(PENDING);
        WAITING.keySet().retainAll(PENDING);
        promote();
        GlbAttachments.discard();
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
        retainData(live);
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
            abort(hash);
            return;
        }
        if (total>AssetSync.MAX_BYTES) {
            var in=INCOMING.get(hash);
            if (in==null) in=WAITING.get(hash);
            if (in==null) {
                if (offset!=0) return;   // 已经放弃的下载迟到的片
                in=new Incoming(path,total);
                in.next=AssetSync.MAX_BYTES;
                in.accept(0,data);
                if (INCOMING.size()<MAX_INCOMING) {
                    INCOMING.put(hash,in);
                    in.fill(hash);
                } else WAITING.put(hash,in);   // 名额满：先留着这一片，空出来再接着下
                return;
            }
            if (in.total!=total || !in.path.equals(path)) {
                abort(hash);
                return;
            }
            if (!in.accept(offset,data) || !in.done()) {
                if (INCOMING.get(hash)==in) in.fill(hash);
                return;
            }
            data=in.bytes;
            INCOMING.remove(hash);
            promote();
        }
        if (glb) {
            PENDING.remove(hash);
            putData(hash,data);
            loadMesh(path,hash);
            return;
        }
        PENDING.remove(hash);
        if (!hash.equals(AssetSync.hashOf(data))) {
            LOGGER.warn("External asset {} arrived with a wrong hash, ignored", path);
            INVALID_PNG.add(hash);   // 不再反复重下；服务端换了内容会发新哈希
            warnOnce(hash,"message.gdynworld.asset.skipped.client_hash",path);
            return;
        }
        if (path.endsWith(".png") && !AssetSync.validPng(data)) {
            LOGGER.warn("Invalid external PNG or dimensions over 2048 x 2048: {}",path);
            INVALID_PNG.add(hash);
            warnOnce(hash,"message.gdynworld.asset.skipped.client_png",path);
            return;
        }
        putData(hash, data);
        NOT_CACHED.remove(hash);
        com.gaodynasty.gdynworld.internal.client.slot.SlotAssets.onAssetArrived();   // 脚本物品、方块在等它
        writeCache(path, hash, data);
    }

    /** 后台写本机缓存；写完后音效、已上传成纹理的贴图放掉内存里的内容（以后从缓存读）。 */
    private static void writeCache(String path, String hash, byte[] data) {
        long session = epoch;
        WRITING.add(hash);
        Path dir = cacheDir();
        com.gaodynasty.gdynworld.internal.concurrent.Workers.io(() -> {
            try {
                Files.createDirectories(dir);
                Files.write(dir.resolve(hash), data);   // 读的时候按哈希核对，写一半的文件会当成没缓存
                return Boolean.TRUE;
            } catch (IOException e) {
                LOGGER.warn("Could not cache external asset {}", path, e);
                return Boolean.FALSE;
            }
        }).whenCompleteAsync((ok, error) -> {
            if (session != epoch) {
                return;
            }
            WRITING.remove(hash);
            if (Boolean.TRUE.equals(ok)) {
                SETTLED.add(hash);
            }
            if (Boolean.TRUE.equals(ok) && (path.endsWith(".ogg") || path.endsWith(".wav") || TEXTURES.containsKey(hash))) {
                dropData(hash);
            }
        }, Minecraft.getInstance());
    }

    /** 后台读本机缓存并核对哈希；读到了放进内存，没有就去服务端要。 */
    private static void readCache(String path, String hash) {
        if (!READING.add(hash)) {
            return;
        }
        long session = epoch;
        Path cached = cacheDir().resolve(hash);
        long limit = AssetSync.limit(path);
        boolean png = path.endsWith(".png");
        com.gaodynasty.gdynworld.internal.concurrent.Workers.io(() -> {
            try {
                if (!Files.isRegularFile(cached) || Files.size(cached) > limit) {
                    return null;
                }
                byte[] d = Files.readAllBytes(cached);
                if (d.length > limit || !hash.equals(AssetSync.hashOf(d))) {
                    return null;
                }
                return png && !AssetSync.validPng(d) ? new byte[0] : d;   // 空数组 = 坏 PNG
            } catch (IOException e) {
                return null;   // 坏了就重新下载
            }
        }).whenCompleteAsync((d, error) -> {
            if (session != epoch) {
                return;
            }
            READING.remove(hash);
            if (!hash.equals(INDEX.get(path))) {
                return;
            }
            if (d == null || error != null) {
                NOT_CACHED.add(hash);
                return;   // 下一次 bytes() 去要
            }
            if (d.length == 0) {
                INVALID_PNG.add(hash);
                warnOnce(hash, "message.gdynworld.asset.skipped.client_png", path);
                return;
            }
            putData(hash, d);
            SETTLED.add(hash);
            com.gaodynasty.gdynworld.internal.client.slot.SlotAssets.onAssetArrived();
        }, Minecraft.getInstance());
    }

    /** 外置资源的内容（没有这个文件、或者还在下载返回 null；缺了就去要）。路径带扩展名，比如 {@code sounds/boom.ogg}。 */
    @Nullable
    public static byte[] bytes(String path) {
        String hash = INDEX.get(path);
        if (hash == null || INVALID_PNG.contains(hash)) {
            return null;
        }
        USED.add(path);
        byte[] d = DATA.get(hash);
        if (d != null) {
            return d.length<=AssetSync.limit(path) && (!path.endsWith(".png") || AssetSync.validPng(d)) ? d : null;
        }
        if (READING.contains(hash) || PENDING.contains(hash)) {
            return null;
        }
        if (!NOT_CACHED.contains(hash)) {
            readCache(path, hash);   // 不在渲染线程读盘：读好了下一次就有
            return null;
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
                LOGGER.warn("Failed to decode external texture {}",path,error);
                return;
            }
            try {
                var loc=ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID,"external/"+hash);
                Minecraft.getInstance().getTextureManager().register(loc,new DynamicTexture(image));
                TEXTURES.put(hash,loc);
                if(!WRITING.contains(hash)) dropData(hash);   // 纹理在显存里了；别处要原文件再从缓存读
            } catch(RuntimeException e) {
                image.close();
                INVALID_PNG.add(hash);
                LOGGER.warn("Failed to upload external texture {}",path,e);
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
        if (INVALID_PNG.contains(hash) || DECODING.contains(hash) || DECODING.size() >= 4) {
            return null;
        }
        byte[] d = bytes(path);
        if (d != null) {
            decodeMap(path, hash, d);   // 后台解码，好了在主线程上传；之前调用方先画默认的
        }
        return null;
    }

    /** 外置资源现在这一版的内容哈希，没有这个文件是 null。 */
    @Nullable
    public static String hash(String path) {
        return INDEX.get(path);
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
            if (m == null && !PARSING.containsKey(modelKey)) {
                byte[] d = bytes(path);
                if (d != null) {
                    String tex = exists(AssetSync.key(rl) + ".png") ? id : null;
                    parse(modelKey, com.gaodynasty.gdynworld.internal.concurrent.Workers.compute(),
                            () -> GeoModel.parse(path, new String(d, StandardCharsets.UTF_8), tex));
                }
            }
            return m == null ? null : m.orElse(null);   // 还在下载或解析
        }
        Optional<GeoModel> m = MODELS.get(id);
        if (m == null && !PARSING.containsKey(id)) {
            parseBuiltin(id);
        }
        return m == null ? null : m.orElse(null);
    }

    /** 后台解析一个几何体模型，好之前调用方先画默认的；换资源时旧的一直用到新的好。 */
    private static void parse(String key, java.util.concurrent.Executor on, java.util.function.Supplier<GeoModel> work) {
        int turn = ++parses;
        PARSING.put(key, turn);
        java.util.concurrent.CompletableFuture.supplyAsync(work, on).whenCompleteAsync((model, error) -> {
            if (!PARSING.remove(key, turn)) {
                return;   // 退服、强制重载或又换了资源
            }
            if (error != null) {
                LOGGER.warn("Could not read model {}", key, error);
            }
            MODELS.put(key, Optional.ofNullable(model));
        }, Minecraft.getInstance());
    }

    /** 资源包里的模型；没有这个文件也记下。 */
    private static void parseBuiltin(String id) {
        ResourceLocation rl = ResourceLocation.parse(id);
        var resources = Minecraft.getInstance().getResourceManager();
        parse(id, com.gaodynasty.gdynworld.internal.concurrent.Workers.background(), () -> {
            var res = resources.getResource(rl.withPath("lordera_models/" + rl.getPath() + ".geo.json"));
            if (res.isEmpty()) {
                return null;
            }
            try (var in = res.get().open()) {
                String tex = rl.getNamespace() + ":lordera_models/" + rl.getPath() + ".png";
                boolean hasTex = resources.getResource(ResourceLocation.parse(tex)).isPresent();
                return GeoModel.parse(id, new String(in.readAllBytes(), StandardCharsets.UTF_8), hasTex ? tex : null);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
    }

    @SubscribeEvent
    static void onReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager ->
                com.mojang.blaze3d.systems.RenderSystem.recordRenderCall(ClientAssets::onResources));
    }

    /** 换了资源包：外置的（GLB，和键里带哈希的几何体）跟资源包没关系，不动；资源包里的几何体重读。 */
    private static void onResources() {
        Set<String> builtin = new HashSet<>(MODELS.keySet());
        builtin.addAll(PARSING.keySet());
        for (String key : builtin) {
            if (!key.contains("#")) {
                parseBuiltin(key);
            }
        }
        GLB.values().forEach(m -> m.ifPresent(GlbModel::retry));
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        INDEX.clear();
        PENDING.clear();
        DATA.clear();   // 本机缓存目录还在
        dataBytes = 0;
        WRITING.clear();
        READING.clear();
        NOT_CACHED.clear();
        MODELS.clear();
        PARSING.clear();
        GlbAttachments.discard();
        GLB.values().forEach(m->m.ifPresent(GlbModel::close));
        GLB.clear();
        LEVELS.clear();
        epoch++;
        LOADING.clear();
        INCOMING.clear();
        WAITING.clear();
        REPORTED.clear();
        var tm = Minecraft.getInstance().getTextureManager();
        TEXTURES.values().stream().filter(t->!t.equals(net.minecraft.client.renderer.texture.MissingTextureAtlasSprite.getLocation())).forEach(tm::release);
        TEXTURES.clear();
        MATERIAL_MAPS.clear();
        MISSING_MAPS.clear();
        DECODING.clear();
        INVALID_PNG.clear();
        USED.clear();
        WATCH.clear();
        WATCH_SINCE.clear();
        SETTLED.clear();
    }

    // ---- 热更新：等新内容加载好、强制重新加载 ----

    /**
     * 每隔几刻调一次（渲染线程）：推进还在等的热更新（主动去要新内容），返回这一轮新内容已经加载好的路径。
     * 贴图要上传成纹理、GLB 要后台解析完、其余（声音、几何体 JSON）要下载落盘或从缓存核对过。
     */
    static List<String> pollUpdates() {
        if (WATCH.isEmpty()) {
            return List.of();
        }
        long now = net.minecraft.Util.getMillis();
        List<String> ready = new java.util.ArrayList<>();
        for (var it = WATCH.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            String path = e.getKey(), hash = e.getValue();
            Long since = WATCH_SINCE.get(path);
            if (!hash.equals(INDEX.get(path)) || INVALID_PNG.contains(hash) || since == null || now - since > WATCH_TIMEOUT) {
                it.remove();
                WATCH_SINCE.remove(path);
                continue;
            }
            boolean done;
            if (path.endsWith(".png")) {
                done = TEXTURES.containsKey(hash);
                if (!done && !DECODING.contains(hash) && DECODING.size() < 4) {
                    byte[] d = bytes(path);
                    if (d != null) {
                        decodeMap(path, hash, d);
                    }
                }
            } else if (path.endsWith(".glb")) {
                var mesh = GLB.get(hash);
                if (mesh != null && mesh.isEmpty()) {   // 新内容坏了：已经报过，不提示
                    it.remove();
                    WATCH_SINCE.remove(path);
                    continue;
                }
                done = mesh != null;
                if (!done) {
                    loadMesh(path, hash);
                }
            } else {
                done = SETTLED.contains(hash);
                if (!done) {
                    bytes(path);
                }
            }
            if (done) {
                it.remove();
                WATCH_SINCE.remove(path);
                ready.add(path);
            }
        }
        return ready;
    }

    /**
     * 放掉内存里所有外置素材（贴图、GLB、声音和模型数据），之后按当前清单重新读本机缓存（核对哈希）或重新下载。
     * 在渲染线程调。返回放掉了多少项。
     */
    static int forceReload() {
        int count = DATA.size() + GLB.size();
        var tm = Minecraft.getInstance().getTextureManager();
        var missing = net.minecraft.client.renderer.texture.MissingTextureAtlasSprite.getLocation();
        for (ResourceLocation t : TEXTURES.values()) {
            if (!t.equals(missing)) {
                tm.release(t);
            }
            count++;
        }
        TEXTURES.clear();
        GlbAttachments.discard();
        GLB.values().forEach(m -> m.ifPresent(GlbModel::close));
        GLB.clear();
        for (String key : MODELS.keySet()) {
            if (key.contains("#")) {
                count++;   // 外置几何体模型（键带哈希）
            }
        }
        MODELS.clear();
        PARSING.clear();
        LEVELS.clear();
        DATA.clear();
        dataBytes = 0;
        epoch++;   // 在途的后台读写、解码、下载结果全部作废
        PENDING.clear();
        WRITING.clear();
        READING.clear();
        NOT_CACHED.clear();   // 本机缓存重新读盘核对哈希
        SETTLED.clear();
        LOADING.clear();
        INCOMING.clear();
        WAITING.clear();
        REPORTED.clear();
        MATERIAL_MAPS.clear();
        MISSING_MAPS.clear();
        DECODING.clear();
        INVALID_PNG.clear();
        com.gaodynasty.gdynworld.internal.client.slot.SlotAssets.markDirty();
        return count;
    }

    /** 删掉本机缓存目录里的文件（后台线程）。返回删掉的文件数。 */
    static java.util.concurrent.CompletableFuture<Integer> purgeCache() {
        Path dir = cacheDir();
        return com.gaodynasty.gdynworld.internal.concurrent.Workers.io(() -> {
            int removed = 0;
            if (!Files.isDirectory(dir)) {
                return 0;
            }
            try (var files = Files.list(dir)) {
                for (Path f : (Iterable<Path>) files::iterator) {
                    try {
                        if (Files.isRegularFile(f) && Files.deleteIfExists(f)) {
                            removed++;
                        }
                    } catch (IOException e) {
                        LOGGER.warn("Could not delete cached asset {}", f, e);
                    }
                }
            } catch (IOException e) {
                LOGGER.warn("Could not list asset cache {}", dir, e);
            }
            return removed;
        });
    }
}
