package com.gaodynasty.gdynworld.internal.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** LDLib2-style raised button with a text label; the label can change (e.g. a toggle's state). */
public class TextButton extends AbstractButton {
    private final Supplier<Component> label;
    private final Runnable onPress;
    private final BooleanSupplier selected;

    public TextButton(int x, int y, int width, int height, Supplier<Component> label, Runnable onPress, BooleanSupplier selected) {
        super(x, y, width, height, label.get());
        this.label = label;
        this.onPress = onPress;
        this.selected = selected;
    }

    public TextButton(int x, int y, int width, int height, Component label, Runnable onPress) {
        this(x, y, width, height, () -> label, onPress, () -> false);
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
        int body = on ? UiTheme.ACCENT : !active ? UiTheme.BUTTON_PRESSED : isHovered() ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON;
        UiDraw.button(g, getX(), getY(), getWidth(), getHeight(), body, held);
        Font font = Minecraft.getInstance().font;
        Component text = label.get();
        setMessage(text);
        String s = font.plainSubstrByWidth(text.getString(), getWidth() - 6);
        int color = !active ? UiTheme.TEXT_SUBTLE : UiTheme.TEXT;
        float cx = UiDraw.faceCenter(getX(), getWidth(), held);
        float cy = UiDraw.faceCenter(getY(), getHeight(), held);
        g.drawString(font, s, Math.round(cx - font.width(s) / 2.0F), Math.round(cy - 3.5F), color, false);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
