package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.uikit.render.PixelIcons;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.client.uikit.window.FloatingPanel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.util.List;

/**
 * 建筑控制模式窗口：每个建筑类型的播放器都可以放置。点击一个来放置它 (预览遵循线程表。参见{@link ControlBuild}).
 */
final class BuildingsPanel implements ControlWindow {
    private static final int WIDTH = 150;
    private static final int CONTENT_HEIGHT = 92;
    private static final int ROW = 18;
    private static final int INSET = 2;

    private final FloatingPanel window;
    /** 列表滚过的像素（滚轮）。 */
    private int scroll;

    BuildingsPanel(int screenWidth, int screenHeight) {
        window = new FloatingPanel("buildings", Component.translatable("gui." + GdynWorld.MOD_ID + ".window.buildings"),
                screenWidth - WIDTH - 8, 24, WIDTH, CONTENT_HEIGHT, true, true, true, false);
        window.clampTo(screenWidth, screenHeight);
    }

    @Override
    public FloatingPanel window() {
        return window;
    }

    /** 用途筛选（null = 全部）。 */
    private static String purpose;

    private List<BuildingType> source, filtered;
    private List<String> purposes;
    private String selectedPurpose;

    private List<BuildingType> types() {
        var current = ClientBuildings.types();
        if (source != current || !java.util.Objects.equals(selectedPurpose, purpose)) {
            var available = current.stream().filter(t -> t.category().placeableByPlayers()).toList();
            if (source != current) purposes = available.stream().map(BuildingType::purpose).distinct().sorted().toList();
            filtered = purpose == null ? available : available.stream().filter(t -> purpose.equals(t.purpose())).toList();
            source = current;
            selectedPurpose = purpose;
        }
        return filtered;
    }

    private void nextPurpose() {
        types();
        List<String> all = purposes;
        int i = purpose == null ? -1 : all.indexOf(purpose);
        purpose = i + 1 < all.size() ? all.get(i + 1) : null;
    }

    private static Component purposeName(String p) {
        return p == null ? Component.translatable("gui." + GdynWorld.MOD_ID + ".building_purpose.all")
                : Component.translatableWithFallback("building_purpose." + GdynWorld.MOD_ID + "." + p, p);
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
        // 第一行：用途筛选
        boolean filterHot = mouseX >= x + 2 && mouseX < x + w - 2 && mouseY >= y + 2 && mouseY < y + ROW;
        UiDraw.button(g, x + 2, y + 2, w - 4, ROW - 2, filterHot ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON_DARK, false);
        Component filterText = Component.translatable("gui." + GdynWorld.MOD_ID + ".building_purpose.filter", purposeName(purpose));
        g.drawString(font, font.plainSubstrByWidth(filterText.getString(), w - 12), x + 6, y + 6, UiTheme.TEXT_SUBTLE, false);
        y += ROW;
        h -= ROW;
        List<BuildingType> types = types();
        if (types.isEmpty()) {
            g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".window.no_buildings"), x + 5, y + 6, UiTheme.TEXT_SUBTLE, false);
            return;
        }
        int maxScroll = Math.max(0, types.size() * ROW + 2 - h);
        scroll = Math.max(0, Math.min(scroll, maxScroll));
        g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
        for (int i = 0; i < types.size(); i++) {
            BuildingType type = types.get(i);
            int ry = y + 2 + i * ROW - scroll;
            if (ry + ROW < y || ry > y + h) {
                continue;   // 看不见的行不画
            }
            boolean active = ControlBuild.placing != null && ControlBuild.placing.id().equals(type.id());
            boolean hover = mouseX >= x + 2 && mouseX < x + w - 2 && mouseY >= ry && mouseY < ry + ROW - 2;
            int body = active ? UiTheme.ACCENT : hover ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON;
            UiDraw.button(g, x + 2, ry, w - 4, ROW - 2, body, false);
            PixelIcons.BUILDINGS.draw(g, x + 6, ry + 3);
            g.drawString(font, font.plainSubstrByWidth(type.displayName().getString(), w - 60), x + 20, ry + 4, UiTheme.TEXT, false);
            String size = type.size().getX() + "×" + type.size().getY() + "×" + type.size().getZ();
            g.drawString(font, size, x + w - 6 - font.width(size), ry + 4, UiTheme.TEXT_SUBTLE, false);
        }
        g.disableScissor();
        if (maxScroll > 0) {   // 右边一道细滚动条
            int barH = Math.max(8, h * h / (types.size() * ROW + 2));
            int by = y + (h - barH) * scroll / maxScroll;
            g.fill(x + w - 3, by, x + w - 1, by + barH, UiTheme.BUTTON_LIGHT);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        if (window.isOpen()) {
            scroll -= (int) Math.signum(amount) * ROW;   // 一格一行，画的时候夹到范围里
        }
        return true;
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
        if (mx >= x + 2 && mx < x + w - 2 && my >= y + 2 && my < y + ROW) {
            nextPurpose();
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            return true;
        }
        y += ROW;
        List<BuildingType> types = types();
        for (int i = 0; i < types.size(); i++) {
            int ry = y + 2 + i * ROW - scroll;
            if (my < y || my > window.contentY() + window.contentHeight()) {
                break;
            }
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
