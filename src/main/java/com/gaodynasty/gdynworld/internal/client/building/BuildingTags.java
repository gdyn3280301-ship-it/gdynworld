package com.gaodynasty.gdynworld.internal.client.building;

import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.client.control.ViewProjector;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Floating tag above each building: a small, squarish LDLib-style plate with the name and
 * percentage, and the completeness drawn as a ring running clockwise around its border.
 * The tag is sized by distance (like a world object), so zooming in makes it bigger.
 */
public final class BuildingTags {
    private static final double RANGE = 160.0;
    /** At this camera distance the tag is drawn at its natural size. */
    private static final double REFERENCE_DISTANCE = 22.0;
    private static final int RING = 2;
    private static final int RING_TRACK = 0xFF1C1A20;
    private static final int RING_DONE = 0xFF34C759;
    private static final int RING_BUILDING = 0xFFFF9F0A;
    private static final int MAX_NAME_WIDTH = 64;

    private BuildingTags() {}

    public static void draw(GuiGraphics g, Font font, int screenWidth, int screenHeight, @Nullable UUID highlight) {
        Vec3 cam = ViewProjector.cameraPosition();
        for (ClientBuildings.View view : ClientBuildings.buildings()) {
            var b = view.bounds();
            Vec3 anchor = new Vec3((b.minX() + b.maxX() + 1) / 2.0, b.maxY() + 1.4, (b.minZ() + b.maxZ() + 1) / 2.0);
            double distance = anchor.distanceTo(cam);
            if (distance > RANGE) {
                continue;
            }
            double[] screen = ViewProjector.toScreen(anchor, screenWidth, screenHeight);
            if (screen == null) {
                continue;
            }
            float scale = (float) Mth.clamp(REFERENCE_DISTANCE / Math.max(distance, 1.0), 0.3, 1.6);
            BuildingType type = ClientBuildings.type(view.typeId());
            String name = font.plainSubstrByWidth(type != null ? type.displayName().getString() : view.typeId().getPath(), MAX_NAME_WIDTH);
            String percent = Math.round(view.completeness() * 100) + "%";
            if (!view.activated()) {
                percent = net.minecraft.network.chat.Component.translatable("gui.gdynworld.building.inactive", percent).getString();
            } else if (type != null && type.housing() > 0) {
                percent = net.minecraft.network.chat.Component.translatable("gui.gdynworld.building.tag_residents",
                        percent, view.residents(), type.housing()).getString();
            }

            g.pose().pushPose();
            g.pose().translate((float) screen[0], (float) screen[1], 0.0F);
            g.pose().scale(scale, scale, 1.0F);
            drawTag(g, font, name, percent, view.completeness(), view.id().equals(highlight));
            g.pose().popPose();
        }
    }

    /** Draws the tag centred horizontally on (0, 0), sitting above it. */
    private static void drawTag(GuiGraphics g, Font font, String name, String percent, float completeness, boolean highlighted) {
        int inner = Math.max(Math.max(font.width(name), font.width(percent)) + 8, 26);
        int w = inner + RING * 2;
        int h = 22 + RING * 2;
        int x = -w / 2, y = -h;

        // Ring: track, then the completed part clockwise from the top-left corner.
        g.fill(x, y, x + w, y + h, RING_TRACK);
        ring(g, x, y, w, h, completeness, completeness >= 0.999F ? RING_DONE : RING_BUILDING);
        UiDraw.raised(g, x + RING, y + RING, inner, 22, highlighted ? UiTheme.BUTTON_HOVER : UiTheme.BODY, 1.0F);

        g.drawString(font, name, -font.width(name) / 2, y + RING + 3, UiTheme.TEXT, false);
        g.drawString(font, percent, -font.width(percent) / 2, y + RING + 12, UiTheme.TEXT_SUBTLE, false);
    }

    /** Fills the first {@code fraction} of the rectangle's perimeter (thickness RING), clockwise. */
    private static void ring(GuiGraphics g, int x, int y, int w, int h, float fraction, int color) {
        int perimeter = 2 * (w + h);
        int remaining = Math.round(perimeter * Mth.clamp(fraction, 0.0F, 1.0F));
        // top: left → right
        int top = Math.min(remaining, w);
        g.fill(x, y, x + top, y + RING, color);
        remaining -= top;
        // right: top → bottom
        int right = Math.min(remaining, h);
        g.fill(x + w - RING, y, x + w, y + right, color);
        remaining -= right;
        // bottom: right → left
        int bottom = Math.min(remaining, w);
        g.fill(x + w - bottom, y + h - RING, x + w, y + h, color);
        remaining -= bottom;
        // left: bottom → top
        int left = Math.min(remaining, h);
        g.fill(x, y + h - left, x + RING, y + h, color);
    }
}
