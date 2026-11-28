package com.gaodynasty.gdynworld.internal.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Square LDLib2-style command button: chunky raised bevel, presses in while held, the icon at
 * GUI scale and the bound hotkey in the corner. Click sound from vanilla.
 */
public class CommandButton extends AbstractButton {
    private final PixelIcon icon;
    private final Runnable onPress;
    private final BooleanSupplier selected;
    private final Supplier<Component> hotkey;

    public CommandButton(int x, int y, int size, PixelIcon icon, Component tooltip, Supplier<Component> hotkey,
                         Runnable onPress, BooleanSupplier selected) {
        super(x, y, size, size, tooltip);
        this.icon = icon;
        this.onPress = onPress;
        this.selected = selected;
        this.hotkey = hotkey;
        setTooltip(Tooltip.create(tooltip));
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
        int body = on ? UiTheme.ACCENT : isHovered() ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON;
        UiDraw.button(g, getX(), getY(), getWidth(), getHeight(), body, held || on);

        boolean down = held || on;
        UiDraw.iconCentered(g, icon, UiDraw.faceCenter(getX(), getWidth(), down), UiDraw.faceCenter(getY(), getHeight(), down),
                on ? UiTheme.TEXT_ON_ACCENT : 0);

        Font font = Minecraft.getInstance().font;
        String key = hotkey.get().getString();
        if (!key.isEmpty() && key.length() <= 4 && com.gaodynasty.gdynworld.internal.config.GdynClientConfig.basicButtons()
                != com.gaodynasty.gdynworld.internal.config.GdynClientConfig.BasicButtons.COMPACT) {
            g.pose().pushPose();
            g.pose().translate(getX() + getWidth() - 2.5F, getY() + getHeight() - 2.5F, 0.0F);
            g.pose().scale(0.5F, 0.5F, 1.0F);
            g.drawString(font, key, -font.width(key), -font.lineHeight + 1, UiTheme.TEXT_SUBTLE, false);
            g.pose().popPose();
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
