package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.internal.client.ui.PanelDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * 说明书（F1 或工具栏上的「?」）的框：标题、滚动、关闭。内容是脚本面板 {@code lordera:manual}（内置的在 {@code core:BasicViews}
 * 的客户端部分，按当前绑定的键写），别的客户端脚本可以换掉它。滚轮翻页，F1 / Esc / 点外面关闭。
 */
public final class ControlManual {
    private static final int W = 300;
    private static final int ROW = 11;

    private static boolean open;
    private static int scroll;
    /** 上一帧内容的高度（滚动范围用）。 */
    private static int contentHeight = 200;
    private static int x, y, h;

    private ControlManual() {}

    public static boolean isOpen() {
        return open;
    }

    public static void toggle() {
        if (open) {
            close();
        } else {
            open = true;
            scroll = 0;
        }
    }

    static void close() {
        open = false;
    }

    static void render(GuiGraphics g, Font font, int mouseX, int mouseY, int screenW, int screenH) {
        if (!open) {
            return;
        }
        h = Math.min(screenH - 40, contentHeight + 22);
        x = (screenW - W) / 2;
        y = (screenH - h) / 2;
        int viewH = h - 22;
        scroll = Mth.clamp(scroll, 0, Math.max(0, contentHeight - viewH));
        g.pose().pushPose();
        g.pose().translate(0, 0, 470);
        UiDraw.raised(g, x, y, W, h, UiTheme.BODY, 0.97F);
        g.drawString(font, Component.translatable("manual.gdynworld.title"), x + 8, y + 6, UiTheme.TEXT, false);
        Component hint = Component.translatable("manual.gdynworld.close_hint", ControlModeKeys.HELP.getTranslatedKeyMessage());
        g.drawString(font, hint, x + W - 8 - font.width(hint), y + 6, UiTheme.TEXT_SUBTLE, false);
        UiDraw.sunken(g, x + 4, y + 18, W - 8, viewH, UiTheme.WELL_DARK, 1.0F);
        g.enableScissor(x + 5, y + 19, x + W - 5, y + 18 + viewH - 1);
        int used = PanelDraw.draw(g, font, "lordera:manual", com.gaodynasty.gdynworld.api.script.ViewTarget.NONE,
                x + 9, y + 21 - scroll, W - 18, mouseX, mouseY);
        if (used >= 0) {
            contentHeight = used + 4;
        } else {
            g.drawString(font, Component.translatable("manual.gdynworld.no_panel"), x + 9, y + 21, UiTheme.TEXT_SUBTLE, false);
            contentHeight = ROW + 4;
        }
        g.disableScissor();
        g.pose().popPose();
    }

    /** 滚轮：在说明书上就翻页（返回 true 吃掉）。 */
    static boolean scroll(double mx, double my, double amount) {
        if (!open || mx < x || mx >= x + W || my < y || my >= y + h) {
            return false;
        }
        scroll -= (int) Math.signum(amount) * ROW * 3;
        return true;
    }

    /** 点击：点在外面就关掉。总是吃掉这次点击。 */
    static void click(double mx, double my) {
        if (mx < x || mx >= x + W || my < y || my >= y + h) {
            close();
        }
    }
}
