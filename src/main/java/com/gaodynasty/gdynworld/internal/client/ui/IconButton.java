package com.gaodynasty.gdynworld.internal.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.function.BooleanSupplier;

/**
 * Small LDLib2-style toolbar button with a {@link PixelIcon}: raised bevel, pressed (sunk) when
 * held or toggled on. The label is used for the tooltip and narration.
 */
public class IconButton extends AbstractButton {
    private final PixelIcon icon;
    private final Runnable onPress;
    private final BooleanSupplier selected;

    public IconButton(int x, int y, int size, PixelIcon icon, Component label, Runnable onPress, BooleanSupplier selected) {
        super(x, y, size, size, label);
        this.icon = icon;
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
        // Icon in real screen pixels (stays small and crisp at any GUI scale).
        boolean down = held || on;
        g.pose().pushPose();
        g.pose().translate(UiDraw.faceCenter(getX(), getWidth(), down), UiDraw.faceCenter(getY(), getHeight(), down), 0.0F);
        UiDraw.scaleToScreenPixels(g);
        UiDraw.iconCentered(g, icon, 0.0F, 0.0F, on ? UiTheme.ACCENT_HOVER : 0);
        g.pose().popPose();
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
