package com.gaodynasty.gdynworld.internal.client.ui;

import com.gaodynasty.gdynworld.internal.client.uikit.render.PixelIcon;
import com.gaodynasty.gdynworld.internal.client.uikit.render.PixelIcons;

import com.gaodynasty.gdynworld.api.script.ViewTarget;
import com.gaodynasty.gdynworld.api.script.client.ClientUi;
import com.gaodynasty.gdynworld.api.script.client.Layout;
import com.gaodynasty.gdynworld.internal.client.npc.NpcStatDraw;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 引擎画脚本面板：给面板一个 {@link Layout}，按行往下画，记下按钮和物品格的位置（点击、悬停用）。
 * 宿主（I 详情、单位面板、说明书）只管给位置、宽度、裁剪。
 */
public final class PanelDraw implements Layout {
    private static final int ROW = 10;
    private static final int SLOT = 18;

    private record Hit(int x0, int y0, int x1, int y1, @Nullable Runnable click, ItemStack item) {}

    /** 上一帧画出来的按钮和物品格（所有面板共用：同一时刻鼠标只在一个上面）。 */
    private static final List<Hit> HITS = new ArrayList<>();
    @Nullable
    private static ItemStack hovered;

    private final GuiGraphics g;
    private final Font font;
    private final int x;
    private final int width;
    private final int mouseX, mouseY;
    private int y;

    private PanelDraw(GuiGraphics g, Font font, int x, int y, int width, int mouseX, int mouseY) {
        this.g = g;
        this.font = font;
        this.x = x;
        this.y = y;
        this.width = width;
        this.mouseX = mouseX;
        this.mouseY = mouseY;
    }

    /** 每帧开始时调一次（清掉上一帧的点击区域）。 */
    public static void beginFrame() {
        HITS.clear();
        hovered = null;
    }

    /** 画一个面板，返回用掉的高度；没有这个面板返回 -1（宿主可以画自己的后备）。 */
    public static int draw(GuiGraphics g, Font font, String viewId, ViewTarget target, int x, int y, int width, int mouseX, int mouseY) {
        PanelDraw d = new PanelDraw(g, font, x, y, width, mouseX, mouseY);
        if (!ClientUi.layoutPanel(viewId, target, d)) {
            return -1;
        }
        return d.y - y;
    }

    /** 点中了面板里的按钮就执行并返回 true。 */
    public static boolean click(double mx, double my) {
        for (Hit h : HITS) {
            if (h.click != null && mx >= h.x0 && mx < h.x1 && my >= h.y0 && my < h.y1) {
                h.click.run();
                net.minecraft.client.Minecraft.getInstance().getSoundManager().play(
                        net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
                return true;
            }
        }
        return false;
    }

    /** 画在最上层的物品说明（宿主在画完所有东西以后调）。 */
    public static void drawTooltip(GuiGraphics g, Font font, int mouseX, int mouseY) {
        if (hovered != null && !hovered.isEmpty()) {
            g.renderTooltip(font, hovered, mouseX, mouseY);
        }
    }

    private static int color(int c, int fallback) {
        return c != 0 ? c : fallback;
    }

    @Override
    public int width() {
        return width;
    }

    @Override
    public void section(Component title, int color) {
        y += 2;
        g.drawString(font, title, x, y, color(color, 0xFF8BC4FF), false);
        y += ROW + 1;
    }

    @Override
    public void row(Component left, Component right, int leftColor, int rightColor) {
        int split = Math.min(width / 2, 110);
        g.drawString(font, font.plainSubstrByWidth(left.getString(), split - 4), x, y, color(leftColor, UiTheme.TEXT), false);
        g.drawString(font, font.plainSubstrByWidth(right.getString(), width - split), x + split, y, color(rightColor, UiTheme.TEXT_SUBTLE), false);
        y += ROW;
    }

    @Override
    public void text(Component text, int color) {
        g.drawString(font, font.plainSubstrByWidth(text.getString(), width), x, y, color(color, UiTheme.TEXT), false);
        y += ROW;
    }

    @Override
    public void bar(String icon, float value, float max, int color) {
        PixelIcon i = PixelIcons.BY_ID.get(icon);
        if (i != null) {
            NpcStatDraw.rowAligned(g, font, i, x, y, width, value, max, color(color, UiTheme.ACCENT), font.width("999/999"));   // 数字固定宽度，几行的条对齐
        } else {
            NpcStatDraw.bar(g, x, y + 3, width - 30, 3, value / Math.max(max, 0.001F), color(color, UiTheme.ACCENT), 1.0F);
            String t = net.minecraft.util.Mth.ceil(value) + "/" + net.minecraft.util.Mth.ceil(max);
            g.drawString(font, t, x + width - font.width(t), y, NpcStatDraw.COLOR_SUBTLE, false);
        }
        y += ROW - 1;
    }

    @Override
    public void items(List<ItemStack> stacks) {
        int perRow = Math.max(1, width / SLOT);
        for (int i = 0; i < stacks.size(); i++) {
            int sx = x + (i % perRow) * SLOT, sy = y + (i / perRow) * SLOT;
            g.fill(sx, sy, sx + SLOT - 1, sy + SLOT - 1, UiTheme.SLOT);
            ItemStack s = stacks.get(i);
            if (!s.isEmpty()) {
                g.renderItem(s, sx + 1, sy + 1);
                g.renderItemDecorations(font, s, sx + 1, sy + 1);
                if (mouseX >= sx && mouseX < sx + SLOT - 1 && mouseY >= sy && mouseY < sy + SLOT - 1) {
                    hovered = s;
                }
            }
        }
        y += ((stacks.size() + perRow - 1) / perRow) * SLOT;
    }

    @Override
    public void button(Component label, Runnable onClick) {
        int w = Math.min(width, font.width(label) + 10);
        boolean hot = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + 11;
        UiDraw.button(g, x, y, w, 11, hot ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON, false);
        g.drawString(font, label, x + 5, y + 2, UiTheme.TEXT, false);
        HITS.add(new Hit(x, y, x + w, y + 11, onClick, ItemStack.EMPTY));
        y += 13;
    }

    @Override
    public void space(int pixels) {
        y += Math.max(0, pixels);
    }
}
