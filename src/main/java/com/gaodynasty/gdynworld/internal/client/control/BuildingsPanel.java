package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiIcons;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.client.ui.UiWindow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.util.List;

/**
 * Building window of control mode: every building type players may place. Click one to place it
 * (preview follows the cursor; see {@link ControlBuild}).
 */
final class BuildingsPanel implements ControlWindow {
    private static final int WIDTH = 150;
    private static final int CONTENT_HEIGHT = 92;
    private static final int ROW = 18;
    private static final int INSET = 2;

    private final UiWindow window;

    BuildingsPanel(int screenWidth, int screenHeight) {
        window = new UiWindow("buildings", Component.translatable("gui." + GdynWorld.MOD_ID + ".window.buildings"),
                screenWidth - WIDTH - 8, 24, WIDTH, CONTENT_HEIGHT, true, true, true, false);
        window.clampTo(screenWidth, screenHeight);
    }

    @Override
    public UiWindow window() {
        return window;
    }

    private static List<BuildingType> types() {
        return ClientBuildings.types().stream().filter(t -> t.category().placeableByPlayers()).toList();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Font font = Minecraft.getInstance().font;
        window.render(g, font, mouseX, mouseY);
        if (!window.isOpen()) {
            return;
        }
        int x = window.contentX() + INSET, y = window.contentY() + INSET;
        int w = window.contentWidth() - INSET * 2, h = window.contentHeight() - INSET * 2;
        UiDraw.sunken(g, x, y, w, h, UiTheme.WELL, 1.0F);
        List<BuildingType> types = types();
        if (types.isEmpty()) {
            g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".window.no_buildings"), x + 5, y + 6, UiTheme.TEXT_SUBTLE, false);
            return;
        }
        g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
        for (int i = 0; i < types.size(); i++) {
            BuildingType type = types.get(i);
            int ry = y + 2 + i * ROW;
            boolean active = ControlBuild.placing != null && ControlBuild.placing.id().equals(type.id());
            boolean hover = mouseX >= x + 2 && mouseX < x + w - 2 && mouseY >= ry && mouseY < ry + ROW - 2;
            int body = active ? UiTheme.ACCENT : hover ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON;
            UiDraw.button(g, x + 2, ry, w - 4, ROW - 2, body, false);
            UiIcons.BUILDINGS.draw(g, x + 6, ry + 3);
            g.drawString(font, font.plainSubstrByWidth(type.displayName().getString(), w - 60), x + 20, ry + 4, UiTheme.TEXT, false);
            String size = type.size().getX() + "×" + type.size().getY() + "×" + type.size().getZ();
            g.drawString(font, size, x + w - 6 - font.width(size), ry + 4, UiTheme.TEXT_SUBTLE, false);
        }
        g.disableScissor();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (window.mouseClicked(mx, my, button)) {
            return true;
        }
        if (!window.isOpen() || button != 0) {
            return window.contains(mx, my);
        }
        int x = window.contentX() + INSET, y = window.contentY() + INSET;
        int w = window.contentWidth() - INSET * 2;
        List<BuildingType> types = types();
        for (int i = 0; i < types.size(); i++) {
            int ry = y + 2 + i * ROW;
            if (mx >= x + 2 && mx < x + w - 2 && my >= ry && my < ry + ROW - 2) {
                ControlBuild.beginPlacing(types.get(i));
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                return true;
            }
        }
        return window.contains(mx, my);
    }

    @Override
    public boolean mouseDragged(double mx, double my) {
        return window.mouseDragged(mx, my);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        return window.mouseReleased();
    }
}
