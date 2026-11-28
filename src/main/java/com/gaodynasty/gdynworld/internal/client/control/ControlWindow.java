package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.internal.client.ui.UiWindow;
import net.minecraft.client.gui.GuiGraphics;

/**
 * A tool window inside control mode. The screen keeps them in a front-to-back stack: clicking a
 * window brings it to the front, and only the front-most window under the mouse sees the real
 * mouse position (others get an off-screen position, so nothing behind highlights).
 */
interface ControlWindow {
    /** Mouse position passed to windows that are covered at the cursor. */
    int NO_MOUSE = -10000;

    UiWindow window();

    /** Draws the frame and the content. */
    void render(GuiGraphics g, int mouseX, int mouseY, float partialTick);

    /** Handles a press on this window (frame and content). Only called for the front-most window under the cursor. */
    boolean mouseClicked(double mouseX, double mouseY, int button);

    boolean mouseDragged(double mouseX, double mouseY);

    boolean mouseReleased(double mouseX, double mouseY, int button);

    /** Wheel over this window. Returns true if it used it (the camera then doesn't zoom). */
    default boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        return contains(mouseX, mouseY);
    }

    default boolean contains(double mouseX, double mouseY) {
        return window().contains(mouseX, mouseY);
    }
}
