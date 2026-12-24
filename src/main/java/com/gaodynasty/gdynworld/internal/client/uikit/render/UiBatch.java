package com.gaodynasty.gdynworld.internal.client.uikit.render;

import com.gaodynasty.gdynworld.api.ui.Style;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

/**
 * 自有界面攒着一起画：先所有的框，再线和图标，最后字。
 * 后来的东西要是会被已经攒着的、更晚画的那一类盖住，就先把攒着的画掉，看上去和一个一个画完全一样。
 * 只用在 {@link UiSurface} 给的画笔上：它的 flush 会先画这里的；别处的界面（原版的 HUD）照旧当场画。
 */
public final class UiBatch {
    private static final VertexFormatElement SHAPE = floats(), RADII = floats(), EDGE = floats(), MIX = floats(),
            COLORS = VertexFormatElement.register(VertexFormatElement.findNextId(), 0, VertexFormatElement.Type.UINT, VertexFormatElement.Usage.UV, 4);
    /** 一个框的全部参数都跟着顶点走，不同样子的框也能一次画。 */
    static final VertexFormat BOX = VertexFormat.builder().add("Position", VertexFormatElement.POSITION).add("BoxShape", SHAPE).add("BoxRadii", RADII)
            .add("BoxEdge", EDGE).add("BoxMix", MIX).add("BoxColors", COLORS).build();

    private static final Layer BOXES = new Layer(BOX, VertexFormat.Mode.QUADS), LINES = new Layer(DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.TRIANGLES),
            TEXT = new Layer(DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.QUADS);
    private static ResourceLocation font;
    private static int draws;

    private UiBatch() {}

    private static VertexFormatElement floats() {
        return VertexFormatElement.register(VertexFormatElement.findNextId(), 0, VertexFormatElement.Type.FLOAT, VertexFormatElement.Usage.GENERIC, 4);
    }

    /** 攒着的一类东西，和它们各占哪块地方。 */
    private static final class Layer {
        final VertexFormat format;
        final VertexFormat.Mode mode;
        final ByteBufferBuilder memory = new ByteBufferBuilder(1 << 16);
        int vertices, count;
        float[] areas = new float[256];

        Layer(VertexFormat format, VertexFormat.Mode mode) {
            this.format = format;
            this.mode = mode;
        }

        long room(int more) {
            vertices += more;
            return memory.reserve(more * format.getVertexSize());
        }

        void area(float x0, float y0, float x1, float y1) {
            if (count * 4 == areas.length) areas = java.util.Arrays.copyOf(areas, areas.length * 2);
            int i = count++ * 4;
            areas[i] = x0;
            areas[i + 1] = y0;
            areas[i + 2] = x1;
            areas[i + 3] = y1;
        }

        boolean over(float x0, float y0, float x1, float y1) {
            for (int i = 0; i < count * 4; i += 4) if (x0 < areas[i + 2] && x1 > areas[i] && y0 < areas[i + 3] && y1 > areas[i + 1]) return true;
            return false;
        }

        @Nullable MeshData take() {
            int n = vertices;
            vertices = count = 0;
            var bytes = memory.build();
            return bytes == null ? null : new MeshData(bytes, new MeshData.DrawState(format, n, mode.indexCount(n), mode, VertexFormat.IndexType.least(n)));
        }
    }

    /** 从开始画这个界面到现在提交了几次。 */
    static int draws() { return draws; }
    static void count() { draws = 0; }

    /** 这支画笔能不能攒。 */
    static boolean gathers(GuiGraphics g) { return g instanceof UiSurface.Graphics; }

    /** 把攒着的都画掉。 */
    static void flush() {
        if (BOXES.vertices + LINES.vertices + TEXT.vertices == 0) return;
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(770, 771, 1, 771);   // 单独的窗口要留着透明度
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        submit(BOXES, UiBoxShader::use);
        submit(LINES, () -> RenderSystem.setShader(GameRenderer::getPositionColorShader));
        submit(TEXT, () -> {
            RenderSystem.setShaderTexture(0, font);
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        });
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.defaultBlendFunc();
    }

    private static void submit(Layer l, Runnable setup) {
        if (l.vertices == 0) return;
        var mesh = l.take();
        if (mesh == null) return;
        setup.run();
        BufferUploader.drawWithShader(mesh);
        draws++;
    }

    private static final Vector3f A = new Vector3f(), B = new Vector3f();

    /** 四周多出 {@code pad} 是给阴影留的。 */
    static void box(GuiGraphics g, float x, float y, float w, float h, float pad, Style s, int fill, int fillEnd, int border, float borderWidth, float opacity, float glass, float scale) {
        Matrix4f m = g.pose().last().pose();
        m.transformPosition(x - pad, y - pad, 0, A);
        m.transformPosition(x + w + pad, y + h + pad, 0, B);
        if (gathers(g) && (LINES.over(A.x, A.y, B.x, B.y) || TEXT.over(A.x, A.y, B.x, B.y))) flush();
        var rad = s.effRadius();
        var sh = s.effShadow();
        long p = BOXES.room(4);
        for (int i = 0; i < 4; i++) {   // 左下、右下、右上、左上，着色器按顶点号认
            m.transformPosition(i == 0 || i == 3 ? x - pad : x + w + pad, i < 2 ? y + h + pad : y - pad, 0, A);
            p = put(p, A.x, A.y, A.z);
            p = put(p, w, h, pad, scale);
            p = put(p, rad.tl(), rad.tr(), rad.br(), rad.bl());
            p = put(p, borderWidth, sh.offsetX(), sh.offsetY(), sh.blur());
            p = put(p, opacity, Boolean.TRUE.equals(s.gradientHorizontal) ? 1f : 0f, glass, s.lens == null ? 0f : s.lens);
            MemoryUtil.memPutInt(p, fill);
            MemoryUtil.memPutInt(p + 4, fillEnd);
            MemoryUtil.memPutInt(p + 8, border);
            MemoryUtil.memPutInt(p + 12, sh.color());
            p += 16;
        }
    }

    private static long put(long p, float a, float b, float c) {
        MemoryUtil.memPutFloat(p, a);
        MemoryUtil.memPutFloat(p + 4, b);
        MemoryUtil.memPutFloat(p + 8, c);
        return p + 12;
    }

    private static long put(long p, float a, float b, float c, float d) {
        MemoryUtil.memPutFloat(put(p, a, b, c), d);
        return p + 16;
    }

    /** 一批三角形，{@code xyz} 每个顶点三个数，已经乘过姿态。 */
    static void lines(GuiGraphics g, float[] xyz, int[] argb, int n) {
        float x0 = Float.MAX_VALUE, y0 = x0, x1 = -x0, y1 = -x0;
        for (int i = 0; i < n * 3; i += 3) {
            x0 = Math.min(x0, xyz[i]);
            x1 = Math.max(x1, xyz[i]);
            y0 = Math.min(y0, xyz[i + 1]);
            y1 = Math.max(y1, xyz[i + 1]);
        }
        boolean gather = gathers(g);
        if (!gather) g.flush();
        else if (TEXT.over(x0, y0, x1, y1)) flush();
        long p = LINES.room(n);
        for (int i = 0; i < n; i++, p += 16) {
            put(p, xyz[i * 3], xyz[i * 3 + 1], xyz[i * 3 + 2]);
            MemoryUtil.memPutInt(p + 12, net.minecraft.util.FastColor.ABGR32.fromArgb32(argb[i]));
        }
        LINES.area(x0, y0, x1, y1);
        if (!gather) flush();
    }

    /** 一个字形。整句放完调 {@link #textDone}。 */
    public static void glyph(Matrix4f m, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int argb) {
        long p = TEXT.room(4);
        int c = net.minecraft.util.FastColor.ABGR32.fromArgb32(argb);
        for (int i = 0; i < 4; i++, p += 24) {
            m.transformPosition(i == 0 || i == 3 ? x0 : x1, i < 2 ? y1 : y0, 0, A);
            put(p, A.x, A.y, A.z);
            MemoryUtil.memPutFloat(p + 12, i == 0 || i == 3 ? u0 : u1);
            MemoryUtil.memPutFloat(p + 16, i < 2 ? v1 : v0);
            MemoryUtil.memPutInt(p + 20, c);
        }
    }

    public static void textBegin(GuiGraphics g) {
        if (!gathers(g)) g.flush();
    }

    /** 这句字占的地方，稍大一点没关系。 */
    public static void textDone(GuiGraphics g, ResourceLocation atlas, float x0, float y0, float x1, float y1) {
        font = atlas;
        Matrix4f m = g.pose().last().pose();
        float ax = Float.MAX_VALUE, ay = ax, bx = -ax, by = -ax;
        for (int i = 0; i < 4; i++) {
            m.transformPosition((i & 1) == 0 ? x0 : x1, i < 2 ? y0 : y1, 0, A);
            ax = Math.min(ax, A.x);
            bx = Math.max(bx, A.x);
            ay = Math.min(ay, A.y);
            by = Math.max(by, A.y);
        }
        TEXT.area(ax, ay, bx, by);
        if (!gathers(g)) flush();
    }
}
