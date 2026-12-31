package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.client.uikit.window.FloatingPanel;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.territory.ChunkMapPayloads;
import com.gaodynasty.gdynworld.internal.territory.Territory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.List;

/** 区块视图中所选区块的详情，包括领地、所有者、生物群系、建筑和单位。 */
final class ChunkPanel implements ControlWindow {
    private static final int WIDTH = 170;
    private static final int CONTENT_HEIGHT = 112;
    private static final String P = "gui." + GdynWorld.MOD_ID + ".chunk.";

    private final FloatingPanel window;
    private List<ClientBuildings.View> source, buildings;
    private ChunkPos selection;
    private BoundingBox area;

    ChunkPanel(int screenWidth, int screenHeight) {
        window = new FloatingPanel("chunk", Component.translatable(P + "title"), 8, 40, WIDTH, CONTENT_HEIGHT, true, true, true, false);
        window.clampTo(screenWidth, screenHeight);
    }

    @Override
    public FloatingPanel window() {
        return window;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        ChunkPos chunk = ControlChunkView.selected;
        window.setVisible(chunk != null && ControlChunkView.active);
        if (!window.isVisible()) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        window.setTitle(Component.translatable(P + "title_at", chunk.x, chunk.z));
        window.render(g, font, mouseX, mouseY);
        if (!window.isOpen()) {
            return;
        }
        int x = window.contentX() + 6, y = window.contentY() + 5, w = window.contentWidth() - 12;
        UiDraw.sunken(g, x - 3, y - 2, w + 6, window.contentHeight() - 6, UiTheme.WELL, 1.0F);
        Territory.Status status = ControlChunkView.status(chunk);
        g.drawString(font, Component.translatable(P + "status." + status.name().toLowerCase(java.util.Locale.ROOT)), x, y,
                0xFF000000 | ControlChunkView.color(status), false);
        y += 11;
        ChunkMapPayloads.Entry e = ControlChunkView.entry(chunk);
        if (e != null && !e.owners().isEmpty()) {
            // 群体以#colour来：显示他们的名字。
            StringBuilder names = new StringBuilder();
            for (String part : e.owners().split(",")) {
                if (names.length() > 0) {
                    names.append("、");
                }
                names.append(part.startsWith("#") ? Component.translatable("faction.gdynworld." + part.substring(1)).getString() : part);
            }
            g.drawString(font, font.plainSubstrByWidth(Component.translatable(P + "owners", names.toString()).getString(), w), x, y,
                    e.color() >= 0 ? 0xFF000000 | e.color() : UiTheme.TEXT_SUBTLE, false);
            y += 11;
        }
        var level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        var biome = level.getBiome(chunk.getMiddleBlockPosition((int) ControlCamera.focus().y));
        String biomeName = biome.unwrapKey().map(k -> Component.translatable("biome." + k.location().getNamespace() + "." + k.location().getPath()).getString()).orElse("?");
        g.drawString(font, Component.translatable(P + "biome", biomeName), x, y, UiTheme.TEXT_SUBTLE, false);
        y += 11;
        var current = ClientBuildings.buildings();
        if (source != current || !chunk.equals(selection) || area.minY() != level.getMinBuildHeight()
                || area.maxY() != level.getMaxBuildHeight()) {
            selection = chunk;
            source = current;
            area = new BoundingBox(chunk.getMinBlockX(), level.getMinBuildHeight(), chunk.getMinBlockZ(),
                    chunk.getMaxBlockX(), level.getMaxBuildHeight(), chunk.getMaxBlockZ());
            buildings = current.stream().filter(b -> b.bounds().intersects(area)).toList();
        }
        int npcs = level.getEntitiesOfClass(GdynNpc.class, net.minecraft.world.phys.AABB.of(area)).size();
        g.drawString(font, Component.translatable(P + "counts", buildings.size(), npcs), x, y, UiTheme.TEXT, false);
        y += 12;
        for (ClientBuildings.View b : buildings) {
            if (y > window.contentY() + window.contentHeight() - 12) {
                break;
            }
            var type = ClientBuildings.type(b.typeId());
            String name = type != null ? type.displayName().getString() : b.typeId().getPath();
            g.drawString(font, font.plainSubstrByWidth("· " + name + "  " + Math.round(b.completeness() * 100) + "%", w), x, y, UiTheme.TEXT_SUBTLE, false);
            y += 10;
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        boolean used = window.mouseClicked(mx, my, button);
        if (!window.isVisible()) {
            ControlChunkView.selected = null; // 用 × 关闭
        }
        return used || window.contains(mx, my);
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
