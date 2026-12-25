package com.gaodynasty.gdynworld.internal.client.slot;

import com.gaodynasty.gdynworld.internal.client.fx.BlockTones;
import com.gaodynasty.gdynworld.internal.client.fx.TerrainAtlas;
import com.gaodynasty.gdynworld.internal.client.reload.HotModels;
import com.gaodynasty.gdynworld.internal.client.reload.HotSprites;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.gaodynasty.gdynworld.internal.pack.Packs;
import com.gaodynasty.gdynworld.internal.slot.fluid.FluidSlots;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.MipmapGenerator;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.obj.ObjLoader;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 脚本物品和方块的内容变了，只动变了的那几样，不重载资源：
 * 大小和轮廓没变的贴图原地改；别的贴图写进图集的空白页（{@link HotSprites}）；用到它们的模型单独重新烘焙（{@link HotModels}）。
 * 解码、算 mipmap、烘焙在后台（{@link #prepare}），渲染线程只上传和换表（{@link #commit}）。
 */
final class HotSlots {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 模型、材质文件里提到的别的资源。 */
    private static final Pattern REF = Pattern.compile("gdynworld:([a-z0-9_./-]+)"), LIB = Pattern.compile("(?m)^mtllib\\s+(\\S+)");

    /** 原地改的一张：图集里的那格，和新的每层 mipmap。 */
    private record Patch(TextureAtlasSprite there, NativeImage[] mips) {}

    private final List<Patch> patches = new ArrayList<>();
    private final List<ResourceLocation> released = new ArrayList<>();
    private final Map<String, BakedModel> baked = new HashMap<>();
    /** 要看正在用的贴图的像素，只能在渲染线程烘焙的：模型名 → 文件。 */
    private final Map<String, ResourceLocation> later = new HashMap<>();
    private HotSprites.Room room;
    private Map<ResourceLocation, TextureAtlasSprite> fresh = Map.of();
    private double seconds;

    private HotSlots() {}

    /** 新内容已经在资源包里了，后台照着准备。渲染线程调；做不到（要整个重载）结果是 null。 */
    static CompletableFuture<HotSlots> prepare(Map<ResourceLocation, byte[]> was, Map<ResourceLocation, byte[]> now) {
        var room = HotSprites.room();
        var atlas = Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).texturesByName;
        return Workers.async(() -> {
            long start = System.nanoTime();
            var out = new HotSlots();
            out.room = room;
            boolean ok = false;
            try {
                ok = out.read(was, now, atlas);
                out.seconds = (System.nanoTime() - start) / 1e9;
                return ok ? out : null;
            } catch (RuntimeException | IOException e) {
                LOGGER.warn("Could not prepare script content, reloading resources", e);
                return null;
            } finally {
                if (!ok) out.close();
            }
        });
    }

    private boolean read(Map<ResourceLocation, byte[]> was, Map<ResourceLocation, byte[]> now, Map<ResourceLocation, TextureAtlasSprite> atlas) throws IOException {
        Set<ResourceLocation> models = new HashSet<>(), sprites = new HashSet<>();
        for (var e : now.entrySet()) {
            ResourceLocation key = e.getKey();
            if (Arrays.equals(was.get(key), e.getValue())) continue;
            String path = key.getPath();
            if (path.startsWith("textures/models/armor/")) released.add(key);   // 不进图集：放掉，下次画时重读
            else if (path.startsWith("textures/")) sprites.add(key.withPath(path.substring(9, path.indexOf(".png"))));
            else if (path.startsWith("models/")) models.add(key);
            else return false;   // 方块状态、声音表：只跟空位数量走，进了游戏不会变
        }
        List<ResourceLocation> added = new ArrayList<>();
        for (ResourceLocation s : sprites) if (!patch(s, was, now, atlas.get(s))) added.add(s);
        if (!added.isEmpty()) {
            var loaded = room == null ? null : HotSprites.load(room, added);
            if (loaded == null) {
                LOGGER.info("No room left for {} new script textures, stitching the atlas again", added.size());
                return false;
            }
            fresh = loaded;
        }
        Set<ResourceLocation> touched = new HashSet<>(models);
        for (ResourceLocation s : added) touched.add(file(s));
        if (models.stream().anyMatch(m -> !m.getPath().endsWith(".json"))) ObjLoader.INSTANCE.onResourceManagerReload(Minecraft.getInstance().getResourceManager());
        if (touched.isEmpty()) return true;
        Map<ResourceLocation, Boolean> known = new HashMap<>();
        var baker = new HotModels(fresh, atlas);
        for (ResourceLocation key : now.keySet()) {
            String model = SlotModels.standaloneName(key);
            if (model == null || !uses(key, now, touched, known)) continue;
            try {
                baked.put(model, baker.bake(key.withPath(model)));
            } catch (HotModels.Later e) {
                later.put(model, key.withPath(model));
            }
        }
        return true;
    }

    /** 不用了：还没进图集的都放掉。 */
    void close() {
        for (Patch p : patches) for (NativeImage i : p.mips) i.close();
        patches.clear();
        fresh.values().forEach(s -> s.contents().close());
        fresh = Map.of();
    }

    /**
     * 准备好的换上去。渲染线程调，图集得还是准备时的那份。
     *
     * @return 重新烘焙了哪些模型（{@code models/} 后面那段）；出错是 null，要整个重载
     */
    @Nullable Set<String> commit() {
        long start = System.nanoTime();
        var mc = Minecraft.getInstance();
        try {
            if (!patches.isEmpty()) {
                mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).bind();
                for (Patch p : patches) {
                    // 抄进原来的图里，不换对象：平面物品以后再烘焙时看的是第一张
                    NativeImage[] mips = p.there.contents().byMipLevel;
                    for (int i = 0; i < mips.length; i++) mips[i].copyFrom(p.mips[i]);
                    p.there.uploadFirstFrame();
                }
            }
            var fresh = this.fresh;
            if (!fresh.isEmpty()) {
                HotSprites.place(room, fresh);
                this.fresh = Map.of();   // 归图集管了
            }
            if (!later.isEmpty()) {
                var baker = new HotModels();
                later.forEach((model, file) -> baked.put(model, baker.bake(file)));
            }
            if (!baked.isEmpty()) SlotModels.hot(baked);
            released.forEach(mc.getTextureManager()::release);
            if (!fresh.isEmpty()) TerrainAtlas.changed();
            Set<net.minecraft.world.level.material.FluidState> liquids = new HashSet<>();
            for (int i = 0; i < FluidSlots.POOL.size(); i++) {
                var look = FluidSlots.settings(i);
                if (fresh.containsKey(sprite(look.still())) || fresh.containsKey(sprite(look.flowing()))) {
                    var type = FluidSlots.POOL.get(i);
                    liquids.addAll(type.getStateDefinition().getPossibleStates());
                    liquids.addAll(FluidSlots.flowing(i).getStateDefinition().getPossibleStates());
                }
            }
            if (!liquids.isEmpty()) redraw(s -> liquids.contains(s.getFluidState()));
            BlockTones.clear();
            LOGGER.info("Script content updated in place in {} ms ({} ms in the background): {} textures patched, {} added, {} models baked ({} on the render thread)",
                    (System.nanoTime() - start) / 1_000_000, Math.round(seconds * 1000), patches.size() + released.size(), fresh.size(), baked.size(), later.size());
            return Set.copyOf(baked.keySet());
        } catch (RuntimeException e) {
            LOGGER.warn("Could not update script content in place, reloading resources", e);
            return null;
        } finally {
            close();
        }
    }

    private static ResourceLocation sprite(ResourceLocation ref) {
        return Packs.externalNamespace(ref.getNamespace()) ? SlotAssets.extSprite(ref.getNamespace() + "/" + ref.getPath()) : ref;
    }

    private static ResourceLocation file(ResourceLocation sprite) {
        return sprite.withPath(p -> "textures/" + p + ".png");
    }

    /** 这份文件，或者它一层层引用到的，有没有变了的。 */
    private static boolean uses(ResourceLocation key, Map<ResourceLocation, byte[]> all, Set<ResourceLocation> touched, Map<ResourceLocation, Boolean> known) {
        if (touched.contains(key)) return true;
        Boolean k = known.get(key);
        if (k != null) return k;
        known.put(key, false);   // 转圈引用到这里为止
        byte[] data = all.get(key);
        String path = key.getPath();
        if (data == null || !path.startsWith("models/")) return false;
        String text = new String(data, StandardCharsets.UTF_8);
        boolean found = false;
        if (path.endsWith(".obj")) {
            Matcher m = LIB.matcher(text);
            while (!found && m.find()) found = uses(key.withPath(path.substring(0, path.lastIndexOf('/') + 1) + m.group(1)), all, touched, known);
        } else {
            Matcher m = REF.matcher(text);
            while (!found && m.find()) {
                String to = m.group(1);
                found = to.startsWith("models/") ? uses(key.withPath(to), all, touched, known)
                        : touched.contains(key.withPath("textures/" + to + ".png")) || uses(key.withPath("models/" + to + ".json"), all, touched, known);
            }
        }
        known.put(key, found);
        return found;
    }

    /** 尺寸、透明轮廓都没变、也不动的贴图：直接改图集里那一格。平面物品的厚度边按轮廓烘焙，所以轮廓变了不行。 */
    private boolean patch(ResourceLocation sprite, Map<ResourceLocation, byte[]> was, Map<ResourceLocation, byte[]> now, @Nullable TextureAtlasSprite there) {
        ResourceLocation key = file(sprite), meta = key.withPath(p -> p + ".mcmeta");
        byte[] old = was.get(key), next = now.get(key);
        if (there == null || old == null || next == null || was.containsKey(meta) || now.containsKey(meta)) return false;
        SpriteContents c = there.contents();   // 只看名字、大小，不碰像素：渲染线程可能正在换图集
        NativeImage img = null;
        try {
            img = NativeImage.read(new ByteArrayInputStream(next));
            if (img.getWidth() != c.width() || img.getHeight() != c.height() || !sameOutline(old, img)) return false;
            patches.add(new Patch(there, MipmapGenerator.generateMipLevels(new NativeImage[]{img}, c.byMipLevel.length - 1)));
            img = null;
            return true;
        } catch (IOException e) {
            return false;
        } finally {
            if (img != null) img.close();
        }
    }

    private static boolean sameOutline(byte[] oldPng, NativeImage now) throws IOException {
        try (NativeImage old = NativeImage.read(new ByteArrayInputStream(oldPng))) {
            if (old.getWidth() != now.getWidth() || old.getHeight() != now.getHeight()) return false;
            for (int y = 0; y < now.getHeight(); y++) for (int x = 0; x < now.getWidth(); x++)
                if ((old.getPixelRGBA(x, y) >>> 24 == 0) != (now.getPixelRGBA(x, y) >>> 24 == 0)) return false;
            return true;
        }
    }

    /** 只重画有这些方块的区段，别的不动；旧的样子留到新的画好。 */
    static void redraw(Predicate<BlockState> which) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        int r = mc.options.getEffectiveRenderDistance() + 1, cx = mc.player.chunkPosition().x, cz = mc.player.chunkPosition().z, n = 0;
        for (int x = cx - r; x <= cx + r; x++) for (int z = cz - r; z <= cz + r; z++) {
            var chunk = mc.level.getChunkSource().getChunk(x, z, false);
            if (chunk == null) continue;
            var sections = chunk.getSections();
            for (int i = 0; i < sections.length; i++) if (!sections[i].hasOnlyAir() && sections[i].maybeHas(which)) {
                mc.levelRenderer.setSectionDirty(x, chunk.getSectionYFromSectionIndex(i), z);
                n++;
            }
        }
        TerrainAtlas.changed();   // 船上的、钉住的也重做
        LOGGER.debug("Redrawing {} chunk sections with changed script blocks", n);
    }
}
