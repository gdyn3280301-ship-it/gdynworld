package com.gaodynasty.gdynworld.internal.client.uikit.render;

import com.gaodynasty.gdynworld.api.render.InlineView;
import com.gaodynasty.gdynworld.api.ui.Curve;
import com.gaodynasty.gdynworld.api.ui.Gradient;
import com.gaodynasty.gdynworld.api.ui.Graph;
import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.api.ui.Theme;
import com.gaodynasty.gdynworld.internal.client.uikit.input.UiInput;
import com.gaodynasty.gdynworld.internal.client.uikit.text.Labels;
import com.gaodynasty.gdynworld.internal.client.uikit.text.TextEdit;
import com.gaodynasty.gdynworld.internal.client.uikit.text.TextLayout;
import com.gaodynasty.gdynworld.internal.client.uikit.text.VectorFontEngine;
import com.gaodynasty.gdynworld.internal.client.uikit.tree.UiNode;
import com.gaodynasty.gdynworld.internal.client.uikit.widgets.CodeHighlighter;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 第 5 批高级预览与编辑控件绘制器（物品、实体 3D 预览、颜色、曲线、渐变、代码高亮框、节点图与小地图）。
 */
public final class Batch5Painter {
    private Batch5Painter() {}

    public static void drawItem(GuiGraphics g, Font font, UiNode node, float x, float y) {
        if (node.itemStack instanceof ItemStack stack && !stack.isEmpty()) {
            int ix = Math.round(x + 2f);
            int iy = Math.round(y + 2f);
            g.renderItem(stack, ix, iy);
            g.renderItemDecorations(font, stack, ix, iy);
        }
    }

    public static void drawEntityPreview(GuiGraphics g, UiNode node, float x, float y, float w, float h, Theme theme) {
        Style bg = new Style().background(theme.color("--bg", 0xFF101114))
                .border(1f, theme.color("--line", 0x24FFFFFF)).radius(6f);
        UiBoxShader.drawBox(g, x, y, w, h, bg, 1f);
        if (!(node.previewEntity instanceof LivingEntity entity)) return;

        float yaw = node.previewYaw != null && node.previewYaw.peek() != null ? node.previewYaw.peek() : 25f;
        float pitch = node.previewPitch != null && node.previewPitch.peek() != null ? node.previewPitch.peek() : -10f;
        float zoom = node.previewZoom != null && node.previewZoom.peek() != null ? node.previewZoom.peek() : 1.0f;

        int ix = Math.round(x + 2), iy = Math.round(y + 2);
        int iw = Math.max(8, Math.round(w - 4)), ih = Math.max(8, Math.round(h - 4));
        float scale = Math.max(10f, Math.min(iw, ih) * 0.38f * zoom);

        Quaternionf pose = new Quaternionf()
                .rotateZ((float) Math.PI)
                .rotateX((float) Math.toRadians(pitch))
                .rotateY((float) Math.toRadians(yaw));
        Quaternionf cam = new Quaternionf().rotateX((float) Math.toRadians(-pitch * 0.5f));

        UiCanvas.clip(g, ix, iy, ix + iw, iy + ih);
        InventoryScreen.renderEntityInInventory(g, x + w * 0.5f, y + h * 0.82f, scale,
                new Vector3f(0f, 0f, 0f), pose, cam, entity);
        UiCanvas.unclip(g);
    }

    private static final float PAD = 6f, BAR = 9f;

    /** 色块、色相条、透明条各在哪：上边和高。 */
    private static float[] colorParts(UiNode n) {
        float sv = Math.max(30f, n.box.h - PAD * 2 - BAR * 2 - 28f);
        return new float[]{PAD, sv, PAD + sv + 5, BAR, PAD + sv + 10 + BAR, BAR};
    }

    /** 点在哪一块：0 色块，1 色相，2 透明度，-1 都不是。 */
    public static int colorPart(UiNode n, double x, double y) {
        float[] p = colorParts(n);
        for (int i = 0; i < 3; i++) if (y >= n.box.y + p[i * 2] - 2 && y <= n.box.y + p[i * 2] + p[i * 2 + 1] + 2) return i;
        return -1;
    }

    /** 灰色没有色相，拖到边上再拖回来时还用原来的。 */
    private static float keptHue;

    /** 拖到这里以后的颜色。 */
    public static int colorAt(UiNode n, double x, double y, int cur) {
        float[] p = colorParts(n), hsv = argbToHsv(cur);
        if (hsv[1] < 0.004f || hsv[2] < 0.004f) hsv[0] = keptHue;
        float t = Math.clamp((float) ((x - n.box.x - PAD) / Math.max(1f, n.box.w - PAD * 2)), 0f, 1f);
        int alpha = cur >>> 24;
        switch (n.activeDragIndex) {
            case 0 -> {
                hsv[1] = t;
                hsv[2] = Math.clamp(1f - (float) ((y - n.box.y - p[0]) / p[1]), 0f, 1f);
            }
            case 1 -> hsv[0] = Math.min(t, 0.999f);
            case 2 -> alpha = Math.round(t * 255);
            default -> {}
        }
        keptHue = hsv[0];
        return hsvToArgb(hsv[0], hsv[1], hsv[2], alpha);
    }

    /** 四个角各一个颜色的方块。 */
    private static void quad(GuiGraphics g, float x, float y, float w, float h, int tl, int tr, int br, int bl) {
        g.flush();
        var m = g.pose().last().pose();
        var b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        b.addVertex(m, x, y + h, 0).setColor(bl);
        b.addVertex(m, x + w, y + h, 0).setColor(br);
        b.addVertex(m, x + w, y, 0).setColor(tr);
        b.addVertex(m, x, y, 0).setColor(tl);
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(770, 771, 1, 771);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferUploader.drawWithShader(b.buildOrThrow());
        RenderSystem.defaultBlendFunc();
    }

    /** 透明的地方垫棋盘格。 */
    private static void checker(GuiGraphics g, float x, float y, float w, float h) {
        float s = h / 2;
        quad(g, x, y, w, h, 0xFF9A9A9A, 0xFF9A9A9A, 0xFF9A9A9A, 0xFF9A9A9A);
        for (int i = 0; i * s < w; i++) {
            float x0 = x + i * s, wide = Math.min(s, w - i * s);
            quad(g, x0, y + (i % 2) * s, wide, s, 0xFF6A6A6A, 0xFF6A6A6A, 0xFF6A6A6A, 0xFF6A6A6A);
        }
    }

    private static void knob(GuiGraphics g, float x, float y, float r, int fill) {
        UiBoxShader.drawBox(g, x - r, y - r, r * 2, r * 2, new Style().background(fill).border(1.6f, 0xFFFFFFFF).radius(r).shadow(0, 1, 3, 0x80000000), 1f);
    }

    public static void drawColorPicker(GuiGraphics g, UiNode node, float x, float y, float w, float h, Theme theme) {
        frame(g, x, y, w, h, theme);
        int argb = node.boundColor != null && node.boundColor.peek() != null ? node.boundColor.peek() : 0xFF6C9EF8;
        float[] hsv = argbToHsv(argb), p = colorParts(node);
        if (hsv[1] < 0.004f || hsv[2] < 0.004f) hsv[0] = keptHue;
        float ix = x + PAD, iw = Math.max(20f, w - PAD * 2);
        int pure = hsvToArgb(hsv[0], 1f, 1f, 255), solid = argb | 0xFF000000;
        quad(g, ix, y + p[0], iw, p[1], 0xFFFFFFFF, pure, pure, 0xFFFFFFFF);
        quad(g, ix, y + p[0], iw, p[1], 0, 0, 0xFF000000, 0xFF000000);
        for (int i = 0; i < 6; i++) quad(g, ix + iw * i / 6, y + p[2], iw / 6, BAR, hue(i), hue(i + 1), hue(i + 1), hue(i));
        checker(g, ix, y + p[4], iw, BAR);
        quad(g, ix, y + p[4], iw, BAR, argb & 0xFFFFFF, solid, solid, argb & 0xFFFFFF);
        knob(g, ix + hsv[1] * iw, y + p[0] + (1f - hsv[2]) * p[1], 4.5f, solid);
        knob(g, ix + Math.clamp(hsv[0] * iw, 3, iw - 3), y + p[2] + BAR / 2, 5f, pure);
        knob(g, ix + Math.clamp((argb >>> 24) / 255f * iw, 3, iw - 3), y + p[4] + BAR / 2, 5f, solid);
        float by = y + p[4] + BAR + 5;
        UiBoxShader.drawBox(g, ix, by, 20f, 12f, new Style().background(argb).border(1f, theme.color("--line", 0x24FFFFFF)).radius(3f), 1f);
        text(g, String.format("#%08X", argb), ix + 26, by - 1, theme.color("--text", 0xFFECEDEF));
    }

    private static int hue(int sixth) { return hsvToArgb(sixth / 6f, 1f, 1f, 255); }

    private static void frame(GuiGraphics g, float x, float y, float w, float h, Theme theme) {
        UiBoxShader.drawBox(g, x, y, w, h, new Style().background(theme.color("--bg", 0xFF101114)).border(1f, theme.color("--line", 0x24FFFFFF)).radius(6f), 1f);
    }

    private static void text(GuiGraphics g, String plain, float x, float y, int color) {
        VectorFontEngine.get().drawString(g, plain, x, y + 2, 11, color, UiCanvas.textScale());
    }

    private static int soft(Theme t, float strength) { return UiPainter.alpha(t.color("--text-muted", 0xFF9A9EA8), strength); }

    public static void drawCurveEditor(GuiGraphics g, UiNode node, float x, float y, float w, float h, Theme theme) {
        frame(g, x, y, w, h, theme);
        float pad = 8f, cw = Math.max(10f, w - pad * 2f), ch = Math.max(10f, h - pad * 2f), x0 = x + pad, y0 = y + pad;
        int accent = theme.color("--accent", 0xFF6C9EF8);
        var p = UiStroke.begin(g);
        for (int i = 0; i <= 4; i++) {
            float gx = x0 + cw * i / 4f, gy = y0 + ch * i / 4f;
            p.line(0.5f, soft(theme, 0.18f), gx, y0, gx, y0 + ch).line(0.5f, soft(theme, 0.18f), x0, gy, x0 + cw, gy);
        }
        p.draw();
        Curve curve = node.boundCurve != null && node.boundCurve.peek() != null ? node.boundCurve.peek() : Curve.linear();
        int n = Math.clamp((int) (cw / 3), 24, 160);
        float[] line = new float[(n + 1) * 2];
        for (int i = 0; i <= n; i++) {
            float t = i / (float) n;
            line[i * 2] = x0 + t * cw;
            line[i * 2 + 1] = y0 + (1f - Math.clamp(curve.evaluate(t), 0f, 1f)) * ch;
        }
        under(g, line, y0 + ch, UiPainter.alpha(accent, 0.28f));
        UiStroke.begin(g).line(1.6f, accent, line).draw();
        for (Curve.Point c : curve.points()) knob(g, x0 + c.t() * cw, y0 + (1f - Math.clamp(c.v(), 0f, 1f)) * ch, 3.6f, accent);
    }

    /** 线下面淡淡的一片。 */
    private static void under(GuiGraphics g, float[] line, float bottom, int color) {
        g.flush();
        var m = g.pose().last().pose();
        var b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i + 3 < line.length; i += 2) {
            b.addVertex(m, line[i], line[i + 1], 0).setColor(color);
            b.addVertex(m, line[i], bottom, 0).setColor(color & 0xFFFFFF);
            b.addVertex(m, line[i + 2], bottom, 0).setColor(color & 0xFFFFFF);
            b.addVertex(m, line[i + 2], line[i + 3], 0).setColor(color);
        }
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(770, 771, 1, 771);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferUploader.drawWithShader(b.buildOrThrow());
        RenderSystem.defaultBlendFunc();
    }

    public static void drawGradientEditor(GuiGraphics g, UiNode node, float x, float y, float w, float h, Theme theme) {
        frame(g, x, y, w, h, theme);
        Gradient grad = node.boundGradient != null && node.boundGradient.peek() != null ? node.boundGradient.peek() : Gradient.fire();
        float bw = Math.max(10f, w - PAD * 2), bh = Math.max(8f, h - 22f), ix = x + PAD, iy = y + PAD;
        checker(g, ix, iy, bw, bh);
        var stops = grad.stops();
        float last = 0;
        int color = grad.sample(0);
        for (Gradient.Stop s : stops) {
            if (s.t() > last) quad(g, ix + last * bw, iy, (s.t() - last) * bw, bh, color, s.argb(), s.argb(), color);
            last = s.t();
            color = s.argb();
        }
        if (last < 1) quad(g, ix + last * bw, iy, (1 - last) * bw, bh, color, color, color, color);
        for (Gradient.Stop s : stops) knob(g, ix + s.t() * bw, iy + bh + 6, 4.5f, s.argb() | 0xFF000000);
    }

    /** 代码框里的行号、上色的字、报错的波浪线。底、选中和光标在外面画。 */
    static void drawCode(GuiGraphics g, UiNode node, TextEdit e, float x, float y, float w, float h, Theme theme, float opacity) {
        VectorFontEngine font = VectorFontEngine.get();
        float scale = UiCanvas.scale(), dy = (e.line - e.size) / 2;
        int from = Math.max(0, (int) ((node.scrollY - e.top) / e.line)), to = Math.min(e.lines.size(), from + (int) (h / e.line) + 3);
        for (int i = from; i < to; i++) {
            String num = Integer.toString(i + 1);
            float top = y + e.top + i * e.line - node.scrollY;
            font.drawString(g, num, x + TextEdit.GUTTER - 5 - font.measureWidth(num, 11, scale), top + dy, 11, UiPainter.alpha(theme.color("--text-muted", 0xFF9A9EA8), opacity * 0.8f), scale);
        }
        UiCanvas.clip(g, x + TextEdit.GUTTER + 1, y + 1, x + w - 1, y + h - 1);
        boolean light = Theme.contrastRatio(theme.color("--bg", 0xFF101114), 0xFF000000) > 8;
        for (int i = from; i < to; i++) {
            var l = e.lines.get(i);
            String s = e.text.substring(l.from(), l.to());
            float top = y + e.top + i * e.line - node.scrollY, tx = x + e.left - node.scrollX;
            for (CodeHighlighter.Span sp : CodeHighlighter.tokenizeLine(s, node.codeLanguage)) {
                String tok = s.substring(sp.start(), sp.end());
                int c = CodeHighlighter.colorFor(sp.kind());
                if (light) c = UiAnimator.lerpArgb(c, 0xFF000000, 0.55f);
                font.drawString(g, tok, tx, top + dy, 11, UiPainter.alpha(c, opacity), scale);
                tx += font.measureWidth(tok, 11, scale);
            }
            if (node.codeDiagnostics == null) continue;
            for (CodeHighlighter.Diagnostic d : node.codeDiagnostics) {
                if (d.line() != i + 1) continue;
                float end = Math.max(tx, x + e.left + 20);
                int n = Math.max(2, (int) ((end - x - e.left) / 2));
                float[] wave = new float[n * 2];
                for (int k = 0; k < n; k++) {
                    wave[k * 2] = x + e.left - node.scrollX + k * 2;
                    wave[k * 2 + 1] = top + e.line - 1.5f + (k % 2 == 0 ? 0.9f : -0.9f);
                }
                UiStroke.begin(g).line(0.8f, theme.color("--bad", 0xFFE5686A), wave).draw();
                break;
            }
        }
        UiCanvas.unclip(g);
    }

    // ---- 节点图 ----

    public static void drawGraphView(GuiGraphics g, UiNode node, float x, float y, float w, float h, Theme theme, UiInput input) {
        frame(g, x, y, w, h, theme);
        Graph graph = node.graphModel;
        if (graph == null) return;
        String picked = node.graphSelectedId != null ? node.graphSelectedId.peek() : null;
        UiCanvas.clip(g, x + 1, y + 1, x + w - 1, y + h - 1);

        // 点阵：缩小时隔一个去掉一个，不糊成一片
        float step = 20f * graph.zoom;
        while (step < 12f) step *= 2;
        var dots = UiStroke.begin(g);
        float ox = ((graph.panX % step) + step) % step, oy = ((graph.panY % step) + step) % step;
        for (float gx = ox; gx < w; gx += step) for (float gy = oy; gy < h; gy += step) dots.dot(x + gx, y + gy, 0.55f, soft(theme, 0.28f));
        dots.draw();

        g.pose().pushPose();
        g.pose().translate(x + graph.panX, y + graph.panY, 0);
        g.pose().scale(graph.zoom, graph.zoom, 1);
        UiCanvas.zoom(graph.zoom);
        boolean fine = graph.zoom > 0.55f;   // 太小时不画看不清的字
        try {
            for (Graph.Group grp : graph.groups()) {
                int c = grp.color() & 0xFFFFFF;
                UiBoxShader.drawBox(g, grp.x(), grp.y(), grp.w(), grp.h(), new Style().background(c | 0x1C000000).border(1f, c | 0x60000000).radius(12f), 1f);
                InlineView.draw(Labels.line(grp.title(), 12, grp.w() - 20), g, grp.x() + 10, grp.y() + 5, UiAnimator.lerpArgb(c | 0xFF000000, theme.color("--text", 0xFFECEDEF), 0.35f));
            }
            var wires = UiStroke.begin(g);
            for (Graph.Edge e : graph.edges()) {
                Graph.Node a = graph.node(e.fromNode()), b = graph.node(e.toNode());
                if (a == null || b == null) continue;
                int i = index(a.outputs, e.fromPort()), j = index(b.inputs, e.toPort());
                int from = i < 0 ? a.headerColor : a.outputs.get(i).color(), to = j < 0 ? b.headerColor : b.inputs.get(j).color();
                boolean near = picked != null && (picked.equals(a.id) || picked.equals(b.id));
                float dim = picked == null || near ? 0.95f : 0.4f;
                if (graph.down) {
                    wires.elbow(near ? 2.4f : 1.6f, UiPainter.alpha(b.headerColor, dim), UiPainter.alpha(b.headerColor, dim), a.x + a.width / 2, a.y + a.height, b.x + b.width / 2, b.y);
                    continue;
                }
                wires.curve(near ? 2.4f : 1.8f, UiPainter.alpha(from, dim), UiPainter.alpha(to, dim), a.x + a.width, Graph.portY(a, Math.max(0, i)), b.x, Graph.portY(b, Math.max(0, j)));
            }
            var pull = input == null ? null : input.wire();
            if (pull != null && graph.node(pull.node().id) == pull.node()) {
                boolean in = pull.port().input();
                float px = pull.node().x + (in ? 0 : pull.node().width), py = Graph.portY(pull.node(), Math.max(0, index(in ? pull.node().inputs : pull.node().outputs, pull.port().id())));
                if (in) wires.curve(2f, pull.port().color(), pull.port().color(), pull.x(), pull.y(), px, py);
                else wires.curve(2f, pull.port().color(), pull.port().color(), px, py, pull.x(), pull.y());
                wires.dot(pull.x(), pull.y(), 3f, pull.port().color());
            }
            wires.draw();

            int text = theme.color("--text", 0xFFECEDEF), muted = theme.color("--text-muted", 0xFF9A9EA8);
            for (Graph.Node n : graph.nodes()) {
                if (UiCanvas.hidden(g, n.x - 20, n.y - 20, n.width + 40, n.height + 40)) continue;
                boolean on = n.id.equals(picked);
                int c = n.headerColor | 0xFF000000, surface = theme.color("--surface-raised", 0xFF1F2126);
                if (on) UiBoxShader.drawBox(g, n.x - 2.5f, n.y - 2.5f, n.width + 5, n.height + 5, new Style().border(1.8f, theme.color("--accent", 0xFF6C9EF8)).radius(11.5f), 1f);
                UiBoxShader.drawBox(g, n.x, n.y, n.width, n.height, new Style().background(surface).border(1f, theme.color("--line", 0x24FFFFFF)).radius(9f).shadow(0f, 4f, 14f, 0x59000000), 1f);
                // 标题这截从上往下淡掉一点自己的颜色
                var head = new Style().background(UiAnimator.lerpArgb(surface, c, 0.34f));
                head.backgroundEnd = UiAnimator.lerpArgb(surface, c, 0.10f);
                head.radius = new Style.Radii(8.2f, 8.2f, 0, 0);
                UiBoxShader.drawBox(g, n.x + 0.8f, n.y + 0.8f, n.width - 1.6f, 21f, head, 1f);
                if (graph.down) {
                    UiStroke.begin(g).dot(n.x + 11, n.y + 11, 3f, c).draw();
                    if (fine || graph.zoom > 0.4f) InlineView.draw(Labels.line(n.title, 12, n.width - 26), g, n.x + 19, n.y + 11 - TextLayout.lineHeight(12) / 2, text);
                    if (fine && !n.subtitle.isEmpty()) InlineView.draw(Labels.line(n.subtitle, 11, n.width - 26), g, n.x + 19, n.y + 24, muted);
                    if (n.folded > 0) {
                        var l = Labels.line("+" + n.folded, 11, 40);
                        float pw = l.width() + 12, px = n.x + (n.width - pw) / 2, py = n.y + n.height - 7;
                        UiBoxShader.drawBox(g, px, py, pw, 15, new Style().background(surface).border(1f, c).radius(7.5f), 1f);
                        InlineView.draw(l, g, px + 6, py + 7.5f - l.height() / 2, text);
                    }
                    continue;
                }
                float sub = fine && !n.subtitle.isEmpty() ? Math.min(Labels.width(n.subtitle, 11), n.width * 0.45f) : 0;
                UiStroke.begin(g).dot(n.x + 11, n.y + 11, 3f, c).draw();
                InlineView.draw(Labels.line(n.title, 12, n.width - 28 - (sub > 0 ? sub + 6 : 0)), g, n.x + 19, n.y + 11 - TextLayout.lineHeight(12) / 2, text);
                if (sub > 0) InlineView.draw(Labels.line(n.subtitle, 11, sub + 0.5f), g, n.x + n.width - 8 - sub, n.y + 11 - TextLayout.lineHeight(11) / 2, muted);
                float half = n.width / 2 - 12;
                for (int side = 0; side < 2; side++) {
                    var list = side == 0 ? n.inputs : n.outputs;
                    for (int i = 0; i < list.size(); i++) {
                        Graph.Port port = list.get(i);
                        float px = n.x + side * n.width, py = Graph.portY(n, i);
                        boolean used = linked(graph, n.id, port);
                        var p = UiStroke.begin(g).dot(px, py, 4.4f, surface);
                        if (used) p.dot(px, py, 3f, port.color() | 0xFF000000); else p.ring(px, py, 2.6f, 1.3f, port.color() | 0xFF000000);
                        p.draw();
                        if (!fine) continue;
                        var l = Labels.line(port.label(), 11, half);
                        InlineView.draw(l, g, side == 0 ? px + 9 : px - 9 - l.width(), py - l.height() / 2, muted);
                    }
                }
            }
        } finally {
            UiCanvas.zoom(1f);
            g.pose().popPose();
        }
        drawMinimap(g, graph, x, y, w, h, theme);
        UiCanvas.unclip(g);
    }

    private static int index(List<Graph.Port> list, String id) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).id().equals(id)) return i;
        return -1;
    }

    private static boolean linked(Graph g, String node, Graph.Port p) {
        for (Graph.Edge e : g.edges()) if (p.input() ? e.toNode().equals(node) && e.toPort().equals(p.id()) : e.fromNode().equals(node) && e.fromPort().equals(p.id())) return true;
        return false;
    }

    private static void drawMinimap(GuiGraphics g, Graph graph, float x, float y, float w, float h, Theme theme) {
        List<Graph.Node> nodes = graph.nodes();
        if (nodes.isEmpty() || w < 260f || h < 180f) return;
        // 现在看得见的这块也算进去，画到哪都知道自己在哪
        float vx = -graph.panX / graph.zoom, vy = -graph.panY / graph.zoom, vw = w / graph.zoom, vh = h / graph.zoom;
        float x0 = Float.MAX_VALUE, y0 = x0, x1 = -x0, y1 = -x0;
        for (Graph.Node n : nodes) {
            x0 = Math.min(x0, n.x);
            y0 = Math.min(y0, n.y);
            x1 = Math.max(x1, n.x + n.width);
            y1 = Math.max(y1, n.y + n.height);
        }
        if (vx <= x0 && vy <= y0 && vx + vw >= x1 && vy + vh >= y1) return;   // 全看得见就不用
        x0 = Math.min(x0, vx);
        y0 = Math.min(y0, vy);
        x1 = Math.max(x1, vx + vw);
        y1 = Math.max(y1, vy + vh);
        float mw = 84f, mh = 54f, mx = x + w - mw - 8f, my = y + h - mh - 8f, s = Math.min((mw - 8f) / (x1 - x0), (mh - 8f) / (y1 - y0));
        float bx = mx + (mw - (x1 - x0) * s) / 2, by = my + (mh - (y1 - y0) * s) / 2;
        UiBoxShader.drawBox(g, mx, my, mw, mh, new Style().background(UiPainter.alpha(theme.color("--surface", 0xFF17181C), 0.92f)).border(1f, theme.color("--line", 0x24FFFFFF)).radius(6f).shadow(0, 2, 8, 0x40000000), 1f);
        for (Graph.Node n : nodes) UiBoxShader.drawBox(g, bx + (n.x - x0) * s, by + (n.y - y0) * s, Math.max(3f, n.width * s), Math.max(2f, n.height * s), new Style().background(n.headerColor | 0xFF000000).radius(1f), 0.8f);
        UiBoxShader.drawBox(g, bx + (vx - x0) * s, by + (vy - y0) * s, vw * s, vh * s, new Style().border(0.8f, theme.color("--accent", 0xFF6C9EF8)).background(UiPainter.alpha(theme.color("--accent", 0xFF6C9EF8), 0.1f)).radius(2f), 1f);
    }

    public static float[] argbToHsv(int argb) {
        float r = ((argb >>> 16) & 0xFF) / 255f;
        float gr = ((argb >>> 8) & 0xFF) / 255f;
        float b = (argb & 0xFF) / 255f;
        float max = Math.max(r, Math.max(gr, b));
        float min = Math.min(r, Math.min(gr, b));
        float d = max - min;
        float h = 0f;
        if (d > 1e-5f) {
            if (max == r) h = ((gr - b) / d) % 6f;
            else if (max == gr) h = (b - r) / d + 2f;
            else h = (r - gr) / d + 4f;
            h /= 6f;
            if (h < 0f) h += 1f;
        }
        float s = max <= 1e-5f ? 0f : d / max;
        return new float[]{h, s, max};
    }

    public static int hsvToArgb(float h, float s, float v, int alpha) {
        float c = v * s;
        float x = c * (1f - Math.abs((h * 6f) % 2f - 1f));
        float m = v - c;
        float r = 0, g = 0, b = 0;
        float h6 = (h % 1f + 1f) % 1f * 6f;
        if (h6 < 1) { r = c; g = x; }
        else if (h6 < 2) { r = x; g = c; }
        else if (h6 < 3) { g = c; b = x; }
        else if (h6 < 4) { g = x; b = c; }
        else if (h6 < 5) { r = x; b = c; }
        else { r = c; b = x; }
        int ri = Math.clamp(Math.round((r + m) * 255f), 0, 255);
        int gi = Math.clamp(Math.round((g + m) * 255f), 0, 255);
        int bi = Math.clamp(Math.round((b + m) * 255f), 0, 255);
        return ((alpha & 0xFF) << 24) | (ri << 16) | (gi << 8) | bi;
    }

    public static void drawTimeline(GuiGraphics g, UiNode node, float x, float y, float w, float h, Theme theme) {
        frame(g, x, y, w, h, theme);
        float left = x + 72f, wide = Math.max(20f, w - 80f), total = Math.max(0.1f, node.timelineDuration);
        int text = theme.color("--text", 0xFFECEDEF), accent = theme.color("--accent", 0xFF6C9EF8);
        var p = UiStroke.begin(g);
        for (int i = 0; i <= 4; i++) p.line(0.5f, soft(theme, 0.25f), left + wide * i / 4f, y + 18f, left + wide * i / 4f, y + h - 4f);
        p.draw();
        for (int i = 0; i <= 4; i++) {
            String s = String.format(java.util.Locale.ROOT, "%.1fs", total * i / 4f);
            float at = left + wide * i / 4f, sw = Labels.width(s, 11);
            text(g, s, Math.clamp(at - sw / 2, left - 4, Math.max(left - 4, x + w - sw - 4)), y + 2, theme.color("--text-muted", 0xFF9A9EA8));
        }
        UiCanvas.clip(g, x + 1, y + 16, x + w - 1, y + h - 1);
        if (node.timelineTracks != null) for (int i = 0; i < node.timelineTracks.size(); i++) {
            var tr = node.timelineTracks.get(i);
            float ry = y + 20f + i * 20f;
            InlineView.draw(Labels.line(tr.label(), 11, 60), g, x + 7f, ry + 1, text);
            float from = Math.clamp(tr.delaySec(), 0f, total) / total * wide, len = Math.max(6f, Math.min(total - tr.delaySec(), tr.durationSec()) / total * wide);
            var bar = new Style().background(tr.color() | 0xFF000000).border(1f, 0x30FFFFFF).radius(4f);
            bar.backgroundEnd = UiAnimator.lerpArgb(tr.color() | 0xFF000000, 0xFF000000, 0.22f);
            UiBoxShader.drawBox(g, left + from, ry + 1f, len, 14f, bar, 0.95f);
        }
        UiCanvas.unclip(g);
        float head = node.timelinePlayhead != null && node.timelinePlayhead.peek() != null ? node.timelinePlayhead.peek() : 0f, px = left + Math.clamp(head, 0f, total) / total * wide;
        UiStroke.begin(g).line(1.2f, accent, px, y + 17f, px, y + h - 4f).dot(px, y + 17f, 3.4f, accent).draw();
    }
}
