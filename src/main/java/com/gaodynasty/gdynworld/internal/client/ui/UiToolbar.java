package com.gaodynasty.gdynworld.internal.client.ui;

import com.gaodynasty.gdynworld.internal.client.uikit.render.PixelIcon;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 沿底边的细长条：轮廓，带小起落的条形条形，从左侧铺设。
 * <p>
 * 用法：在 {@code Screen.init()}中创建，添加按钮，用 {@code addRenderableWidget} 注册，在部件渲染前调用 {@link #renderBackground}。
 */
public final class UiToolbar {
    public static final int HEIGHT = 14;
    private static final int BUTTON_SIZE = 10;
    private static final int GAP = 1;
    /** 左边留的空（Shift 小球、插队首、命令修饰由客户端脚本画在工具栏上方）。 */
    private static final int LEFT_PADDING = 3;

    private final int screenWidth;
    private final int y;
    private final List<IconButton> buttons = new ArrayList<>();
    private int nextX = LEFT_PADDING;
    private int nextRightX;

    public UiToolbar(int screenWidth, int screenHeight) {
        this.screenWidth = screenWidth;
        this.y = screenHeight - HEIGHT;
        this.nextRightX = screenWidth - 2 - BUTTON_SIZE;
    }

    public int top() {
        return y;
    }

    public boolean contains(double mouseX, double mouseY) {
        return mouseY >= y && mouseX >= 0 && mouseX < screenWidth;
    }

    public IconButton addButton(PixelIcon icon, Component label, Runnable onPress, BooleanSupplier selected) {
        // 车身开始于大纲+点线(2px):按钮上下方的1px间隙。
        IconButton button = new IconButton(nextX, y + 3, BUTTON_SIZE, icon, label, onPress, selected);
        nextX += BUTTON_SIZE + GAP;
        buttons.add(button);
        return button;
    }

    /** 加一个按钮：左边从左往右排，右边从右往左排。图标是像素图标或物品（二选一）。 */
    public IconButton addButton(boolean right, @org.jetbrains.annotations.Nullable PixelIcon icon, net.minecraft.world.item.ItemStack item,
                                Component label, Runnable onPress, BooleanSupplier selected) {
        int x;
        if (right) {
            x = nextRightX;
            nextRightX -= BUTTON_SIZE + GAP;
        } else {
            x = nextX;
            nextX += BUTTON_SIZE + GAP;
        }
        IconButton button = new IconButton(x, y + 3, BUTTON_SIZE, icon, item, label, onPress, selected);
        buttons.add(button);
        return button;
    }

    public List<IconButton> buttons() {
        return buttons;
    }

    public void renderBackground(GuiGraphics g, float partialTick) {
        // 边对边：上方的轮廓，其下有点亮的线条，身体，没有侧边。
        g.fill(0, y, screenWidth, y + 1, UiTheme.OUTLINE);
        g.fill(0, y + 1, screenWidth, y + 2, UiTheme.BEVEL_LIGHT);
        g.fill(0, y + 2, screenWidth, y + HEIGHT, UiTheme.BODY);
    }

    /** 保持屏幕生命周期对称性 (没有什么可免费的). */
    public void close() {
    }
}
