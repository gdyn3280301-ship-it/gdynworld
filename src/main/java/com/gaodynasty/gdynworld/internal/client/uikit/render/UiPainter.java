package com.gaodynasty.gdynworld.internal.client.uikit.render;

import com.gaodynasty.gdynworld.api.render.InlineLayout;
import com.gaodynasty.gdynworld.api.render.InlineView;
import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.api.ui.Theme;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.internal.client.uikit.input.UiInput;
import com.gaodynasty.gdynworld.internal.client.uikit.text.Labels;
import com.gaodynasty.gdynworld.internal.client.uikit.text.TextEdit;
import com.gaodynasty.gdynworld.internal.client.uikit.text.TextLayout;
import com.gaodynasty.gdynworld.internal.client.uikit.text.VectorFontEngine;
import com.gaodynasty.gdynworld.internal.client.uikit.tree.UiNode;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** 画整棵控件树：底、描边、阴影、字、控件自己的样子、滚动条，最后是下拉列表、提示和通知这些浮在上面的。 */
public final class UiPainter {
    public record ToastItem(String message, Ui.ToastKind kind, long bornMs, long expireMs, String action, @Nullable Runnable run) {}

    private record Shown(ToastItem toast, float x, float y, float w, float h) {}

    private final List<Shown> shownToasts = new java.util.ArrayList<>();

    /** 这里有没有通知条。 */
    public @Nullable ToastItem toastAt(double x, double y) {
        for (var t : shownToasts) if (x >= t.x && x <= t.x + t.w && y >= t.y && y <= t.y + t.h) return t.toast;
        return null;
    }

    private final UiAnimator animator = new UiAnimator();
    private UiNode dropdown;
    private GuiGraphics g;
    private Theme theme;
    private UiInput input;
    private float mx, my;
    private long now;
    /** 正在打字的光标，没有是 null。 */
    private float @Nullable [] caret;

    /** 这一帧提交了几次显卡绘制。 */
    public int drawCalls() { return UiBatch.draws(); }
    public UiAnimator animator() { return animator; }
    public float @Nullable [] caret() { return caret; }

    /** 浮在上面的小窗：菜单、提示、通知、命令面板。 */
    public static Style panel(Theme t, float radius, float shadow) {
        var s = new Style().background(t.color("--surface", 0xFF17181C)).border(1f, t.color("--line", 0x24FFFFFF)).radius(radius).shadow(0f, shadow / 3, shadow, 0x66000000);
        float glass = t.number("--glass", 0f);
        if (glass <= 0 && frost() > 0) return s.glass(1f - 0.5f * frost(), 0f);
        return glass > 0 ? s.glass(glass, t.number("--lens", 0f)) : s;
    }

    /** 玩家要浮层多透，0..1。玻璃主题自己有，不看这个。 */
    public static float frost() { return com.gaodynasty.gdynworld.internal.config.GdynClientConfig.uiFrost() / 100f; }

    /** 控件本体。 */
    public void paint(GuiGraphics g, UiNode root, Theme theme, UiInput input, float mouseX, float mouseY) {
        this.g = g;
        this.theme = theme;
        this.input = input;
        mx = mouseX;
        my = mouseY;
        now = Util.getMillis();
        UiBatch.count();
        dropdown = null;
        caret = null;
        if (animator.size() > 4000) animator.clear();
        node(root, 1f, 0f, 0f);
    }

    /** 浮层，{@code x0..y1} 是看得见的范围。 */
    public void overlay(List<ToastItem> toasts, float x0, float y0, float x1, float y1) {
        if (dropdown != null) popup(dropdown, y0, y1);
        UiNode over = input.hovered();
        if (over != null && dropdown == null) {
            String tip = !over.paintTip.isEmpty() ? over.paintTip : over.tooltip;
            if (over.inline != null) {
                float lx = mx + over.scrolledX() - over.box.x - over.inlineX, ly = my + over.scrolledY() - over.box.y - over.inlineY;
                String mark = InlineView.tip(over.inline, lx, ly);
                if (mark != null) tip = mark;
                else if (tip.isEmpty() && InlineView.hoverIcon(over.inline, g, Minecraft.getInstance().font, mx - lx, my - ly, Math.round(mx), Math.round(my))) return;
            }
            for (UiNode p = over.parent; tip.isEmpty() && p != null; p = p.parent) tip = p.tooltip;
            if (tip.isEmpty() && over.truncated) tip = over.text;
            if (over.itemStack instanceof net.minecraft.world.item.ItemStack stack && !stack.isEmpty() && tip.isEmpty()) g.renderTooltip(Minecraft.getInstance().font, stack, Math.round(mx), Math.round(my));
            else if (!tip.isEmpty()) tooltip(tip, x0, y0, x1, y1);
        }
        double[] auto = input.autoScroll();
        if (auto != null) {
            int c = theme.color("--text", 0xFFECEDEF);
            box((float) auto[0] - 9, (float) auto[1] - 11, 18, 22, panel(theme, 9, 6), 1f);
            UiIcons.draw(g, "chevron_up", (float) auto[0] - 6, (float) auto[1] - 11, 12, c);
            UiIcons.draw(g, "chevron_down", (float) auto[0] - 6, (float) auto[1] - 1, 12, c);
        }
        float y = y0 + 12f;
        shownToasts.clear();
        for (var t : toasts) {
            float in = UiAnimator.isReducedMotion() ? 1f : Math.min(1f, (now - t.bornMs) / 180f) * Math.min(1f, (t.expireMs - now) / 180f);
            if (in <= 0f) continue;
            int tint = switch (t.kind) {
                case GOOD -> theme.color("--good", 0xFF5FBF8A);
                case WARN -> theme.color("--warn", 0xFFE0B050);
                case BAD -> theme.color("--bad", 0xFFE5686A);
                default -> theme.color("--accent", 0xFF6C9EF8);
            };
            var text = Labels.block(t.message, 12, 240);
            float extra = t.action.isEmpty() ? 0 : Labels.width(t.action, 12) + 18;
            float w = text.width() + 38 + extra, h = Math.max(28f, text.height() + 12), x = x1 - w - 12 + (1 - UiAnimator.easeOutCubic(in)) * 24;
            box(x, y, w, h, panel(theme, 8, 14), in);
            UiIcons.draw(g, switch (t.kind) { case GOOD -> "check"; case WARN -> "warn"; case BAD -> "error"; default -> "info"; }, x + 8, y + (h - 14) / 2, 14, alpha(tint, in));
            InlineView.draw(text, g, x + 28, y + (h - text.height()) / 2, alpha(theme.color("--text", 0xFFECEDEF), in));
            if (extra > 0) {
                box(x + w - extra - 1, y + 6, 1, h - 12, new Style().background(theme.color("--line", 0x24FFFFFF)), in);
                var act = Labels.line(t.action, 12, 200);
                InlineView.draw(act, g, x + w - extra + 6, y + (h - act.height()) / 2, alpha(theme.color("--accent", 0xFF6C9EF8), in));
            }
            shownToasts.add(new Shown(t, x, y, w, h));
            y += h + 6;
        }
    }

    private void box(float x, float y, float w, float h, Style s, float opacity) {
        UiBoxShader.drawBox(g, x, y, w, h, s, opacity);
    }

    private void node(UiNode node, float parentOpacity, float offX, float offY) {
        Style s = node.computedStyle != null ? node.computedStyle : node.inlineStyle;
        if (s.effDisplay() == Style.Display.NONE) return;
        float opacity = parentOpacity * s.effOpacity() * (node.enabled ? 1f : 0.5f);
        if (opacity <= 0.002f) return;
        float x = node.box.x - offX, y = node.box.y - offY, w = node.box.w, h = node.box.h;
        if (node.enterX != 0 || node.enterY != 0) {
            if (node.enterAt == 0) node.enterAt = now;
            float left = UiAnimator.isReducedMotion() ? 0f : 1f - UiAnimator.easeOutCubic(Math.min(1f, (now - node.enterAt) / 200f));
            offX -= node.enterX * left;
            offY -= node.enterY * left;
            x = node.box.x - offX;
            y = node.box.y - offY;
        }
        boolean clip = s.effOverflow() != Style.Overflow.VISIBLE;
        if ((node.children.isEmpty() || clip) && UiCanvas.hidden(g, x - 30, y - 30, w + 60, h + 60)) return;

        Style shown = s;
        if (s.transitionMs != null && s.transitionMs > 0 && s.background != null) {
            int bg = animator.animateColor("bg:" + System.identityHashCode(node), s.background, s.transitionMs, now);
            if (bg != s.background) {
                shown = s.copy();
                shown.background = bg;
            }
        }
        switch (node.type) {
            case "toggle", "checkbox", "radio", "slider", "progress", "icon", "divider" -> {}
            case "skeleton" -> box(x, y, w, h, shown, opacity * (0.65f + 0.35f * (float) Math.sin(now / 360.0)));
            default -> box(x, y, w, h, shown, opacity);
        }
        if (node.focused && node.ring && !node.type.equals("graph-view") && !TextEdit.edits(node) && !node.type.equals("button"))
            box(x - 1.5f, y - 1.5f, w + 3f, h + 3f, new Style().border(1f, alpha(theme.color("--accent", 0xFF6C9EF8), 0.7f)).radius((s.radius != null ? s.radius.tl() : 4f) + 1.5f), opacity);

        int text = alpha(s.color != null ? s.color : theme.color("--text", 0xFFECEDEF), opacity);
        int muted = alpha(theme.color("--text-muted", 0xFF9A9EA8), opacity), accent = alpha(theme.color("--accent", 0xFF6C9EF8), opacity);
        int size = s.effFontSize();
        var pad = s.effPadding();
        switch (node.type) {
            case "window", "dialog" -> {
                boolean own = input.framed(node);
                if (!node.text.isEmpty()) InlineView.draw(Labels.line(node.text, TextLayout.SIZE_LG, w - (own ? 80 : 48)), g, x + pad.left(), y + 9, text);
                for (int i = 0; own && i < 2; i++) {   // 右上角：铺满、关闭
                    float bx = x + w - UiInput.BUTTON * (i + 1) - 6, by = y + 6, b = UiInput.BUTTON;
                    boolean over = input.hovered() == node && mx >= bx && mx < bx + b && my >= by && my < by + b;
                    if (over) box(bx, by, b, b, new Style().background(i == 0 ? theme.color("--bad", 0xFFE5686A) : theme.color("--surface-raised", 0xFF1F2126)).radius(6f), opacity);
                    UiIcons.draw(g, i == 0 ? "close" : node.before != null ? "collapse" : "expand", bx + (b - 14) / 2, by + (b - 14) / 2, 14, over && i == 0 ? alpha(0xFFFFFFFF, opacity) : over ? text : muted);
                }
            }
            case "text" -> {
                float room = Math.max(1f, w - pad.horizontal());
                var l = node.richComponent instanceof Component c ? Labels.rich(c, size, room) : Boolean.TRUE.equals(s.ellipsis) ? Labels.line(node.text, size, room) : Labels.block(node.text, size, room);
                label(node, l, x + pad.left(), y + pad.top(), offX, offY, text);
            }
            case "button", "badge" -> {
                boolean icon = !node.iconName.isEmpty();
                if (icon && node.text.isEmpty()) UiIcons.draw(g, node.iconName, x + (w - 16f) / 2, y + (h - 16f) / 2, 16f, text);
                else {
                    var l = Labels.line(node.text, size, Math.max(1f, w - Math.min(pad.horizontal(), 8f) - (icon ? 18 : 0)));
                    float left = x + (w - l.width() - (icon ? 18 : 0)) / 2;
                    if (icon) UiIcons.draw(g, node.iconName, left, y + (h - 14f) / 2, 14f, text);
                    label(node, l, left + (icon ? 18 : 0), y + (h - l.height()) / 2, offX, offY, text);
                }
            }
            case "icon" -> UiIcons.draw(g, node.iconName, x, y, Math.min(w, h), text);
            case "image" -> image(node.imageTex, x, y, w, h);
            case "divider" -> {
                // 不到一个像素宽的线对不齐会时有时无
                float px = 1f / UiCanvas.scale(), at = Math.round(y / px) * px;
                box(x, at, w, Math.max(px, Math.round(h / px) * px), shown, opacity);
            }
            case "textfield", "numberfield", "textarea" -> field(node, x, y, w, h, s, opacity, offX, offY);
            case "code-editor" -> code(node, x, y, w, h, opacity);
            case "toggle" -> toggle(node, x, y, w, h, opacity);
            case "checkbox", "radio" -> choice(node, x, y, h, size, text, opacity, offX, offY, w);
            case "slider" -> slider(node, x, y, w, h, opacity);
            case "dropdown" -> {
                label(node, Labels.line(node.dropdownOpen && !node.filter.isEmpty() ? com.gaodynasty.gdynworld.api.render.InlineText.escape(node.filter) + "▏" : node.text, size, Math.max(1f, w - pad.left() - 24f)), x + pad.left(), y + (h - TextLayout.lineHeight(size)) / 2, offX, offY, text);
                UiIcons.draw(g, "chevron_down", x + w - 20f, y + (h - 14f) / 2, 14f, muted);
                if (node.dropdownOpen) dropdown = node;
            }
            case "segmented" -> segments(node, x, y, w, h, size, text, muted, opacity);
            case "tabs" -> tabs(node, x, y, w, h, size, text, muted, accent);
            case "collapsible" -> {
                UiIcons.draw(g, node.checked ? "chevron_down" : "chevron_right", x + 2f, y + 5f, 14f, muted);
                label(node, Labels.line(node.text, size, w - 24f), x + 20f, y + 12 - TextLayout.lineHeight(size) / 2, offX, offY, text);
            }
            case "progress" -> progress(node, x, y, w, h, opacity);
            case "item" -> Batch5Painter.drawItem(g, Minecraft.getInstance().font, node, x, y);
            case "entity-preview" -> Batch5Painter.drawEntityPreview(g, node, x, y, w, h, theme);
            case "colorpicker" -> Batch5Painter.drawColorPicker(g, node, x, y, w, h, theme);
            case "curve-editor" -> Batch5Painter.drawCurveEditor(g, node, x, y, w, h, theme);
            case "gradient-editor" -> Batch5Painter.drawGradientEditor(g, node, x, y, w, h, theme);
            case "graph-view" -> Batch5Painter.drawGraphView(g, node, x, y, w, h, theme, input);
            case "timeline" -> Batch5Painter.drawTimeline(g, node, x, y, w, h, theme);
            case "canvas" -> {
                if (node.paint != null) {
                    g.pose().pushPose();
                    g.pose().translate(x, y, 0);
                    boolean over = input.hovered() == node || node.pressed;
                    var p = new com.gaodynasty.gdynworld.api.ui.Paint(g, theme, w, h, over ? mx - x : Float.NaN, over ? my - y : Float.NaN, now % 10_000_000L / 1000f, opacity, node.pressed, node.focused);
                    node.paint.accept(p);
                    p.flush();
                    node.paintTip = p.tip();
                    g.pose().popPose();
                }
            }
            default -> {}
        }

        if (!node.errorText.isEmpty()) {   // 光变红不够，要有图标和字
            int bad = alpha(theme.color("--bad", 0xFFE5686A), opacity);
            UiIcons.draw(g, "error", x, y + h + 2.5f, 11f, bad);
            InlineView.draw(Labels.line(node.errorText, 11, w - 15), g, x + 14f, y + h + 1f, bad);
        }
        if ("collapsible".equals(node.type) && !node.checked) return;
        if (!node.children.isEmpty()) {
            boolean scroll = s.effOverflow() == Style.Overflow.SCROLL;
            if (clip) UiCanvas.clip(g, x, y, x + w, y + h);
            for (UiNode c : node.children) node(c, opacity, offX + (scroll ? node.scrollX : 0f), offY + (scroll ? node.scrollY : 0f));
            if (clip) UiCanvas.unclip(g);
        }
        if (s.effOverflow() == Style.Overflow.SCROLL && node.maxScrollY() > 0f && h > 24f) {
            float[] t = UiInput.thumb(node);
            boolean near = input.scrolling() == node || mx >= x + w - 9f && mx <= x + w && my >= y && my <= y + h;
            float wide = animator.animateFloat("bar:" + System.identityHashCode(node), near ? 6f : 3f, UiAnimator.DURATION_HOVER, now);
            box(x + w - 1.5f - wide, t[0] - offY, wide, t[1], new Style().background(theme.color("--text-muted", 0xFF9A9EA8)).radius(wide / 2), opacity * (near ? 0.8f : 0.45f));
        }
    }

    /** 画一段字，记下在哪，点标记和看提示时用。 */
    private void label(UiNode node, InlineLayout l, float x, float y, float offX, float offY, int color) {
        node.inline = l.runs().size() == 1 && l.bands().isEmpty() && l.runs().getFirst().icon() == null ? null : l;
        node.inlineX = x + offX - node.box.x;
        node.inlineY = y + offY - node.box.y;
        node.truncated = l.cut();
        boolean over = input.hovered() == node;
        InlineView.draw(l, g, x, y, color, over ? mx : Float.NaN, over ? my : Float.NaN);
    }

    private void image(String texId, float x, float y, float w, float h) {
        ResourceLocation id = texId.isEmpty() ? null : ResourceLocation.tryParse(texId);
        if (id == null || w <= 0f || h <= 0f) return;
        g.flush();   // 原版贴图是当场画的
        g.blit(id, Math.round(x), Math.round(y), 0, 0, Math.round(w), Math.round(h), Math.round(w), Math.round(h));
    }

    private void selection(TextEdit e, UiNode node, float x, float y, float opacity) {
        int a = Math.min(node.caretPos, node.selectionStart), b = Math.min(e.text.length(), Math.max(node.caretPos, node.selectionStart));
        if (!node.focused || a >= b) return;
        int c = alpha(theme.color("--accent", 0xFF6C9EF8), 0.35f * opacity);
        for (int i = e.row(a); i <= e.row(b); i++) {
            var l = e.lines.get(i);
            float from = a <= l.from() ? 0 : e.x(a), to = b > l.to() || i < e.row(b) ? e.x(l.to()) + (i < e.row(b) ? 4 : 0) : e.x(b);
            float left = x + e.left - node.scrollX, top = y + e.top + i * e.line - node.scrollY;
            if (top > y + node.box.h || top + e.line < y) continue;
            box(left + from, top, to - from, e.line, new Style().background(c).radius(2f), 1f);
        }
    }

    private void caret(TextEdit e, UiNode node, float x, float y, float opacity) {
        if (!node.focused || !TextEdit.edits(node) || node.type.equals("numberfield") && node.numberDraft == null) return;
        int at = Math.min(node.caretPos, e.text.length());
        float cx = x + e.left + e.x(at) - node.scrollX, cy = y + e.top + e.row(at) * e.line - node.scrollY;
        caret = new float[]{cx, cy, e.line};
        if ((now / 500L) % 2L == 0L) box(cx - 0.5f, cy + 1, 1.2f, e.line - 2, new Style().background(theme.color("--accent", 0xFF6C9EF8)), opacity);
    }

    private void field(UiNode node, float x, float y, float w, float h, Style s, float opacity, float offX, float offY) {
        var e = TextEdit.of(node);
        UiCanvas.clip(g, x + 2, y + 1, x + w - 2, y + h - 1);
        selection(e, node, x, y, opacity);
        float dy = (e.line - TextLayout.snapFontSize(e.size)) / 2;
        if (e.text.isEmpty()) {
            if (!node.placeholder.isEmpty()) InlineView.draw(Labels.line(node.placeholder, e.size, e.width), g, x + e.left, y + e.top, alpha(theme.color("--text-muted", 0xFF9A9EA8), opacity));
        } else {
            int c = alpha(s.color != null ? s.color : theme.color("--text", 0xFFECEDEF), opacity);
            for (int i = 0; i < e.lines.size(); i++) {
                float top = y + e.top + i * e.line - node.scrollY;
                if (top + e.line < y || top > y + h) continue;
                var l = e.lines.get(i);
                VectorFontEngine.get().drawString(g, e.text.substring(l.from(), l.to()), x + e.left - node.scrollX, top + dy, e.size, c, UiCanvas.scale());
            }
        }
        caret(e, node, x, y, opacity);
        UiCanvas.unclip(g);
    }

    private void code(UiNode node, float x, float y, float w, float h, float opacity) {
        var e = TextEdit.of(node);
        UiCanvas.clip(g, x + 1, y + 1, x + w - 1, y + h - 1);
        box(x + 1, y + 1, TextEdit.GUTTER, h - 2, new Style().background(theme.color("--surface", 0xFF17181C)).radius(5f), opacity * 0.7f);
        UiCanvas.clip(g, x + TextEdit.GUTTER + 1, y + 1, x + w - 1, y + h - 1);
        if (node.focused && node.caretPos == node.selectionStart)
            box(x + TextEdit.GUTTER + 1, y + e.top + e.row(node.caretPos) * e.line - node.scrollY, w, e.line, new Style().background(theme.color("--surface-raised", 0xFF1F2126)), opacity * 0.6f);
        selection(e, node, x, y, opacity);
        UiCanvas.unclip(g);
        Batch5Painter.drawCode(g, node, e, x, y, w, h, theme, opacity);
        UiCanvas.clip(g, x + TextEdit.GUTTER + 1, y + 1, x + w - 1, y + h - 1);
        caret(e, node, x, y, opacity);
        UiCanvas.unclip(g);
        UiCanvas.unclip(g);
    }

    private void toggle(UiNode node, float x, float y, float w, float h, float opacity) {
        float t = animator.animateFloat("tog:" + System.identityHashCode(node), node.checked ? 1f : 0f, UiAnimator.DURATION_EXPAND, now);
        box(x, y, w, h, new Style().background(UiAnimator.lerpArgb(theme.color("--surface-hover", 0xFF2A2D34), theme.color("--accent", 0xFF6C9EF8), t)).border(1f, theme.color("--line", 0x24FFFFFF)).radius(h / 2), opacity);
        float knob = h - 4f;
        box(x + 2f + (w - knob - 4f) * t, y + 2f, knob, knob, new Style().background(0xFFFFFFFF).radius(knob / 2).shadow(0, 1, 3, 0x50000000), opacity);
    }

    private void choice(UiNode node, float x, float y, float h, int size, int text, float opacity, float offX, float offY, float w) {
        boolean radio = node.type.equals("radio");
        float s = 14f, top = y + (h - s) / 2;
        float t = animator.animateFloat("chk:" + System.identityHashCode(node), node.checked ? 1f : 0f, UiAnimator.DURATION_HOVER, now);
        int edge = UiAnimator.lerpArgb(alpha(theme.color("--text-muted", 0xFF9A9EA8), node.hovered ? 0.9f : 0.55f), theme.color("--accent", 0xFF6C9EF8), t);
        box(x, top, s, s, new Style().background(UiAnimator.lerpArgb(theme.color("--bg", 0xFF101114), theme.color("--accent", 0xFF6C9EF8), t)).border(1f, edge).radius(radio ? s / 2 : 4f), opacity);
        int on = alpha(theme.color("--on-accent", 0xFF0B1220), opacity * t);
        if (radio) UiStroke.begin(g).dot(x + s / 2, top + s / 2, 2.8f, on).draw();
        else UiIcons.draw(g, "check", x, top, s, on);
        if (!node.text.isEmpty()) label(node, Labels.line(node.text, size, Math.max(1f, w - s - 6f)), x + s + 6f, y + (h - TextLayout.lineHeight(size)) / 2, offX, offY, text);
    }

    private void slider(UiNode node, float x, float y, float w, float h, float opacity) {
        float part = (float) Math.clamp(node.progressVal, 0.0, 1.0), ty = y + h / 2 - 2f, knob = 12f, kx = x + part * (w - knob);
        box(x, ty, w, 4f, new Style().background(theme.color("--surface-hover", 0xFF2A2D34)).radius(2f), opacity);
        box(x, ty, kx - x + knob / 2, 4f, new Style().background(theme.color("--accent", 0xFF6C9EF8)).radius(2f), opacity);
        float grow = animator.animateFloat("knob:" + System.identityHashCode(node), node.pressed ? 1.5f : node.hovered ? 0.8f : 0f, UiAnimator.DURATION_HOVER, now);
        box(kx - grow, y + (h - knob) / 2 - grow, knob + grow * 2, knob + grow * 2, new Style().background(0xFFFFFFFF).radius(knob / 2 + grow).shadow(0, 1, 4, 0x60000000), opacity);
    }

    private void segments(UiNode node, float x, float y, float w, float h, int size, int text, int muted, float opacity) {
        if (node.optionLabels == null || node.optionLabels.isEmpty()) return;
        int n = node.optionLabels.size();
        float each = w / n;
        if (node.selectedIndex >= 0) {
            float at = animator.animateFloat("seg:" + System.identityHashCode(node), node.selectedIndex, UiAnimator.DURATION_EXPAND, now);
            box(x + at * each + 2, y + 2, each - 4, h - 4, new Style().background(theme.color("--surface-hover", 0xFF2A2D34)).border(1f, theme.color("--line", 0x24FFFFFF)).radius(Math.max(2f, (node.computedStyle == null || node.computedStyle.radius == null ? 4f : node.computedStyle.radius.tl()) - 1.5f)).shadow(0, 1, 3, 0x40000000), opacity);
        }
        for (int i = 0; i < n; i++) {
            var l = Labels.line(node.optionLabels.get(i), size, each - 8);
            InlineView.draw(l, g, x + i * each + (each - l.width()) / 2, y + (h - l.height()) / 2, i == node.selectedIndex ? text : muted);
        }
    }

    private void tabs(UiNode node, float x, float y, float w, float h, int size, int text, int muted, int accent) {
        if (node.optionLabels == null || node.optionLabels.isEmpty()) return;
        int n = node.optionLabels.size(), full = theme.color("--text", 0xFFECEDEF);
        float each = w / n;
        for (int i = 0; i < n; i++) {
            var l = Labels.line(node.optionLabels.get(i), size, each - 8);
            boolean over = node.hovered && mx >= x + i * each && mx < x + (i + 1) * each;
            InlineView.draw(l, g, x + i * each + (each - l.width()) / 2, y + (h - l.height()) / 2 - 1, i == node.selectedIndex || over ? full : muted);
        }
        if (node.selectedIndex < 0) return;
        float at = animator.animateFloat("tab:" + System.identityHashCode(node), node.selectedIndex, UiAnimator.DURATION_EXPAND, now);
        float bar = Math.min(each - 12, 36);
        box(x + at * each + (each - bar) / 2, y + h - 2.5f, bar, 2f, new Style().background(accent).radius(1f), 1f);
    }

    private void progress(UiNode node, float x, float y, float w, float h, float opacity) {
        box(x, y, w, h, new Style().background(theme.color("--surface-hover", 0xFF2A2D34)).radius(h / 2), opacity);
        var fill = new Style().background(theme.color("--accent", 0xFF6C9EF8)).radius(h / 2);
        if (node.progressVal < 0.0) {
            float t = now % 1400L / 1400f, from = Math.max(0f, t * 1.4f - 0.4f), to = Math.min(1f, t * 1.4f);
            box(x + w * from, y, w * (to - from), h, fill, opacity);
        } else if (node.progressVal > 0) box(x, y, Math.max(h, w * (float) Math.min(1.0, node.progressVal)), h, fill, opacity);
    }

    private void popup(UiNode drop, float top, float bottom) {
        if (drop.optionLabels == null || drop.optionLabels.isEmpty()) return;
        float wide = 0;
        for (String s : drop.optionLabels) wide = Math.max(wide, Labels.width(s, 12));
        drop.popupW = wide + 34;
        var p = UiInput.popup(drop, top, bottom);
        box(p.x(), p.y(), p.w(), p.h(), panel(theme, 7, 18), 1f);
        var shown = UiInput.shown(drop);
        int over = p.at(mx, my), n = shown.size();
        if (n == 0) InlineView.draw(Labels.line(net.minecraft.client.resources.language.I18n.get("ui.gdynworld.widget.nothing"), 11, p.w() - 12), g, p.x() + 8, p.y() + 6, theme.color("--text-muted", 0xFF9A9EA8));
        for (int i = p.top(); i < Math.min(n, p.top() + p.rows()); i++) {
            float y = p.y() + 2 + (i - p.top()) * UiInput.ROW;
            if (i == over) box(p.x() + 3, y + 1, p.w() - 6, UiInput.ROW - 2, new Style().background(theme.color("--surface-hover", 0xFF2A2D34)).radius(5f), 1f);
            if (shown.get(i) == drop.selectedIndex) UiIcons.draw(g, "check", p.x() + 5, y + 5, 12, theme.color("--accent", 0xFF6C9EF8));
            var l = Labels.line(drop.optionLabels.get(shown.get(i)), 12, p.w() - 28);
            InlineView.draw(l, g, p.x() + 20, y + (UiInput.ROW - l.height()) / 2, theme.color("--text", 0xFFECEDEF));
        }
        if (p.rows() < n) {
            float track = p.h() - 6, h = Math.max(12, track * p.rows() / n);
            box(p.x() + p.w() - 4, p.y() + 3 + (track - h) * p.top() / (n - p.rows()), 2, h, new Style().background(theme.color("--text-muted", 0xFF9A9EA8)).radius(1), 0.6f);
        }
    }

    private void tooltip(String tip, float x0, float y0, float x1, float y1) {
        var l = Labels.block(tip, 11, 220);
        float w = l.width() + 14, h = l.height() + 8;
        float x = Math.max(x0 + 4, Math.min(x1 - w - 4, mx + 11)), y = my + 14 + h > y1 ? my - h - 6 : my + 14;
        box(x, y, w, h, panel(theme, 5, 12), 1f);
        InlineView.draw(l, g, x + 7, y + 4, theme.color("--text", 0xFFECEDEF));
    }

    static int alpha(int argb, float opacity) {
        return Math.round((argb >>> 24) * Math.clamp(opacity, 0f, 1f)) << 24 | argb & 0xFFFFFF;
    }
}
