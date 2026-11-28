package com.gaodynasty.gdynworld.internal.client.building;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.BuildingCategory;
import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.BuildingWand;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.building.WandActionPayload;
import com.gaodynasty.gdynworld.internal.building.WandActionPayload.Action;
import com.gaodynasty.gdynworld.internal.building.WandState;
import com.gaodynasty.gdynworld.internal.client.ui.TextButton;
import com.gaodynasty.gdynworld.internal.client.ui.UiCursor;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.client.ui.UiWindow;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Building wand window (LDLib2 style) with one tab per wand mode:
 * <ul>
 *   <li>Select: selection size, name + category, save as building, clear.</li>
 *   <li>Place: saved buildings (pick one), rotation, height, register-or-paste, and rename /
 *       change category / delete for the picked type.</li>
 *   <li>Edit: the building picked in the world: update its blueprint from what stands now,
 *       unregister it (blocks stay), or demolish it.</li>
 * </ul>
 */
public final class BuildingWandScreen extends Screen {
    private static final int WIDTH = 262;
    private static final int CONTENT_HEIGHT = 196;
    private static final int PAD = 6;
    private static final int ROW = 12;
    private static final int LIST_Y = 22;
    private static final int LIST_H = 88;

    private UiWindow window;
    private EditBox nameBox;
    private final List<AbstractWidget> selectWidgets = new ArrayList<>();
    private final List<AbstractWidget> placeWidgets = new ArrayList<>();
    private final List<AbstractWidget> editWidgets = new ArrayList<>();
    private TextButton[] tabs;
    private TextButton saveButton, clearButton, categoryButton;
    private TextButton rotLeft, rotRight, down, up, registerButton, renameButton, typeCategoryButton, deleteButton;
    private TextButton updateButton, unregisterButton, demolishButton, dropTargetButton;
    private BuildingCategory category = BuildingCategory.CONSTRUCTIBLE;
    private int scroll;
    private boolean draggingWindow;
    private boolean confirmDelete;

    public BuildingWandScreen() {
        super(Component.translatable("gui." + GdynWorld.MOD_ID + ".wand.title"));
    }

    private WandState state() {
        ItemStack wand = BuildingWandClient.heldWand();
        return wand != null ? BuildingWand.state(wand) : WandState.EMPTY;
    }

    private static Component t(String key, Object... args) {
        return Component.translatable("gui." + GdynWorld.MOD_ID + ".wand." + key, args);
    }

    private static void send(WandActionPayload payload) {
        PacketDistributor.sendToServer(payload);
    }

    @Nullable
    private BuildingType pickedType() {
        return state().building().map(ClientBuildings::type).orElse(null);
    }

    private <T extends AbstractWidget> T add(List<AbstractWidget> group, T widget) {
        addRenderableWidget(widget);
        if (group != null) {
            group.add(widget);
        }
        return widget;
    }

    @Override
    protected void init() {
        window = new UiWindow("building_wand", title, (width - WIDTH) / 2, (height - CONTENT_HEIGHT) / 2 - UiWindow.TITLE_HEIGHT,
                WIDTH, CONTENT_HEIGHT, false, false, true, true);
        window.setVisible(true);
        window.clampTo(width, height);
        selectWidgets.clear();
        placeWidgets.clear();
        editWidgets.clear();

        WandState.Mode[] modes = WandState.Mode.values();
        tabs = new TextButton[modes.length];
        for (int i = 0; i < modes.length; i++) {
            WandState.Mode m = modes[i];
            tabs[i] = add(null, new TextButton(0, 0, 80, 14, () -> Component.translatable(m.translationKey()),
                    () -> send(new WandActionPayload(Action.SET_MODE, m.ordinal())), () -> state().mode() == m));
        }

        String oldName = nameBox != null ? nameBox.getValue() : "";
        nameBox = new EditBox(font, 0, 0, 150, 10, t("name"));
        nameBox.setBordered(false);
        nameBox.setMaxLength(32);
        nameBox.setValue(oldName);
        nameBox.setHint(t("name_hint"));
        addRenderableWidget(nameBox);

        // Select tab.
        categoryButton = add(selectWidgets, new TextButton(0, 0, 86, 14, () -> Component.translatable(category.translationKey()),
                () -> category = BuildingCategory.byId((category.ordinal() + 1) % BuildingCategory.values().length), () -> false));
        saveButton = add(selectWidgets, new TextButton(0, 0, 122, 14, t("save"),
                () -> send(new WandActionPayload(Action.SAVE, nameBox.getValue(), category.ordinal()))));
        clearButton = add(selectWidgets, new TextButton(0, 0, 122, 14, t("clear_selection"),
                () -> send(new WandActionPayload(Action.CLEAR_SELECTION))));

        // Place tab.
        rotLeft = add(placeWidgets, new TextButton(0, 0, 16, 14, Component.literal("<"), () -> send(new WandActionPayload(Action.ROTATE, -1))));
        rotRight = add(placeWidgets, new TextButton(0, 0, 16, 14, Component.literal(">"), () -> send(new WandActionPayload(Action.ROTATE, 1))));
        down = add(placeWidgets, new TextButton(0, 0, 16, 14, Component.literal("-"), () -> send(new WandActionPayload(Action.OFFSET_Y, -1))));
        up = add(placeWidgets, new TextButton(0, 0, 16, 14, Component.literal("+"), () -> send(new WandActionPayload(Action.OFFSET_Y, 1))));
        registerButton = add(placeWidgets, new TextButton(0, 0, 92, 14,
                () -> t(state().register() ? "register_on" : "register_off"),
                () -> send(new WandActionPayload(Action.SET_REGISTER, state().register() ? 0 : 1)), () -> state().register()));
        renameButton = add(placeWidgets, new TextButton(0, 0, 80, 14, t("rename"), () -> {
            BuildingType type = pickedType();
            if (type != null && !nameBox.getValue().isBlank()) {
                send(new WandActionPayload(Action.RENAME_TYPE, type.id().toString(), nameBox.getValue(), 0, net.minecraft.core.BlockPos.ZERO));
            }
        }));
        typeCategoryButton = add(placeWidgets, new TextButton(0, 0, 86, 14,
                () -> pickedType() != null ? Component.translatable(pickedType().category().translationKey()) : t("category"),
                () -> {
                    BuildingType type = pickedType();
                    if (type != null) {
                        int next = (type.category().ordinal() + 1) % BuildingCategory.values().length;
                        send(new WandActionPayload(Action.SET_CATEGORY, type.id().toString(), next));
                    }
                }, () -> false));
        deleteButton = add(placeWidgets, new TextButton(0, 0, 80, 14,
                () -> t(confirmDelete ? "delete_confirm" : "delete_type"), () -> {
                    BuildingType type = pickedType();
                    if (type == null) {
                        return;
                    }
                    if (confirmDelete) {
                        send(new WandActionPayload(Action.DELETE_TYPE, type.id().toString(), 0));
                        confirmDelete = false;
                    } else {
                        confirmDelete = true;
                    }
                }, () -> confirmDelete));

        // Edit tab.
        updateButton = add(editWidgets, new TextButton(0, 0, 122, 14, t("update_blueprint"),
                () -> send(new WandActionPayload(Action.UPDATE_BLUEPRINT))));
        unregisterButton = add(editWidgets, new TextButton(0, 0, 122, 14, t("unregister"),
                () -> send(new WandActionPayload(Action.UNREGISTER))));
        demolishButton = add(editWidgets, new TextButton(0, 0, 122, 14, t("demolish"),
                () -> send(new WandActionPayload(Action.DEMOLISH))));
        dropTargetButton = add(editWidgets, new TextButton(0, 0, 122, 14, t("drop_target"),
                () -> send(new WandActionPayload(Action.CLEAR_TARGET))));
        layout();
    }

    /** Positions follow the (draggable) window; only the current tab's widgets are shown. */
    private void layout() {
        int x = window.contentX() + PAD, y = window.contentY() + PAD;
        WandState s = state();
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setPosition(x + i * 83, y);
        }
        int body = y + 20;
        for (AbstractWidget w : selectWidgets) {
            w.visible = s.mode() == WandState.Mode.SELECT;
        }
        for (AbstractWidget w : placeWidgets) {
            w.visible = s.mode() == WandState.Mode.PLACE;
        }
        for (AbstractWidget w : editWidgets) {
            w.visible = s.mode() == WandState.Mode.EDIT;
        }
        nameBox.visible = s.mode() != WandState.Mode.EDIT;

        switch (s.mode()) {
            case SELECT -> {
                nameBox.setPosition(x + 4, body + 20);
                categoryButton.setPosition(x + 160, body + 17);
                saveButton.setPosition(x, body + 38);
                clearButton.setPosition(x + 126, body + 38);
                saveButton.active = s.pos1().isPresent() && s.pos2().isPresent() && !nameBox.getValue().isBlank();
            }
            case PLACE -> {
                int row = body + LIST_Y + LIST_H + 4;
                rotLeft.setPosition(x, row);
                rotRight.setPosition(x + 58, row);
                down.setPosition(x + 80, row);
                up.setPosition(x + 136, row);
                registerButton.setPosition(x + 158, row);
                nameBox.setPosition(x + 4, row + 21);
                renameButton.setPosition(x + 158, row + 18);
                typeCategoryButton.setPosition(x, row + 36);
                deleteButton.setPosition(x + 158, row + 36);
                boolean picked = pickedType() != null;
                renameButton.active = picked && !nameBox.getValue().isBlank();
                typeCategoryButton.active = picked;
                deleteButton.active = picked;
                if (!picked) {
                    confirmDelete = false;
                }
            }
            case EDIT -> {
                updateButton.setPosition(x, body + 44);
                unregisterButton.setPosition(x + 126, body + 44);
                demolishButton.setPosition(x, body + 62);
                dropTargetButton.setPosition(x + 126, body + 62);
                boolean hasTarget = s.target().isPresent();
                updateButton.active = hasTarget;
                unregisterButton.active = hasTarget;
                demolishButton.active = hasTarget;
                dropTargetButton.active = hasTarget;
            }
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        UiCursor.beginFrame();
        layout();
        super.render(g, mouseX, mouseY, partialTick);
        UiCursor.apply();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        window.render(g, font, mouseX, mouseY);
        int x = window.contentX() + PAD, y = window.contentY() + PAD;
        int w = window.contentWidth() - PAD * 2;
        int body = y + 20;
        WandState s = state();
        g.fill(x, body - 3, x + w, body - 2, UiTheme.BEVEL_DARK);
        g.fill(x, body - 2, x + w, body - 1, UiTheme.BEVEL_LIGHT);

        switch (s.mode()) {
            case SELECT -> {
                Component selection;
                if (s.pos1().isPresent() && s.pos2().isPresent()) {
                    var a = s.pos1().get();
                    var b = s.pos2().get();
                    selection = t("selection_size", Math.abs(a.getX() - b.getX()) + 1, Math.abs(a.getY() - b.getY()) + 1,
                            Math.abs(a.getZ() - b.getZ()) + 1);
                } else {
                    selection = t("selection_none");
                }
                g.drawString(font, t("selection"), x, body + 4, UiTheme.TEXT_SUBTLE, false);
                g.drawString(font, selection, x + 36, body + 4, UiTheme.TEXT, false);
                UiDraw.sunken(g, x, body + 16, 156, 16, UiTheme.WELL_DARK, 1.0F);
                drawKeys(g, x, body + 62, w, "keys_select_long");
            }
            case PLACE -> drawPlace(g, s, x, body, w, mouseX, mouseY);
            case EDIT -> {
                ClientBuildings.View target = s.target().flatMap(id -> ClientBuildings.buildings().stream()
                        .filter(v -> v.id().equals(id)).findFirst()).orElse(null);
                if (target == null) {
                    g.drawString(font, t("edit_none"), x, body + 4, UiTheme.TEXT_SUBTLE, false);
                } else {
                    BuildingType type = ClientBuildings.type(target.typeId());
                    var b = target.bounds();
                    g.drawString(font, type != null ? type.displayName().getString() : target.typeId().toString(), x, body + 4, UiTheme.TEXT, false);
                    g.drawString(font, t("edit_info", Math.round(target.completeness() * 100), b.minX(), b.minY(), b.minZ()),
                            x, body + 16, UiTheme.TEXT_SUBTLE, false);
                    g.drawString(font, t("edit_update_note"), x, body + 28, UiTheme.TEXT_SUBTLE, false);
                }
                drawKeys(g, x, body + 86, w, "keys_edit_long");
            }
        }
    }

    private void drawPlace(GuiGraphics g, WandState s, int x, int body, int w, int mouseX, int mouseY) {
        g.drawString(font, t("list"), x, body + 4, UiTheme.TEXT_SUBTLE, false);
        int listY = body + LIST_Y;
        UiDraw.sunken(g, x, listY, w, LIST_H, UiTheme.WELL, 1.0F);
        List<BuildingType> types = ClientBuildings.types();
        int visibleRows = (LIST_H - 4) / ROW;
        scroll = Mth.clamp(scroll, 0, Math.max(0, types.size() - visibleRows));
        g.enableScissor(x + 1, listY + 1, x + w - 1, listY + LIST_H - 1);
        if (types.isEmpty()) {
            g.drawString(font, t("list_empty"), x + 4, listY + 4, UiTheme.TEXT_SUBTLE, false);
        }
        for (int i = 0; i < visibleRows && scroll + i < types.size(); i++) {
            BuildingType type = types.get(scroll + i);
            int ry = listY + 2 + i * ROW;
            boolean picked = s.building().map(type.id()::equals).orElse(false);
            boolean hover = mouseX >= x && mouseX < x + w && mouseY >= ry && mouseY < ry + ROW;
            if (picked) {
                g.fill(x + 2, ry, x + w - 2, ry + ROW, UiTheme.ACCENT);
            } else if (hover) {
                g.fill(x + 2, ry, x + w - 2, ry + ROW, 0x30FFFFFF);
            }
            g.drawString(font, font.plainSubstrByWidth(type.displayName().getString(), 110), x + 5, ry + 2, UiTheme.TEXT, false);
            Component info = Component.translatable(type.category().translationKey()).copy()
                    .append("  " + type.size().getX() + "×" + type.size().getY() + "×" + type.size().getZ());
            g.drawString(font, info, x + w - 5 - font.width(info), ry + 2, picked ? UiTheme.TEXT : UiTheme.TEXT_SUBTLE, false);
        }
        g.disableScissor();

        int row = listY + LIST_H + 4;
        Component rotation = t("rotation", s.rotation() * 90);
        g.drawString(font, rotation, x + 17 + (41 - font.width(rotation)) / 2, row + 3, UiTheme.TEXT, false);
        Component height = t("height", s.offsetY());
        g.drawString(font, height, x + 97 + (39 - font.width(height)) / 2, row + 3, UiTheme.TEXT, false);
        UiDraw.sunken(g, x, row + 18, 154, 16, UiTheme.WELL_DARK, 1.0F);
    }

    private void drawKeys(GuiGraphics g, int x, int y, int w, String key) {
        List<net.minecraft.util.FormattedCharSequence> lines = font.split(t(key), w);
        for (int i = 0; i < lines.size(); i++) {
            g.drawString(font, lines.get(i), x, y + i * 10, UiTheme.TEXT_SUBTLE, false);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (window.mouseClicked(mouseX, mouseY, button)) {
            draggingWindow = window.isInteracting();
            if (!window.isVisible()) {
                onClose();
            }
            return true;
        }
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (state().mode() != WandState.Mode.PLACE || button != 0) {
            return false;
        }
        int x = window.contentX() + PAD, listY = window.contentY() + PAD + 20 + LIST_Y;
        int w = window.contentWidth() - PAD * 2;
        if (mouseX >= x && mouseX < x + w && mouseY >= listY + 2 && mouseY < listY + LIST_H - 2) {
            int index = scroll + (int) ((mouseY - listY - 2) / ROW);
            List<BuildingType> types = ClientBuildings.types();
            if (index >= 0 && index < types.size()) {
                BuildingType type = types.get(index);
                boolean already = state().building().map(type.id()::equals).orElse(false);
                send(new WandActionPayload(Action.SELECT_TYPE, already ? "" : type.id().toString(), 0));
                nameBox.setValue(already ? "" : type.name());
                confirmDelete = false;
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingWindow && window.mouseDragged(mouseX, mouseY)) {
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        draggingWindow = false;
        window.mouseReleased();
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll -= (int) Math.signum(scrollY);
        return true;
    }

    @Override
    public void removed() {
        UiCursor.reset();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
