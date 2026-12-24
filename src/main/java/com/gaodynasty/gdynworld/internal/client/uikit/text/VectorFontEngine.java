package com.gaodynasty.gdynworld.internal.client.uikit.text;

import com.gaodynasty.gdynworld.internal.client.uikit.render.UiBatch;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FreeType;
import org.slf4j.Logger;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 用本机系统字体画清楚的字，字体只在本机读，不打包、不同步。找不到字体时用原版 {@link Font}。
 * <p>和原版画 TTF 一样用 FreeType。别换成 STB：它画微软雅黑时会写坏内存，整个游戏闪退。
 * <p>字按屏幕的真实像素在后台画好，拼进一张大图；还没画好时这一句先用原版字。数字一样宽，数值变化时不晃。
 */
public final class VectorFontEngine {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int ATLAS_SIZE = 2048;
    private static final ResourceLocation ATLAS_ID = ResourceLocation.fromNamespaceAndPath("gdynworld", "uikit_vector_font_atlas");
    private static final VectorFontEngine INSTANCE = new VectorFontEngine();

    public static VectorFontEngine get() { return INSTANCE; }

    private record GlyphKey(int codePoint, int pixelSize) {}

    /** {@code left} / {@code top}：字形左边、上边离笔尖和基线多少像素。 */
    private record Glyph(int u, int v, int w, int h, int left, int top) {}

    private record RasterJob(GlyphKey key, byte @Nullable [] alpha, int w, int h, int left, int top) {}

    /** FreeType 的一个字体对象只能一个线程用，渲染线程量宽度、后台画字各开一个。 */
    private static final class Face {
        final FT_Face face;
        /** 上伸加下伸占几个字号。 */
        final float lines, ascent;
        private int pixels = -1;

        Face(ByteBuffer font) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                var out = stack.mallocPointer(1);
                check(FreeType.FT_Init_FreeType(out));
                long library = out.get(0);
                check(FreeType.FT_New_Memory_Face(library, font, 0, out));
                face = FT_Face.create(out.get(0));
            }
            float em = face.units_per_EM();
            lines = (face.ascender() - face.descender()) / em;
            ascent = face.ascender() / em / lines;
        }

        /** 行高占 size 个像素时的字号。 */
        void size(int size) {
            int want = Math.max(6, Math.round(size / lines));
            if (want == pixels) return;
            check(FreeType.FT_Set_Pixel_Sizes(face, 0, want));
            pixels = want;
        }

        static void check(int error) {
            if (error != 0) throw new IllegalStateException("FreeType error " + error);
        }
    }

    private volatile boolean initialized;
    private volatile @Nullable Face measure;
    private Face raster;
    private volatile int epoch;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "gdynworld-uikit-font");
        t.setDaemon(true);
        return t;
    });

    private final Map<GlyphKey, Glyph> glyphs = new HashMap<>();
    /** 每个字的步进，像素；字体里没有的是 -1。只在渲染线程用。 */
    private final Map<GlyphKey, Float> advances = new HashMap<>();
    private final Set<GlyphKey> pending = ConcurrentHashMap.newKeySet();
    private final ConcurrentLinkedQueue<RasterJob> readyQueue = new ConcurrentLinkedQueue<>();

    private DynamicTexture atlasTex;
    private NativeImage atlasImage;
    private int packX = 2, packY = 2, rowH = 0;

    private VectorFontEngine() {}

    /** 第一次用时在后台读字体，不卡画面。 */
    public void ensureInit() {
        if (initialized) return;
        initialized = true;
        worker.submit(this::loadSystemFont);
    }

    private void loadSystemFont() {
        Path path = findLocalSystemFont();
        if (path == null) {
            LOGGER.info("[UIKit] No local CJK system font found; using vanilla Font fallback.");
            return;
        }
        try {
            byte[] bytes = Files.readAllBytes(path);
            ByteBuffer font = MemoryUtil.memAlloc(bytes.length);   // 字体对象一直指着它，不释放
            font.put(bytes).flip();
            raster = new Face(font);
            measure = new Face(font);
            epoch++;
            LOGGER.info("[UIKit] Loaded local vector font: {}", path.getFileName());
        } catch (Throwable t) {
            LOGGER.warn("[UIKit] Could not load vector font {}", path, t);
        }
    }

    private static Path findLocalSystemFont() {
        String[] candidates = {
                "C:\\Windows\\Fonts\\msyh.ttc",
                "C:\\Windows\\Fonts\\msyh.ttf",
                "C:\\Windows\\Fonts\\simhei.ttf",
                "C:\\Windows\\Fonts\\segoeui.ttf",
                "/System/Library/Fonts/PingFang.ttc",
                "/System/Library/Fonts/STHeiti Medium.ttc",
                "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
                "/usr/share/fonts/noto-cjk/NotoSansCJK-Regular.ttc",
                "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
        };
        for (String c : candidates) {
            Path p = Path.of(c);
            if (Files.isRegularFile(p)) return p;
        }
        return null;
    }

    /** 字体读好以后会变，之前量的宽度不算数了。 */
    public int epoch() {
        ensureInit();
        return epoch;
    }

    public boolean isAvailable() {
        ensureInit();
        return measure != null;
    }

    private static int pixels(int fontSize, float guiScale) {
        return Math.max(8, Math.round(TextLayout.snapFontSize(fontSize) * Math.max(1f, guiScale)));
    }

    /** 这个字的步进；字体里没有返回 -1。 */
    private float advance(Face face, int cp, int size) {
        if (cp >= '0' && cp <= '9') cp = '0';
        var key = new GlyphKey(cp, size);
        Float known = advances.get(key);
        if (known != null) return known;
        float v = -1f;
        if (FreeType.FT_Get_Char_Index(face.face, cp) != 0) {
            face.size(size);
            if (FreeType.FT_Load_Char(face.face, cp, FreeType.FT_LOAD_NO_HINTING) == 0) v = face.face.glyph().advance().x() / 64f;
        }
        if (advances.size() > 20_000) advances.clear();
        advances.put(key, v);
        return v;
    }

    /** 整句的宽度，像素；有字体里没有的字时返回 -1，整句用原版字。 */
    private float width(Face face, String text, int size) {
        float total = 0f;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            float a = advance(face, cp, size);
            if (a < 0f) return -1f;
            total += a;
        }
        return total;
    }

    /** 量一句字有多宽，界面单位。 */
    public float measureWidth(String text, int fontSize, float guiScale) {
        if (text == null || text.isEmpty()) return 0f;
        ensureInit();
        Face face = measure;
        float w = face == null ? -1f : width(face, text, pixels(fontSize, guiScale));
        if (w >= 0f) return w / Math.max(1f, guiScale);
        var mc = Minecraft.getInstance();   // 离线检查时没有
        Font f = mc == null ? null : mc.font;
        return f == null ? text.length() * (TextLayout.snapFontSize(fontSize) * 0.55f) : f.width(text) * vanillaScale(fontSize);
    }

    /** 原版字顶上时也按字号缩放，换过来时不跳。 */
    private static float vanillaScale(int fontSize) {
        return TextLayout.snapFontSize(fontSize) / 12f;
    }

    private static void drawVanilla(GuiGraphics g, String text, float x, float y, int fontSize, int argb) {
        Font f = Minecraft.getInstance().font;
        if (f == null) return;
        float s = vanillaScale(fontSize);
        g.pose().pushPose();
        g.pose().translate(x, y + 2f * s, 0f);
        g.pose().scale(s, s, 1f);
        g.drawString(f, text, 0, 0, argb, false);
        g.pose().popPose();
    }

    /** 画一句字，{@code y} 是这一行的上边。 */
    public void drawString(GuiGraphics g, String text, float x, float y, int fontSize, int argb, float guiScale) {
        if (text == null || text.isEmpty() || (argb >>> 24) <= 1) return;
        ensureInit();
        Face face = measure;
        int size = pixels(fontSize, guiScale);
        if (face == null || width(face, text, size) < 0f) {
            drawVanilla(g, text, x, y, fontSize, argb);
            return;
        }
        drainReadyUploads(g);
        boolean ready = atlasTex != null;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            var key = new GlyphKey(cp, size);
            if (cp > ' ' && !glyphs.containsKey(key)) {
                ready = false;
                enqueueRaster(key);
            }
        }
        if (!ready) {
            drawVanilla(g, text, x, y, fontSize, argb);
            return;
        }
        float unit = 1f / Math.max(1f, guiScale);
        // 笔尖和基线都对齐到真实像素，字才不糊
        float pen = Math.round(x / unit), base = Math.round(y / unit + face.ascent * size);
        var pose = g.pose().last().pose();
        UiBatch.textBegin(g);
        float left = pen;
        boolean any = false;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            Glyph gl = glyphs.get(new GlyphKey(cp, size));
            if (gl != null && gl.w > 0) {
                float x0 = (Math.round(pen) + gl.left) * unit, y0 = (base - gl.top) * unit;
                UiBatch.glyph(pose, x0, y0, x0 + gl.w * unit, y0 + gl.h * unit, gl.u / (float) ATLAS_SIZE, gl.v / (float) ATLAS_SIZE,
                        (gl.u + gl.w) / (float) ATLAS_SIZE, (gl.v + gl.h) / (float) ATLAS_SIZE, argb);
                any = true;
            }
            pen += advance(face, cp, size);
        }
        if (any) UiBatch.textDone(g, ATLAS_ID, (left - 2) * unit, (base - size * 1.2f) * unit, (pen + 2) * unit, (base + size * 0.4f) * unit);
    }

    private void enqueueRaster(GlyphKey key) {
        if (!pending.add(key)) return;
        worker.submit(() -> {
            byte[] alpha = null;
            int w = 0, h = 0, left = 0, top = 0;
            try {
                raster.size(key.pixelSize());
                if (FreeType.FT_Load_Char(raster.face, key.codePoint(), FreeType.FT_LOAD_RENDER | FreeType.FT_LOAD_NO_BITMAP | 1 << 16 /* FT_LOAD_TARGET_LIGHT */) == 0) {
                    var slot = raster.face.glyph();
                    var bitmap = slot.bitmap();
                    int pitch = bitmap.pitch();
                    ByteBuffer from = bitmap.buffer(Math.max(0, Math.abs(pitch) * bitmap.rows()));
                    if (from != null && pitch > 0 && bitmap.width() > 0) {
                        w = bitmap.width();
                        h = bitmap.rows();
                        left = slot.bitmap_left();
                        top = slot.bitmap_top();
                        alpha = new byte[w * h];
                        for (int row = 0; row < h; row++) from.get(row * pitch, alpha, row * w, w);
                    }
                }
            } catch (Throwable t) {
                LOGGER.warn("[UIKit] Could not draw glyph U+{}", Integer.toHexString(key.codePoint()), t);
            }
            readyQueue.add(new RasterJob(key, alpha, w, h, left, top));   // 画不出来的当空白，不反复试
        });
    }

    private void drainReadyUploads(GuiGraphics g) {
        if (readyQueue.isEmpty()) return;
        if (atlasImage == null) {
            atlasImage = new NativeImage(NativeImage.Format.RGBA, ATLAS_SIZE, ATLAS_SIZE, true);
            atlasTex = new DynamicTexture(atlasImage);
            Minecraft.getInstance().getTextureManager().register(ATLAS_ID, atlasTex);
        }
        int budget = 64;
        RasterJob job;
        while (budget-- > 0 && (job = readyQueue.poll()) != null) {
            pending.remove(job.key);
            if (job.alpha == null) {
                glyphs.put(job.key, new Glyph(0, 0, 0, 0, 0, 0));
                continue;
            }
            if (packX + job.w + 2 >= ATLAS_SIZE) {
                packX = 2;
                packY += rowH + 2;
                rowH = 0;
            }
            if (packY + job.h + 2 >= ATLAS_SIZE) {   // 满了从头来，攒着没画的字还指着旧位置
                g.flush();
                packX = packY = 2;
                rowH = 0;
                glyphs.clear();
            }
            for (int py = 0; py < job.h; py++) for (int px = 0; px < job.w; px++)
                atlasImage.setPixelRGBA(packX + px, packY + py, (job.alpha[py * job.w + px] & 0xFF) << 24 | 0xFFFFFF);
            atlasTex.bind();
            atlasImage.upload(0, packX, packY, packX, packY, job.w, job.h, false, false);
            glyphs.put(job.key, new Glyph(packX, packY, job.w, job.h, job.left, job.top));
            packX += job.w + 2;
            rowH = Math.max(rowH, job.h);
        }
    }
}
