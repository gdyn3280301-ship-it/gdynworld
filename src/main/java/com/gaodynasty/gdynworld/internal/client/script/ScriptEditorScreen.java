package com.gaodynasty.gdynworld.internal.client.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.ui.TextButton;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.client.ui.UiWindow;
import com.gaodynasty.gdynworld.internal.script.ScriptNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The script wand's editor (LDLib2 style): available scripts on the left (search at the top),
 * enabled ones on the right. Click left = add (the same script may be added several times),
 * click right = remove, drag on the right = reorder. Scripts that failed to compile show in red
 * with their errors on hover and can't be added.
 */
public class ScriptEditorScreen extends Screen {
    private static final int W = 300;
    private static final int CONTENT_H = 190;
    private static final int ROW = 13;
    private static final int PAD = 4;

    private final ScriptNet.OpenEditorPayload data;
    private final boolean building;
    private final List<String> enabled;
    private UiWindow window;
    private EditBox search;
    private int dragIndex = -1;
    private double dragStartY;
    private boolean dragging;
    private int leftScroll;
    private int rightScroll;

    public ScriptEditorScreen(ScriptNet.OpenEditorPayload data) {
        super(Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.title"));
        this.data = data;
        this.building = data.npcId() < 0;
        this.enabled = new ArrayList<>(data.current());
    }

    @Override
    protected void init() {
        Component title = building
                ? Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.title_building", data.buildingType())
                : Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.title_npc", data.targetName());
        window = new UiWindow("script_editor", title, (width - W) / 2, (height - CONTENT_H) / 2 - UiWindow.TITLE_HEIGHT,
                W, CONTENT_H, false, false, true, true);
        window.setVisible(true);
        window.clampTo(width, height);
        search = new EditBox(font, 0, 0, 100, 12, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.search"));
        search.setHint(Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.search"));
        search.setBordered(false);
        search.setResponder(s -> leftScroll = 0);
        addRenderableWidget(search);
        addRenderableWidget(new TextButton(0, 0, 60, 16, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.save"), this::save));
        addRenderableWidget(new TextButton(0, 0, 60, 16, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.cancel"), this::onClose));
    }

    private void save() {
        PacketDistributor.sendToServer(new ScriptNet.SetScriptsPayload(data.npcId(), data.buildingType(), List.copyOf(enabled)));
        onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- layout ----

    private int colW() {
        return (window.contentWidth() - PAD * 3) / 2;
    }

    private int leftX() {
        return window.contentX() + PAD;
    }

    private int rightX() {
        return leftX() + colW() + PAD;
    }

    private int listTop() {
        return window.contentY() + PAD + 16;
    }

    private int listBottom() {
        return window.contentY() + window.contentHeight() - PAD - 20;
    }

    private int visibleRows() {
        return (listBottom() - listTop() - 2) / ROW;
    }

    private List<ScriptNet.CatalogEntry> available() {
        String q = search.getValue().trim().toLowerCase(Locale.ROOT);
        List<ScriptNet.CatalogEntry> out = new ArrayList<>();
        for (ScriptNet.CatalogEntry e : data.catalog()) {
            boolean broken = !e.error().isEmpty();
            if (!broken && e.building() != building) {
                continue;
            }
            String shown = ScriptText.scriptName(e.name()).getString().toLowerCase(Locale.ROOT);
            if (q.isEmpty() || e.name().toLowerCase(Locale.ROOT).contains(q) || shown.contains(q)) {
                out.add(e);
            }
        }
        return out;
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderTransparentBackground(g);
        window.render(g, font, mouseX, mouseY);
        if (!window.isVisible()) {
            onClose();
            return;
        }
        int lx = leftX(), rx = rightX(), cw = colW();
        int top = listTop(), bottom = listBottom();
        g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.available"), lx, window.contentY() + PAD + 4, UiTheme.TEXT_SUBTLE, false);
        g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.enabled", enabled.size()), rx, window.contentY() + PAD + 4, UiTheme.TEXT_SUBTLE, false);
        // Search box sits at the top right of the left column.
        search.setX(lx + cw - 70);
        search.setY(window.contentY() + PAD + 4);
        search.setWidth(68);
        UiDraw.sunken(g, lx + cw - 72, window.contentY() + PAD + 1, 72, 13, UiTheme.WELL_DARK, 1.0F);

        UiDraw.sunken(g, lx, top, cw, bottom - top, UiTheme.WELL, 1.0F);
        UiDraw.sunken(g, rx, top, cw, bottom - top, UiTheme.WELL, 1.0F);

        Component tooltip = null;
        List<FormattedCharSequence> tooltipLines = null;
        // Left: available.
        List<ScriptNet.CatalogEntry> list = available();
        g.enableScissor(lx + 1, top + 1, lx + cw - 1, bottom - 1);
        for (int i = 0; i < list.size() - leftScroll && i < visibleRows(); i++) {
            ScriptNet.CatalogEntry e = list.get(i + leftScroll);
            int y = top + 2 + i * ROW;
            boolean hot = mouseX >= lx && mouseX < lx + cw && mouseY >= y && mouseY < y + ROW;
            boolean broken = !e.error().isEmpty();
            if (hot) {
                g.fill(lx + 1, y, lx + cw - 1, y + ROW, 0x30FFFFFF);
                tooltipLines = describe(e);
            }
            g.drawString(font, font.plainSubstrByWidth(ScriptText.scriptName(e.name()).getString(), cw - 22), lx + 5, y + 3,
                    broken ? 0xFFFF6A5F : UiTheme.TEXT, false);
            if (!broken) {
                g.drawString(font, "+", lx + cw - 10, y + 3, hot ? UiTheme.ACCENT_HOVER : UiTheme.TEXT_SUBTLE, false);
            }
        }
        g.disableScissor();

        // Right: enabled (drag to reorder).
        int dropAt = dragging ? dropIndex(mouseY) : -1;
        g.enableScissor(rx + 1, top + 1, rx + cw - 1, bottom - 1);
        for (int i = 0; i < enabled.size() - rightScroll && i < visibleRows(); i++) {
            int index = i + rightScroll;
            String name = enabled.get(index);
            int y = top + 2 + i * ROW;
            boolean hot = !dragging && mouseX >= rx && mouseX < rx + cw && mouseY >= y && mouseY < y + ROW;
            if (dragging && index == dragIndex) {
                g.fill(rx + 1, y, rx + cw - 1, y + ROW, 0x20FFFFFF);
            } else if (hot) {
                g.fill(rx + 1, y, rx + cw - 1, y + ROW, 0x30FFFFFF);
                ScriptNet.CatalogEntry e = find(name);
                tooltipLines = e != null ? describe(e) : List.of(Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.missing").getVisualOrderText());
            }
            boolean known = find(name) != null;
            g.drawString(font, (index + 1) + ". " + font.plainSubstrByWidth(ScriptText.scriptName(name).getString(), cw - 30), rx + 5, y + 3,
                    known ? UiTheme.TEXT : 0xFFFFB347, false);
            g.drawString(font, "×", rx + cw - 10, y + 3, hot ? 0xFFFF6A5F : UiTheme.TEXT_SUBTLE, false);
        }
        if (dropAt >= 0) {
            int y = top + 2 + (dropAt - rightScroll) * ROW;
            g.fill(rx + 2, y - 1, rx + cw - 2, y + 1, UiTheme.ACCENT);
        }
        g.disableScissor();

        // Buttons.
        int by = window.contentY() + window.contentHeight() - PAD - 16;
        renderables.stream().filter(r -> r instanceof TextButton).map(r -> (TextButton) r).forEach(b -> {
            boolean save = b.getMessage().getString().equals(Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.save").getString());
            b.setPosition(window.contentX() + window.contentWidth() - PAD - (save ? 124 : 60), by);
        });
        g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.hint"), window.contentX() + PAD, by + 4, UiTheme.TEXT_SUBTLE, false);

        super.render(g, mouseX, mouseY, partialTick);
        if (tooltipLines != null) {
            g.renderTooltip(font, tooltipLines, mouseX, mouseY);
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // drawn in render() so the window is under the widgets
    }

    private List<FormattedCharSequence> describe(ScriptNet.CatalogEntry e) {
        List<FormattedCharSequence> lines = new ArrayList<>();
        lines.add(ScriptText.scriptName(e.name()).getVisualOrderText());
        if (!e.error().isEmpty()) {
            lines.add(Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.error").withStyle(net.minecraft.ChatFormatting.RED).getVisualOrderText());
            for (String line : e.error().split("\n")) {
                lines.addAll(font.split(Component.literal(line).withStyle(net.minecraft.ChatFormatting.RED), 260));
            }
            return lines;
        }
        if (e.effects().isEmpty()) {
            lines.add(Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.no_skills").withStyle(net.minecraft.ChatFormatting.GRAY).getVisualOrderText());
        }
        for (String id : e.effects()) {
            String key = e.name() + "." + id;
            lines.add(Component.literal("• ").append(ScriptText.skillName(key)).withStyle(net.minecraft.ChatFormatting.AQUA).getVisualOrderText());
            Component desc = ScriptText.skillDescription(key);
            if (desc != null) {
                lines.addAll(font.split(desc.copy().withStyle(net.minecraft.ChatFormatting.GRAY), 240));
            }
        }
        return lines;
    }

    @org.jetbrains.annotations.Nullable
    private ScriptNet.CatalogEntry find(String name) {
        for (ScriptNet.CatalogEntry e : data.catalog()) {
            if (e.name().equals(name) && e.error().isEmpty()) {
                return e;
            }
        }
        return null;
    }

    private int dropIndex(double mouseY) {
        int i = (int) Math.floor((mouseY - listTop() - 2 + ROW / 2.0) / ROW) + rightScroll;
        return Math.max(0, Math.min(enabled.size(), i));
    }

    // ---- input ----

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) {
            return true;
        }
        if (window.mouseClicked(mx, my, button)) {
            return true;
        }
        if (button != 0) {
            return false;
        }
        int lx = leftX(), rx = rightX(), cw = colW(), top = listTop();
        if (my >= top && my < listBottom()) {
            int row = (int) ((my - top - 2) / ROW);
            if (mx >= lx && mx < lx + cw) {
                List<ScriptNet.CatalogEntry> list = available();
                int index = row + leftScroll;
                if (row >= 0 && row < visibleRows() && index < list.size() && list.get(index).error().isEmpty()) {
                    enabled.add(list.get(index).name());
                    click();
                }
                return true;
            }
            if (mx >= rx && mx < rx + cw) {
                int index = row + rightScroll;
                if (row >= 0 && row < visibleRows() && index < enabled.size()) {
                    dragIndex = index;
                    dragStartY = my;
                    dragging = false;
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (dragIndex >= 0 && Math.abs(my - dragStartY) > 3) {
            dragging = true;
            return true;
        }
        if (window.mouseDragged(mx, my)) {
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (dragIndex >= 0) {
            if (dragging) {
                int to = dropIndex(my);
                String moved = enabled.remove(dragIndex);
                enabled.add(to > dragIndex ? to - 1 : to, moved);
            } else {
                // A click without dragging on the right side: the × removes it.
                int rx = rightX(), cw = colW();
                if (mx >= rx + cw - 16) {
                    enabled.remove(dragIndex);
                    click();
                }
            }
            dragIndex = -1;
            dragging = false;
            return true;
        }
        window.mouseReleased();
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int step = sy > 0 ? -1 : 1;
        if (mx < rightX()) {
            leftScroll = Math.max(0, Math.min(Math.max(0, available().size() - visibleRows()), leftScroll + step));
        } else {
            rightScroll = Math.max(0, Math.min(Math.max(0, enabled.size() - visibleRows()), rightScroll + step));
        }
        return true;
    }

    private static void click() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}
