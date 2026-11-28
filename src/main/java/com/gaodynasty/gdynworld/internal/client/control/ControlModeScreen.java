package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.client.building.BuildingTags;
import com.gaodynasty.gdynworld.internal.client.npc.NpcStatDraw;
import com.gaodynasty.gdynworld.internal.client.ui.PixelIcon;
import com.gaodynasty.gdynworld.internal.client.ui.UiCursor;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiIcons;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.client.ui.UiToolbar;
import com.gaodynasty.gdynworld.internal.client.ui.UiWindow;
import com.gaodynasty.gdynworld.internal.network.SetNpcViewsPayload;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.menu.ControlMenu;
import com.gaodynasty.gdynworld.internal.npc.task.ClientWorkSites;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSite;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSites;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Control mode's screen: the world is the background, with a status bar and tool windows on top
 * (units, inventory, any number of unit detail views, more later) that can all be open at once.
 * Clicking a window brings it to the front.
 * <p>
 * It is a vanilla {@link AbstractContainerScreen}: over the player's {@link InventoryMenu} while
 * no unit views are open, or over a {@link ControlMenu} (player inventory + the viewed NPCs) when
 * they are. Every container section lives in its own window; each frame the slots are placed
 * inside their window (and hidden when the window is closed, collapsed or covered). All slot
 * logic (clicks, shift-click, drag-splitting, armor rules, other mods' hooks) stays vanilla.
 * <p>
 * Using a screen gives a free cursor and stops vanilla from moving/rotating the player. The
 * game is not paused. Every action goes through a rebindable {@link ControlModeKeys} binding.
 */
public final class ControlModeScreen<M extends AbstractContainerMenu> extends AbstractContainerScreen<M> implements ControlLayer {
    private static final double CLICK_THRESHOLD = 4.0;
    /** Raw mouse pixels the rotate button must travel before it counts as a drag. */
    private static final double ROTATE_DRAG_THRESHOLD = 6.0;
    private static final double PICK_RANGE = 256.0;
    private static final long DOUBLE_PRESS_MILLIS = 300;
    private static final int PAD = 4;
    /** Where slots go when their window is hidden (never hovered, never visible). */
    private static final int OFF_SCREEN = -10000;

    /** Window front-to-back order by id, kept across screens (the screen is rebuilt when views change). */
    private static final List<String> Z_ORDER = new ArrayList<>();
    /** Set when the next map screen should open with its inventory window shown. */
    private static boolean openInventoryOnNextMap;

    private static final PixelIcon CRAFT_ARROW = new PixelIcon(Map.of('#', 0xFFA29DAE),
            "....#...",
            "....##..",
            "#######.",
            "########",
            "#######.",
            "....##..",
            "....#...");

    private final Player player;
    /** Slot positions as the menu defined them (relative to their section). */
    private final int[] baseX;
    private final int[] baseY;

    private UiToolbar toolbar;
    private BuildingsPanel buildingsPanel;
    private ChunkPanel chunkPanel;
    private CommandPanel unitPanel;
    private PlayerPanel playerPanel;
    private final List<ContainerPanel> containerPanels = new ArrayList<>();
    /** Back to front. */
    private final List<ControlWindow> windows = new ArrayList<>();
    /** Window that received the current mouse press (gets its drag and release). */
    @Nullable
    private ControlWindow pressedWindow;
    /** A press went to the container logic: its drag/release go there too. */
    private boolean containerInteraction;
    /** True while drawSlots is drawing (vanilla's own slot pass is suppressed). */
    private boolean ownSlotPass;

    private boolean boxActive;
    private double boxStartX, boxStartY, boxEndX, boxEndY;
    private boolean panPressed;
    private boolean rotatePressed;
    private double rotateTravel;
    /** Move order armed: the next select-click picks the destination. */
    private boolean moveArmed;
    /** Dig order armed from the command button: the next select-click/drag picks the blocks. */
    private boolean digArmed;
    /**
     * Destroy + scroll: extra layers for dig orders (positive = up from the box, negative = down
     * into the ground). Kept until changed, like the wall height for quick build.
     */
    private static int digExtra;
    private static final int MAX_DIG_EXTRA = 32;

    /** The dig box with the extra layers applied. */
    private static BoundingBox withExtra(BoundingBox box) {
        return digExtra >= 0
                ? new BoundingBox(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY() + digExtra, box.maxZ())
                : new BoundingBox(box.minX(), box.minY() + digExtra, box.minZ(), box.maxX(), box.maxY(), box.maxZ());
    }
    /** Corner where a dig box drag started (destroy modifier + select). */
    @Nullable
    private BlockPos digStart;
    private double lastMouseX = Double.NaN, lastMouseY = Double.NaN;
    private int lastGroup = -1;
    private long lastGroupMillis;
    private int lastClickedId = -1;
    private long lastClickMillis;

    /** Also the screen factory for {@link ControlMenu} (registered in the client setup). */
    public ControlModeScreen(M menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.player = playerInventory.player;
        baseX = new int[menu.slots.size()];
        baseY = new int[menu.slots.size()];
        for (int i = 0; i < menu.slots.size(); i++) {
            baseX[i] = menu.slots.get(i).x;
            baseY[i] = menu.slots.get(i).y;
        }
    }

    /** The normal map view (container = the player's own inventory). */
    public static ControlModeScreen<InventoryMenu> map(Player player) {
        return new ControlModeScreen<>(player.inventoryMenu, player.getInventory(),
                Component.translatable("screen." + GdynWorld.MOD_ID + ".control_mode"));
    }

    @Override
    protected void init() {
        super.init();
        leftPos = 0;
        topPos = 0;
        UiWindow.bottomReserve = UiToolbar.HEIGHT;

        unitPanel = new CommandPanel(width, height, this::armMove, ControlCommands::stop, this::armDig, this::openViewForSelection,
                this::openView, () -> moveArmed, () -> digArmed, this::openBuildingView,
                () -> toggleWindow(buildingsPanel), () -> buildingsPanel != null && buildingsPanel.window().isVisible());
        buildingsPanel = new BuildingsPanel(width, height);
        chunkPanel = new ChunkPanel(width, height);
        containerPanels.clear();
        windows.clear();
        windows.add(unitPanel);
        windows.add(buildingsPanel);
        windows.add(chunkPanel);
        if (menu instanceof ControlMenu controlMenu) {
            int cascade = 0;
            for (ControlMenu.Section section : controlMenu.sections()) {
                if (section.isBuilding()) {
                    containerPanels.add(new BuildingPanel(section, cascade++));
                } else if (section.isPlayer()) {
                    playerPanel = new PlayerPanel(section.start(), section.end(), section.height(), false);
                    containerPanels.add(playerPanel);
                } else {
                    containerPanels.add(new NpcPanel(controlMenu, section, cascade++));
                }
            }
        } else {
            playerPanel = new PlayerPanel(0, menu.slots.size(), imageHeight, true);
            containerPanels.add(playerPanel);
        }
        windows.addAll(containerPanels);
        if (openInventoryOnNextMap) {
            openInventoryOnNextMap = false;
            playerPanel.window().setVisible(true);
        }
        windows.sort(Comparator.comparingInt(w -> {
            int z = Z_ORDER.indexOf(w.window().id());
            return z < 0 ? Integer.MAX_VALUE : z;
        }));

        toolbar = new UiToolbar(width, height);
        toolbar.addButton(UiIcons.TOP_DOWN, withHotkey("control.top_down.tooltip", ControlModeKeys.TOP_DOWN),
                ControlCamera::toggleTopDown, ControlCamera::isTopDown);
        toolbar.addButton(UiIcons.UNITS, withHotkey("toolbar.units", ControlModeKeys.UNITS_WINDOW),
                () -> toggleWindow(unitPanel), () -> unitPanel.window().isVisible());
        toolbar.addButton(UiIcons.INVENTORY, withHotkey("toolbar.inventory", Minecraft.getInstance().options.keyInventory),
                () -> toggleWindow(playerPanel), () -> playerPanel.window().isVisible());
        toolbar.addButton(UiIcons.BUILDINGS, withHotkey("toolbar.buildings", ControlModeKeys.BUILDINGS),
                () -> toggleWindow(buildingsPanel), () -> buildingsPanel.window().isVisible());
        toolbar.addButton(UiIcons.CHUNKS, withHotkey("toolbar.chunks", ControlModeKeys.CHUNK_VIEW),
                ControlChunkView::toggle, () -> ControlChunkView.active);
        toolbar.buttons().forEach(this::addRenderableWidget);
    }

    @Override
    public void added() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && !ControlCamera.isActive()) {
            ControlCamera.enter(mc.player);
        }
    }

    @Override
    public void removed() {
        // The player's InventoryMenu is shared with vanilla's inventory screen: put its slots back.
        for (int i = 0; i < menu.slots.size(); i++) {
            menu.slots.get(i).x = baseX[i];
            menu.slots.get(i).y = baseY[i];
        }
        super.removed();
        if (menu instanceof ControlMenu) {
            // If the server closed the views (all NPCs gone), go back to the map instead of
            // dropping out of control mode. A deliberate exit turns the camera off first.
            ControlModeClientEvents.returnToMapPending = true;
        }
        moveArmed = false;
        ControlHover.clear();
        digArmed = false;
        digStart = null;
        ControlDigMarks.clearTransient();
        ControlBuild.cancel();
        UiCursor.reset();
    }

    @Override
    public void onClose() {
        ControlModeClientEvents.exitControlMode();
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** "Label (Key)" tooltip text, using the current binding. */
    private static Component withHotkey(String key, KeyMapping mapping) {
        Component label = Component.translatable("gui." + GdynWorld.MOD_ID + "." + key);
        if (mapping.isUnbound()) {
            return label;
        }
        return label.copy().append(" (").append(mapping.getTranslatedKeyMessage()).append(")");
    }

    // ---- unit views ----

    private List<Integer> openViewIds() {
        return menu instanceof ControlMenu controlMenu ? new ArrayList<>(controlMenu.npcIds()) : new ArrayList<>();
    }

    /** Opens (or brings forward) the detail view of an NPC; other windows stay as they are. */
    void openView(int npcId) {
        for (ContainerPanel panel : containerPanels) {
            if (panel instanceof NpcPanel npcPanel && npcPanel.npcId == npcId) {
                npcPanel.window().setVisible(true);
                bringToFront(npcPanel);
                return;
            }
        }
        List<Integer> ids = openViewIds();
        if (ids.size() >= ControlMenu.MAX_NPCS) {
            return;
        }
        ids.add(npcId);
        String windowId = NpcPanel.windowId(npcId);
        Z_ORDER.remove(windowId);
        Z_ORDER.add(windowId);
        PacketDistributor.sendToServer(new SetNpcViewsPayload(ids, openBuildingIds()));
    }

    private List<java.util.UUID> openBuildingIds() {
        return menu instanceof ControlMenu controlMenu ? new ArrayList<>(controlMenu.buildingIds()) : new ArrayList<>();
    }

    /** Opens (or brings forward) the detail window of a building. */
    void openBuildingView(java.util.UUID building) {
        for (ContainerPanel panel : containerPanels) {
            if (panel instanceof BuildingPanel bp && bp.building.equals(building)) {
                bp.window().setVisible(true);
                bringToFront(bp);
                return;
            }
        }
        List<java.util.UUID> ids = openBuildingIds();
        if (ids.size() >= ControlMenu.MAX_BUILDINGS) {
            ids.remove(0);
        }
        ids.add(building);
        String windowId = BuildingPanel.windowId(building);
        Z_ORDER.remove(windowId);
        Z_ORDER.add(windowId);
        PacketDistributor.sendToServer(new SetNpcViewsPayload(openViewIds(), ids));
    }

    private void closeBuildingView(java.util.UUID building) {
        List<java.util.UUID> ids = openBuildingIds();
        ids.remove(building);
        List<Integer> npcIds = openViewIds();
        if (ids.isEmpty() && npcIds.isEmpty()) {
            returnToMap();
        } else {
            PacketDistributor.sendToServer(new SetNpcViewsPayload(npcIds, ids));
        }
    }

    /** Detail key: the NPC under the cursor (world or portrait), else the single selected NPC. */
    private void openViewForHoverOrSelection() {
        if (ControlHover.id() >= 0) {
            openView(ControlHover.id());
        } else {
            openViewForSelection();
        }
    }

    private void openViewForSelection() {
        List<GdynNpc> selected = ControlSelection.npcs();
        if (selected.size() == 1) {
            openView(selected.get(0).getId());
            return;
        }
        var buildings = ControlSelection.buildingViews();
        if (selected.isEmpty() && buildings.size() == 1) {
            openBuildingView(buildings.get(0).id());
        }
    }

    private void closeView(int npcId) {
        List<Integer> ids = openViewIds();
        ids.remove((Integer) npcId);
        if (ids.isEmpty() && openBuildingIds().isEmpty()) {
            returnToMap();
        } else {
            PacketDistributor.sendToServer(new SetNpcViewsPayload(ids, openBuildingIds()));
        }
    }

    /** Closes all unit views: vanilla close, then the plain map screen (control mode stays on). */
    private void returnToMap() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        openInventoryOnNextMap = playerPanel.window().isVisible();
        // Vanilla's closeContainer() passes through "no screen", which grabs and re-centres the
        // mouse. Do the same close without that gap: tell the server, switch menus, swap screens.
        mc.player.connection.send(new ServerboundContainerClosePacket(menu.containerId));
        mc.player.containerMenu = mc.player.inventoryMenu;
        mc.setScreen(map(mc.player));
    }

    // ---- windows ----

    private void toggleWindow(ControlWindow w) {
        w.window().toggleVisible();
        if (w.window().isVisible()) {
            bringToFront(w);
        }
    }

    private void bringToFront(ControlWindow w) {
        if (windows.remove(w)) {
            windows.add(w);
        }
        Z_ORDER.remove(w.window().id());
        Z_ORDER.add(w.window().id());
    }

    /** Front-most visible window under the point, or null. */
    @Nullable
    private ControlWindow windowAt(double mx, double my) {
        for (int i = windows.size() - 1; i >= 0; i--) {
            if (windows.get(i).contains(mx, my)) {
                return windows.get(i);
            }
        }
        return null;
    }

    private boolean overUi(double mx, double my) {
        return toolbar.contains(mx, my) || windowAt(mx, my) != null;
    }

    /**
     * Places every slot inside its window. Slots of closed/collapsed windows, and slots covered by
     * a window in front, go off screen so they are neither drawn nor clickable.
     */
    private void layoutSlots() {
        for (Slot slot : menu.slots) {
            slot.x = OFF_SCREEN;
            slot.y = OFF_SCREEN;
        }
        for (int wi = 0; wi < windows.size(); wi++) {
            ContainerPanel panel = asContainer(windows.get(wi));
            if (panel == null || !panel.window().isOpen()) {
                continue;
            }
            int ox = panel.originX(), oy = panel.originY();
            for (int i = panel.start; i < panel.end; i++) {
                int ax = ox + baseX[i], ay = oy + baseY[i];
                if (!coveredFromAbove(wi, ax + 8, ay + 8)) {
                    menu.slots.get(i).x = ax;
                    menu.slots.get(i).y = ay;
                }
            }
        }
    }

    /** The container window behind this window, or null (identity lookup; avoids generic instanceof). */
    @Nullable
    private ContainerPanel asContainer(ControlWindow w) {
        for (ContainerPanel panel : containerPanels) {
            if (panel == w) {
                return panel;
            }
        }
        return null;
    }

    private boolean coveredFromAbove(int windowIndex, double x, double y) {
        for (int j = windowIndex + 1; j < windows.size(); j++) {
            if (windows.get(j).contains(x, y)) {
                return true;
            }
        }
        return false;
    }

    // ---- rendering ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        UiCursor.beginFrame();
        applyDragInput();
        if (moveArmed && ControlSelection.isEmpty()) {
            moveArmed = false;
        }
        updateHover(mouseX, mouseY);
        leftPos = 0;
        topPos = 0;
        layoutSlots();
        // Letting go of the modifier cancels the drag it started (unless the order was armed from its button).
        if (digStart != null && !digArmed && !ControlModeKeys.isHeld(ControlModeKeys.DESTROY_MODIFIER)) {
            digStart = null;
            ControlDigMarks.dragging = null;
        }
        if (ControlBuild.start != null && !ControlBuild.armed && !ControlModeKeys.isHeld(ControlModeKeys.BUILD_MODIFIER)) {
            ControlBuild.start = null;
            ControlBuild.preview = List.of();
        }
        updateDigMarks(mouseX, mouseY);
        updateBuildingHover(mouseX, mouseY);
        ControlBuild.update(overUi(mouseX, mouseY) && ControlBuild.start == null ? null
                : ControlCommands.hitUnderCursor(mouseX, mouseY, width, height), hasShiftDown());

        // Vanilla container rendering: our background (status bar + all windows), widgets, then
        // the slots/items placed inside their windows, the carried stack, and slot tooltips.
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);

        if (boxActive) {
            boxEndX = mouseX;
            boxEndY = mouseY;
            if (isDragBox()) {
                int x0 = (int) Math.min(boxStartX, boxEndX);
                int y0 = (int) Math.min(boxStartY, boxEndY);
                int x1 = (int) Math.max(boxStartX, boxEndX);
                int y1 = (int) Math.max(boxStartY, boxEndY);
                g.fill(x0, y0, x1, y1, UiTheme.SELECTION_FILL);
                g.renderOutline(x0, y0, x1 - x0, y1 - y0, UiTheme.SELECTION_BORDER);
            }
        }
        if (moveArmed || ControlAttack.armed) {
            UiCursor.request(UiCursor.Shape.CROSSHAIR);
        }
        // What an attack click would hit (red frame under it): with A armed any unit, otherwise enemies.
        Entity attackable = !ControlSelection.isEmpty() && !overUi(mouseX, mouseY)
                ? targetAt(mouseX, mouseY, ControlAttack.armed || ControlModeKeys.isHeld(ControlModeKeys.DESTROY_MODIFIER)) : null;
        ControlAttack.hoveredTarget = attackable != null ? attackable.getId() : -1;
        if (attackable != null) {
            UiCursor.request(UiCursor.Shape.CROSSHAIR);
        }
        if ((digMode() || ControlBuild.quickMode() || ControlBuild.placeMode()) && !overUi(mouseX, mouseY)) {
            UiCursor.request(UiCursor.Shape.CROSSHAIR);
        }
        renderBuildStatus(g);
        renderBuildingHoverLabel(g, mouseX, mouseY);
        renderMaterials(g, mouseX, mouseY);
        UiCursor.apply();
    }

    /**
     * Status bar, then every window back to front. Each window draws its frame, preview and its
     * own slots/items; then the depth buffer is cleared, so the next window covers everything
     * behind it (items and 3D previews otherwise "win" by depth and show through).
     */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        BuildingTags.draw(g, font, width, height, null);
        toolbar.renderBackground(g, partialTick);
        ControlWindow top = windowAt(mouseX, mouseY);
        for (ControlWindow w : windows) {
            // Only the front-most window under the cursor sees the real mouse (no hover through windows).
            boolean live = top == w || pressedWindow == w;
            int mx = live ? mouseX : ControlWindow.NO_MOUSE;
            int my = live ? mouseY : ControlWindow.NO_MOUSE;
            w.render(g, mx, my, partialTick);
            ContainerPanel panel = asContainer(w);
            if (panel != null && panel.window().isOpen()) {
                drawSlots(g, panel, mx, my, partialTick);
            }
            g.flush();
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        }
    }


    /** Draws one window's slots (items, counts, highlight) as part of that window's layer. */
    private void drawSlots(GuiGraphics g, ContainerPanel panel, int mouseX, int mouseY, float partialTick) {
        ownSlotPass = true;
        for (int i = panel.start; i < panel.end; i++) {
            Slot slot = menu.slots.get(i);
            if (slot.x == OFF_SCREEN || !slot.isActive()) {
                continue;
            }
            renderSlot(g, slot);
            if (super.isHovering(slot.x, slot.y, 16, 16, mouseX, mouseY)) {
                renderSlotHighlight(g, slot, mouseX, mouseY, partialTick);
            }
        }
        ownSlotPass = false;
    }

    /** Vanilla's own slot pass draws nothing: slots are drawn per window (see {@link #drawSlots}). */
    @Override
    protected void renderSlot(GuiGraphics g, Slot slot) {
        if (ownSlotPass) {
            super.renderSlot(g, slot);
        }
    }

    @Override
    protected void renderSlotHighlight(GuiGraphics g, Slot slot, int mouseX, int mouseY, float partialTick) {
        if (ownSlotPass) {
            super.renderSlotHighlight(g, slot, mouseX, mouseY, partialTick);
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        // Everything is drawn per window in renderBackground.
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        // Labels are drawn by each window.
    }

    /** "Outside" (vanilla: drop the carried stack) means: not on any window and not on the status bar. */
    @Override
    protected boolean hasClickedOutside(double mouseX, double mouseY, int guiLeft, int guiTop, int button) {
        return !overUi(mouseX, mouseY);
    }

    /** Pan / rotate from raw mouse movement while their binding is held after a press in the world. */
    private void applyDragInput() {
        Minecraft mc = Minecraft.getInstance();
        double x = mc.mouseHandler.xpos();
        double y = mc.mouseHandler.ypos();
        if (!Double.isNaN(lastMouseX)) {
            double dx = x - lastMouseX;
            double dy = y - lastMouseY;
            if (dx != 0.0 || dy != 0.0) {
                if (panPressed && ControlModeKeys.isHeld(ControlModeKeys.PAN)) {
                    ControlCamera.pan(dx, dy, mc.getWindow().getHeight());
                } else if (rotatePressed && ControlModeKeys.isHeld(ControlModeKeys.ROTATE)) {
                    rotateTravel += Math.abs(dx) + Math.abs(dy);
                    // Small wiggles during a click must not turn the camera.
                    if (rotateTravel > ROTATE_DRAG_THRESHOLD) {
                        ControlCamera.rotate(dx, dy);
                    }
                }
            }
        }
        lastMouseX = x;
        lastMouseY = y;
    }

    // ---- mouse ----

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (ControlModeKeys.matchesMouse(ControlModeKeys.TOGGLE, button)) {
            onClose();
            return true;
        }
        // 1. Windows, front-most first: the clicked one comes to the front and gets the press.
        ControlWindow target = windowAt(mouseX, mouseY);
        if (target != null) {
            bringToFront(target);
            ContainerPanel panel = asContainer(target);
            if (panel != null && panel.window().isOpen() && panel.insideContent(mouseX, mouseY)) {
                if (panel.contentClicked(mouseX, mouseY, button)) {
                    return true; // the window's own controls (e.g. building buttons), not a slot
                }
                containerInteraction = true;
                return super.mouseClicked(mouseX, mouseY, button); // vanilla slot logic
            }
            pressedWindow = target;
            target.mouseClicked(mouseX, mouseY, button);
            return true;
        }
        // 2. Status bar buttons.
        for (GuiEventListener child : children()) {
            if (child.mouseClicked(mouseX, mouseY, button)) {
                setFocused(child);
                return true;
            }
        }
        if (toolbar.contains(mouseX, mouseY)) {
            return true;
        }
        // 3. Holding an item and clicking the world: vanilla drops it.
        if (!menu.getCarried().isEmpty()) {
            containerInteraction = true;
            return super.mouseClicked(mouseX, mouseY, button);
        }
        // 4. The world.
        if (ControlModeKeys.matchesMouse(ControlModeKeys.SELECT, button)) {
            onSelectPressed(mouseX, mouseY);
        } else if (ControlModeKeys.matchesMouse(ControlModeKeys.ROTATE, button)) {
            onRotatePressed();
        } else if (ControlModeKeys.matchesMouse(ControlModeKeys.PAN, button) && ControlBuild.quickMode()) {
            ControlBuild.pick(ControlCommands.blockUnderCursor(mouseX, mouseY, width, height)); // build + middle-click: pick block
        } else if (ControlModeKeys.matchesMouse(ControlModeKeys.PAN, button)) {
            panPressed = true;
        } else if (ControlModeKeys.matchesMouse(ControlModeKeys.TOP_DOWN, button)) {
            ControlCamera.toggleTopDown();
        } else if (ControlModeKeys.matchesMouse(ControlModeKeys.MOVE, button)) {
            armMove();
        } else if (ControlModeKeys.matchesMouse(ControlModeKeys.STOP, button)) {
            ControlCommands.stop();
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (containerInteraction) {
            return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
        }
        if (pressedWindow != null) {
            pressedWindow.mouseDragged(mouseX, mouseY);
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (getFocused() != null) {
            getFocused().mouseReleased(mouseX, mouseY, button);
            setFocused(null);
        }
        if (containerInteraction) {
            containerInteraction = false;
            return super.mouseReleased(mouseX, mouseY, button);
        }
        if (pressedWindow != null) {
            pressedWindow.mouseReleased(mouseX, mouseY, button);
            pressedWindow = null;
            return true;
        }
        if (ControlModeKeys.matchesMouse(ControlModeKeys.PAN, button)) {
            panPressed = false;
        }
        if (ControlBuild.start != null && ControlModeKeys.matchesMouse(ControlModeKeys.SELECT, button)) {
            ControlBuild.release(ControlCommands.hitUnderCursor(mouseX, mouseY, width, height), hasShiftDown());
        } else if (digStart != null && ControlModeKeys.matchesMouse(ControlModeKeys.SELECT, button)) {
            endDig(mouseX, mouseY);
        } else if (boxActive && ControlModeKeys.matchesMouse(ControlModeKeys.SELECT, button)) {
            endBox(mouseX, mouseY);
        } else if (rotatePressed && ControlModeKeys.matchesMouse(ControlModeKeys.ROTATE, button)) {
            onRotateReleased(mouseX, mouseY);
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        ControlWindow overWindow = windowAt(mouseX, mouseY);
        if (overWindow != null) {
            overWindow.mouseScrolled(mouseX, mouseY, scrollY); // the window under the mouse scrolls, never the camera
            return true;
        }
        if (ControlBuild.placeMode() && hasShiftDown()) {
            ControlBuild.rotate(scrollY); // Shift + scroll rotates the building
        } else if (digMode() && !overUi(mouseX, mouseY)) {
            digExtra = net.minecraft.util.Mth.clamp(digExtra + (scrollY > 0 ? 1 : -1), -MAX_DIG_EXTRA, MAX_DIG_EXTRA); // destroy + scroll: layers
        } else if (ControlBuild.quickMode() && !overUi(mouseX, mouseY)) {
            ControlBuild.scroll(scrollY); // build + scroll: wall height
        } else {
            ControlCamera.zoom(scrollY);
        }
        return true;
    }

    // ---- keyboard ----

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && (ControlBuild.armed || ControlBuild.busy())) {
            ControlBuild.cancel();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && ControlAttack.armed) {
            ControlAttack.armed = false;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && moveArmed) {
            moveArmed = false; // Esc first cancels a pending order
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && menu instanceof ControlMenu) {
            returnToMap(); // Esc first closes the unit views
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.TOGGLE, keyCode, scanCode)) {
            onClose();
            return true;
        }
        // The inventory follows vanilla's own inventory key binding.
        if (Minecraft.getInstance().options.keyInventory.matches(keyCode, scanCode)) {
            toggleWindow(playerPanel);
            return true;
        }
        // Skill slots: skill modifier (second mouse side button) + slot key; checked before control groups.
        if (ControlModeKeys.isHeld(ControlModeKeys.SKILL_MODIFIER)) {
            for (int i = 0; i < ControlModeKeys.SKILLS.length; i++) {
                if (ControlModeKeys.sameKey(ControlModeKeys.SKILLS[i], keyCode, scanCode)) {
                    unitPanel.castSlot(i);
                    return true;
                }
            }
        }
        if (!ControlSelection.isEmpty() && ControlModeKeys.matchesKey(ControlModeKeys.ATTACK, keyCode, scanCode)) {
            ControlAttack.toggle();
            moveArmed = false;
            return true;
        }
        if (!ControlSelection.isEmpty() && ControlModeKeys.matchesKey(ControlModeKeys.HOLD, keyCode, scanCode)) {
            ControlCommands.hold();
            return true;
        }
        if (ControlSelection.hasBuildings() && ControlModeKeys.matchesKey(ControlModeKeys.EVICT_ALL, keyCode, scanCode)) {
            CommandPanel.evictSelected();
            return true;
        }
        if (ControlSelection.hasBuildings() && ControlModeKeys.matchesKey(ControlModeKeys.DEMOLISH, keyCode, scanCode)) {
            CommandPanel.demolishSelected();
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.CHUNK_VIEW, keyCode, scanCode)) {
            ControlChunkView.toggle();
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.BUILDINGS, keyCode, scanCode)) {
            toggleWindow(buildingsPanel);
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.ABANDON_BUILDING, keyCode, scanCode) && ControlSelection.hasBuildings()) {
            CommandPanel.abandonSelected();
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.NPC_DETAIL, keyCode, scanCode)) {
            openViewForHoverOrSelection();
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.UNITS_WINDOW, keyCode, scanCode)) {
            toggleWindow(unitPanel);
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.WINDOW_COLLAPSE, keyCode, scanCode)
                || ControlModeKeys.matchesKey(ControlModeKeys.WINDOW_RESET, keyCode, scanCode)) {
            double[] mouse = guiMouse();
            ControlWindow hovered = windowAt(mouse[0], mouse[1]);
            if (hovered != null) {
                if (ControlModeKeys.matchesKey(ControlModeKeys.WINDOW_COLLAPSE, keyCode, scanCode)) {
                    hovered.window().toggleCollapsed();
                } else {
                    hovered.window().resetLayout();
                }
                bringToFront(hovered);
            }
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.SELECT_ALL_ON_SCREEN, keyCode, scanCode)) {
            selectAllOnScreen();
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.CENTER_SELECTION, keyCode, scanCode)) {
            centerOnSelection();
            return true;
        }
        // Control groups. Over an inventory slot, number keys keep their vanilla meaning (hotbar swap).
        if (hoveredSlot == null) {
            for (int i = 0; i < ControlModeKeys.GROUPS.length; i++) {
                KeyMapping group = ControlModeKeys.GROUPS[i];
                if (hasControlDown() && ControlModeKeys.sameKey(group, keyCode, scanCode)) {
                    ControlSelection.assignGroup(i);
                    return true;
                }
                if (ControlModeKeys.matchesKey(group, keyCode, scanCode)) {
                    recallGroup(i);
                    return true;
                }
            }
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.TOP_DOWN, keyCode, scanCode)) {
            ControlCamera.toggleTopDown();
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.MOVE, keyCode, scanCode)) {
            armMove();
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.STOP, keyCode, scanCode)) {
            ControlCommands.stop();
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.SELECT, keyCode, scanCode)) {
            double[] mouse = guiMouse();
            onSelectPressed(mouse[0], mouse[1]);
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.ROTATE, keyCode, scanCode)) {
            onRotatePressed();
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.PAN, keyCode, scanCode)) {
            panPressed = true;
            return true;
        }
        // Vanilla container keys (hotbar swap / drop on the hovered slot, Esc).
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        if (boxActive && ControlModeKeys.matchesKey(ControlModeKeys.SELECT, keyCode, scanCode)) {
            double[] mouse = guiMouse();
            endBox(mouse[0], mouse[1]);
            return true;
        }
        if (rotatePressed && ControlModeKeys.matchesKey(ControlModeKeys.ROTATE, keyCode, scanCode)) {
            double[] mouse = guiMouse();
            onRotateReleased(mouse[0], mouse[1]);
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.PAN, keyCode, scanCode)) {
            panPressed = false;
            return true;
        }
        return super.keyReleased(keyCode, scanCode, modifiers);
    }

    private double[] guiMouse() {
        Minecraft mc = Minecraft.getInstance();
        Window window = mc.getWindow();
        return new double[] {
                mc.mouseHandler.xpos() * window.getGuiScaledWidth() / window.getScreenWidth(),
                mc.mouseHandler.ypos() * window.getGuiScaledHeight() / window.getScreenHeight()};
    }

    // ---- orders ----

    private void onSelectPressed(double x, double y) {
        if (ControlBuild.placeMode()) {
            ControlBuild.place();
            return;
        }
        if (ControlBuild.quickMode()) {
            ControlBuild.press(ControlCommands.hitUnderCursor(x, y, width, height));
            return;
        }
        if (digMode()) {
            BlockPos block = ControlCommands.blockUnderCursor(x, y, width, height);
            if (hasShiftDown()) {
                // Destroy + Shift + click: chain-mine the vein.
                if (block != null) {
                    ControlCommands.digVein(block);
                }
                digArmed = false;
            } else {
                digStart = block;
            }
            return;
        }
        if (ControlAttack.armed) {
            // A + click: a unit = attack it (forced, any unit); the ground = attack-move there.
            ControlAttack.armed = false;
            Entity target = targetAt(x, y, true);
            if (target != null) {
                ControlCommands.attack(target);
            } else {
                Vec3 ground = ControlCommands.groundUnderCursor(x, y, width, height);
                if (ground != null) {
                    ControlCommands.attackMove(ground);
                }
            }
            return;
        }
        if (moveArmed) {
            orderMoveAt(x, y);
            moveArmed = false;
        } else {
            beginBox(x, y);
        }
    }

    /**
     * The living thing under the cursor that an attack would target: enemies, or (forced) any
     * living entity that isn't one of the selected units. Null if none.
     */
    @Nullable
    private Entity targetAt(double x, double y, boolean forced) {
        return entityAt(x, y, e -> e instanceof net.minecraft.world.entity.LivingEntity living && living.isAlive()
                && !(e instanceof net.minecraft.world.entity.player.Player) && !ControlSelection.isSelected(e)
                && (forced || e instanceof net.minecraft.world.entity.monster.Enemy));
    }

    private void onRotatePressed() {
        rotatePressed = true;
        rotateTravel = 0.0;
    }

    /**
     * Right-click without dragging, like RTS games: on a dig site = join it (destroy + right-click
     * = cancel it); anywhere else = go there.
     */
    private void onRotateReleased(double x, double y) {
        rotatePressed = false;
        if (rotateTravel > ROTATE_DRAG_THRESHOLD || overUi(x, y)) {
            return;
        }
        moveArmed = false;
        if (ControlBuild.placeMode() || ControlBuild.armed) {
            ControlBuild.cancel(); // right-click cancels a pending placement
            return;
        }
        if (ControlAttack.armed) {
            ControlAttack.armed = false; // right-click cancels a pending attack order
            return;
        }
        // Right-click an enemy = attack it; Ctrl + right-click any unit = forced attack.
        if (!ControlSelection.isEmpty()) {
            Entity target = targetAt(x, y, ControlModeKeys.isHeld(ControlModeKeys.DESTROY_MODIFIER));
            if (target != null) {
                ControlCommands.attack(target);
                return;
            }
        }
        BlockPos block = ControlCommands.blockUnderCursor(x, y, width, height);
        WorkSites.SyncPayload.Site site = block != null ? ClientWorkSites.siteAt(block) : null;
        if (site != null) {
            // The modifier of the site's kind + right-click cancels it (Ctrl: dig sites, Alt: build sites).
            KeyMapping cancelKey = site.kind() == WorkSite.Kind.DIG ? ControlModeKeys.DESTROY_MODIFIER : ControlModeKeys.BUILD_MODIFIER;
            if (ControlModeKeys.isHeld(cancelKey)) {
                ControlCommands.cancelSite(site.id());
            } else {
                ControlCommands.joinSite(site.id());
            }
            return;
        }
        // Right-click a building: unfinished or damaged → the selection builds / repairs it;
        // a working home → the selection moves in (Alt + right-click repairs a working home instead).
        // Ctrl + right-click = take it down (see ControlBuildingHover for the colour/label shown beforehand).
        var building = block != null ? com.gaodynasty.gdynworld.internal.building.ClientBuildings.at(block) : null;
        if (building != null && !ControlSelection.isEmpty()) {
            switch (ControlBuildingHover.decide(building)) {
                case DEMOLISH -> ControlCommands.buildingAction(
                        com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action.DEMOLISH, building.id(), 0);
                case REPAIR -> ControlCommands.workOnBuilding(building.id());
                case ENTER -> ControlCommands.buildingAction(
                        com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action.ENTER, building.id(), 0);
                case FULL -> {
                    // full: nothing to do
                }
                default -> orderMoveAt(x, y);
            }
            ControlBuildingHover.flash(building);
            return;
        }
        orderMoveAt(x, y);
    }

    private void orderMoveAt(double x, double y) {
        Vec3 ground = ControlCommands.groundUnderCursor(x, y, width, height);
        if (ground != null) {
            if (ControlModeKeys.isHeld(ControlModeKeys.DESTROY_MODIFIER)) {
                ControlCommands.clearMove(ground); // Ctrl + right-click: go there, digging / bridging through
            } else {
                ControlCommands.move(ground);
            }
        }
    }

    private void armMove() {
        if (!ControlSelection.isEmpty()) {
            moveArmed = !moveArmed;
            digArmed = false;
        }
    }

    private void armDig() {
        if (!ControlSelection.isEmpty()) {
            digArmed = !digArmed;
            moveArmed = false;
            ControlBuild.cancel();
        }
    }

    /**
     * Material panel (bottom left): item icons with carried / needed, shortages in red. Shown while
     * placing a building (what the selected units carry) and when pointing at a build site or an
     * unfinished building (what its builders carry).
     */
    private void renderMaterials(GuiGraphics g, int mouseX, int mouseY) {
        List<com.gaodynasty.gdynworld.internal.building.Materials.Entry> entries = null;
        Component title = null;
        if (ControlBuild.placeMode()) {
            var report = com.gaodynasty.gdynworld.internal.building.Materials.lastReport;
            if (report.typeId().equals(ControlBuild.placing.id())) {
                entries = report.entries();
                title = Component.translatable("gui." + GdynWorld.MOD_ID + ".materials.placing");
            }
        } else if (!overUi(mouseX, mouseY)) {
            WorkSites.SyncPayload.Site site = null;
            for (WorkSites.SyncPayload.Site s : ClientWorkSites.sites()) {
                if (s.id().equals(ControlDigMarks.hoveredSite) && s.kind() == WorkSite.Kind.BUILD) {
                    site = s;
                }
            }
            BlockPos block = site == null ? ControlCommands.blockUnderCursor(mouseX, mouseY, width, height) : null;
            if (block != null) {
                for (var b : com.gaodynasty.gdynworld.internal.building.ClientBuildings.buildings()) {
                    if (b.bounds().isInside(block)) {
                        for (WorkSites.SyncPayload.Site s : ClientWorkSites.sites()) {
                            if (s.building().filter(b.id()::equals).isPresent()) {
                                site = s;
                            }
                        }
                    }
                }
            }
            if (site != null && !site.materials().isEmpty()) {
                entries = site.materials();
                title = Component.translatable("gui." + GdynWorld.MOD_ID + ".materials.site");
            }
        }
        if (entries == null || entries.isEmpty()) {
            return;
        }
        final int cellW = 46, cellH = 18, cols = Math.min(4, entries.size()), pad = 4;
        int rows = (entries.size() + cols - 1) / cols;
        int w = Math.max(cols * cellW, font.width(title)) + pad * 2;
        int h = 12 + rows * cellH + pad * 2;
        int x = 4, y = height - UiToolbar.HEIGHT - 4 - h;
        g.pose().pushPose();
        g.pose().translate(0, 0, 350);
        UiDraw.raised(g, x, y, w, h, UiTheme.BODY, 1.0F);
        boolean anyShort = entries.stream().anyMatch(com.gaodynasty.gdynworld.internal.building.Materials.Entry::short_);
        g.drawString(font, title, x + pad, y + pad, anyShort ? 0xFFFF6A5F : UiTheme.TEXT, false);
        UiDraw.sunken(g, x + pad - 1, y + pad + 10, w - pad * 2 + 2, rows * cellH + 2, UiTheme.WELL, 1.0F);
        g.pose().popPose();
        for (int i = 0; i < entries.size(); i++) {
            var e = entries.get(i);
            int cx = x + pad + (i % cols) * cellW, cy = y + pad + 11 + (i / cols) * cellH;
            g.pose().pushPose();
            g.pose().translate(0, 0, 360);
            g.renderItem(e.stack(), cx, cy);
            g.pose().translate(0, 0, 200);
            String text = e.have() + "/" + e.need();
            g.drawString(font, text, cx + 18, cy + 5, e.short_() ? 0xFFFF6A5F : 0xFF8BE08B, false);
            g.pose().popPose();
        }
    }

    /** The building under the cursor (only when the cursor is on the world and no other gesture is running). */
    private void updateBuildingHover(int mouseX, int mouseY) {
        if (overUi(mouseX, mouseY) || ControlBuild.placeMode() || ControlBuild.quickMode() || digMode() || boxActive && isDragBox()
                || ControlHover.id() >= 0) {
            ControlBuildingHover.clear();
            return;
        }
        BlockPos block = ControlCommands.blockUnderCursor(mouseX, mouseY, width, height);
        if (block != null && ClientWorkSites.siteAt(block) != null) {
            ControlBuildingHover.clear(); // a work site's own join/cancel takes the click
            return;
        }
        ControlBuildingHover.update(block != null ? com.gaodynasty.gdynworld.internal.building.ClientBuildings.at(block) : null);
    }

    /** What a right-click on the hovered building would do, next to the cursor. */
    private void renderBuildingHoverLabel(GuiGraphics g, int mouseX, int mouseY) {
        Component label = ControlBuildingHover.label();
        if (label == null) {
            return;
        }
        int w = font.width(label) + 8;
        int x = mouseX + 12, y = mouseY + 10;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        UiDraw.raised(g, x, y, w, 13, UiTheme.BODY, 1.0F);
        g.fill(x + 1, y + 1, x + 3, y + 12, ControlBuildingHover.action.color);
        g.drawString(font, label, x + 5, y + 3, UiTheme.TEXT, false);
        g.pose().popPose();
    }

    /** Hint line above the toolbar while building: height, material, or the building being placed. */
    private void renderBuildStatus(GuiGraphics g) {
        Component text;
        if (ControlBuild.placeMode()) {
            text = Component.translatable("gui." + GdynWorld.MOD_ID + ".build.placing", ControlBuild.placing.displayName());
        } else if (digMode()) {
            Component layers = digExtra == 0 ? Component.translatable("gui." + GdynWorld.MOD_ID + ".dig.layers_none")
                    : digExtra > 0 ? Component.translatable("gui." + GdynWorld.MOD_ID + ".dig.layers_up", digExtra)
                    : Component.translatable("gui." + GdynWorld.MOD_ID + ".dig.layers_down", -digExtra);
            text = Component.translatable("gui." + GdynWorld.MOD_ID + ".dig.status", layers);
        } else if (ControlBuild.quickMode()) {
            text = Component.translatable("gui." + GdynWorld.MOD_ID + ".build.quick", ControlBuild.height, ControlBuild.materialName());
        } else {
            return;
        }
        int w = font.width(text) + 8;
        int x = (width - w) / 2, y = height - UiToolbar.HEIGHT - 14;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        UiDraw.sunken(g, x, y, w, 12, UiTheme.WELL, 1.0F);
        g.drawString(font, text, x + 4, y + 2, UiTheme.TEXT, false);
        g.pose().popPose();
    }

    /** Destroy modifier held (default Ctrl) or the dig button armed, with units selected. */
    private boolean digMode() {
        return !ControlSelection.isEmpty() && !ControlBuild.placeMode()
                && (digArmed || ControlModeKeys.isHeld(ControlModeKeys.DESTROY_MODIFIER));
    }

    /** Destroy + click = that block; destroy + drag = the box between the two blocks. */
    private void endDig(double x, double y) {
        BlockPos end = ControlCommands.blockUnderCursor(x, y, width, height);
        BlockPos start = digStart;
        digStart = null;
        digArmed = false;
        ControlDigMarks.dragging = null;
        if (start != null) {
            BoundingBox box = withExtra(BoundingBox.fromCorners(start, end != null ? end : start));
            ControlCommands.dig(new BlockPos(box.minX(), box.minY(), box.minZ()), new BlockPos(box.maxX(), box.maxY(), box.maxZ()));
        }
    }

    /** Feeds the world markers: hovered block / dragged box / vein preview / hovered site. */
    private void updateDigMarks(int mouseX, int mouseY) {
        if (overUi(mouseX, mouseY) && digStart == null) {
            ControlDigMarks.clearTransient();
            return;
        }
        BlockPos block = ControlCommands.blockUnderCursor(mouseX, mouseY, width, height);
        WorkSites.SyncPayload.Site hoveredSite = block != null ? ClientWorkSites.siteAt(block) : null;
        ControlDigMarks.hoveredSite = hoveredSite != null ? hoveredSite.id() : null;
        if (digStart != null) {
            ControlDigMarks.dragging = withExtra(BoundingBox.fromCorners(digStart, block != null ? block : digStart));
            ControlDigMarks.hovered = null;
            ControlDigMarks.previewVein(null);
        } else if (digMode() && hasShiftDown()) {
            ControlDigMarks.previewVein(block);
            ControlDigMarks.hovered = null;
            ControlDigMarks.dragging = null;
        } else if (digMode()) {
            // With extra layers the single block already shows as the column it would dig.
            ControlDigMarks.hovered = digExtra == 0 ? block : null;
            ControlDigMarks.dragging = digExtra != 0 && block != null ? withExtra(BoundingBox.fromCorners(block, block)) : null;
            ControlDigMarks.previewVein(null);
        } else {
            ControlDigMarks.hovered = null;
            ControlDigMarks.dragging = null;
            ControlDigMarks.previewVein(null);
        }
    }

    /** Recall a control group; pressing the same group again quickly also moves the camera there. */
    private void recallGroup(int group) {
        long now = Util.getMillis();
        boolean doubleTap = group == lastGroup && now - lastGroupMillis < DOUBLE_PRESS_MILLIS;
        lastGroup = group;
        lastGroupMillis = now;
        if (ControlSelection.recallGroup(group) && doubleTap) {
            centerOnSelection();
        }
    }

    private void centerOnSelection() {
        Vec3 center = ControlSelection.center();
        if (center != null) {
            ControlCamera.focusOn(center);
        }
    }

    /** Selects every NPC whose centre is on screen. Shift adds to the selection. */
    private void selectAllOnScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        if (!hasShiftDown()) {
            ControlSelection.clear();
        }
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!isSelectable(entity)) {
                continue;
            }
            double[] screen = ViewProjector.toScreen(entity.getBoundingBox().getCenter(), width, height);
            if (screen != null && screen[0] >= 0 && screen[0] < width && screen[1] >= 0 && screen[1] < height
                    && !toolbar.contains(screen[0], screen[1])) {
                ControlSelection.add(entity);
            }
        }
    }

    // ---- hover & selection ----

    /** Outline the NPC under the cursor: its portrait in the unit window, or itself in the world. */
    private void updateHover(int mouseX, int mouseY) {
        ControlWindow top = windowAt(mouseX, mouseY);
        if (top == unitPanel) {
            int portrait = unitPanel.hoveredNpcId(mouseX, mouseY);
            if (portrait >= 0) {
                ControlHover.setId(portrait);
            } else {
                ControlHover.clear();
            }
        } else if (top != null || toolbar.contains(mouseX, mouseY) || pressedWindow != null) {
            ControlHover.clear();
        } else {
            ControlHover.set(entityAt(mouseX, mouseY));
        }
    }

    @Nullable
    private java.util.UUID lastClickedBuilding;

    /** Selects every building of this type whose tag is on screen. */
    private void selectBuildingsOnScreen(net.minecraft.resources.ResourceLocation typeId) {
        ControlSelection.clear();
        for (var v : com.gaodynasty.gdynworld.internal.building.ClientBuildings.buildings()) {
            if (v.typeId().equals(typeId)) {
                double[] screen = ViewProjector.toScreen(v.bounds().getCenter().getCenter(), width, height);
                if (screen != null && screen[0] >= 0 && screen[0] <= width && screen[1] >= 0 && screen[1] <= height) {
                    ControlSelection.addBuilding(v.id());
                }
            }
        }
    }

    private void beginBox(double x, double y) {
        boxActive = true;
        boxStartX = boxEndX = x;
        boxStartY = boxEndY = y;
    }

    private void endBox(double x, double y) {
        boxEndX = x;
        boxEndY = y;
        boxActive = false;
        if (!hasShiftDown()) {
            ControlSelection.clear();
        }
        if (isDragBox()) {
            selectInBox();
        } else {
            Entity hit = entityAt(x, y);
            long now = Util.getMillis();
            if (hit != null && hit.getId() == lastClickedId && now - lastClickMillis < DOUBLE_PRESS_MILLIS) {
                // Double-click a unit: select all such units on screen.
                selectAllOnScreen();
                lastClickedId = -1;
                return;
            }
            boolean quickRepeat = now - lastClickMillis < DOUBLE_PRESS_MILLIS;
            lastClickedId = hit != null ? hit.getId() : -1;
            lastClickMillis = now;
            if (hit != null) {
                ControlSelection.add(hit);
            } else {
                // Clicking a building selects it (like a unit; Shift adds, double-click = all of that kind on screen).
                BlockPos block = ControlCommands.blockUnderCursor(x, y, width, height);
                var building = block != null ? com.gaodynasty.gdynworld.internal.building.ClientBuildings.at(block) : null;
                if (building != null) {
                    if (building.id().equals(lastClickedBuilding) && quickRepeat) {
                        selectBuildingsOnScreen(building.typeId());
                        lastClickedBuilding = null;
                        return;
                    }
                    if (hasShiftDown()) {
                        ControlSelection.addBuilding(building.id());
                    } else {
                        ControlSelection.selectBuilding(building.id());
                    }
                    lastClickedBuilding = building.id();
                } else {
                    lastClickedBuilding = null;
                    // Chunk view: a click on open ground selects that chunk.
                    if (ControlChunkView.active) {
                        Vec3 ground = ControlCommands.groundUnderCursor(x, y, width, height);
                        if (ground != null) {
                            ControlChunkView.selected = new net.minecraft.world.level.ChunkPos(BlockPos.containing(ground));
                            bringToFront(chunkPanel);
                        }
                    }
                }
            }
        }
    }

    private boolean isDragBox() {
        return Math.abs(boxEndX - boxStartX) > CLICK_THRESHOLD || Math.abs(boxEndY - boxStartY) > CLICK_THRESHOLD;
    }

    private void selectInBox() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        double x0 = Math.min(boxStartX, boxEndX), x1 = Math.max(boxStartX, boxEndX);
        double y0 = Math.min(boxStartY, boxEndY), y1 = Math.max(boxStartY, boxEndY);
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!isSelectable(entity)) {
                continue;
            }
            double[] screen = ViewProjector.toScreen(entity.getBoundingBox().getCenter(), width, height);
            if (screen != null && screen[0] >= x0 && screen[0] <= x1 && screen[1] >= y0 && screen[1] <= y1) {
                ControlSelection.add(entity);
            }
        }
    }

    /** The selectable NPC under the cursor, not hidden behind blocks, or null. */
    @Nullable
    private Entity entityAt(double mouseX, double mouseY) {
        return entityAt(mouseX, mouseY, ControlModeScreen::isSelectable);
    }

    private Entity entityAt(double mouseX, double mouseY, java.util.function.Predicate<Entity> filter) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return null;
        }
        Vec3 start = ViewProjector.cameraPosition();
        Vec3 end = start.add(ViewProjector.rayDirection(mouseX, mouseY, width, height).scale(PICK_RANGE));

        HitResult blockHit = mc.level.clip(new ClipContext(start, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        double bestSq = blockHit.getType() == HitResult.Type.MISS ? Double.MAX_VALUE : blockHit.getLocation().distanceToSqr(start);

        Entity best = null;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!filter.test(entity)) {
                continue;
            }
            AABB box = entity.getBoundingBox().inflate(entity.getPickRadius() + 0.1);
            Optional<Vec3> hit = box.clip(start, end);
            if (hit.isPresent()) {
                double sq = hit.get().distanceToSqr(start);
                if (sq < bestSq) {
                    bestSq = sq;
                    best = entity;
                }
            }
        }
        return best;
    }

    /** Only NPCs can be selected. TODO: only your own faction's once factions exist. */
    private static boolean isSelectable(Entity entity) {
        return entity instanceof GdynNpc npc && npc.isAlive();
    }

    // ---- container windows ----

    /**
     * A tool window that shows one container section (slots [start, end)). It draws the frame,
     * slot wells, preview and labels; the slots themselves are placed by {@link #layoutSlots} and
     * drawn/handled by the vanilla container code.
     */
    private abstract class ContainerPanel implements ControlWindow {
        protected final UiWindow window;
        final int start;
        final int end;

        ContainerPanel(UiWindow window, int start, int end) {
            this.window = window;
            this.start = start;
            this.end = end;
            window.clampTo(ControlModeScreen.this.width, ControlModeScreen.this.height);
        }

        @Override
        public UiWindow window() {
            return window;
        }

        int originX() {
            return window.contentX() + PAD;
        }

        int originY() {
            return window.contentY() + PAD;
        }

        boolean insideContent(double mx, double my) {
            return mx >= window.contentX() && mx < window.contentX() + window.contentWidth()
                    && my >= window.contentY() && my < window.contentY() + window.contentHeight();
        }

        /** A click inside the content area on something that is not a slot. True if handled. */
        boolean contentClicked(double mouseX, double mouseY, int button) {
            return false;
        }

        protected void slotWells(GuiGraphics g, int left, int top) {
            for (int i = start; i < end; i++) {
                UiDraw.sunken(g, left + baseX[i] - 1, top + baseY[i] - 1, 18, 18, 1.0F);
            }
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            return window.mouseClicked(mouseX, mouseY, button);
        }

        @Override
        public boolean mouseDragged(double mouseX, double mouseY) {
            return window.mouseDragged(mouseX, mouseY);
        }

        @Override
        public boolean mouseReleased(double mouseX, double mouseY, int button) {
            return window.mouseReleased();
        }
    }

    private static int containerWindowWidth() {
        return 176 + PAD * 2 + UiWindow.BORDER * 2;
    }

    /** The player's own inventory (armor, main inventory, hotbar, offhand; plus 2x2 crafting on the map). */
    private final class PlayerPanel extends ContainerPanel {
        private final boolean crafting;

        PlayerPanel(int start, int end, int height, boolean crafting) {
            super(new UiWindow("inventory", Component.translatable("gui." + GdynWorld.MOD_ID + ".window.inventory"),
                    (ControlModeScreen.this.width - containerWindowWidth()) / 2,
                    (ControlModeScreen.this.height - height) / 2 - UiWindow.TITLE_HEIGHT,
                    containerWindowWidth(), height + PAD * 2, false, true, true, false), start, end);
            this.crafting = crafting;
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            window.render(g, font, mouseX, mouseY);
            if (!window.isOpen()) {
                return;
            }
            int left = originX(), top = originY();
            UiDraw.sunken(g, left + 25, top + 7, 51, 72, UiTheme.WELL_DARK, 1.0F);
            InventoryScreen.renderEntityInInventoryFollowsMouse(g, left + 26, top + 8, left + 75, top + 78,
                    30, 0.0625F, mouseX, mouseY, player);
            slotWells(g, left, top);
            if (crafting) {
                CRAFT_ARROW.draw(g, left + 135, top + 31);
            }
            g.drawString(font, playerInventoryTitle, left + 8, top + 72, UiTheme.TEXT_SUBTLE, false);
        }
    }

    /**
     * Detail window of a building: name, state (building / working / damaged), completeness,
     * residents (click a face to let that one out; a button lets everyone out) and the building's
     * own storage (real slots; usable within reach, or anywhere for ops).
     */
    private final class BuildingPanel extends ContainerPanel {
        final java.util.UUID building;
        private final ControlMenu.Section section;
        private final List<int[]> residentHits = new ArrayList<>();
        private int[] evictAllHit = new int[4];

        static String windowId(java.util.UUID id) {
            return "building_" + id;
        }

        BuildingPanel(ControlMenu.Section section, int cascade) {
            super(new UiWindow(windowId(section.building()), Component.empty(),
                    (ControlModeScreen.this.width - containerWindowWidth()) / 2 - 18 - cascade * 14,
                    Math.max(0, (ControlModeScreen.this.height - section.height()) / 2 - UiWindow.TITLE_HEIGHT + cascade * 14),
                    containerWindowWidth(), section.height() + PAD * 2, false, true, true, true),
                    section.start(), section.end());
            this.building = section.building();
            this.section = section;
            window.setVisible(true);
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            var view = com.gaodynasty.gdynworld.internal.building.ClientBuildings.building(building);
            var type = view != null ? com.gaodynasty.gdynworld.internal.building.ClientBuildings.type(view.typeId()) : null;
            window.setTitle(type != null ? type.displayName() : Component.translatable("gui." + GdynWorld.MOD_ID + ".building.unknown"));
            window.render(g, font, mouseX, mouseY);
            residentHits.clear();
            if (!window.isOpen() || view == null) {
                return;
            }
            int left = originX(), top = originY();
            // State + completeness bar.
            boolean working = view.activated()
                    && view.completeness() >= com.gaodynasty.gdynworld.internal.building.BuildingInstance.FUNCTIONAL_THRESHOLD;
            String stateKey = view.demolishing() ? "building.state.demolishing"
                    : !view.activated() ? "building.state.constructing" : working ? "building.state.working" : "building.state.damaged";
            int stateColor = view.demolishing() ? 0xFFFF6A5F : !view.activated() ? 0xFFFFB347 : working ? 0xFF8BE08B : 0xFFFF6A5F;
            g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + "." + stateKey), left + 8, top + 6, stateColor, false);
            String percent = Math.round(view.completeness() * 100) + "%";
            g.drawString(font, percent, left + 168 - font.width(percent), top + 6, UiTheme.TEXT_SUBTLE, false);
            UiDraw.sunken(g, left + 8, top + 17, 160, 6, UiTheme.WELL_DARK, 1.0F);
            g.fill(left + 9, top + 18, left + 9 + Math.round(158 * view.completeness()), top + 22, stateColor);

            // Residents.
            int housing = type != null ? type.housing() : 0;
            int ry = top + 30;
            if (housing > 0) {
                g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".building.residents", view.residents(), housing),
                        left + 8, ry, UiTheme.TEXT_SUBTLE, false);
                for (int i = 0; i < housing; i++) {
                    int fx = left + 8 + i * 20, fy = ry + 11;
                    UiDraw.sunken(g, fx - 1, fy - 1, 18, 18, UiTheme.WELL_DARK, 1.0F);
                    if (i < view.residents()) {
                        net.minecraft.client.gui.components.PlayerFaceRenderer.draw(g,
                                net.minecraft.client.resources.DefaultPlayerSkin.getDefaultTexture(), fx, fy, 16);
                        if (mouseX >= fx && mouseX < fx + 16 && mouseY >= fy && mouseY < fy + 16) {
                            g.fill(fx, fy, fx + 16, fy + 16, 0x50FFFFFF);
                            g.renderTooltip(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".building.evict"), mouseX, mouseY);
                        }
                        residentHits.add(new int[] {fx, fy, i});
                    }
                }
                if (view.residents() > 0) {
                    Component all = Component.translatable("gui." + GdynWorld.MOD_ID + ".building.evict_all");
                    int bw = font.width(all) + 10, bx = left + 168 - bw, by = ry + 11;
                    boolean hot = mouseX >= bx && mouseX < bx + bw && mouseY >= by && mouseY < by + 16;
                    UiDraw.button(g, bx, by, bw, 16, hot ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON, false);
                    g.drawString(font, all, bx + 5, by + 4, UiTheme.TEXT, false);
                    evictAllHit = new int[] {bx, by, bw, 16};
                } else {
                    evictAllHit = new int[4];
                }
            } else {
                g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".building.no_housing"),
                        left + 8, ry, UiTheme.TEXT_SUBTLE, false);
                evictAllHit = new int[4];
            }

            // Storage.
            int labelY = top + ControlMenu.STORAGE_Y - 10;
            if (section.backpackSize() > 0) {
                g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".building.storage"), left + 8, labelY, UiTheme.TEXT_SUBTLE, false);
                slotWells(g, left, top);
            } else {
                String key = type == null || type.storage() <= 0 ? "no_storage"
                        : !working || view.demolishing() ? "storage_locked" : "storage_far";
                g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".building." + key), left + 8, labelY + 6, UiTheme.TEXT_SUBTLE, false);
            }
            if (view.completeness() < 0.9999F) {
                drawMissing(g, view, mouseX, mouseY);
            }
        }

        /** Missing blocks of the blueprint (cached, refreshed twice a second): item → {missing, blocked by other blocks}. */
        private java.util.Map<net.minecraft.world.item.Item, int[]> missing = java.util.Map.of();
        private long missingAt = -1;

        /** A side panel on the window's left: what the building still lacks, as item icons with counts. */
        private void drawMissing(GuiGraphics g, com.gaodynasty.gdynworld.internal.building.ClientBuildings.View view, int mouseX, int mouseY) {
            var level = Minecraft.getInstance().level;
            if (level == null) {
                return;
            }
            if (missingAt < 0 || level.getGameTime() - missingAt >= 10) {
                missingAt = level.getGameTime();
                java.util.Map<net.minecraft.world.item.Item, int[]> map = new java.util.LinkedHashMap<>();
                var cells = com.gaodynasty.gdynworld.internal.building.BlueprintCells.placed(
                        com.gaodynasty.gdynworld.internal.building.ClientBuildings.blueprint(view.typeId()), view.origin(),
                        net.minecraft.world.level.block.Rotation.values()[Math.floorMod(view.rotation(), 4)]);
                cells.forEach((pos, state) -> {
                    if (com.gaodynasty.gdynworld.internal.building.BlueprintCells.isSecondary(state)) {
                        return;
                    }
                    var current = level.getBlockState(pos);
                    if (com.gaodynasty.gdynworld.internal.building.Dyeables.matches(current, state)) {
                        return;
                    }
                    int[] c = map.computeIfAbsent(state.getBlock().asItem(), k -> new int[2]);
                    c[current.canBeReplaced() ? 0 : 1]++;
                });
                missing = map;
            }
            if (missing.isEmpty()) {
                return;
            }
            final int rowH = 18, pw = 92;
            int ph = 16 + missing.size() * rowH + 4;
            int px = window.contentX() - UiWindow.BORDER - pw - 2;
            int py = window.contentY() - UiWindow.TITLE_HEIGHT;
            g.pose().pushPose();
            g.pose().translate(0, 0, 50);
            UiDraw.raised(g, px, py, pw, ph, UiTheme.BODY, 1.0F);
            g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".building.missing"), px + 5, py + 4, 0xFFFF6A5F, false);
            UiDraw.sunken(g, px + 3, py + 14, pw - 6, ph - 17, UiTheme.WELL, 1.0F);
            int i = 0;
            for (var e : missing.entrySet()) {
                int ry = py + 16 + i++ * rowH;
                g.renderItem(new net.minecraft.world.item.ItemStack(e.getKey()), px + 5, ry);
                int[] c = e.getValue();
                String text = "×" + (c[0] + c[1]);
                g.drawString(font, text, px + 24, ry + 5, UiTheme.TEXT, false);
                if (c[1] > 0) {
                    String blocked = Component.translatable("gui." + GdynWorld.MOD_ID + ".building.missing_blocked", c[1]).getString();
                    g.drawString(font, blocked, px + pw - 6 - font.width(blocked), ry + 5, 0xFFFF6A5F, false);
                }
                if (mouseX >= px && mouseX < px + pw && mouseY >= ry && mouseY < ry + rowH) {
                    List<Component> tip = new ArrayList<>();
                    tip.add(e.getKey().getDescription());
                    if (c[1] > 0) {
                        tip.add(Component.translatable("gui." + GdynWorld.MOD_ID + ".building.missing_blocked_tip", c[1])
                                .withStyle(net.minecraft.ChatFormatting.RED));
                    }
                    g.renderComponentTooltip(font, tip, mouseX, mouseY);
                }
            }
            g.pose().popPose();
        }

        @Override
        boolean contentClicked(double mouseX, double mouseY, int button) {
            if (button == 0 && window.isOpen()) {
                for (int[] hit : residentHits) {
                    if (mouseX >= hit[0] && mouseX < hit[0] + 16 && mouseY >= hit[1] && mouseY < hit[1] + 16) {
                        ControlCommands.buildingAction(com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action.EVICT, building, hit[2]);
                        return true;
                    }
                }
                if (evictAllHit[2] > 0 && mouseX >= evictAllHit[0] && mouseX < evictAllHit[0] + evictAllHit[2]
                        && mouseY >= evictAllHit[1] && mouseY < evictAllHit[1] + evictAllHit[3]) {
                    ControlCommands.buildingAction(com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action.EVICT_ALL, building, 0);
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            if (contentClicked(mouseX, mouseY, button)) {
                return true;
            }
            boolean used = window.mouseClicked(mouseX, mouseY, button);
            if (!window.isVisible()) {
                closeBuildingView(building); // closed with ×
            }
            return used;
        }
    }

    /** Detail view of one NPC: equipment, live preview, stats, backpack. Several can be open at once. */
    private final class NpcPanel extends ContainerPanel {
        final int npcId;
        private final ControlMenu controlMenu;
        private final ControlMenu.Section section;

        static String windowId(int npcId) {
            return "npc_" + npcId;
        }

        NpcPanel(ControlMenu controlMenu, ControlMenu.Section section, int cascade) {
            super(new UiWindow(windowId(section.npcId()), Component.empty(),
                    (ControlModeScreen.this.width - containerWindowWidth()) / 2 + 18 + cascade * 14,
                    Math.max(0, (ControlModeScreen.this.height - section.height()) / 2 - UiWindow.TITLE_HEIGHT + cascade * 14),
                    containerWindowWidth(), section.height() + PAD * 2, false, true, true, true),
                    section.start(), section.end());
            this.npcId = section.npcId();
            this.controlMenu = controlMenu;
            this.section = section;
            window.setVisible(true);
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            GdynNpc npc = controlMenu.npcOf(section);
            window.setTitle(npc != null ? npc.getDisplayName() : Component.literal("NPC #" + npcId));
            window.render(g, font, mouseX, mouseY);
            if (!window.isOpen()) {
                return;
            }
            int left = originX(), top = originY();
            UiDraw.sunken(g, left + 25, top + 7, 51, 72, UiTheme.WELL_DARK, 1.0F);
            if (npc != null && npc.isAlive()) {
                InventoryScreen.renderEntityInInventoryFollowsMouse(g, left + 26, top + 8, left + 75, top + 78,
                        30, 0.0625F, mouseX, mouseY, npc);
                // Stats beside the preview (where the player inventory has its crafting grid).
                int sx = left + 98, sw = 176 - 98 - 8;
                g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".npc.level", npc.npcLevel()),
                        sx, top + 8, UiTheme.TEXT_SUBTLE, false);
                NpcStatDraw.row(g, font, UiIcons.HEART, sx, top + 22, sw, npc.getHealth(), npc.getMaxHealth(), NpcStatDraw.COLOR_HEALTH, 1.0F);
                NpcStatDraw.row(g, font, UiIcons.FOOD, sx, top + 31, sw, npc.hunger(), GdynNpc.MAX_HUNGER, NpcStatDraw.COLOR_HUNGER, 1.0F);
                NpcStatDraw.row(g, font, UiIcons.MORALE, sx, top + 40, sw, npc.morale(), GdynNpc.MAX_MORALE, NpcStatDraw.COLOR_MORALE, 1.0F);
            }
            slotWells(g, left, top);
            if (section.backpackSize() > 0) {
                g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".window.backpack"),
                        left + 8, top + ControlMenu.BACKPACK_Y - 10, UiTheme.TEXT_SUBTLE, false);
            }
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            boolean used = window.mouseClicked(mouseX, mouseY, button);
            if (!window.isVisible()) {
                closeView(npcId); // closed with ×
            }
            return used;
        }
    }
}
