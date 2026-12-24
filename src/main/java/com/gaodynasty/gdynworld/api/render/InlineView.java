package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiAnimator;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiBoxShader;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiStroke;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.function.Predicate;

/** 画内联文字、处理鼠标。排版拿 {@link #layout} 的，同一份用来量、画和点。只在客户端主线程用。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class InlineView {
    private InlineView() {}

    private record Key(String source, InlineFont font, float limit, boolean oneLine) {}

    private static final LinkedHashMap<Key, InlineLayout> LAYOUTS = new LinkedHashMap<>(64, .75f, true);

    @SubscribeEvent
    static void reload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> InlineText.invalidate());
    }

    static void clear() { LAYOUTS.clear(); }

    /** 用原版字体排，放不下 {@code limit} 就换行。 */
    public static InlineLayout layout(String source, Font font, int limit, int lineHeight) {
        return layout(source, new InlineFont.Vanilla(font, Math.max(font.lineHeight, lineHeight)), limit, false);
    }

    /** {@code oneLine} 时不换行，放不下截断加省略号。 */
    public static InlineLayout layout(String source, InlineFont font, float limit, boolean oneLine) {
        var key = new Key(source, font, limit, oneLine);
        var known = LAYOUTS.get(key);
        if (known != null) return known;
        var made = InlineLayout.measure(InlineText.parse(source), font, limit, oneLine);
        LAYOUTS.put(key, made);
        if (LAYOUTS.size() > 512) LAYOUTS.pollFirstEntry();
        return made;
    }

    public static void draw(InlineLayout layout, GuiGraphics gui, float x, float y, int color) {
        draw(layout, gui, x, y, color, Float.NaN, Float.NaN);
    }

    /** 给鼠标位置时，指着的按钮和链接会变亮。 */
    public static void draw(InlineLayout layout, GuiGraphics gui, float x, float y, int color, float mouseX, float mouseY) {
        float seconds = Util.getMillis() % 3_600_000L / 1000f, alpha = (color >>> 24) / 255f;
        var over = Float.isNaN(mouseX) ? null : layout.bandAt(mouseX - x, mouseY - y);
        for (var b : layout.bands()) {
            var box = b.look().box();
            if (box == null) continue;
            boolean lit = over != null && over.block() == b.block() && b.look().hot();
            var style = new Style().radius(box.radius()).background(lit ? box.hover() : box.fill());
            if (box.border() != 0) style.border(1f, box.border());
            UiBoxShader.drawBox(gui, x + b.x(), y + b.y() + 0.5f, b.width(), b.height() - 1f, style, alpha);
        }
        var glyph = new Look.Glyph();
        glyph.seconds = seconds;
        for (var r : layout.runs()) {
            var look = r.look();
            float left = x + r.x(), top = y + r.y();
            if (r.icon() != null) {
                boolean lit = !Float.isNaN(mouseX) && layout.runAt(mouseX - x, mouseY - y) == r;
                gui.flush();
                gui.pose().pushPose();
                gui.pose().translate(left, top, 0);
                try { r.icon().widget().draw(new InlineText.Canvas(gui, Minecraft.getInstance().font, r.width(), r.height(), lit, seconds)); }
                catch (RuntimeException broken) { /* 一个标记画不出来不影响别的字 */ }
                finally { gui.pose().popPose(); }
                gui.flush();
                continue;
            }
            if (r.text().isEmpty()) continue;
            int c = look.color() == null ? color : fade(look.color(), alpha);
            if (over != null && over.block() == r.block() && look.hot() && look.box() == null) c = UiAnimator.lerpArgb(c, c | 0xFFFFFF, 0.35f);
            if (look.italic()) {
                gui.pose().pushPose();
                InlineFont.slant(gui, left, top + r.height() * 0.8f);
            }
            if (look.paint() == null) layout.font().draw(gui, r.text(), left, top, c, look.scale(), look.bold());
            else {
                float at = left;
                glyph.count = r.count() == null ? 1 : r.count()[0];
                glyph.index = r.first();
                for (int i = 0; i < r.text().length(); glyph.index++) {
                    int next = r.text().offsetByCodePoints(i, 1);
                    String one = r.text().substring(i, next);
                    glyph.color = c;
                    glyph.dx = glyph.dy = 0;
                    look.paint().at(glyph);
                    layout.font().draw(gui, one, at + glyph.dx, top + glyph.dy, glyph.color, look.scale(), look.bold());
                    at += layout.font().width(one, look.scale(), look.bold());
                    i = next;
                }
            }
            if (look.italic()) gui.pose().popPose();
            if (look.underline() || look.strike()) {
                var line = UiStroke.begin(gui);
                if (look.underline()) line.line(0.6f, c, left, top + r.height() * 0.88f, left + r.width(), top + r.height() * 0.88f);
                if (look.strike()) line.line(0.6f, c, left, top + r.height() * 0.52f, left + r.width(), top + r.height() * 0.52f);
                line.draw();
            }
        }
    }

    private static int fade(int argb, float alpha) { return Math.round((argb >>> 24) * alpha) << 24 | argb & 0xFFFFFF; }

    /** 指着的地方有提示就返回，里面可能还有标记。 */
    public static @Nullable String tip(InlineLayout layout, float x, float y) {
        var b = layout.bandAt(x, y);
        return b == null ? null : b.look().tip();
    }

    /** 让指着的图标画自己的提示（比如物品的原版提示）。画完别的再调，这样在最上面。 */
    public static boolean hoverIcon(InlineLayout layout, GuiGraphics gui, Font font, float x, float y, int mouseX, int mouseY) {
        var r = layout.runAt(mouseX - x, mouseY - y);
        if (r == null || r.icon() == null) return false;
        r.icon().widget().hover(gui, font, mouseX, mouseY);
        return true;
    }

    /** 画提示：图标的，或者 {@link Look#tip} 的。 */
    public static void hover(InlineLayout layout, GuiGraphics gui, Font font, float x, float y, int mouseX, int mouseY) {
        String tip = tip(layout, mouseX - x, mouseY - y);
        if (tip == null) {
            hoverIcon(layout, gui, font, x, y, mouseX, mouseY);
            return;
        }
        var text = layout(tip, layout.font(), 200, false);
        float w = text.width() + 14, h = text.height() + 8;
        float left = Math.max(4, Math.min(gui.guiWidth() - w - 4, mouseX + 10)), top = Math.max(4, Math.min(gui.guiHeight() - h - 4, mouseY + 10));
        gui.pose().pushPose();
        gui.pose().translate(0, 0, 400);
        UiBoxShader.drawBox(gui, left, top, w, h, new Style().background(0xF017181C).border(1f, 0x30FFFFFF).radius(5f).shadow(0, 4, 12, 0x80000000), 1f);
        draw(text, gui, left + 7, top + 4, 0xFFECEDEF);
        gui.pose().popPose();
    }

    /** 这里点了会不会有反应。 */
    public static boolean hot(InlineLayout layout, float x, float y) {
        var r = layout.runAt(x, y);
        if (r != null && r.icon() != null && r.icon().widget().click() != null) return true;
        var b = layout.bandAt(x, y);
        return b != null && b.look().hot();
    }

    /** 点一下，坐标从排版的左上角算。{@code first} 先看要不要处理 {@link Look#action}，返回 false 就找脚本登记的。点到能点的返回 true。 */
    public static boolean click(InlineLayout layout, float x, float y, @Nullable Predicate<InlineText.Tag> first) {
        var r = layout.runAt(x, y);
        if (r != null && r.icon() != null) {
            var run = r.icon().widget().click();
            if (run != null) {
                run.run();
                return true;
            }
        }
        var b = layout.bandAt(x, y);
        if (b == null || !b.look().hot()) return false;
        if (b.look().click() != null) b.look().click().run();
        var tag = b.look().action();
        if (tag != null && (first == null || !first.test(tag))) InlineText.act(tag);
        return true;
    }
}
