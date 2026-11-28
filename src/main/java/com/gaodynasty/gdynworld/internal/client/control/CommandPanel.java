package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.npc.NpcStatDraw;
import com.gaodynasty.gdynworld.internal.client.ui.CommandButton;
import com.gaodynasty.gdynworld.internal.client.ui.UiCursor;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiIcons;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.client.ui.UiToolbar;
import com.gaodynasty.gdynworld.internal.client.ui.UiWindow;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * Unit window of control mode (LDLib2 style; move, resize, collapse, close).
 * <ul>
 *   <li>Left well: one NPC → portrait (click = open its detail view), name, level, current
 *       action, stat bars; several → portrait grid with health bars (click one = select just it).</li>
 *   <li>A full-height gap between the two wells that you drag left/right.</li>
 *   <li>Right well: command buttons, reflowed to its width.</li>
 * </ul>
 * Hovering a portrait outlines that NPC in the world.
 */
final class CommandPanel implements ControlWindow {
    private static final int DEFAULT_WIDTH = 380;
    private static final int SCROLL_STEP = 12;
    private static final int DEFAULT_CONTENT_HEIGHT = 54;
    private static final int GAP_ABOVE_TOOLBAR = 2;
    private static final int WELL_INSET = 2;
    private static final int PADDING = 5;
    private static final int SPLITTER = 4;

    private static final int BUTTON = 20;
    private static final int BUTTON_GAP = 2;
    private static final int MIN_RIGHT = BUTTON + PADDING * 2;
    private static final int MIN_LEFT = 90;

    private static final int PORTRAIT = 36;
    private static final int TILE_W = 17;
    private static final int TILE_H = 19;

    /** Width of the command well, remembered for the session. */
    private static int rightWidth = 6 * BUTTON + 5 * BUTTON_GAP + PADDING * 2;

    /** Left well scroll (pixels) and right well scroll (button rows), with what was laid out last frame. */
    private int leftScroll;
    private int leftContent;
    private int rightRowScroll;
    private int rightRows;
    private int rightVisibleRows = 1;
    /** Last drawn well rectangles (x0, y0, x1, y1): hit tests only count inside them. */
    private final int[] leftWell = new int[4];
    private final int[] rightWell = new int[4];

    private static boolean inside(int[] r, double mx, double my) {
        return mx >= r[0] && mx < r[2] && my >= r[1] && my < r[3];
    }

    private record Hit(int x0, int y0, int x1, int y1, int npcId, boolean portrait) {
        boolean contains(double mx, double my) {
            return mx >= x0 && mx < x1 && my >= y0 && my < y1;
        }
    }

    private final UiWindow window;
    private final List<CommandButton> commands;
    /** Commands shown instead while buildings are selected. */
    private final List<CommandButton> buildingCommands;
    private final List<Hit> hits = new ArrayList<>();

    /** A building tile (resident -1) or a resident face in the building view. */
    private record BHit(int x0, int y0, int x1, int y1, java.util.UUID building, int resident) {
        boolean contains(double mx, double my) {
            return mx >= x0 && mx < x1 && my >= y0 && my < y1;
        }
    }

    private final List<BHit> buildingHits = new ArrayList<>();
    private static final java.util.Map<net.minecraft.resources.ResourceLocation, net.minecraft.world.item.ItemStack> ICONS = new java.util.HashMap<>();

    static void evictSelected() {
        ControlSelection.buildingViews().forEach(v -> ControlCommands.buildingAction(
                com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action.EVICT_ALL, v.id(), 0));
    }

    static void demolishSelected() {
        ControlSelection.buildingViews().forEach(v -> ControlCommands.buildingAction(
                com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action.DEMOLISH, v.id(), 0));
    }

    /** Skill slot hotkey: casts the {@code slot}-th skill shown for the selection (if any unit can). */
    void castSlot(int slot) {
        List<SkillGroup> groups = skillGroups(ControlSelection.npcs());
        if (slot < groups.size() && !groups.get(slot).passive() && groups.get(slot).usable() > 0) {
            cast(groups.get(slot));
        }
    }

    private static void cast(SkillGroup group) {
        List<Integer> ids = ControlSelection.ids();
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new com.gaodynasty.gdynworld.internal.script.ScriptNet.CastPayload(
                group.key(), ids.size() > com.gaodynasty.gdynworld.internal.script.ScriptNet.MAX_WATCH
                        ? ids.subList(0, com.gaodynasty.gdynworld.internal.script.ScriptNet.MAX_WATCH) : ids));
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    /** Selected buildings stop being buildings (the blocks stay). */
    static void abandonSelected() {
        ControlSelection.buildingViews().forEach(v -> ControlCommands.buildingAction(
                com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action.ABANDON, v.id(), 0));
        ControlSelection.clear();
    }

    private List<CommandButton> active() {
        return ControlSelection.hasBuildings() ? buildingCommands : commands;
    }
    private final IntConsumer onOpenView;
    private boolean draggingSplitter;
    private double splitterGrab;
    private int splitterStart;

    CommandPanel(int screenWidth, int screenHeight, Runnable onMove, Runnable onStop, Runnable onDig, Runnable onDetail,
                 IntConsumer onOpenView, BooleanSupplier moveArmed, BooleanSupplier digArmed,
                 java.util.function.Consumer<java.util.UUID> onOpenBuilding, Runnable onBuildings, BooleanSupplier buildingsOpen) {
        this.onOpenView = onOpenView;
        buildingCommands = List.of(
                new CommandButton(0, 0, BUTTON, UiIcons.INVENTORY,
                        Component.translatable("gui." + GdynWorld.MOD_ID + ".command.building_detail"),
                        ControlModeKeys.NPC_DETAIL::getTranslatedKeyMessage, () -> {
                            var views = ControlSelection.buildingViews();
                            if (!views.isEmpty()) {
                                onOpenBuilding.accept(views.get(0).id());
                            }
                        }, () -> false),
                new CommandButton(0, 0, BUTTON, UiIcons.UNITS,
                        Component.translatable("gui." + GdynWorld.MOD_ID + ".command.evict_all"),
                        ControlModeKeys.EVICT_ALL::getTranslatedKeyMessage, CommandPanel::evictSelected, () -> false),
                new CommandButton(0, 0, BUTTON, UiIcons.DIG,
                        Component.translatable("gui." + GdynWorld.MOD_ID + ".command.demolish"),
                        ControlModeKeys.DEMOLISH::getTranslatedKeyMessage, CommandPanel::demolishSelected, () -> false),
                new CommandButton(0, 0, BUTTON, UiIcons.STOP,
                        Component.translatable("gui." + GdynWorld.MOD_ID + ".command.abandon"),
                        () -> shortKey(ControlModeKeys.ABANDON_BUILDING), CommandPanel::abandonSelected, () -> false));
        int totalHeight = UiWindow.TITLE_HEIGHT + DEFAULT_CONTENT_HEIGHT + UiWindow.BORDER;
        window = new UiWindow("units", Component.empty(),
                (screenWidth - DEFAULT_WIDTH) / 2, screenHeight - UiToolbar.HEIGHT - GAP_ABOVE_TOOLBAR - totalHeight,
                DEFAULT_WIDTH, DEFAULT_CONTENT_HEIGHT, true, true, true, true);
        window.clampTo(screenWidth, screenHeight);
        commands = List.of(
                new CommandButton(0, 0, BUTTON, UiIcons.MOVE,
                        Component.translatable("gui." + GdynWorld.MOD_ID + ".command.move"),
                        ControlModeKeys.MOVE::getTranslatedKeyMessage, onMove, moveArmed),
                new CommandButton(0, 0, BUTTON, UiIcons.STOP,
                        Component.translatable("gui." + GdynWorld.MOD_ID + ".command.stop"),
                        ControlModeKeys.STOP::getTranslatedKeyMessage, onStop, () -> false),
                new CommandButton(0, 0, BUTTON, UiIcons.ATTACK,
                        Component.translatable("gui." + GdynWorld.MOD_ID + ".command.attack"),
                        ControlModeKeys.ATTACK::getTranslatedKeyMessage, ControlAttack::toggle, () -> ControlAttack.armed),
                new CommandButton(0, 0, BUTTON, UiIcons.HOLD,
                        Component.translatable("gui." + GdynWorld.MOD_ID + ".command.hold"),
                        ControlModeKeys.HOLD::getTranslatedKeyMessage, ControlCommands::hold, () -> false),
                new CommandButton(0, 0, BUTTON, UiIcons.DIG,
                        Component.translatable("gui." + GdynWorld.MOD_ID + ".command.dig"),
                        () -> shortKey(ControlModeKeys.DESTROY_MODIFIER), onDig, digArmed),
                new CommandButton(0, 0, BUTTON, UiIcons.BUILD,
                        Component.translatable("gui." + GdynWorld.MOD_ID + ".command.build"),
                        () -> shortKey(ControlModeKeys.BUILD_MODIFIER), ControlBuild::toggleArmed, () -> ControlBuild.armed),
                new CommandButton(0, 0, BUTTON, UiIcons.BUILDINGS,
                        Component.translatable("gui." + GdynWorld.MOD_ID + ".command.buildings"),
                        ControlModeKeys.BUILDINGS::getTranslatedKeyMessage, onBuildings, buildingsOpen),
                new CommandButton(0, 0, BUTTON, UiIcons.DETAIL,
                        Component.translatable("gui." + GdynWorld.MOD_ID + ".command.detail"),
                        ControlModeKeys.NPC_DETAIL::getTranslatedKeyMessage, onDetail, () -> false));
    }

    /** Wheel over a well scrolls that well (the one under the mouse). */
    @Override
    public boolean mouseScrolled(double mx, double my, double amount) {
        if (!window.isOpen()) {
            return window.contains(mx, my);
        }
        if (inside(leftWell, mx, my)) {
            int max = Math.max(0, leftContent - (leftWell[3] - leftWell[1]));
            leftScroll = Mth.clamp(leftScroll - (int) Math.signum(amount) * SCROLL_STEP, 0, max);
        } else if (inside(rightWell, mx, my)) {
            rightRowScroll = Mth.clamp(rightRowScroll - (int) Math.signum(amount), 0, Math.max(0, rightRows - rightVisibleRows));
        }
        return window.contains(mx, my);
    }

    @Override
    public UiWindow window() {
        return window;
    }

    /** Short hotkey label for modifier keys ("Ctrl", "Alt", "Shft"); other keys as bound. */
    private static Component shortKey(net.minecraft.client.KeyMapping mapping) {
        String s = switch (mapping.getKey().getValue()) {
            case org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_CONTROL, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_CONTROL -> "Ctrl";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_ALT, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_ALT -> "Alt";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_SHIFT, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SHIFT -> "Shft";
            default -> null;
        };
        return s != null ? Component.literal(s) : mapping.getTranslatedKeyMessage();
    }

    boolean isInteracting() {
        return window.isInteracting() || draggingSplitter;
    }

    /** NPC whose portrait is under the cursor, or -1. */
    int hoveredNpcId(double mx, double my) {
        if (!window.isOpen()) {
            return -1;
        }
        if (!inside(leftWell, mx, my)) {
            return -1;
        }
        for (Hit hit : hits) {
            if (hit.contains(mx, my)) {
                return hit.npcId;
            }
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (window.mouseClicked(mx, my, button)) {
            return true;
        }
        if (!window.isOpen()) {
            return window.contains(mx, my);
        }
        if (inside(rightWell, mx, my)) {
            for (CommandButton b : active()) {
                if (b.mouseClicked(mx, my, button)) {
                    return true;
                }
            }
            if (button == 0 && clickSkill(mx, my)) {
                return true;
            }
        }
        if (button == 0 && inside(leftWell, mx, my)) {
            for (BHit hit : buildingHits) {
                if (hit.contains(mx, my)) {
                    if (hit.resident >= 0) {
                        ControlCommands.buildingAction(com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action.EVICT,
                                hit.building, hit.resident);
                    } else {
                        ControlSelection.selectBuilding(hit.building);
                    }
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                    return true;
                }
            }
        }
        if (button == 0 && onSplitter(mx, my)) {
            draggingSplitter = true;
            splitterGrab = mx;
            splitterStart = rightWidth;
            return true;
        }
        if (button == 0 && inside(leftWell, mx, my)) {
            for (Hit hit : hits) {
                if (hit.contains(mx, my) && Minecraft.getInstance().level != null
                        && Minecraft.getInstance().level.getEntity(hit.npcId) instanceof GdynNpc npc) {
                    if (hit.portrait) {
                        onOpenView.accept(npc.getId()); // big portrait: open this unit's detail view
                    } else {
                        ControlSelection.selectOnly(npc);
                    }
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                    return true;
                }
            }
        }
        return window.contains(mx, my);
    }

    @Override
    public boolean mouseDragged(double mx, double my) {
        if (draggingSplitter) {
            rightWidth = clampRight(splitterStart - (int) Math.round(mx - splitterGrab));
            return true;
        }
        return window.mouseDragged(mx, my);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        for (CommandButton b : active()) {
            b.mouseReleased(mx, my, button);
        }
        boolean was = draggingSplitter;
        draggingSplitter = false;
        return window.mouseReleased() || was;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Font font = Minecraft.getInstance().font;
        hits.clear();
        List<GdynNpc> npcs = ControlSelection.npcs();
        List<com.gaodynasty.gdynworld.internal.building.ClientBuildings.View> selectedBuildings = ControlSelection.buildingViews();
        if (!selectedBuildings.isEmpty()) {
            window.setTitle(selectedBuildings.size() == 1
                    ? Component.translatable("gui." + GdynWorld.MOD_ID + ".window.building")
                    : Component.translatable("gui." + GdynWorld.MOD_ID + ".window.buildings_n", selectedBuildings.size()));
        } else {
            window.setTitle(npcs.size() <= 1
                    ? Component.translatable("gui." + GdynWorld.MOD_ID + ".window.unit")
                    : Component.translatable("gui." + GdynWorld.MOD_ID + ".window.units", npcs.size()));
        }
        window.render(g, font, mouseX, mouseY);
        if (!window.isOpen()) {
            return;
        }

        int cx = window.contentX(), cy = window.contentY();
        int cw = window.contentWidth(), ch = window.contentHeight();
        int sx = splitterX();
        int wellTop = cy + WELL_INSET, wellBottom = cy + ch - WELL_INSET;

        // Two sunken wells side by side; the gap between them is the splitter.
        int leftX = cx + WELL_INSET;
        UiDraw.sunken(g, leftX, wellTop, sx - leftX, wellBottom - wellTop, UiTheme.WELL, 1.0F);
        int rightX = sx + SPLITTER;
        UiDraw.sunken(g, rightX, wellTop, cx + cw - WELL_INSET - rightX, wellBottom - wellTop, UiTheme.WELL, 1.0F);
        boolean hot = draggingSplitter || onSplitter(mouseX, mouseY);
        if (hot) {
            g.fill(sx + 1, wellTop + 2, sx + SPLITTER - 1, wellBottom - 2, UiTheme.BEVEL_LIGHT);
            UiCursor.request(UiCursor.Shape.RESIZE_H);
        }

        // Left well: scrolls in pixels; content is laid out from (top - scroll) and clipped.
        leftWell[0] = leftX + 1;
        leftWell[1] = wellTop + 1;
        leftWell[2] = sx - 1;
        leftWell[3] = wellBottom - 1;
        int wellH = wellBottom - wellTop;
        int areaX = leftX + PADDING;
        int areaW = sx - PADDING - areaX - 3; // room for the scroll bar
        int cols0 = Math.max(1, areaW / TILE_W);
        leftContent = !selectedBuildings.isEmpty()
                ? (selectedBuildings.size() == 1 ? PADDING * 2 + PORTRAIT + 2 : tileRows(selectedBuildings.size(), cols0))
                : npcs.size() <= 1 ? PADDING * 2 + PORTRAIT + 10 : tileRows(npcs.size(), cols0);
        leftScroll = Mth.clamp(leftScroll, 0, Math.max(0, leftContent - wellH));
        int top = wellTop - leftScroll;
        g.enableScissor(leftWell[0], leftWell[1], leftWell[2], leftWell[3]);
        buildingHits.clear();
        if (!selectedBuildings.isEmpty()) {
            if (selectedBuildings.size() == 1) {
                buildingSingle(g, font, selectedBuildings.get(0), areaX, top, areaW, mouseX, mouseY);
            } else {
                buildingGroup(g, font, selectedBuildings, areaX, top, areaW, mouseX, mouseY);
            }
        } else if (npcs.isEmpty()) {
            Component none = Component.translatable("gui." + GdynWorld.MOD_ID + ".window.no_selection");
            g.drawString(font, none, areaX, wellTop + (wellH - font.lineHeight) / 2 + 1, UiTheme.TEXT_SUBTLE, false);
        } else if (npcs.size() == 1) {
            single(g, font, npcs.get(0), areaX, top, areaW);
        } else {
            group(g, font, npcs, areaX, top, areaW, mouseX, mouseY);
        }
        g.disableScissor();
        scrollBar(g, leftWell, leftScroll, leftContent);

        // Right well: commands then skills in a grid, scrolled by whole rows. A button is shown
        // (and clickable) only if its whole row fits; everything else is hidden.
        int rightEdge = cx + cw - WELL_INSET;
        rightWell[0] = rightX + 1;
        rightWell[1] = wellTop + 1;
        rightWell[2] = rightEdge - 1;
        rightWell[3] = wellBottom - 1;
        int bx0 = rightX + PADDING - 1;
        int cols = Math.max(1, (rightEdge - rightX - PADDING * 2 - 3 + BUTTON_GAP + 2) / (BUTTON + BUTTON_GAP));
        List<CommandButton> shown = com.gaodynasty.gdynworld.internal.config.GdynClientConfig.basicButtons()
                == com.gaodynasty.gdynworld.internal.config.GdynClientConfig.BasicButtons.HIDDEN ? List.of() : active();
        List<SkillGroup> groups = !ControlSelection.hasBuildings() && !npcs.isEmpty() ? skillGroups(npcs) : List.of();
        int cells = shown.size() + groups.size();
        rightRows = (cells + cols - 1) / cols;
        rightVisibleRows = Math.max(1, (wellH - (PADDING - 1) * 2 + BUTTON_GAP) / (BUTTON + BUTTON_GAP));
        rightRowScroll = Mth.clamp(rightRowScroll, 0, Math.max(0, rightRows - rightVisibleRows));
        for (CommandButton b : commands) {
            b.visible = false;
        }
        for (CommandButton b : buildingCommands) {
            b.visible = false;
        }
        skillTiles.clear();
        for (int i = 0; i < cells; i++) {
            int row = i / cols - rightRowScroll;
            if (row < 0 || row >= rightVisibleRows) {
                continue;
            }
            int bx = bx0 + (i % cols) * (BUTTON + BUTTON_GAP);
            int by = wellTop + PADDING - 1 + row * (BUTTON + BUTTON_GAP);
            if (by + BUTTON > wellBottom - 1) {
                continue;
            }
            if (i < shown.size()) {
                CommandButton b = shown.get(i);
                b.setPosition(bx, by);
                b.visible = true;
                b.render(g, mouseX, mouseY, partialTick);
            } else {
                SkillGroup group = groups.get(i - shown.size());
                drawSkill(g, font, group, i - shown.size(), bx, by, mouseX, mouseY);
                skillTiles.add(new SkillTile(bx, by, group));
            }
        }
        scrollBar(g, rightWell, rightRowScroll * (BUTTON + BUTTON_GAP), rightRows * (BUTTON + BUTTON_GAP) + (PADDING - 1) * 2);
    }

    private static int tileRows(int count, int cols) {
        return ((count + cols - 1) / cols) * (TILE_H + 2) + PADDING * 2;
    }

    /** A thin bar on the right edge of a well when its content is taller than the well. */
    private static void scrollBar(GuiGraphics g, int[] well, int scroll, int content) {
        int h = well[3] - well[1];
        if (content <= h || h <= 4) {
            return;
        }
        int barH = Math.max(6, h * h / content);
        int y = well[1] + (h - barH) * scroll / Math.max(1, content - h);
        g.fill(well[2] - 3, well[1] + 1, well[2] - 1, well[3] - 1, 0x40000000);
        g.fill(well[2] - 3, y, well[2] - 1, y + barH, UiTheme.BEVEL_LIGHT);
    }

    // ---- skills ----

    /** One skill across the selected units: how many have it and how many can use it right now. */
    private record SkillGroup(String key, boolean passive, int total, int usable, int cooldownLeft, int cooldownTotal,
                              String reason, int mana) {}

    private record SkillTile(int x, int y, SkillGroup group) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + BUTTON && my >= y && my < y + BUTTON;
        }
    }

    private final List<SkillTile> skillTiles = new ArrayList<>();

    private static List<SkillGroup> skillGroups(List<GdynNpc> npcs) {
        java.util.Map<String, int[]> counts = new java.util.LinkedHashMap<>(); // total, usable, minCdLeft, cdTotal, mana, passive
        java.util.Map<String, String> reasons = new java.util.HashMap<>();
        var states = com.gaodynasty.gdynworld.internal.script.ScriptNet.clientStates();
        for (GdynNpc npc : npcs) {
            var list = states.get(npc.getId());
            if (list == null) {
                continue;
            }
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (var s : list) {
                int[] c = counts.computeIfAbsent(s.key(), k -> new int[] {0, 0, Integer.MAX_VALUE, 0, 0, 0});
                boolean ready = s.ready() && s.usable();
                if (seen.add(s.key())) {
                    c[0]++;
                    if (ready) {
                        c[1]++;
                    }
                } else if (ready && c[1] < c[0]) {
                    c[1]++; // a second copy of the skill on the same unit that is ready counts the unit as ready
                }
                if (!s.ready() && s.cooldownLeft() < c[2]) {
                    c[2] = s.cooldownLeft();
                    c[3] = Math.max(1, s.cooldownTotal());
                }
                c[4] = s.mana();
                c[5] = s.passive() ? 1 : 0;
                if (!s.usable() && !s.reason().isEmpty()) {
                    reasons.putIfAbsent(s.key(), s.reason());
                }
            }
        }
        List<SkillGroup> out = new ArrayList<>();
        counts.forEach((key, c) -> out.add(new SkillGroup(key, c[5] == 1, c[0], Math.min(c[0], c[1]),
                c[2] == Integer.MAX_VALUE ? 0 : c[2], c[3], reasons.getOrDefault(key, ""), c[4])));
        return out;
    }

    private void drawSkill(GuiGraphics g, Font font, SkillGroup s, int slot, int x, int y, int mouseX, int mouseY) {
        boolean hot = mouseX >= x && mouseX < x + BUTTON && mouseY >= y && mouseY < y + BUTTON;
        boolean available = !s.passive() && s.usable() > 0;
        int body = s.passive() ? UiTheme.WELL_DARK : available ? (hot ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON) : UiTheme.BUTTON_PRESSED;
        UiDraw.button(g, x, y, BUTTON, BUTTON, body, false);
        String name = com.gaodynasty.gdynworld.internal.client.script.ScriptText.skillName(s.key()).getString();
        String label = name.codePointCount(0, name.length()) > 2 ? name.substring(0, name.offsetByCodePoints(0, 2)) : name;
        int color = s.passive() ? 0xFF8BC4FF : available ? UiTheme.TEXT : UiTheme.TEXT_SUBTLE;
        g.drawString(font, label, x + (BUTTON - font.width(label)) / 2, y + 4, color, false);
        // Cooldown: a dark shade that shrinks as the soonest unit gets ready.
        if (s.usable() == 0 && s.cooldownLeft() > 0 && s.cooldownTotal() > 0) {
            int h = Math.round((BUTTON - 2) * Math.min(1.0F, s.cooldownLeft() / (float) s.cooldownTotal()));
            g.fill(x + 1, y + BUTTON - 1 - h, x + BUTTON - 1, y + BUTTON - 1, 0x90000000);
        }
        // Bottom row, one baseline: usable/selected on the left, the slot hotkey on the right.
        if (s.total() > 1 && !s.passive()) {
            smallText(g, font, s.usable() + "/" + s.total(), x + 2.5F, y + BUTTON - 2.5F, false,
                    available ? 0xFF8BE08B : 0xFFFF6A5F);
        }
        if (!s.passive() && slot < ControlModeKeys.SKILLS.length) {
            String key = ControlModeKeys.SKILLS[slot].getTranslatedKeyMessage().getString();
            boolean armed = ControlModeKeys.isHeld(ControlModeKeys.SKILL_MODIFIER);
            if (armed) {
                // Skill key held: the slot keys light up, usable buttons get a gold frame.
                g.renderOutline(x, y, BUTTON, BUTTON, available ? 0xFFFFD866 : 0x80FFD866);
            }
            if (key.length() <= 4) {
                smallText(g, font, key, x + BUTTON - 2.5F, y + BUTTON - 2.5F, true, armed ? 0xFFFFD866 : UiTheme.TEXT_SUBTLE);
            }
        }
        if (hot) {
            List<Component> lines = new ArrayList<>();
            lines.add(com.gaodynasty.gdynworld.internal.client.script.ScriptText.skillName(s.key()).copy()
                    .withStyle(net.minecraft.ChatFormatting.AQUA));
            Component desc = com.gaodynasty.gdynworld.internal.client.script.ScriptText.skillDescription(s.key());
            if (desc != null) {
                lines.add(desc.copy().withStyle(net.minecraft.ChatFormatting.GRAY));
            }
            lines.add(Component.translatable(s.passive() ? "gui.gdynworld.skill.passive" : "gui.gdynworld.skill.active")
                    .withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
            if (s.mana() > 0) {
                lines.add(Component.translatable("gui.gdynworld.skill.mana", s.mana()).withStyle(net.minecraft.ChatFormatting.BLUE));
            }
            if (s.cooldownTotal() > 0 || s.cooldownLeft() > 0) {
                lines.add(Component.translatable("gui.gdynworld.skill.cooldown_left", String.format("%.1f", s.cooldownLeft() / 20.0F)));
            }
            if (!s.passive() && slot < ControlModeKeys.SKILLS.length) {
                lines.add(Component.translatable("gui.gdynworld.skill.hotkey", ControlModeKeys.SKILL_MODIFIER.getTranslatedKeyMessage(),
                        ControlModeKeys.SKILLS[slot].getTranslatedKeyMessage()).withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
            }
            if (!s.passive()) {
                lines.add(Component.translatable("gui.gdynworld.skill.usable", s.usable(), s.total())
                        .withStyle(available ? net.minecraft.ChatFormatting.GREEN : net.minecraft.ChatFormatting.RED));
            }
            if (!s.reason().isEmpty()) {
                lines.add(com.gaodynasty.gdynworld.internal.client.script.ScriptText.get(s.reason(), s.reason())
                        .copy().withStyle(net.minecraft.ChatFormatting.RED));
            }
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
        }
    }

    /** Half-size text whose bottom sits on {@code bottom}; anchored at its left or right end. */
    private static void smallText(GuiGraphics g, Font font, String text, float x, float bottom, boolean rightAligned, int color) {
        g.pose().pushPose();
        g.pose().translate(x, bottom, 0);
        g.pose().scale(0.5F, 0.5F, 1.0F);
        g.drawString(font, text, rightAligned ? -font.width(text) : 0, -font.lineHeight + 1, color, false);
        g.pose().popPose();
    }

    /** Cast: every selected unit that can use it now does (skills without a target, SC2 style). */
    private boolean clickSkill(double mx, double my) {
        for (SkillTile tile : skillTiles) {
            if (tile.contains(mx, my)) {
                if (!tile.group().passive() && tile.group().usable() > 0) {
                    cast(tile.group());
                }
                return true;
            }
        }
        return false;
    }

    private int splitterX() {
        return window.contentX() + window.contentWidth() - WELL_INSET - clampRight(rightWidth) - SPLITTER;
    }

    private int clampRight(int width) {
        int max = window.contentWidth() - WELL_INSET * 2 - MIN_LEFT - SPLITTER;
        return Mth.clamp(width, MIN_RIGHT, Math.max(MIN_RIGHT, max));
    }

    private boolean onSplitter(double mx, double my) {
        int sx = splitterX();
        return window.isOpen() && mx >= sx - 1 && mx < sx + SPLITTER + 1
                && my >= window.contentY() && my < window.contentY() + window.contentHeight();
    }

    /** The block a building type is mostly made of, as its icon. */
    private static net.minecraft.world.item.ItemStack icon(net.minecraft.resources.ResourceLocation typeId) {
        return ICONS.computeIfAbsent(typeId, id -> {
            java.util.Map<net.minecraft.world.item.Item, Integer> counts = new java.util.HashMap<>();
            for (var cell : com.gaodynasty.gdynworld.internal.building.ClientBuildings.blueprint(id)) {
                var item = cell.state().getBlock().asItem();
                if (item != net.minecraft.world.item.Items.AIR) {
                    counts.merge(item, 1, Integer::sum);
                }
            }
            return counts.entrySet().stream().max(java.util.Map.Entry.comparingByValue())
                    .map(e -> new net.minecraft.world.item.ItemStack(e.getKey()))
                    .orElse(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BRICKS));
        });
    }

    private static boolean working(com.gaodynasty.gdynworld.internal.building.ClientBuildings.View v) {
        return v.activated() && v.completeness() >= com.gaodynasty.gdynworld.internal.building.BuildingInstance.FUNCTIONAL_THRESHOLD;
    }

    private static int stateColor(com.gaodynasty.gdynworld.internal.building.ClientBuildings.View v) {
        return !v.activated() ? 0xFFFFB347 : working(v) ? 0xFF8BE08B : 0xFFFF6A5F;
    }

    /** One building: big icon, name, state, completeness bar, residents (click a face = let out). */
    private void buildingSingle(GuiGraphics g, Font font, com.gaodynasty.gdynworld.internal.building.ClientBuildings.View v,
                                int areaX, int wellTop, int areaW, int mouseX, int mouseY) {
        var type = com.gaodynasty.gdynworld.internal.building.ClientBuildings.type(v.typeId());
        int top = wellTop + PADDING;
        UiDraw.sunken(g, areaX - 1, top - 1, PORTRAIT + 2, PORTRAIT + 2, UiTheme.WELL_DARK, 1.0F);
        g.pose().pushPose();
        g.pose().translate(areaX + 2, top + 2, 0);
        g.pose().scale(2.0F, 2.0F, 1.0F);
        g.renderItem(icon(v.typeId()), 0, 0);
        g.pose().popPose();

        int infoX = areaX + PORTRAIT + 7;
        int infoW = areaX + areaW - infoX;
        if (infoW < 30) {
            return;
        }
        String name = font.plainSubstrByWidth(type != null ? type.displayName().getString() : v.typeId().getPath(), infoW - 30);
        g.drawString(font, name, infoX, top, UiTheme.TEXT, false);
        String percent = Math.round(v.completeness() * 100) + "%";
        g.drawString(font, percent, infoX + infoW - font.width(percent), top, UiTheme.TEXT_SUBTLE, false);
        String stateKey = v.demolishing() ? "building.state.demolishing"
                : !v.activated() ? "building.state.constructing" : working(v) ? "building.state.working" : "building.state.damaged";
        g.drawString(font, font.plainSubstrByWidth(Component.translatable("gui." + GdynWorld.MOD_ID + "." + stateKey).getString(), infoW),
                infoX, top + 10, stateColor(v), false);
        NpcStatDraw.bar(g, infoX, top + 20, infoW, 3, v.completeness(), stateColor(v), 1.0F);
        int housing = type != null ? type.housing() : 0;
        if (housing > 0) {
            int fy = top + 26;
            for (int i = 0; i < Math.min(housing, Math.max(1, infoW / 12)); i++) {
                int fx = infoX + i * 12;
                UiDraw.sunken(g, fx - 1, fy - 1, 11, 11, UiTheme.WELL_DARK, 1.0F);
                if (i < v.residents()) {
                    PlayerFaceRenderer.draw(g, DefaultPlayerSkin.getDefaultTexture(), fx, fy, 9);
                    BHit hit = new BHit(fx, fy, fx + 9, fy + 9, v.id(), i);
                    buildingHits.add(hit);
                    if (hit.contains(mouseX, mouseY)) {
                        g.fill(fx, fy, fx + 9, fy + 9, 0x50FFFFFF);
                    }
                }
            }
        }
    }

    /** Several buildings: tiles (icon + completeness bar); click one = select just it. */
    private void buildingGroup(GuiGraphics g, Font font, List<com.gaodynasty.gdynworld.internal.building.ClientBuildings.View> views,
                               int areaX, int wellTop, int areaW, int mouseX, int mouseY) {
        int cols = Math.max(1, areaW / TILE_W);
        int top = wellTop + PADDING - 1;
        for (int i = 0; i < views.size(); i++) {
            int tx = areaX + (i % cols) * TILE_W;
            int ty = top + (i / cols) * (TILE_H + 2);
            if (ty + TILE_H < leftWell[1] || ty > leftWell[3]) {
                continue; // scrolled out of view
            }
            var v = views.get(i);
            BHit hit = new BHit(tx, ty, tx + TILE_W, ty + TILE_H, v.id(), -1);
            buildingHits.add(hit);
            if (hit.contains(mouseX, mouseY)) {
                g.fill(tx, ty - 1, tx + TILE_W - 1, ty + TILE_H, 0x30FFFFFF);
            }
            g.renderItem(icon(v.typeId()), tx, ty - 1);
            NpcStatDraw.bar(g, tx + 1, ty + 16, 14, 2, v.completeness(), stateColor(v), 1.0F);
        }
    }

    private void single(GuiGraphics g, Font font, GdynNpc npc, int areaX, int wellTop, int areaW) {
        int top = wellTop + PADDING;
        UiDraw.sunken(g, areaX - 1, top - 1, PORTRAIT + 2, PORTRAIT + 2, 1.0F);
        PlayerFaceRenderer.draw(g, DefaultPlayerSkin.getDefaultTexture(), areaX, top, PORTRAIT);
        hits.add(new Hit(areaX, top, areaX + PORTRAIT, top + PORTRAIT, npc.getId(), true));

        int infoX = areaX + PORTRAIT + 7;
        int infoW = areaX + areaW - infoX;
        if (infoW < 30) {
            return;
        }
        Component level = Component.translatable("gui." + GdynWorld.MOD_ID + ".npc.level", npc.npcLevel());
        int levelW = font.width(level);
        String name = font.plainSubstrByWidth(npc.getDisplayName().getString(), infoW - levelW - 6);
        g.drawString(font, name, infoX, top, UiTheme.TEXT, false);
        g.drawString(font, level, infoX + infoW - levelW, top, UiTheme.TEXT_SUBTLE, false);

        int actionColor = npc.activity() == NpcActivity.IDLE ? UiTheme.TEXT_SUBTLE : UiTheme.ACCENT_HOVER;
        g.drawString(font, font.plainSubstrByWidth(actionLine(npc).getString(), infoW), infoX, top + 10, actionColor, false);

        int row = top + 18;
        NpcStatDraw.row(g, font, UiIcons.HEART, infoX, row, infoW, npc.getHealth(), npc.getMaxHealth(), NpcStatDraw.COLOR_HEALTH, 1.0F);
        NpcStatDraw.row(g, font, UiIcons.FOOD, infoX, row + 7, infoW, npc.hunger(), GdynNpc.MAX_HUNGER, NpcStatDraw.COLOR_HUNGER, 1.0F);
        NpcStatDraw.row(g, font, UiIcons.MORALE, infoX, row + 14, infoW, npc.morale(), GdynNpc.MAX_MORALE, NpcStatDraw.COLOR_MORALE, 1.0F);
        NpcStatDraw.row(g, font, UiIcons.MANA, infoX, row + 21, infoW, npc.mana(), GdynNpc.MAX_MANA, NpcStatDraw.COLOR_MANA, 1.0F);
    }

    /** "Idle", or "Moving · 12 blocks left". */
    private static Component actionLine(GdynNpc npc) {
        NpcActivity activity = npc.activity();
        BlockPos target = npc.taskTarget();
        if (activity == NpcActivity.MOVING && target != null) {
            double dx = target.getX() + 0.5 - npc.getX();
            double dz = target.getZ() + 0.5 - npc.getZ();
            int left = Mth.ceil(Math.sqrt(dx * dx + dz * dz));
            return Component.translatable("gui." + GdynWorld.MOD_ID + ".activity.moving_detail", left);
        }
        Component base = Component.translatable(activity.translationKey());
        String phase = npc.phase();
        return phase.isEmpty() ? base : Component.empty().append(base).append(" › ").append(Component.translatable(phase));
    }

    private void group(GuiGraphics g, Font font, List<GdynNpc> npcs, int areaX, int wellTop, int areaW,
                       int mouseX, int mouseY) {
        int cols = Math.max(1, areaW / TILE_W);
        int top = wellTop + PADDING - 1;
        for (int i = 0; i < npcs.size(); i++) {
            int tx = areaX + (i % cols) * TILE_W;
            int ty = top + (i / cols) * (TILE_H + 2);
            if (ty + TILE_H < leftWell[1] || ty > leftWell[3]) {
                continue; // scrolled out of view
            }
            GdynNpc npc = npcs.get(i);
            Hit hit = new Hit(tx, ty, tx + TILE_W, ty + TILE_H, npc.getId(), false);
            hits.add(hit);
            if (hit.contains(mouseX, mouseY)) {
                g.fill(tx, ty - 1, tx + TILE_W - 1, ty + TILE_H, 0x30FFFFFF);
            }
            PlayerFaceRenderer.draw(g, DefaultPlayerSkin.getDefaultTexture(), tx + 1, ty, 14);
            NpcStatDraw.bar(g, tx + 1, ty + 16, 14, 2, NpcStatDraw.healthRatio(npc), NpcStatDraw.COLOR_HEALTH, 1.0F);
            if (npc.activity() != NpcActivity.IDLE) {
                g.fill(tx + 12, ty, tx + 15, ty + 3, UiTheme.ACCENT_HOVER); // busy mark
            }
        }
    }
}
