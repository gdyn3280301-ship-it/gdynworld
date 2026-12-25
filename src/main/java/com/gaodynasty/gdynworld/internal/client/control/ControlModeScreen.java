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
 * 控制模式的屏幕：世界是背景，顶部有一个状态栏和工具窗口(单位，物品栏，任何单位细节视图，更晚),可以一次打开，点击一个窗口将其带到前面。
 * <p>
 * 继承原版 {@link AbstractContainerScreen}。未打开单位视图时使用玩家的 {@link InventoryMenu}，
 * 打开后使用包含玩家物品栏及被查看 NPC 的 {@link ControlMenu}。每个容器区段有自己的窗口。每帧将槽位放到对应窗口，窗口关闭、折叠或被遮挡时隐藏槽位。
 * 点击、Shift 点击、拖拽平分、护甲规则和其他模组回调仍由原版处理。
 * <p>
 * 使用屏幕可以给玩家一个自由光标并阻止原版从moving/rotating。游戏不会暂停。每一次动作都会通过可重组的{@link ControlModeKeys}绑定。
 */
public final class ControlModeScreen<M extends AbstractContainerMenu> extends AbstractContainerScreen<M> implements ControlLayer {
    private static final double CLICK_THRESHOLD = 4.0;
    /** 鼠标原始像素旋转按钮必须先行，然后再算作拖动。 */
    private static final double ROTATE_DRAG_THRESHOLD = 6.0;
    private static final double PICK_RANGE = 256.0;
    private static final long DOUBLE_PRESS_MILLIS = 300;
    private static final int PAD = 4;
    /** 在窗口被隐藏时， */
    private static final int OFF_SCREEN = -10000;

    /** 窗口以 id 按前向后排序，在屏幕上保持 (当视图发生变化时，屏幕重建). */
    private static final List<String> Z_ORDER = new ArrayList<>();
    /** 设置下一个地图屏幕将在物品栏窗口显示时打开。 */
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
    /** 菜单定义的各槽位相对于所属区段的位置。 */
    private final int[] baseX;
    private final int[] baseY;

    private UiToolbar toolbar;
    /** 建工具栏时脚本登记的版本；脚本改了就重建。 */
    private int toolsVersion = -1;
    private BuildingsPanel buildingsPanel;
    private ChunkPanel chunkPanel;
    private CommandPanel unitPanel;
    private PlayerPanel playerPanel;
    private final List<ContainerPanel> containerPanels = new ArrayList<>();
    /** 返回前面。 */
    private final List<ControlWindow> windows = new ArrayList<>();
    /** 接收到当前鼠标按压的窗口 (获取其拖放). */
    @Nullable
    private ControlWindow pressedWindow;
    /** 一个媒体进入集装箱逻辑：它的drag/release也进入那里。 */
    private boolean containerInteraction;
    /** 在 drawSlots 进行抽象时是正确的 (原版 自己的槽位通过被压制). */
    private boolean ownSlotPass;

    private boolean boxActive;
    private double boxStartX, boxStartY, boxEndX, boxEndY;
    private boolean panPressed;
    private boolean rotatePressed;
    private double rotateTravel;
    private long rotatePressedAt;
    /** 移动顺序武装：下一个选择点击选择目的地。 */
    private boolean moveArmed;
    /** 从指令按钮中武装到的 Dig 指令：下一个选择- click/drag 选择方块。 */
    private boolean digArmed;
    /**
     * 破坏+滚动：用于挖掘订单的额外层 (正值=从盒子上升，负值=下降). 保存直到改变，就像快速建造的墙壁高度一样。
     */
    private static int digExtra;
    private static final int MAX_DIG_EXTRA = 32;

    /** 挖掘盒子，加上了额外的层次。 */
    private static BoundingBox withExtra(BoundingBox box) {
        return digExtra >= 0
                ? new BoundingBox(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY() + digExtra, box.maxZ())
                : new BoundingBox(box.minX(), box.minY() + digExtra, box.minZ(), box.maxX(), box.maxY(), box.maxZ());
    }
    /** 挖掘框拖动开始的角落 (破坏修改器+选择). */
    @Nullable
    private BlockPos digStart;
    private double lastMouseX = Double.NaN, lastMouseY = Double.NaN;
    private int lastGroup = -1;
    private long lastGroupMillis;
    private int lastClickedId = -1;
    private long lastClickMillis;

    /** 另外，对于 {@link ControlMenu}的屏幕工厂 (注册在客户端设置中). */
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

    /** 通常的地图视图 (容器 =玩家自己的物品栏). */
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

        unitPanel = new CommandPanel(width, height, this::openView);
        // 命令格能绑的界面动作（放哪些按钮、什么顺序由客户端脚本 ClientUi.command 定）
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:move", this::armMove, () -> moveArmed, ControlModeKeys.MOVE);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:stop", ControlCommands::stop, () -> false, ControlModeKeys.STOP);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:attack", ControlAttack::toggle, () -> ControlAttack.armed, ControlModeKeys.ATTACK);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:hold", ControlCommands::hold,
                () -> !ControlSelection.npcs().isEmpty() && ControlSelection.npcs().stream().allMatch(GdynNpc::obeying), ControlModeKeys.HOLD);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:dig", this::armDig, () -> digArmed, ControlModeKeys.DESTROY_MODIFIER);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:build", ControlBuild::toggleArmed, () -> ControlBuild.armed, ControlModeKeys.BUILD_MODIFIER);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:detail", this::openViewForSelection, () -> false, ControlModeKeys.NPC_DETAIL);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:building_detail", () -> {
            var views = ControlSelection.buildingViews();
            if (!views.isEmpty()) {
                openBuildingView(views.get(0).id());
            }
        }, () -> false, ControlModeKeys.NPC_DETAIL);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:evict_all", CommandPanel::evictSelected, () -> false, ControlModeKeys.EVICT_ALL);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:demolish", CommandPanel::demolishSelected, () -> false, ControlModeKeys.DEMOLISH);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:abandon", CommandPanel::abandonSelected, () -> false, ControlModeKeys.ABANDON_BUILDING);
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

        // 界面动作：引擎登记，工具栏上放哪些、放哪边由客户端脚本定（内置 core:BasicCommands 的客户端部分）
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:top_down", ControlCamera::toggleTopDown,
                ControlCamera::isTopDown, ControlModeKeys.TOP_DOWN);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:units_window", () -> toggleWindow(unitPanel),
                () -> unitPanel.window().isVisible(), ControlModeKeys.UNITS_WINDOW);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:inventory", () -> toggleWindow(playerPanel),
                () -> playerPanel.window().isVisible(), Minecraft.getInstance().options.keyInventory);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:buildings", () -> toggleWindow(buildingsPanel),
                () -> buildingsPanel.window().isVisible(), ControlModeKeys.BUILDINGS);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:chunks", ControlChunkView::toggle,
                () -> ControlChunkView.active, ControlModeKeys.CHUNK_VIEW);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:building_first", ControlPick::toggle,
                ControlPick::buildingFirst, ControlModeKeys.BUILDING_FIRST);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:manual", ControlManual::toggle,
                ControlManual::isOpen, ControlModeKeys.HELP);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:client_scripts", () -> {
            var s = new com.gaodynasty.gdynworld.internal.client.script.ClientScriptsScreen(null);
            s.closeWith(this::closeOverlay);   // 子界面：关了回到控制界面
            openOverlay(s);
        }, this::hasOverlay, null);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.registerAction("lordera:npc_library", () -> {
            if (Minecraft.getInstance().player == null || !Minecraft.getInstance().player.hasPermissions(2)) {
                ControlToasts.local("message.gdynworld.ops_only");
                return;
            }
            var s = new com.gaodynasty.gdynworld.internal.client.npc.NpcLibraryScreen(null, ControlSelection::ids, placing -> {
                closeOverlay();   // 放出：关掉窗口，点地面放
                ControlToasts.local("npc_library.gdynworld.place_hint");
            });
            s.closeWith(this::closeOverlay);
            openOverlay(s);
        }, this::hasOverlay, null);
        buildToolbar();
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
        heldShortcuts.clear();
        // 玩家的InventoryMenu与原版物品栏屏幕共享：放回其槽位。
        for (int i = 0; i < menu.slots.size(); i++) {
            menu.slots.get(i).x = baseX[i];
            menu.slots.get(i).y = baseY[i];
        }
        super.removed();
        if (menu instanceof ControlMenu) {
            // 服务端关闭视图（所有 NPC 都已离开）时，回到地图，
            // 可能因此退出控制模式。主动退出时会先关闭摄像机。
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

    /** 按脚本登记的按钮建工具栏（{@code ClientUi.toolbar}）。 */
    private void buildToolbar() {
        if (toolbar != null) {
            toolbar.buttons().forEach(this::removeWidget);
        }
        toolbar = new UiToolbar(width, height);
        toolsVersion = com.gaodynasty.gdynworld.api.script.client.ClientUi.toolsVersion();
        for (var tool : com.gaodynasty.gdynworld.api.script.client.ClientUi.tools()) {
            var action = tool.action() != null ? com.gaodynasty.gdynworld.api.script.client.ClientUi.action(tool.action()) : null;
            Component label = tool.label();
            if (action != null && action.key() != null && !action.key().isUnbound()) {
                label = label.copy().append(" (").append(action.key().getTranslatedKeyMessage()).append(")");
            }
            Runnable press = action != null ? action.run() : tool.onClick() != null ? tool.onClick() : () -> {};
            java.util.function.BooleanSupplier on = action != null ? action.on() : tool.on() != null ? tool.on() : () -> false;
            toolbar.addButton(tool.side() == com.gaodynasty.gdynworld.api.script.client.ClientUi.Side.RIGHT,
                    UiIcons.BY_ID.get(tool.icon()), tool.item(), label, () -> {
                        try {
                            press.run();
                        } catch (Throwable ignored) {
                        }
                    }, () -> {
                        try {
                            return on.getAsBoolean();
                        } catch (Throwable t) {
                            return false;
                        }
                    });
        }
        toolbar.buttons().forEach(this::addRenderableWidget);
    }

    /** "标签 (关键) " 悬浮提示文本，使用当前的绑定。 */
    private static Component withHotkey(String key, KeyMapping mapping) {
        Component label = Component.translatable("gui." + GdynWorld.MOD_ID + "." + key);
        if (mapping.isUnbound()) {
            return label;
        }
        return label.copy().append(" (").append(mapping.getTranslatedKeyMessage()).append(")");
    }

    // ---- 单元视图 ----

    private List<Integer> openViewIds() {
        return menu instanceof ControlMenu controlMenu ? new ArrayList<>(controlMenu.npcIds()) : new ArrayList<>();
    }

    /** 打开 NPC 详情窗口，已打开时将窗口置于前方。其他窗口保持原位。 */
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

    /** 打开 (或提前) 建筑物的细节窗口。 */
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

    /** 详细密钥：标记下面的NPC (世界或肖像),否则单独选择 NPC. */
    /** I：先看虚选（指着的 NPC、左栏建筑格 / 住户头像、世界里指着的建筑），都没有再按正式选中的单个。 */
    private void openViewForHoverOrSelection() {
        if (ControlHover.id() >= 0) {
            openView(ControlHover.id());
            return;
        }
        double[] mouse = guiMouse();
        java.util.UUID b = windowAt((int) mouse[0], (int) mouse[1]) == unitPanel ? unitPanel.hoveredBuilding(mouse[0], mouse[1]) : null;
        if (b == null && ControlBuildingHover.building != null && windowAt((int) mouse[0], (int) mouse[1]) == null) {
            b = ControlBuildingHover.building.id();
        }
        if (b != null) {
            openBuildingView(b);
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

    /** 关闭所有单元视图：原版关闭，然后简单地图屏幕 (控制模式保持开放). */
    private void returnToMap() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        openInventoryOnNextMap = playerPanel.window().isVisible();
        // 原版的closeContainer()通过"没有屏幕",它抓取并重新中心化。
        // 没有那个差距，就这样做：告诉服务器，切换菜单，切换屏幕。
        mc.player.connection.send(new ServerboundContainerClosePacket(menu.containerId));
        mc.player.containerMenu = mc.player.inventoryMenu;
        mc.setScreen(map(mc.player));
    }

    // ---- 窗户 ----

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

    /** 在点下面最可见的窗户，或 null. */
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
     * 将每个槽位放进对应窗口。窗口关闭、折叠，或槽位被前方窗口挡住时，将槽位移出屏幕，以免绘制或响应点击。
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
                if (!panel.slotShown(i)) {
                    continue; // 滚动出视线
                }
                int ax = ox + baseX[i], ay = oy + baseY[i] - panel.scrollPixels();
                if (!coveredFromAbove(wi, ax + 8, ay + 8)) {
                    menu.slots.get(i).x = ax;
                    menu.slots.get(i).y = ay;
                }
            }
        }
    }

    /** 在此窗口后面的容器窗口或null (身份查找。避免通用例). */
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

    // ---- 翻译 ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        com.gaodynasty.gdynworld.internal.client.ui.PanelDraw.beginFrame();
        if (toolsVersion != com.gaodynasty.gdynworld.api.script.client.ClientUi.toolsVersion()) {
            buildToolbar();   // 客户端脚本改了工具栏
        }
        UiCursor.beginFrame();
        applyDragInput();
        if (moveArmed && ControlSelection.isEmpty()) {
            moveArmed = false;
        }
        updateHover(mouseX, mouseY);
        leftPos = 0;
        topPos = 0;
        layoutSlots();
        // 松开修饰键会取消由该键开始的拖拽。如果是通过按钮激活的指令，则保留拖拽。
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
        boolean buildingPreview = ControlBuild.start != null
                || (!overUi(mouseX, mouseY) && (ControlBuild.placeMode() || ControlBuild.quickMode()));
        ControlBuild.update(buildingPreview ? ControlCommands.hitUnderCursor(mouseX, mouseY, width, height) : null, hasShiftDown());

        // 原版容器渲染：我们的背景(状态栏+所有窗口),部件，然后
        // 将第 slots/items 放在窗口、 背负的堆栈和槽位工具提示中。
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
        if (moveArmed || ControlAttack.armed || ControlTargeting.armed()) {
            UiCursor.request(UiCursor.Shape.CROSSHAIR);
        }
        // 一个攻击点击会击中什么 (红色框下面):A武装任何单位，否则是敌人。瞄准单位技能时：任何单位。
        boolean aimUnit = ControlTargeting.mode == ControlTargeting.Mode.SKILL
                && ControlTargeting.target == com.gaodynasty.gdynworld.api.script.TargetType.UNIT;
        Entity attackable = (!ControlSelection.isEmpty() || aimUnit) && !overUi(mouseX, mouseY)
                ? (aimUnit ? anyLivingAt(mouseX, mouseY)
                : targetAt(mouseX, mouseY, ControlAttack.armed || ControlModeKeys.isHeld(ControlModeKeys.DESTROY_MODIFIER))) : null;
        ControlAttack.hoveredTarget = attackable != null ? attackable.getId() : -1;
        if (attackable != null) {
            UiCursor.request(UiCursor.Shape.CROSSHAIR);
        }
        if ((digMode() || ControlBuild.quickMode() || ControlBuild.placeMode()) && !overUi(mouseX, mouseY)) {
            UiCursor.request(UiCursor.Shape.CROSSHAIR);
        }
        renderBuildStatus(g);
        renderUnitTooltip(g, mouseX, mouseY);
        ControlSelection.setOpenBuildingWindows(openBuildingIds());
        ControlTargeting.cursorGround = overUi(mouseX, mouseY) ? null : ControlCommands.groundUnderCursor(mouseX, mouseY, width, height);
        if (ControlTargeting.armed() && !overUi(mouseX, mouseY)) {
            renderAimHint(g, mouseX, mouseY, ControlBuildingHover.aimLabel == null);
        }
        updateInteractHold(mouseX, mouseY);
        if (!ControlInteractMenu.isOpen()) {
            renderBuildingHoverLabel(g, mouseX, mouseY);
        }
        renderMaterials(g, mouseX, mouseY);
        ControlInteractMenu.render(g, font, mouseX, mouseY);
        ControlToasts.render(g, font, mouseX, mouseY, width, height);
        ControlOp.render(g, font, mouseX, mouseY, width, height);
        ControlManual.render(g, font, mouseX, mouseY, width, height);
        com.gaodynasty.gdynworld.internal.client.ui.PanelDraw.drawTooltip(g, font, mouseX, mouseY);
        if (ControlModeKeys.isHeld(ControlModeKeys.OP_MODIFIER) && Minecraft.getInstance().player != null
                && Minecraft.getInstance().player.hasPermissions(2)) {
            Component op = Component.translatable("gui." + GdynWorld.MOD_ID + ".op.held");
            g.pose().pushPose();
            g.pose().translate(0, 0, 450);
            g.drawString(font, op, mouseX + 12, mouseY - 10, 0xFFFFD60A, true);
            g.pose().popPose();
        }
        if (overlay != null) {   // 子界面（脚本挂载编辑……）：画在最上面，控制界面不退出
            g.pose().pushPose();
            g.pose().translate(0, 0, 600);
            overlay.render(g, mouseX, mouseY, partialTick);
            g.pose().popPose();
        }
        UiCursor.apply();
    }

    // ---- 子界面：开在控制界面里面的界面（关了回到控制界面） ----

    @org.jetbrains.annotations.Nullable
    private net.minecraft.client.gui.screens.Screen overlay;

    /** 在控制界面里打开一个子界面。它关闭时调 {@code closer}（见 {@link com.gaodynasty.gdynworld.internal.client.script.ScriptEditorScreen#closeWith}）。 */
    public void openOverlay(net.minecraft.client.gui.screens.Screen screen) {
        overlay = screen;
        screen.init(Minecraft.getInstance(), width, height);
    }

    public void closeOverlay() {
        if (overlay != null) {
            overlay.removed();
        }
        overlay = null;
    }

    public @org.jetbrains.annotations.Nullable net.minecraft.client.gui.screens.Screen overlay() { return overlay; }

    public boolean hasOverlay() {
        return overlay != null;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (overlay != null) {
            overlay.charTyped(c, modifiers);
            return true;
        }
        return super.charTyped(c, modifiers);
    }

    /** 长按 NPC 时光标在哪（服务端回了交互列表就在这开菜单）。 */
    private static int[] npcMenuAt;

    /** 服务端回了这个 NPC 提供的交互。 */
    public static void npcInteractions(int npcId, List<com.gaodynasty.gdynworld.internal.building.InteractionInfo> infos) {
        if (Minecraft.getInstance().screen instanceof ControlModeScreen s && npcMenuAt != null) {
            ControlInteractMenu.openNpc(npcId, infos, npcMenuAt[0], npcMenuAt[1], s.font, s.width, s.height);
            npcMenuAt = null;
        }
    }

    /** 选中单位后，长按建筑（或者提供交互的 NPC）上的鼠标右键且保持光标不动，会打开交互菜单。 */
    private void updateInteractHold(int mouseX, int mouseY) {
        if (ControlInteractMenu.stale()) {
            ControlInteractMenu.close();
        }
        if (!rotatePressed || ControlInteractMenu.isOpen() || rotateTravel > ROTATE_DRAG_THRESHOLD
                || net.minecraft.Util.getMillis() - rotatePressedAt < ControlInteractMenu.HOLD_MILLIS
                || ControlSelection.isEmpty()) {
            return;
        }
        if (ControlBuildingHover.building == null) {
            // 长按一个 NPC：问服务端它提供哪些交互（NPC 脚本的 interact 技能），回来了在这里开菜单
            int hovered = ControlHover.id();
            if (hovered >= 0 && Minecraft.getInstance().level != null
                    && Minecraft.getInstance().level.getEntity(hovered) instanceof GdynNpc) {
                npcMenuAt = new int[] {mouseX, mouseY};
                PacketDistributor.sendToServer(new com.gaodynasty.gdynworld.internal.script.ScriptNet.InteractionsRequest(hovered));
                rotatePressed = false;
            }
            return;
        }
        if (ControlInteractMenu.open(ControlBuildingHover.building, mouseX, mouseY, font, width, height)) {
            rotatePressed = false; // 释放不再提供默认指令
        }
    }

    /**
     * 状态栏，然后每个窗口回到前面。每个窗口绘制其框架、预览和自己的slots/items;然后清除深度缓冲，因此下一个窗口覆盖其后面的所有内容(物品和3D预览通过深度和显示”胜利”)。
     */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        var profiler = Minecraft.getInstance().getProfiler();   // 性能采样：F3+L 或 /debug 里看 lordera: 开头的分段
        profiler.push("lordera:building_tags");
        BuildingTags.draw(g, font, width, height, null);
        profiler.popPush("lordera:unit_tags");
        // 界面的 partialTick 其实是「距上一帧过了几刻」，插值要用世界渲染那个进度，标记才和实体对得上。
        UnitTags.draw(g, font, width, height, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true));
        UnitTags.drawQueueNumbers(g, font, width, height);
        profiler.pop();
        toolbar.renderBackground(g, partialTick);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.draw(g, font, width - 16, height - com.gaodynasty.gdynworld.internal.client.ui.UiToolbar.HEIGHT - 2, mouseX, mouseY);
        if (com.gaodynasty.gdynworld.internal.config.GdynClientConfig.showFps()) {
            // 左上角小号 FPS（用原版已经统计的帧率）和服务端一刻用时（平均 / 最近一秒最慢的一刻）
            g.pose().pushPose();
            g.pose().scale(0.75F, 0.75F, 1.0F);
            String fps = minecraft.getFps() + " FPS";
            g.drawString(font, fps, 3, 3, 0xFFB0FFB0, true);
            float avg = com.gaodynasty.gdynworld.internal.network.TickTimePayload.clientAverage;
            if (avg >= 0) {
                float worst = com.gaodynasty.gdynworld.internal.network.TickTimePayload.clientWorst;
                var load = com.gaodynasty.gdynworld.api.script.ServerLoad.level();
                int color = switch (load) {
                    case IDLE, NORMAL -> 0xFFB0FFB0;
                    case BUSY -> 0xFFFFD060;
                    case OVERLOADED -> 0xFFFF9050;
                    case CRITICAL -> 0xFFFF5050;
                };
                g.drawString(font, net.minecraft.network.chat.Component.translatable("hud.gdynworld.tick_time",
                        String.format("%.1f", avg), String.format("%.1f", worst), net.minecraft.network.chat.Component.translatable(load.key())), 3 + font.width(fps) + 8, 3, color, true);
            }
            g.pose().popPose();
        }
        if (unitPanel.window().isVisible()) {
            ControlGroups.render(g, font, unitPanel.window().contentX() - 2,
                    unitPanel.window().contentY() - com.gaodynasty.gdynworld.internal.client.ui.UiWindow.TITLE_HEIGHT - 1, mouseX, mouseY);
        }
        ControlWindow top = windowAt(mouseX, mouseY);
        for (ControlWindow w : windows) {
            // 只有在线索下最前面的窗口才会看到真正的鼠标 (没有通过窗户浮动).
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


    /** 绘制一个窗口的槽位 (物品，数值，突出) 作为窗口层的一部分。 */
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

    /** 原版自己的槽位通过没有画任何东西：每一个窗口就会画槽位 (见 {@link #drawSlots}). */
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
        // 在renderBackground中，每扇窗口都绘制所有东西。
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        // 每个窗口都画着标签。
    }

    /** 原版会在点到「界面外」时丢弃光标拿起的物品堆。这里的界面外指光标既不在窗口上，也不在状态栏上。 */
    @Override
    protected boolean hasClickedOutside(double mouseX, double mouseY, int guiLeft, int guiTop, int button) {
        return !overUi(mouseX, mouseY);
    }

    /** Pan /从原始鼠标移动中旋转，而它们的绑定在世界上的媒体之后举行。 */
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
                    // 点击时的小幅鼠标移动不应转动摄像机。
                    if (rotateTravel > ROTATE_DRAG_THRESHOLD) {
                        ControlCamera.rotate(dx, dy);
                    }
                }
            }
        }
        lastMouseX = x;
        lastMouseY = y;
    }

    // ---- 鼠标 ----

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (overlay != null) {
            overlay.mouseClicked(mouseX, mouseY, button);
            return true;
        }
        if (com.gaodynasty.gdynworld.internal.client.npc.NpcLibraryScreen.placing != null) {
            // NPC 复制库放出：左键点地面放（按住 Shift 接着放），右键取消
            if (button == 0) {
                Vec3 ground = ControlCommands.groundUnderCursor(mouseX, mouseY, width, height);
                if (ground != null) {
                    com.gaodynasty.gdynworld.internal.client.npc.NpcLibraryScreen.placeAt(ground);
                    ControlWorldMarkers.ping(ground);
                }
            }
            if (button != 0 || !hasShiftDown()) {
                com.gaodynasty.gdynworld.internal.client.npc.NpcLibraryScreen.placing = null;
            }
            return true;
        }
        shiftUsed = true; // Shift+点击 不算单按 Shift
        if (button == 0 && com.gaodynasty.gdynworld.api.script.client.ClientUi.click(font, width - 16,
                height - com.gaodynasty.gdynworld.internal.client.ui.UiToolbar.HEIGHT - 2, mouseX, mouseY)) {
            return true;   // 客户端脚本注册的按钮
        }
        if (button == 0 && com.gaodynasty.gdynworld.internal.client.ui.PanelDraw.click(mouseX, mouseY)) {
            return true;   // 脚本面板里的按钮
        }
        if (ControlModeKeys.matchesMouse(ControlModeKeys.TOGGLE, button)) {
            onClose();
            return true;
        }
        if (ControlInteractMenu.isOpen()) {
            ControlInteractMenu.click(mouseX, mouseY); // 选择一行，或关闭
            return true;
        }
        if (ControlManual.isOpen()) {
            ControlManual.click(mouseX, mouseY);
            return true;
        }
        if (ControlOp.paletteOpen()) {
            ControlOp.click(mouseX, mouseY);
            return true;
        }
        // 单位面板上方的编队栏。
        if (unitPanel.window().isVisible()) {
            int clicked = ControlGroups.click(unitPanel.window().contentX() - 2,
                    unitPanel.window().contentY() - com.gaodynasty.gdynworld.internal.client.ui.UiWindow.TITLE_HEIGHT - 1, mouseX, mouseY);
            if (clicked > 0) {
                if (clicked == 2) {
                    centerOnSelection();
                }
                return true;
            }
        }
        // 1. 窗户，最前面：点击者来到前面，得到了媒体。
        ControlWindow target = windowAt(mouseX, mouseY);
        if (target != null) {
            bringToFront(target);
            ContainerPanel panel = asContainer(target);
            if (panel != null && panel.window().isOpen() && panel.insideContent(mouseX, mouseY)) {
                if (panel.contentClicked(mouseX, mouseY, button)) {
                    return true; // 窗口的自控(e.g. 建构按钮),而不是槽位
                }
                containerInteraction = true;
                return super.mouseClicked(mouseX, mouseY, button); // 原版 槽位逻辑
            }
            pressedWindow = target;
            target.mouseClicked(mouseX, mouseY, button);
            return true;
        }
        // 2. 状态栏按钮。
        for (GuiEventListener child : children()) {
            if (child.mouseClicked(mouseX, mouseY, button)) {
                setFocused(child);
                return true;
            }
        }
        if (toolbar.contains(mouseX, mouseY)) {
            return true;
        }
        // 3. 抓住物品，点击世界：原版 放弃它。
        if (!menu.getCarried().isEmpty()) {
            containerInteraction = true;
            return super.mouseClicked(mouseX, mouseY, button);
        }
        // 4. 世界
        if (ControlModeKeys.matchesMouse(ControlModeKeys.SELECT, button)) {
            onSelectPressed(mouseX, mouseY);
        } else if (ControlModeKeys.matchesMouse(ControlModeKeys.ROTATE, button)) {
            onRotatePressed();
        } else if (ControlModeKeys.matchesMouse(ControlModeKeys.PAN, button) && ControlBuild.quickMode()) {
            ControlBuild.pick(ControlCommands.blockUnderCursor(mouseX, mouseY, width, height)); // 按住建造键并点中键，选取目标方块。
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
        if (overlay != null) {
            overlay.mouseDragged(mouseX, mouseY, button, dragX, dragY);
            return true;
        }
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
        if (overlay != null) {
            overlay.mouseReleased(mouseX, mouseY, button);
            return true;
        }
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
        if (overlay != null) {
            overlay.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
            return true;
        }
        shiftUsed = true; // Shift+滚轮（转建筑）不算单按 Shift
        if (ControlManual.scroll(mouseX, mouseY, scrollY)) {
            return true;
        }
        ControlWindow overWindow = windowAt(mouseX, mouseY);
        if (overWindow != null) {
            overWindow.mouseScrolled(mouseX, mouseY, scrollY); // 鼠标下面的窗口滚动，从来没有摄像机
            return true;
        }
        if (ControlBuild.placeMode() && hasShiftDown()) {
            ControlBuild.rotate(scrollY); // 转换+滚动旋转建筑物
        } else if (digMode() && !overUi(mouseX, mouseY)) {
            digExtra = net.minecraft.util.Mth.clamp(digExtra + (scrollY > 0 ? 1 : -1), -MAX_DIG_EXTRA, MAX_DIG_EXTRA); // 破坏+滚动：层
        } else if (ControlBuild.quickMode() && !overUi(mouseX, mouseY)) {
            ControlBuild.scroll(scrollY); // 构建+滚动：墙高度
        } else {
            ControlCamera.zoom(scrollY);
        }
        return true;
    }

    // ---- 键盘 ----

    /** 按下 Shift 的时间；按住期间按了别的键或点了鼠标就不算「单按」。 */
    private long shiftPressedAt = -1;
    /** 插队首键按下的时间（判断单按还是按住）。 */
    private long frontPressedAt;
    private boolean shiftUsed;

    /** 多步模式开关键（默认左 Shift，可改键）。 */
    private static boolean isShift(int keyCode) {
        return ControlModeKeys.MULTI_STEP.getKey().getValue() == keyCode;
    }

    private final java.util.Set<Integer> heldShortcuts = new java.util.HashSet<>();

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (overlay != null) {
            overlay.keyPressed(keyCode, scanCode, modifiers);   // Esc 关子界面（不关控制界面）
            return true;
        }
        if ((keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) && SelectionSession.confirmNode()) {
            return true; // 选择树：数量够了，提前确认这个节点
        }
        if (isShift(keyCode)) {
            if (shiftPressedAt < 0) {
                shiftPressedAt = Util.getMillis();
                shiftUsed = false;
            }
        } else {
            shiftUsed = true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && ControlCommands.multiStep) {
            ControlCommands.multiStep = false; // Esc 先关掉多步模式
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && (ControlBuild.armed || ControlBuild.busy())) {
            ControlBuild.cancel();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && ControlTargeting.armed()) {
            ControlTargeting.cancel();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && ControlAttack.armed) {
            ControlAttack.armed = false;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && moveArmed) {
            moveArmed = false; // 公司首先取消了悬而未决的订单
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && menu instanceof ControlMenu) {
            returnToMap(); // Esc首先关闭单元视图
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.TOGGLE, keyCode, scanCode)) {
            onClose();
            return true;
        }
        // 物品栏按 原版自己的物品栏密钥绑定。
        if (Minecraft.getInstance().options.keyInventory.matches(keyCode, scanCode)) {
            toggleWindow(playerPanel);
            return true;
        }
        // 说明书（所有键位）。
        if (ControlModeKeys.matchesKey(ControlModeKeys.HELP, keyCode, scanCode)) {
            ControlManual.toggle();
            return true;
        }
        if (ControlManual.isOpen() && keyCode == GLFW.GLFW_KEY_ESCAPE) {
            ControlManual.close();
            return true;
        }
        // OP 组合键：按住 OP 键（默认 Q）时，字母键全是 OP 操作，不会触发普通命令。
        if (ControlModeKeys.isHeld(ControlModeKeys.OP_MODIFIER) && !ControlModeKeys.sameKey(ControlModeKeys.OP_MODIFIER, keyCode, scanCode)) {
            double[] mouse = guiMouse();
            ControlOp.key(keyCode, scanCode, ControlCommands.groundUnderCursor(mouse[0], mouse[1], width, height),
                    (int) mouse[0], (int) mouse[1]);
            return true;
        }
        if (ControlOp.paletteOpen() && keyCode == GLFW.GLFW_KEY_ESCAPE) {
            ControlOp.closePalette();
            return true;
        }
        if (heldShortcuts.contains(keyCode)) {
            return true;
        }
        int chord = modifiers & (GLFW.GLFW_MOD_SHIFT | GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT | GLFW.GLFW_MOD_SUPER);
        var shortcut = com.gaodynasty.gdynworld.api.script.client.ClientInputs.shortcut(keyCode, chord);
        if (shortcut != null && !ControlSelection.isEmpty()) {
            heldShortcuts.add(keyCode);
            if (!shortcut.cursorBlock()) {
                ControlCommands.useBinding(shortcut.binding());
                return true;
            }
            double[] mouse = guiMouse();
            if (!overUi(mouse[0], mouse[1])) {
                BlockPos block = ControlCommands.blockUnderCursor(mouse[0], mouse[1], width, height);
                if (block == null) {
                    ControlToasts.local("fail.gdynworld.need_point");
                } else {
                    ControlCommands.useBinding(shortcut.binding(), Vec3.atCenterOf(block));
                }
            }
            return true;
        }
        // 技能栏：直接按技能键（默认 Z X C V T G）。
        for (int i = 0; i < ControlModeKeys.SKILLS.length; i++) {
            if (ControlModeKeys.matchesKey(ControlModeKeys.SKILLS[i], keyCode, scanCode)
                    && (!ControlSelection.isEmpty() || ControlSelection.hasBuildings()) && unitPanel.castSlot(i)) {
                return true;
            }
        }
        // 巡逻：点一个点；按住 Shift / 多步模式时把现在的路线变成一圈。
        if (!ControlSelection.isEmpty() && ControlModeKeys.matchesKey(ControlModeKeys.PATROL, keyCode, scanCode)) {
            if (ControlCommands.queued()) {
                ControlCommands.patrolLoop();
            } else {
                ControlTargeting.armPatrol();
                moveArmed = false;
                ControlAttack.armed = false;
            }
            return true;
        }
        if (!ControlSelection.isEmpty() && ControlModeKeys.matchesKey(ControlModeKeys.UNQUEUE, keyCode, scanCode)) {
            ControlCommands.unqueue();
            return true;
        }
        if (!ControlSelection.isEmpty() && ControlModeKeys.matchesKey(ControlModeKeys.SKIP_STEP, keyCode, scanCode)) {
            ControlCommands.skipStep();
            return true;
        }
        if (ControlTargeting.armed() && (ControlModeKeys.matchesKey(ControlModeKeys.MODE_PREV, keyCode, scanCode)
                || ControlModeKeys.matchesKey(ControlModeKeys.MODE_NEXT, keyCode, scanCode))) {
            if (ControlTargeting.cycleMode(ControlModeKeys.matchesKey(ControlModeKeys.MODE_NEXT, keyCode, scanCode) ? 1 : -1)) {
                return true;
            }
        }
        if (!ControlSelection.isEmpty() && ControlModeKeys.matchesKey(ControlModeKeys.ATTACK, keyCode, scanCode)) {
            ControlAttack.toggle();
            moveArmed = false;
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.QUEUE_FRONT, keyCode, scanCode)) {
            // 和 Shift 一样：按着的时候生效（松手就不算）；很快松开、中间没发命令就是单按，切换开关
            if (!ControlCommands.frontHeld) {
                ControlCommands.frontHeld = true;
                ControlCommands.frontUsed = false;
                frontPressedAt = Util.getMillis();
            }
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
        if (ControlModeKeys.matchesKey(ControlModeKeys.BUILDING_FIRST, keyCode, scanCode)) {
            ControlPick.toggle();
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
        // 控制组在一个盘点槽中，数字键保持其原版含义(hotbar switch)。
        if (hoveredSlot == null) {
            for (int i = 0; i < ControlModeKeys.GROUPS.length; i++) {
                KeyMapping group = ControlModeKeys.GROUPS[i];
                if (hasControlDown() && ControlModeKeys.sameKey(group, keyCode, scanCode)) {
                    ControlGroups.assign(i);
                    return true;
                }
                if (hasShiftDown() && ControlModeKeys.sameKey(group, keyCode, scanCode)) {
                    ControlGroups.add(i); // Shift+数字：加进这一队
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
        // 原版集装箱键(hotbar switch / 滴在悬空槽，Esc)。
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        heldShortcuts.remove(keyCode);
        if (overlay != null) {
            overlay.keyReleased(keyCode, scanCode, modifiers);
            return true;
        }
        if (ControlModeKeys.matchesKey(ControlModeKeys.QUEUE_FRONT, keyCode, scanCode) && ControlCommands.frontHeld) {
            if (!ControlCommands.frontUsed && Util.getMillis() - frontPressedAt < 300) {
                ControlCommands.frontArmed = !ControlCommands.frontArmed;   // 单按：切换开关
            }
            ControlCommands.frontHeld = false;
        }
        if (isShift(keyCode) && shiftPressedAt >= 0) {
            // 单按一下（没和别的键、鼠标一起用，且很快松开）：切换多步模式。按住用法不变。
            if (!shiftUsed && Util.getMillis() - shiftPressedAt < 300) {
                ControlCommands.multiStep = !ControlCommands.multiStep;
            }
            shiftPressedAt = -1;
        }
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

    // ---- 订单 ----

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
            // 单击和拖框是同一个挖掘入口（两个方块坐标，单击时相同）；Shift / 多步模式时排进队列。
            BlockPos block = ControlCommands.blockUnderCursor(x, y, width, height);
            long now = Util.getMillis();
            lastDigClick = block;
            lastDigClickAt = now;
            digStart = block;
            return;
        }
        if (ControlTargeting.armed()) {
            // 瞄准中：这一下只用来选目标，不会选中、打开任何东西。
            BlockPos block = ControlCommands.blockUnderCursor(x, y, width, height);
            var building = ControlTargeting.acceptsBuilding() ? ControlPick.building(x, y, width, height, block) : null;
            Vec3 point = SelectionSession.picksBlock() ? (block == null ? null : Vec3.atCenterOf(block))
                    : ControlCommands.groundUnderCursor(x, y, width, height);
            ControlTargeting.confirm(anyLivingAt(x, y), building, point);
            return;
        }
        if (ControlAttack.armed) {
            // 点中单位直接提交它，点地面提交落点给攻击脚本选敌。
            ControlAttack.armed = false;
            Entity target = targetAt(x, y, true);
            if (target != null) {
                ControlCommands.attack(target);
            } else {
                Vec3 ground = ControlCommands.groundUnderCursor(x, y, width, height);
                if (ground != null) {
                    ControlCommands.attackAt(ground);
                }
            }
            return;
        }
        if (moveArmed) {
            // 选位置：建筑完全不管，点到哪（屋顶、墙边）就走到哪。
            orderMoveAt(x, y);
            if (!ControlCommands.queued()) {
                moveArmed = false; // 多步模式 / 按住 Shift：接着点下一个点
            }
        } else {
            beginBox(x, y);
        }
    }

    /**
     * 攻击目标的标记下面的活物：敌人，或者 (强迫) 不是选定的单元之一的任何活物。
     */
    @Nullable
    private Entity targetAt(double x, double y, boolean forced) {
        return entityAt(x, y, e -> e instanceof net.minecraft.world.entity.LivingEntity living && living.isAlive()
                && !(e instanceof net.minecraft.world.entity.player.Player) && !ControlSelection.isSelected(e)
                && (forced || com.gaodynasty.gdynworld.internal.npc.ai.Fight.isHostileKind(e)
                        || e instanceof GdynNpc other && UnitTags.isEnemyNpc(other)));
    }

    private void onRotatePressed() {
        rotatePressed = true;
        rotateTravel = 0.0;
        rotatePressedAt = net.minecraft.Util.getMillis();
    }

    /**
     * 右键点击而不拖动，如RTS游戏：在一个挖掘站点上=加入(destroy + 右键点击=取消);其他任何地方=去。
     */
    private void onRotateReleased(double x, double y) {
        rotatePressed = false;
        if (rotateTravel > ROTATE_DRAG_THRESHOLD || overUi(x, y)) {
            return;
        }
        moveArmed = false;
        if (ControlBuild.placeMode() || ControlBuild.armed) {
            ControlBuild.cancel(); // 右键取消未完成的投资
            return;
        }
        if (ControlTargeting.armed()) {
            ControlTargeting.cancel(); // 右键取消瞄准（什么都不扣）
            return;
        }
        if (ControlAttack.armed) {
            ControlAttack.armed = false; // 右键取消正在进行的攻击指令
            return;
        }
        if (ControlSelection.hasMobs()) {   // 选的是原版生物：右键活物打它，右键地面走过去
            Entity target = targetAt(x, y, true);
            if (target != null) {
                ControlCommands.mobOrder(com.gaodynasty.gdynworld.internal.mob.MobOrderPayload.Kind.ATTACK, Vec3.ZERO, target.getId());
            } else {
                Vec3 ground = ControlCommands.groundUnderCursor(x, y, width, height);
                if (ground != null) {
                    ControlCommands.mobOrder(com.gaodynasty.gdynworld.internal.mob.MobOrderPayload.Kind.MOVE, ground, -1);
                }
            }
            return;
        }
        // 右键敌人会攻击它，Ctrl + 右键任意单位会强制攻击。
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
            // 网站类型的修改器+右键取消它 (Ctrl:挖掘网站，Alt:构建网站).
            KeyMapping cancelKey = site.kind() == WorkSite.Kind.DIG ? ControlModeKeys.DESTROY_MODIFIER : ControlModeKeys.BUILD_MODIFIER;
            if (ControlModeKeys.isHeld(cancelKey)) {
                ControlCommands.cancelSite(site.id());
            } else {
                ControlCommands.joinSite(site.id());
            }
            return;
        }
        // 按右键按一下建筑物：未完成或损坏 → 选择建造/修复它。
        // 一个工作家 →选择移动 (Alt +右键修复一个工作家).
        // Ctrl + 右键点击 = 将其取下(关于先前显示的colour/label,参见ControlBuildingHover)。
        var building = ControlPick.building(x, y, width, height, block);
        if (building != null && !ControlSelection.isEmpty()) {
            switch (ControlBuildingHover.decide(building)) {
                case DEMOLISH -> ControlCommands.buildingAction(
                        com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action.DEMOLISH, building.id(), 0);
                case REPAIR -> ControlCommands.workOnBuilding(building.id());
                case INTERACT -> {
                    var info = ControlBuildingHover.defaultInteraction(building);
                    if (info != null) {
                        ControlCommands.interact(building.id(), info.id());
                    }
                }
                case BLOCKED -> {
                    var info = ControlBuildingHover.defaultInteraction(building);
                    if (info != null && !info.reason().isEmpty()) {
                        ControlToasts.local(info.reason());   // 默认交互现在用不了（比如住满了）：说原因
                    }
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
                ControlCommands.clearMove(ground); // Ctrl + 右键点击：去那里，挖掘/ 连接通过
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
     * 材料面板 (左下):有携带/需要的物品图标，赤色短缺。显示在建筑物安装时 (所选单位携带的东西) 和指向建筑物或未完成建筑物 (建筑者携带的东西).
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

    /** 在线路标的下面的建筑 (只有当线路标在世界上并且没有其他手势运行时). */
    private void updateBuildingHover(int mouseX, int mouseY) {
        if (overUi(mouseX, mouseY) || ControlBuild.placeMode() || ControlBuild.quickMode() || digMode() || boxActive && isDragBox()
                || ControlHover.id() >= 0) {
            ControlBuildingHover.clear();
            return;
        }
        BlockPos block = ControlCommands.blockUnderCursor(mouseX, mouseY, width, height);
        if (block != null && ClientWorkSites.siteAt(block) != null) {
            ControlBuildingHover.clear(); // 一个 工地的自己的 join/cancel 按下
            return;
        }
        var view = ControlPick.building(mouseX, mouseY, width, height, block);
        // 瞄准中：指着建筑只说「对它放 / 往那走」，绝不显示建筑自己的交互；这个瞄准不收建筑就当没指着建筑。
        ControlBuildingHover.aimLabel = null;
        // 选位置的瞄准（移动、攻击、巡逻、选点技能）：建筑完全不管，不高亮、不提示、点了也只当地面。
        if (moveArmed || ControlAttack.armed || ControlTargeting.armed() && !ControlTargeting.acceptsBuilding()) {
            ControlBuildingHover.clear();
            return;
        }
        if (view != null && ControlTargeting.armed()) {
            ControlBuildingHover.aimLabel = ControlTargeting.buildingLabel(view);
            ControlBuildingHover.aimColor = ControlTargeting.color;
        }
        ControlBuildingHover.update(view);
    }

    /** 这一帧指着的住户（建筑窗口画的时候设置），没有就是 null。 */
    @Nullable
    private String hoveredResident;

    /** 鼠标在单位上停一会儿：光标旁显示它的信息（建筑窗口的住户由窗口自己画）。 */
    private void renderUnitTooltip(GuiGraphics g, int mouseX, int mouseY) {
        if (hoveredResident != null) {
            hoveredResident = null; // 下一帧窗口会再设
            return;
        }
        int id = ControlHover.id();
        var level = Minecraft.getInstance().level;
        Entity e = id >= 0 && level != null ? level.getEntity(id) : null;
        if (e == null || ControlInteractMenu.isOpen() || ControlTargeting.armed()) {
            UnitTooltip.hover("");
            return;
        }
        if (UnitTooltip.hover("e" + id)) {
            if (e instanceof GdynNpc npc) {
                UnitTooltip.npc(g, font, npc, mouseX, mouseY, width, height);
            } else if (e instanceof net.minecraft.world.entity.player.Player p) {
                UnitTooltip.player(g, font, p, mouseX, mouseY, width, height);
            }
        }
    }

    /** 方框外围一圈进度（从左上角顺时针），2 像素粗。 */
    private static void ringAround(GuiGraphics g, int x, int y, int w, int h, float fraction, int color) {
        int perimeter = 2 * (w + h);
        int remaining = Math.round(perimeter * net.minecraft.util.Mth.clamp(fraction, 0.0F, 1.0F));
        int top = Math.min(remaining, w);
        g.fill(x, y - 1, x + top, y + 1, color);
        remaining -= top;
        int right = Math.min(remaining, h);
        g.fill(x + w - 1, y, x + w + 1, y + right, color);
        remaining -= right;
        int bottom = Math.min(remaining, w);
        g.fill(x + w - bottom, y + h - 1, x + w, y + h + 1, color);
        remaining -= bottom;
        int left = Math.min(remaining, h);
        g.fill(x - 1, y + h - left, x + 1, y + h, color);
    }

    /** 瞄准中，光标旁一直写着在瞄什么（指着建筑时由建筑提示代替）。 */
    private void renderAimHint(GuiGraphics g, int mouseX, int mouseY, boolean withText) {
        int c = ControlTargeting.color;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        // 准星来自效果库（技能自己选的，或者脚本自己定义的）；找不到就用默认的角括号。
        var def = com.gaodynasty.gdynworld.internal.fx.FxLibrary.get(ControlTargeting.reticle);
        if (def == null) {
            def = com.gaodynasty.gdynworld.internal.fx.FxLibrary.get(com.gaodynasty.gdynworld.api.script.Fx.RETICLE_BRACKETS);
        }
        com.gaodynasty.gdynworld.internal.client.fx.FxRenderer.drawScreen(g, def, mouseX, mouseY, c, Util.getMillis() - ControlTargeting.aimStart);
        int y = mouseY + 12;
        if (withText) {
            Component text = ControlTargeting.hint();
            int w = font.width(text) + 8;
            int x = mouseX + 12;
            UiDraw.raised(g, x, y, w, 13, UiTheme.BODY, 1.0F);
            g.fill(x + 1, y + 1, x + 3, y + 12, c);
            g.drawString(font, text, x + 5, y + 3, UiTheme.TEXT, false);
            y += 14;
        }
        // 有几种模式时：◀ 当前模式 ▶（←/→ 切换）。
        if (ControlTargeting.modes.size() > 1 && ControlTargeting.mode == ControlTargeting.Mode.SKILL) {
            Component m = Component.translatable("gui." + GdynWorld.MOD_ID + ".aim.mode", ControlTargeting.modeName());
            int w = font.width(m) + 8;
            int x = mouseX + 12;
            UiDraw.raised(g, x, y, w, 13, UiTheme.BODY, 1.0F);
            g.drawString(font, m, x + 4, y + 3, c, false);
        }
        g.pose().popPose();
    }

    /** 上一次挖掘点击的方块和时间（双击挖矿脉用）。 */
    @Nullable
    private BlockPos lastDigClick;
    private long lastDigClickAt;


    /** 光标下任何活着的单位（瞄准单位技能用：敌我都行）。 */
    @Nullable
    private Entity anyLivingAt(double x, double y) {
        return entityAt(x, y, e -> e instanceof net.minecraft.world.entity.LivingEntity living && living.isAlive()
                && !(e instanceof net.minecraft.world.entity.player.Player p && p.isSpectator()));
    }

    /** 右键点击悬浮的建筑物会怎样，光标旁边。 */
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

    /** 建构时提示工具栏上方的线条：高度，材料，或正在放置的建筑物。 */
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

    /** 销毁所持有的修改器( 默认 Ctrl) 或挖掘按钮。 */
    private boolean digMode() {
        // 只有客户端脚本给「破坏修饰键 + 框选」绑了技能（core:BasicCommands 绑的是挖掘）才有这个输入
        return ControlCommands.bound(com.gaodynasty.gdynworld.api.script.client.ClientInputs.Gesture.DESTROY_BOX)
                && !ControlSelection.isEmpty() && !ControlBuild.placeMode()
                && (digArmed || ControlModeKeys.isHeld(ControlModeKeys.DESTROY_MODIFIER));
    }

    /** 破坏+点击=那个方块。破坏+拖拉=两个块之间的框。 */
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

    /** 向世界标记提供光标所指方块、拖拽框选、矿脉预览和光标所在的工地。 */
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
        } else if (digMode()) {
            // 单个方块已经显示出它会挖掘的柱子。
            ControlDigMarks.hovered = digExtra == 0 ? block : null;
            ControlDigMarks.dragging = digExtra != 0 && block != null ? withExtra(BoundingBox.fromCorners(block, block)) : null;
        } else {
            ControlDigMarks.hovered = null;
            ControlDigMarks.dragging = null;
        }
    }

    /** 记住一个控制组。再次快速按同一组，也将摄像机移动到那里。 */
    private void recallGroup(int group) {
        long now = Util.getMillis();
        boolean doubleTap = group == lastGroup && now - lastGroupMillis < DOUBLE_PRESS_MILLIS;
        lastGroup = group;
        lastGroupMillis = now;
        if (ControlGroups.recall(group) && doubleTap) {
            centerOnSelection();
        }
    }

    private void centerOnSelection() {
        Vec3 center = ControlSelection.center();
        if (center != null) {
            ControlCamera.focusOn(center);
        }
    }

    /** 在屏幕上，每一个中心的NPC都会被选中。 */
    private void selectAllOnScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        if (!hasShiftDown()) {
            ControlSelection.clear();
        }
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof GdynNpc) || !isSelectable(entity)) {
                continue; // 双击选同屏的：只选 NPC
            }
            double[] screen = ViewProjector.toScreen(entity.getBoundingBox().getCenter(), width, height);
            if (screen != null && screen[0] >= 0 && screen[0] < width && screen[1] >= 0 && screen[1] < height
                    && !toolbar.contains(screen[0], screen[1])) {
                ControlSelection.add(entity);
            }
        }
    }

    // ---- 飞行和选择 ----

    /** 突出显示光标指向的 NPC。单位窗口中描边其头像，世界中则描边实体。 */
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

    /** 选择屏幕上的标签。 */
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
                // 双击单元：在屏幕上选择所有这些单元。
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
                // 单击一个建筑物就会选择它 (像一个单位。Shift添加，双键 = 屏幕上的所有类型).
                BlockPos block = ControlCommands.blockUnderCursor(x, y, width, height);
                var building = ControlPick.building(x, y, width, height, block);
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
                    // 区块视图：在开放地点点击时，选择该 区块。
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
        // 框里有 NPC 就只选 NPC，没有再选玩家，再没有选原版生物（几类互斥）。
        List<Entity> npcs = new ArrayList<>(), players = new ArrayList<>(), mobs = new ArrayList<>();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!isSelectable(entity)) {
                continue;
            }
            double[] screen = ViewProjector.toScreen(entity.getBoundingBox().getCenter(), width, height);
            if (screen != null && screen[0] >= x0 && screen[0] <= x1 && screen[1] >= y0 && screen[1] <= y1) {
                (entity instanceof GdynNpc ? npcs : entity instanceof net.minecraft.world.entity.player.Player ? players : mobs).add(entity);
            }
        }
        (!npcs.isEmpty() ? npcs : !players.isEmpty() ? players : mobs).forEach(ControlSelection::add);
    }

    /** 在线索下可选择的 NPC,不隐藏在方块后面，或 null. */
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
            if (entity.isMultipartEntity()) {   // 多体节（NPC、末影龙……）：点中任何一节都算本体
                for (var part : entity.getParts()) {
                    Optional<Vec3> ph = part.getBoundingBox().inflate(0.1).clip(start, end);
                    if (ph.isPresent()) {
                        double sq = ph.get().distanceToSqr(start);
                        if (sq < bestSq) {
                            bestSq = sq;
                            best = entity;
                        }
                    }
                }
            }
        }
        return best;
    }

    /** 能选中的：NPC、玩家（旁观者除外），设置里开了「框选原版生物」时还有原版和模组的 Mob。能不能下令由服务端判断。 */
    private static boolean isSelectable(Entity entity) {
        return entity instanceof GdynNpc npc && npc.isAlive()
                || entity instanceof net.minecraft.world.entity.player.Player p && p.isAlive() && !p.isSpectator()
                || entity instanceof net.minecraft.world.entity.Mob m && m.isAlive()
                        && com.gaodynasty.gdynworld.internal.config.GdynClientConfig.selectMobs();
    }

    // ---- 容器窗户 ----

    /**
     * 一个工具窗口显示一个容器部分 (槽位 [开始，结束)).它绘制了框架，槽位井，预览和标签。槽位本身由{@link #layoutSlots}和drawn/handled由原版容器代码放置。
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

        /** 处理在内容区点击非槽位位置的操作。已处理时返回 true。 */
        boolean contentClicked(double mouseX, double mouseY, int button) {
            return false;
        }

        protected void slotWells(GuiGraphics g, int left, int top) {
            for (int i = start; i < end; i++) {
                if (slotShown(i)) {
                    UiDraw.sunken(g, left + baseX[i] - 1, top + baseY[i] - scrollPixels() - 1, 18, 18, 1.0F);
                }
            }
        }

        /** 区块 {@code i}是否可见 (滚动面板隐藏其余部分). */
        boolean slotShown(int i) {
            return true;
        }

        /** 槽多远滚动，以像素为单位。 */
        int scrollPixels() {
            return 0;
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

    /** 玩家自己的物品栏 (装甲，主物品栏，热杆，自动。加上2x2在地图上制作). */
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
     * 建筑物的详细窗口：名称、状态( 建筑/ 工作/ 损坏)、 完整性、 居民( 单击一个面让它出来。按钮让所有人出去) 和建筑仓储( 真正的槽位。可在任何可以到达的地方使用，或用于行动的地方)。
     */
    private final class BuildingPanel extends ContainerPanel {
        final java.util.UUID building;
        private final ControlMenu.Section section;
        private final List<int[]> residentHits = new ArrayList<>();
        private int[] evictAllHit = new int[4];
        /** 存储行被滚过 (鼠标轮在窗口上). */
        private int scrollRows;

        private int storageRows() {
            return (section.backpackSize() + 8) / 9;
        }

        private int maxScroll() {
            return Math.max(0, storageRows() - ControlMenu.STORAGE_VISIBLE_ROWS);
        }

        @Override
        boolean slotShown(int i) {
            int row = (i - start) / 9;
            return row >= scrollRows && row < scrollRows + ControlMenu.STORAGE_VISIBLE_ROWS;
        }

        @Override
        int scrollPixels() {
            return scrollRows * 18;
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
            scrollRows = net.minecraft.util.Mth.clamp(scrollRows - (int) Math.signum(amount), 0, maxScroll());
            return true;
        }

        /** 槽右边的薄条：可见的行在整个仓库中。 */
        private void scrollBar(GuiGraphics g, int left, int top) {
            int rows = storageRows();
            if (rows <= ControlMenu.STORAGE_VISIBLE_ROWS) {
                return;
            }
            int x = left + 170, y = top + ControlMenu.STORAGE_Y - 1, h = ControlMenu.STORAGE_VISIBLE_ROWS * 18;
            UiDraw.sunken(g, x, y, 4, h, UiTheme.WELL_DARK, 1.0F);
            int thumb = Math.max(8, h * ControlMenu.STORAGE_VISIBLE_ROWS / rows);
            int ty = y + (h - thumb) * scrollRows / Math.max(1, maxScroll());
            g.fill(x + 1, ty, x + 3, ty + thumb, UiTheme.BUTTON_LIGHT);
        }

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
            // 状态 + 完整性条。
            boolean working = view.activated()
                    && view.completeness() >= com.gaodynasty.gdynworld.internal.building.BuildingInstance.FUNCTIONAL_THRESHOLD;
            String stateKey = view.demolishing() ? "building.state.demolishing"
                    : !view.activated() ? "building.state.constructing" : working ? "building.state.working" : "building.state.damaged";
            int stateColor = view.demolishing() ? 0xFFFF6A5F : !view.activated() ? 0xFFFFB347 : working ? 0xFF8BE08B : 0xFFFF6A5F;
            // 头部（状态、完整度、在做的配方）由脚本面板 lordera:building_detail 排版（数据向服务端要）
            g.enableScissor(left + 8, top + 4, left + 168, top + 27);
            com.gaodynasty.gdynworld.internal.client.ui.PanelDraw.draw(g, font, "lordera:building_detail",
                    com.gaodynasty.gdynworld.api.script.ViewTarget.of(building), left + 8, top + 6, 160, mouseX, mouseY);
            g.disableScissor();

            // 居民。
            int housing = type != null ? type.housing() : 0;
            int ry = top + 30;
            if (housing > 0) {
                g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".building.residents", view.residents(), housing),
                        left + 8, ry, UiTheme.TEXT_SUBTLE, false);
                var extra = com.gaodynasty.gdynworld.internal.script.ScriptNet.clientBuildings().get(building);
                for (int i = 0; i < housing; i++) {
                    int fx = left + 8 + i * 20, fy = ry + 11;
                    UiDraw.sunken(g, fx - 1, fy - 1, 18, 18, UiTheme.WELL_DARK, 1.0F);
                    if (i < view.residents()) {
                        net.minecraft.client.gui.components.PlayerFaceRenderer.draw(g,
                                net.minecraft.client.resources.DefaultPlayerSkin.getDefaultTexture(), fx, fy, 16);
                        // 建筑脚本给这个住户的进度环（比如升级进度）。
                        if (extra != null) {
                            for (var ring : extra.rings()) {
                                if (ring.index() == i) {
                                    ringAround(g, fx - 1, fy - 1, 18, 18, ring.progress(), ring.color());
                                }
                            }
                        }
                        if (mouseX >= fx && mouseX < fx + 16 && mouseY >= fy && mouseY < fy + 16) {
                            g.fill(fx, fy, fx + 16, fy + 16, 0x50FFFFFF);
                            hoveredResident = building + "#" + i;
                            if (UnitTooltip.hover("r" + hoveredResident) && i < view.residentInfo().size()) {
                                UnitTooltip.resident(g, font, view.residentInfo().get(i), mouseX, mouseY,
                                        ControlModeScreen.this.width, ControlModeScreen.this.height);
                            } else {
                                g.renderTooltip(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".building.evict"), mouseX, mouseY);
                            }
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

            // 存储。
            int labelY = top + ControlMenu.STORAGE_Y - 10;
            if (section.backpackSize() > 0) {
                scrollRows = Math.min(scrollRows, maxScroll());
                Component label = storageRows() > ControlMenu.STORAGE_VISIBLE_ROWS
                        ? Component.translatable("gui." + GdynWorld.MOD_ID + ".building.storage_scroll", section.backpackSize())
                        : Component.translatable("gui." + GdynWorld.MOD_ID + ".building.storage");
                g.drawString(font, label, left + 8, labelY, UiTheme.TEXT_SUBTLE, false);
                slotWells(g, left, top);
                scrollBar(g, left, top);
            } else {
                boolean hasContainers = com.gaodynasty.gdynworld.internal.building.ClientBuildings.blueprint(view.typeId()).stream()
                        .anyMatch(c -> c.state().hasBlockEntity());
                String key = !hasContainers ? "no_storage"
                        : !working || view.demolishing() ? "storage_locked" : "storage_far";
                g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".building." + key), left + 8, labelY + 6, UiTheme.TEXT_SUBTLE, false);
            }
            if (view.completeness() < 0.9999F) {
                drawMissing(g, view, mouseX, mouseY);
            }
        }

        /** 缓存蓝图中缺少的方块，每秒更新两次。按物品记录缺少数量和位置被其他方块占用的数量。 */
        private java.util.Map<net.minecraft.world.item.Item, int[]> missing = java.util.Map.of();
        private long missingAt = -1;

        /** 窗口左侧侧面板：建筑物仍然缺少的东西， */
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
            if ((button == 0 || button == 1) && window.isOpen()) {
                for (int[] hit : residentHits) {
                    if (mouseX >= hit[0] && mouseX < hit[0] + 16 && mouseY >= hit[1] && mouseY < hit[1] + 16) {
                        ControlCommands.leave(building, hit[2], button == 1);   // 右键：换职位
                        return true;
                    }
                }
            }
            if (button == 0 && window.isOpen()) {
                if (evictAllHit[2] > 0 && mouseX >= evictAllHit[0] && mouseX < evictAllHit[0] + evictAllHit[2]
                        && mouseY >= evictAllHit[1] && mouseY < evictAllHit[1] + evictAllHit[3]) {
                    ControlCommands.leave(building, -1);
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
                closeBuildingView(building); // 用 × 关闭
            }
            return used;
        }
    }

    /** 一个NPC的详细视图：设备，直播预览，统计，背包。可以同时打开几个。 */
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
                // 预览旁边的统计数据 (玩家物品栏的制作网格).
                int sx = left + 98, sw = 176 - 98 - 8;
                // 右边的详情由脚本面板 lordera:npc_detail 排版（数据向服务端要）
                g.enableScissor(sx, top + 8, sx + sw, top + 78);
                com.gaodynasty.gdynworld.internal.client.ui.PanelDraw.draw(g, font, "lordera:npc_detail",
                        com.gaodynasty.gdynworld.api.script.ViewTarget.of(npc), sx, top + 8, sw, mouseX, mouseY);
                g.disableScissor();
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
                closeView(npcId); // 用 × 关闭
            }
            return used;
        }
    }
}
