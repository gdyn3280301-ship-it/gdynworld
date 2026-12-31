package com.gaodynasty.gdynworld.internal.client.ui;

import com.gaodynasty.gdynworld.internal.client.uikit.render.PixelIcon;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.function.BooleanSupplier;

/**
 * 工具栏按钮，画 {@link PixelIcon}：平时凸起，按住或选中时陷下去。 标签用于工具提示和描述。
 */
public class IconButton extends AbstractButton {
    @org.jetbrains.annotations.Nullable
    private final PixelIcon icon;
    /** 没有像素图标时画这个物品（脚本登记的按钮）。 */
    private final net.minecraft.world.item.ItemStack item;
    private final Runnable onPress;
    private final BooleanSupplier selected;

    public IconButton(int x, int y, int size, PixelIcon icon, Component label, Runnable onPress, BooleanSupplier selected) {
        this(x, y, size, icon, net.minecraft.world.item.ItemStack.EMPTY, label, onPress, selected);
    }

    public IconButton(int x, int y, int size, @org.jetbrains.annotations.Nullable PixelIcon icon, net.minecraft.world.item.ItemStack item,
                      Component label, Runnable onPress, BooleanSupplier selected) {
        super(x, y, size, size, label);
        this.icon = icon;
        this.item = item;
        this.onPress = onPress;
        this.selected = selected;
        setTooltip(Tooltip.create(label));
    }

    @Override
    public void onPress() {
        onPress.run();
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        boolean on = selected.getAsBoolean();
        boolean held = isHovered() && GLFW.glfwGetMouseButton(Minecraft.getInstance().getWindow().getWindow(),
                GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        int body = isHovered() ? UiTheme.BUTTON_HOVER : on ? UiTheme.BUTTON_PRESSED : UiTheme.BUTTON;
        UiDraw.button(g, getX(), getY(), getWidth(), getHeight(), body, held || on);
        // 在真实屏幕像素中的图标 (在任何 GUI 尺度上保持小和清晰).
        boolean down = held || on;
        g.pose().pushPose();
        g.pose().translate(UiDraw.faceCenter(getX(), getWidth(), down), UiDraw.faceCenter(getY(), getHeight(), down), 0.0F);
        UiDraw.scaleToScreenPixels(g);
        if (icon != null) {
            UiDraw.iconCentered(g, icon, 0.0F, 0.0F, on ? UiTheme.ACCENT_HOVER : 0);
        }
        g.pose().popPose();
        if (icon == null && !item.isEmpty()) {   // 物品图标：缩到按钮大小
            g.pose().pushPose();
            g.pose().translate(getX() + 1, getY() + 1, 0);
            float s = (getWidth() - 2) / 16.0F;
            g.pose().scale(s, s, 1);
            g.renderItem(item, 0, 0);
            g.pose().popPose();
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
