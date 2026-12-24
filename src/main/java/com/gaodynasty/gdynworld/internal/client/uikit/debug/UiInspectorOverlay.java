package com.gaodynasty.gdynworld.internal.client.uikit.debug;

import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.api.ui.Theme;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiBoxShader;
import com.gaodynasty.gdynworld.internal.client.uikit.text.VectorFontEngine;
import com.gaodynasty.gdynworld.internal.client.uikit.tree.UiNode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/**
 * 内置界面检查器与性能小窗（{@code Ctrl+Shift+I} 开关）：
 * <ul>
 *   <li>高亮悬停节点的盒子、内边距与外边距；</li>
 *   <li>左下角显示节点类型、ID、类名、尺寸与计算样式；</li>
 *   <li>左上角显示实时性能指标（重建段数、布局节点数、绘制调用数、帧耗毫秒）。</li>
 * </ul>
 */
public final class UiInspectorOverlay {
    private boolean enabled = false;
    private int lastRebuilt;
    private int lastLaidOut;
    private int lastDrawCalls;
    private float lastFrameMs;

    public boolean isEnabled() { return enabled; }
    public void toggle() { enabled = !enabled; }
    public float frameMs() { return lastFrameMs; }

    public void recordFrame(int rebuilt, int laidOut, int drawCalls, float frameMs) {
        this.lastRebuilt = rebuilt;
        this.lastLaidOut = laidOut;
        this.lastDrawCalls = drawCalls;
        this.lastFrameMs = frameMs;
    }

    public void render(GuiGraphics g, UiNode hovered, Theme theme, int screenW, int screenH) {
        if (!enabled) return;
        float scale = (float) Minecraft.getInstance().getWindow().getGuiScale();
        VectorFontEngine font = VectorFontEngine.get();

        // 1. Perf strip at top-left
        String perf = String.format("UIKit | rebuild:%d  layout:%d  draws:%d  %.2fms  scale:%.0fx",
                lastRebuilt, lastLaidOut, lastDrawCalls, lastFrameMs, scale);
        float pw = font.measureWidth(perf, 11, scale) + 14f;
        Style perfBox = new Style().background(0xDD101114).border(1f, 0xFF6C9EF8).radius(4f);
        UiBoxShader.drawBox(g, 8f, 8f, pw, 20f, perfBox, 1f);
        font.drawString(g, perf, 15f, 12f, 11, 0xFFECEDEF, scale);

        if (hovered == null) return;

        // 2. Highlight hovered node box + padding
        Style s = hovered.computedStyle != null ? hovered.computedStyle : hovered.inlineStyle;
        Style.Edges pad = s.effPadding();
        Style.Edges mar = s.effMargin();

        // Margin outline (amber)
        if (mar.horizontal() > 0 || mar.vertical() > 0) {
            Style mBox = new Style().background(0x28E0B050).border(1f, 0x88E0B050);
            UiBoxShader.drawBox(g, hovered.box.x - mar.left(), hovered.box.y - mar.top(),
                    hovered.box.w + mar.horizontal(), hovered.box.h + mar.vertical(), mBox, 1f);
        }
        // Padding box (green)
        Style pBox = new Style().background(0x285FBF8A).border(1f, 0xCC6C9EF8);
        UiBoxShader.drawBox(g, hovered.box.x, hovered.box.y, hovered.box.w, hovered.box.h, pBox, 1f);
        // Content box (blue)
        Style cBox = new Style().background(0x286C9EF8);
        UiBoxShader.drawBox(g, hovered.box.x + pad.left(), hovered.box.y + pad.top(),
                Math.max(0f, hovered.box.w - pad.horizontal()),
                Math.max(0f, hovered.box.h - pad.vertical()), cBox, 1f);

        // 3. Node info card at bottom-left
        StringBuilder sel = new StringBuilder(hovered.type);
        if (hovered.id != null && !hovered.id.isEmpty()) sel.append('#').append(hovered.id);
        for (String c : hovered.classes) sel.append('.').append(c);
        String line1 = sel.toString();
        String line2 = String.format("pos:(%.1f, %.1f)  size:%.1f×%.1f  pad:%.0f/%.0f/%.0f/%.0f",
                hovered.box.x, hovered.box.y, hovered.box.w, hovered.box.h,
                pad.top(), pad.right(), pad.bottom(), pad.left());
        float cardW = Math.max(font.measureWidth(line1, 12, scale), font.measureWidth(line2, 11, scale)) + 16f;
        float cardH = 38f;
        float cy = screenH - cardH - 8f;
        Style card = new Style().background(0xEE17181C).border(1f, 0xFF6C9EF8).radius(6f);
        UiBoxShader.drawBox(g, 8f, cy, cardW, cardH, card, 1f);
        font.drawString(g, line1, 16f, cy + 6f, 12, 0xFF6C9EF8, scale);
        font.drawString(g, line2, 16f, cy + 22f, 11, 0xFFECEDEF, scale);
    }
}
