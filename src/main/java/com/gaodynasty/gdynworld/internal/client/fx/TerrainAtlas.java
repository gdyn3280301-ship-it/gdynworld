package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.internal.client.joined.JoinedSprites;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.TextureAtlasStitchedEvent;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

import static org.lwjgl.opengl.GL32C.*;

/**
 * 方块图集的旁路数据，只在有地形通道要用时按需生成，图集每重拼一次（F3+T、换资源包）换一代：
 * <ul>
 *   <li><b>矩形表</b> {@code AtlasRects}：按图集对齐网格（所有贴图位置和尺寸的最大公约数）存每格所在贴图的 {@code (u0, v0, u1, v1)}，
 *       着色器按图集 UV 取出算贴图内的局部 UV。动画贴图的每一帧都画在同一个矩形里，局部 UV 不变。</li>
 *   <li><b>贴图材质</b> {@code AtlasMaterial}：同一网格的整数图，按贴图 ID（可写前缀 {@code minecraft:block/oak_*}）分的材质编号，
 *       区分同一方块模型里的不同贴图（多材质模型）。</li>
 *   <li><b>数据图集</b>：按贴图名加后缀（{@code _n}、{@code _s}，LabPBR 的写法）从资源包读配套图，排成和方块图集一样的布局，
 *       线性数据、不做颜色处理。没有配套图的贴图填默认值；生成要后台读图，好之前着色器拿到的是 1×1 默认值。</li>
 * </ul>
 * 只读贴图位置和资源包文件，不碰区块网格：改参数或着色器不重建区块，图集重拼后自动按新布局重算。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class TerrainAtlas {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_GRID = 2048;

    private static final class SpriteRule implements RenderHooks.Binding {
        final String key;
        final List<String> textures;
        final Class<?> owner = ScriptOwner.caller();
        boolean closed;

        SpriteRule(String key, List<String> textures) {
            this.key = key;
            this.textures = textures;
        }

        @Override public void close() {
            if (closed) return;
            closed = true;
            var next = new ArrayList<>(spriteRules);
            next.remove(this);
            spriteRules = List.copyOf(next);
            materialDirty = true;
        }
    }

    /** 一张数据图集：后缀 + 默认 RGBA。 */
    private static final class Data {
        int texture, fallback, generation = -1;
        CompletableFuture<NativeImage> pending;
        int pendingGeneration;
    }

    private record Layout(int generation, int width, int height, int cell, List<TextureAtlasSprite> sprites) {}

    private static List<SpriteRule> spriteRules = List.of();
    private static List<String> spriteKeys = List.of();
    private static int generation;
    private static Layout layout;
    private static int rects, rectsGeneration = -1;
    private static int material, materialGeneration = -1;
    private static boolean materialDirty;
    private static final Map<String, Data> data = new HashMap<>();

    private TerrainAtlas() {}

    /** 方块图集第几代。贴图重排后加一，存着贴图坐标的网格都要重做。 */
    public static int generation() { return generation; }

    @SubscribeEvent
    static void onStitched(TextureAtlasStitchedEvent event) {
        if (!TextureAtlas.LOCATION_BLOCKS.equals(event.getAtlas().location())) return;
        generation++;
        layout = null;
    }

    /** 没重拼，但是往里加了贴图、或者有方块换了贴图：存着坐标的网格一样要重做。 */
    public static void changed() {
        generation++;
        layout = null;
        com.gaodynasty.gdynworld.internal.client.fx.terrain.StillBlocks.reset();
    }

    // ---- 贴图材质规则 ----

    public static RenderHooks.Binding spriteMaterial(String key, List<String> textures) {
        ResourceLocation.parse(key);
        var rule = new SpriteRule(key, List.copyOf(textures));
        var next = new ArrayList<>(spriteRules);
        next.add(rule);
        spriteRules = List.copyOf(next);
        materialDirty = true;
        return rule;
    }

    public static int spriteMaterialIndex(String key) {
        int i = spriteKeys.indexOf(key);
        return i < 0 ? 0 : i + 1;
    }

    // ---- 渲染线程：按需取纹理 ----

    private static int emptyFloat, emptyUint;

    /** 矩形表（RGBA16，归一化坐标）。没有图集时给 1×1 的零。 */
    public static int rects() {
        Layout l = layout();
        if (l == null) return emptyFloat == 0 ? emptyFloat = solid(0) : emptyFloat;
        if (rectsGeneration == l.generation && rects != 0) return rects;
        int w = l.width / l.cell, h = l.height / l.cell;
        ByteBuffer buf = MemoryUtil.memAlloc(w * h * 8);
        try {
            for (int i = 0; i < w * h * 4; i++) buf.putShort(i * 2, (short) 0);
            for (var s : l.sprites) {
                short u0 = unorm(s.getU0()), v0 = unorm(s.getV0()), u1 = unorm(s.getU1()), v1 = unorm(s.getV1());
                fill(l, s, (x, y) -> {
                    int at = (y * w + x) * 8;
                    buf.putShort(at, u0).putShort(at + 2, v0).putShort(at + 4, u1).putShort(at + 6, v1);
                });
            }
            rects = upload(rects, GL_RGBA16, GL_RGBA, GL_UNSIGNED_SHORT, w, h, buf);
        } finally {
            MemoryUtil.memFree(buf);
        }
        rectsGeneration = l.generation;
        return rects;
    }

    /** 贴图材质（R8UI）。没有图集或没有规则时给 1×1 的零。 */
    public static int material() {
        Layout l = layout();
        if (l == null || spriteRules.isEmpty()) {
            if (emptyUint == 0) {
                ByteBuffer one = MemoryUtil.memCalloc(1);
                try { emptyUint = upload(0, GL_R8UI, GL_RED_INTEGER, GL_UNSIGNED_BYTE, 1, 1, one); }
                finally { MemoryUtil.memFree(one); }
            }
            return emptyUint;
        }
        if (!materialDirty && materialGeneration == l.generation && material != 0) return material;
        materialDirty = false;
        List<String> keys = new ArrayList<>();
        Map<ResourceLocation, Integer> byName = new HashMap<>();
        for (SpriteRule rule : spriteRules) {
            int index = keys.indexOf(rule.key);
            if (index < 0) {
                if (keys.size() >= TerrainMaterials.MAX) {
                    LOGGER.warn("Sprite material {} dropped: more than {} keys", rule.key, TerrainMaterials.MAX);
                    continue;
                }
                keys.add(rule.key);
                index = keys.size() - 1;
            }
            for (String pattern : rule.textures) {
                boolean prefix = pattern.endsWith("*");
                String stem = prefix ? pattern.substring(0, pattern.length() - 1) : ResourceLocation.parse(pattern).toString();
                for (var s : l.sprites) {
                    String name = JoinedSprites.base(s.contents().name()).toString();
                    if (prefix ? name.startsWith(stem) : name.equals(stem)) byName.put(s.contents().name(), index + 1);
                }
            }
        }
        spriteKeys = List.copyOf(keys);
        int w = l.width / l.cell, h = l.height / l.cell;
        ByteBuffer buf = MemoryUtil.memCalloc(w * h);
        try {
            for (var s : l.sprites) {
                Integer id = byName.get(s.contents().name());
                if (id == null) continue;
                byte b = (byte) (int) id;
                fill(l, s, (x, y) -> buf.put(y * w + x, b));
            }
            material = upload(material, GL_R8UI, GL_RED_INTEGER, GL_UNSIGNED_BYTE, w, h, buf);
        } finally {
            MemoryUtil.memFree(buf);
        }
        materialGeneration = l.generation;
        return material;
    }

    private static int frames, framesGeneration = -1, emptyFrames;
    private static final java.util.Map<net.minecraft.client.renderer.texture.SpriteContents.AnimatedTexture, net.minecraft.client.renderer.texture.SpriteContents.Ticker> TICKERS =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /** 原版建动画计时器时登记（SpriteTickerMixin）。 */
    public static void track(net.minecraft.client.renderer.texture.SpriteContents.Ticker ticker) {
        TICKERS.put(ticker.animationInfo, ticker);
    }
    private static long framesTick = Long.MIN_VALUE;

    /**
     * 动画帧号（RGBA16UI，布局同矩形表）：R 当前帧在贴图条里的序号、G 下一帧序号、B 插值进度（0～65535）、A 帧数；
     * 不动的贴图全是 0（A = 0）。每个客户端刻只更新有动画的格子。
     */
    public static int frames() {
        Layout l = layout();
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (l == null) {
            if (emptyFrames == 0) {
                ByteBuffer one = MemoryUtil.memCalloc(8);
                try { emptyFrames = upload(0, GL_RGBA16UI, GL_RGBA_INTEGER, GL_UNSIGNED_SHORT, 1, 1, one); }
                finally { MemoryUtil.memFree(one); }
            }
            return emptyFrames;
        }
        int w = l.width / l.cell, h = l.height / l.cell;
        if (frames == 0 || framesGeneration != l.generation) {
            ByteBuffer zero = MemoryUtil.memCalloc(w * h * 8);
            try { frames = upload(frames, GL_RGBA16UI, GL_RGBA_INTEGER, GL_UNSIGNED_SHORT, w, h, zero); }
            finally { MemoryUtil.memFree(zero); }
            framesGeneration = l.generation;
            framesTick = Long.MIN_VALUE;
        }
        long tick = mc.level == null ? 0 : mc.level.getGameTime();
        if (tick == framesTick) return frames;
        framesTick = tick;
        if (TICKERS.isEmpty()) return frames;
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        glBindTexture(GL_TEXTURE_2D, frames);
        glPixelStorei(GL_UNPACK_ALIGNMENT, 2);
        glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
        try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
            for (var sprite : l.sprites) {
                var anim = sprite.contents().animatedTexture;
                if (anim == null) continue;
                var t = TICKERS.get(anim);
                if (t == null) continue;
                var list = anim.frames;
                int n = list.size();
                if (n == 0) continue;
                var now = list.get(t.frame % n);
                var next = list.get((t.frame + 1) % n);
                int blend = now.time <= 0 ? 0 : Math.min(65535, (int) ((long) t.subFrame * 65535 / now.time));
                int x0 = sprite.getX() / l.cell, y0 = sprite.getY() / l.cell;
                int x1 = Math.min(w, Math.max(x0 + 1, (sprite.getX() + sprite.contents().width()) / l.cell));
                int y1 = Math.min(h, Math.max(y0 + 1, (sprite.getY() + sprite.contents().height()) / l.cell));
                int cw = x1 - x0, ch = y1 - y0;
                if (cw <= 0 || ch <= 0) continue;
                var buf = stack.malloc(cw * ch * 8);
                for (int i = 0; i < cw * ch; i++) {
                    buf.putShort((short) now.index).putShort((short) next.index).putShort((short) blend).putShort((short) n);
                }
                buf.flip();
                glTexSubImage2D(GL_TEXTURE_2D, 0, x0, y0, cw, ch, GL_RGBA_INTEGER, GL_UNSIGNED_SHORT, buf);
            }
        } finally {
            glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
            glBindTexture(GL_TEXTURE_2D, previous);
        }
        return frames;
    }

    /**
     * 数据图集：贴图 {@code ns:block/x} 对应 {@code ns:textures/block/x<后缀>.png}。好之前返回 1×1 默认值。
     * {@code fallback} 是 RGBA（0xRRGGBBAA）。
     */
    public static int data(String suffix, int fallback) {
        Layout l = layout();
        String id = suffix + "/" + Integer.toHexString(fallback);
        Data d = data.computeIfAbsent(id, k -> new Data());
        if (d.fallback == 0) d.fallback = solid(fallback);
        if (l == null) return d.fallback;
        if (d.generation == l.generation && d.texture != 0) return d.texture;
        if (d.pending == null || d.pendingGeneration != l.generation) {
            if (d.pending != null) d.pending.thenAccept(NativeImage::close);
            d.pendingGeneration = l.generation;
            var manager = Minecraft.getInstance().getResourceManager();
            d.pending = CompletableFuture.supplyAsync(() -> compose(manager, l, suffix, fallback), Util.backgroundExecutor());
        }
        if (!d.pending.isDone()) return d.fallback;   // 旧一代的布局对不上新图集，等新的期间用默认值
        NativeImage image = d.pending.getNow(null);
        d.pending = null;
        if (image == null) {
            d.generation = l.generation;   // 读失败：这一代一直用默认值
            return d.fallback;
        }
        try {
            if (d.texture == 0) d.texture = TextureUtil.generateTextureId();
            int bound = glGetInteger(GL_TEXTURE_BINDING_2D);
            int levels = Math.max(0, Minecraft.getInstance().options.mipmapLevels().get());
            TextureUtil.prepareImage(NativeImage.InternalGlFormat.RGBA, d.texture, levels, l.width, l.height);
            image.upload(0, 0, 0, false);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, levels > 0 ? GL_NEAREST_MIPMAP_LINEAR : GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
            if (levels > 0) glGenerateMipmap(GL_TEXTURE_2D);
            glBindTexture(GL_TEXTURE_2D, bound);
            RenderSystem.bindTexture(bound);
        } finally {
            image.close();
        }
        d.generation = l.generation;
        return d.texture;
    }

    private static NativeImage compose(ResourceManager manager, Layout l, String suffix, int fallback) {
        NativeImage atlas = new NativeImage(NativeImage.Format.RGBA, l.width, l.height, false);
        atlas.fillRect(0, 0, l.width, l.height, abgr(fallback));
        int found = 0;
        for (var s : l.sprites) {
            ResourceLocation name = s.contents().name();
            var file = JoinedSprites.base(name).withPath(p -> "textures/" + p + suffix + ".png");
            var resource = manager.getResource(file);
            if (resource.isEmpty()) continue;
            try (var in = resource.get().open(); NativeImage img = JoinedSprites.follow(name, NativeImage.read(NativeImage.Format.RGBA, in), s.contents().width(), s.contents().height())) {
                int w = s.contents().width(), h = s.contents().height();
                if (img.getWidth() == w && img.getHeight() % h == 0) {
                    img.copyRect(atlas, 0, 0, s.getX(), s.getY(), w, h, false, false);   // 动画条：只取第一帧
                } else {
                    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                        atlas.setPixelRGBA(s.getX() + x, s.getY() + y, img.getPixelRGBA(x * img.getWidth() / w, y * img.getHeight() / h));
                    }
                }
                found++;
            } catch (Exception error) {
                LOGGER.warn("Atlas data {} unreadable: {}", file, error.toString());
            }
        }
        LOGGER.debug("Atlas data {}: {} of {} sprites", suffix, found, l.sprites.size());
        return atlas;
    }

    // ---- 布局 ----

    private static Layout layout() {
        if (layout != null && layout.generation == generation) return layout;
        TextureAtlas atlas = Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        List<TextureAtlasSprite> sprites = atlas.getTextures().values().stream()
                .filter(s -> !s.contents().name().equals(com.gaodynasty.gdynworld.internal.client.reload.HotSprites.PAGE)).toList();   // 空白页里的贴图各算各的
        if (sprites.isEmpty()) return null;
        int width = 0, height = 0, cell = 0;
        for (var s : sprites) {
            int w = s.contents().width(), h = s.contents().height();
            float du = s.getU1() - s.getU0(), dv = s.getV1() - s.getV0();
            if (width == 0 && du > 0) width = Math.round(w / du);
            if (height == 0 && dv > 0) height = Math.round(h / dv);
            cell = gcd(gcd(gcd(gcd(cell, s.getX()), s.getY()), w), h);
        }
        if (width <= 0 || height <= 0 || cell <= 0) return null;
        while (width / cell > MAX_GRID || height / cell > MAX_GRID) cell *= 2;   // 极小贴图很多时退化：小于一格的贴图可能取到邻格
        layout = new Layout(generation, width, height, cell, sprites);
        return layout;
    }

    private interface Cell { void at(int x, int y); }

    private static void fill(Layout l, TextureAtlasSprite s, Cell cell) {
        int x0 = s.getX() / l.cell, y0 = s.getY() / l.cell;
        int x1 = Math.max(x0 + 1, (s.getX() + s.contents().width()) / l.cell);
        int y1 = Math.max(y0 + 1, (s.getY() + s.contents().height()) / l.cell);
        int w = l.width / l.cell, h = l.height / l.cell;
        for (int y = y0; y < Math.min(y1, h); y++) for (int x = x0; x < Math.min(x1, w); x++) cell.at(x, y);
    }

    private static int upload(int texture, int internal, int format, int type, int w, int h, ByteBuffer buf) {
        int bound = glGetInteger(GL_TEXTURE_BINDING_2D);
        int unpack = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING), align = glGetInteger(GL_UNPACK_ALIGNMENT);
        int rowLength = glGetInteger(GL_UNPACK_ROW_LENGTH), skipRows = glGetInteger(GL_UNPACK_SKIP_ROWS), skipPixels = glGetInteger(GL_UNPACK_SKIP_PIXELS);
        if (texture == 0) texture = glGenTextures();
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
        glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
        glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
        glBindTexture(GL_TEXTURE_2D, texture);
        glTexImage2D(GL_TEXTURE_2D, 0, internal, w, h, 0, format, type, buf);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glPixelStorei(GL_UNPACK_ALIGNMENT, align);
        glPixelStorei(GL_UNPACK_ROW_LENGTH, rowLength);
        glPixelStorei(GL_UNPACK_SKIP_ROWS, skipRows);
        glPixelStorei(GL_UNPACK_SKIP_PIXELS, skipPixels);
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpack);
        glBindTexture(GL_TEXTURE_2D, bound);
        RenderSystem.bindTexture(bound);
        return texture;
    }

    private static int solid(int rgba) {
        ByteBuffer buf = MemoryUtil.memAlloc(4);
        try {
            buf.put(0, (byte) (rgba >>> 24)).put(1, (byte) (rgba >>> 16)).put(2, (byte) (rgba >>> 8)).put(3, (byte) rgba);
            return upload(0, GL_RGBA8, GL_RGBA, GL_UNSIGNED_BYTE, 1, 1, buf);
        } finally {
            MemoryUtil.memFree(buf);
        }
    }

    /** RGBA → NativeImage 的 ABGR。 */
    private static int abgr(int rgba) {
        return (rgba & 0xFF) << 24 | (rgba >>> 8 & 0xFF) << 16 | (rgba >>> 16 & 0xFF) << 8 | rgba >>> 24;
    }

    private static short unorm(float v) {
        return (short) Math.round(Math.clamp(v, 0f, 1f) * 65535f);
    }

    private static int gcd(int a, int b) {
        while (b != 0) {
            int t = a % b;
            a = b;
            b = t;
        }
        return Math.abs(a);
    }

    /** 显存估算。 */
    public static long bytes() {
        Layout l = layout;
        if (l == null) return 0;
        long grid = (long) (l.width / l.cell) * (l.height / l.cell);
        long total = (rects != 0 ? grid * 8 : 0) + (material != 0 ? grid : 0) + (frames != 0 ? grid * 8 : 0);
        for (Data d : data.values()) if (d.texture != 0) total += (long) l.width * l.height * 4 * 4 / 3;
        return total;
    }

    public static void clear() {
        for (SpriteRule r : spriteRules) r.closed = true;
        spriteRules = List.of();
        spriteKeys = List.of();
        release();
    }

    public static void purge(Predicate<Class<?>> stale) {
        for (SpriteRule r : spriteRules) if (ScriptOwner.stale(stale, r.owner)) r.close();
    }

    /** 没有地形通道时放掉所有旁路纹理。 */
    static void release() {
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.recordRenderCall(TerrainAtlas::release);
            return;
        }
        for (int t : new int[] {rects, material, emptyFloat, emptyUint, frames, emptyFrames}) if (t != 0) glDeleteTextures(t);
        rects = material = emptyFloat = emptyUint = frames = emptyFrames = 0;
        rectsGeneration = materialGeneration = framesGeneration = -1;
        for (Data d : data.values()) {
            if (d.texture != 0) glDeleteTextures(d.texture);
            if (d.fallback != 0) glDeleteTextures(d.fallback);
            if (d.pending != null) d.pending.thenAccept(NativeImage::close);
        }
        data.clear();
    }
}
