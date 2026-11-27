package com.gaodynasty.gdynworld.internal.client.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Thin LDLib2-style bar along the bottom edge: outlined, bevelled strip with small raised
 * buttons laid out from the left.
 * <p>
 * Usage: create in {@code Screen.init()}, add buttons, register them with
 * {@code addRenderableWidget}, call {@link #renderBackground} before the widgets render.
 */
public final class UiToolbar {
    public static final int HEIGHT = 14;
    private static final int BUTTON_SIZE = 10;
    private static final int GAP = 1;
    private static final int LEFT_PADDING = 3;

    private final int screenWidth;
    private final int y;
    private final List<IconButton> buttons = new ArrayList<>();
    private int nextX = LEFT_PADDING;

    public UiToolbar(int screenWidth, int screenHeight) {
        this.screenWidth = screenWidth;
        this.y = screenHeight - HEIGHT;
    }

    public int top() {
        return y;
    }

    public boolean contains(double mouseX, double mouseY) {
        return mouseY >= y && mouseX >= 0 && mouseX < screenWidth;
    }

    public IconButton addButton(PixelIcon icon, Component label, Runnable onPress, BooleanSupplier selected) {
        // Body starts under the outline + lit line (2px): 1px gap above and below the button.
        IconButton button = new IconButton(nextX, y + 3, BUTTON_SIZE, icon, label, onPress, selected);
        nextX += BUTTON_SIZE + GAP;
        buttons.add(button);
        return button;
    }

    public List<IconButton> buttons() {
        return buttons;
    }

    public void renderBackground(GuiGraphics g, float partialTick) {
        // Edge-to-edge: outline on top, lit line under it, body, no side edges.
        g.fill(0, y, screenWidth, y + 1, UiTheme.OUTLINE);
        g.fill(0, y + 1, screenWidth, y + 2, UiTheme.BEVEL_LIGHT);
        g.fill(0, y + 2, screenWidth, y + HEIGHT, UiTheme.BODY);
    }

    /** Kept for screen lifecycle symmetry (nothing to free). */
    public void close() {
    }
}
