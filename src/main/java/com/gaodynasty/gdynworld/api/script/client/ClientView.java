package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.client.control.ControlBuild;
import com.gaodynasty.gdynworld.internal.client.control.ControlCamera;
import com.gaodynasty.gdynworld.internal.client.control.ControlDigMarks;
import com.gaodynasty.gdynworld.internal.client.control.GhostBlocks;
import com.gaodynasty.gdynworld.internal.npc.task.BuildOrder;
import com.gaodynasty.gdynworld.internal.npc.task.ClientWorkSites;
import com.gaodynasty.gdynworld.internal.npc.task.DigOrder;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSite;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 客户端脚本能读的东西：服务端同步来的工地和建筑、控制模式的输入状态（客户端当前的两个方块坐标、光标下的工地……）。只读。
 */
public final class ClientView {
    private ClientView() {}

    /** 在控制模式（RTS 视角）里。 */
    public static boolean controlling() {
        return ControlCamera.isActive();
    }

    // ---- 同步来的工地（共享任务） ----

    /** 一个工地：任务 ID、种类（{@code lordera:dig} / {@code lordera:build}）、还剩的方块、属于哪座建筑。 */
    public record Site(UUID id, String kind, List<BlockPos> blocks, Optional<UUID> building) {}

    public static List<Site> sites() {
        List<Site> out = new ArrayList<>();
        for (var s : ClientWorkSites.sites()) {
            out.add(new Site(s.id(), s.kind() == WorkSite.Kind.DIG ? DigOrder.KIND : BuildOrder.KIND, s.blocks(), s.building()));
        }
        return out;
    }

    /** 光标下的工地。 */
    @Nullable
    public static UUID hoveredSite() {
        return ControlDigMarks.hoveredSite();
    }

    /** 一堆方块的外框。 */
    public static AABB bounds(List<BlockPos> blocks) {
        return BoundingBox.encapsulatingPositions(blocks).map(AABB::of).orElse(new AABB(BlockPos.ZERO));
    }

    // ---- 挖掘输入（客户端当前的两个方块坐标） ----

    /** 正在拖的挖掘框（单击时是一格）。 */
    @Nullable
    public static BoundingBox digDrag() {
        return ControlDigMarks.dragging();
    }

    /** 挖掘模式下光标下的方块。 */
    @Nullable
    public static BlockPos digHover() {
        return ControlDigMarks.hovered();
    }

    // ---- 命令输入 ----

    /** 生效中的命令修饰槽（0 起；短按过的和长按着的）。 */
    public static java.util.Set<Integer> activeModifierSlots() {
        return com.gaodynasty.gdynworld.internal.client.control.CommandModifiers.activeSlots();
    }

    /** 多步模式开着没有。 */
    public static boolean multiStep() {
        return com.gaodynasty.gdynworld.internal.client.control.ControlCommands.multiStepOn();
    }

    /** 下一个命令排到队尾：按着 Shift，或者多步模式开着。 */
    public static boolean queueing() {
        return com.gaodynasty.gdynworld.internal.client.control.ControlCommands.queued();
    }

    /** 插队首生效没有：单按 F 切换开关，按住 F 时一直生效直到松手（和 Shift 一样）。 */
    public static boolean frontArmed() {
        return com.gaodynasty.gdynworld.internal.client.control.ControlCommands.frontArmed();
    }

    /** 底部工具栏的顶边（屏幕坐标）。 */
    public static int toolbarTop() {
        return Minecraft.getInstance().getWindow().getGuiScaledHeight() - com.gaodynasty.gdynworld.internal.client.ui.UiToolbar.HEIGHT;
    }

    // ---- 位置告警（服务端 Alerts.send） ----

    /** 一条告警：在哪、说什么、颜色、合并了几次、什么时候到期。 */
    public record Alert(net.minecraft.world.phys.Vec3 pos, net.minecraft.network.chat.Component text, int color, int count, long until) {}

    private static final java.util.List<Alert> ALERTS = new java.util.ArrayList<>();
    /** 告警留多久（毫秒）。 */
    public static final long ALERT_MILLIS = 6000;

    /** 引擎用：收到一条；同一个地方（8 格内）、同样的文字还没过期的合并成一条，次数 +1。 */
    public static void pushAlert(net.minecraft.world.phys.Vec3 pos, net.minecraft.network.chat.Component text, int color) {
        long now = net.minecraft.Util.getMillis();
        ALERTS.removeIf(a -> a.until() < now);
        for (int i = 0; i < ALERTS.size(); i++) {
            Alert a = ALERTS.get(i);
            if (a.text().equals(text) && a.pos().distanceToSqr(pos) < 64) {
                ALERTS.set(i, new Alert(pos, text, color, a.count() + 1, now + ALERT_MILLIS));
                return;
            }
        }
        if (ALERTS.size() >= 16) {
            ALERTS.remove(0);
        }
        ALERTS.add(new Alert(pos, text, color, 1, now + ALERT_MILLIS));
    }

    /** 还没过期的告警。 */
    public static java.util.List<Alert> alerts() {
        long now = net.minecraft.Util.getMillis();
        ALERTS.removeIf(a -> a.until() < now);
        return java.util.List.copyOf(ALERTS);
    }

    /** 「建筑优先」开着没有（选建筑按射线和范围，而不是按点中的方块），工具栏指示用。 */
    public static boolean buildingFirst() {
        return com.gaodynasty.gdynworld.internal.client.control.ControlPick.buildingFirst();
    }

    /** 世界坐标投到屏幕（GUI 坐标）；在镜头后面是 null。画头顶图标、告警箭头用。 */
    @Nullable
    public static double[] toScreen(net.minecraft.world.phys.Vec3 world) {
        var w = Minecraft.getInstance().getWindow();
        return com.gaodynasty.gdynworld.internal.client.control.ViewProjector.toScreen(world, w.getGuiScaledWidth(), w.getGuiScaledHeight());
    }

    // ---- 建筑 ----

    /** 正在摆放新建筑。 */
    public static boolean placing() {
        return ControlBuild.placeMode();
    }

    /** 正在摆放的建筑的格位。 */
    public static Map<BlockPos, BlockState> placeCells() {
        return ControlBuild.placeCells();
    }

    /** 这一格现在能不能放下（没被挡住）。 */
    public static boolean cellFree(BlockPos pos, BlockState state) {
        return Minecraft.getInstance().level != null && ControlBuild.cellFree(Minecraft.getInstance().level, pos, state);
    }

    /** 客户端知道的建筑。 */
    public static List<ClientBuildings.View> buildings() {
        return ClientBuildings.buildings();
    }

    /** 这座建筑的蓝图格位（世界坐标，缓存）。 */
    public static Map<BlockPos, BlockState> blueprintCells(ClientBuildings.View view) {
        return GhostBlocks.cells(view);
    }

    /** 现在的方块算不算蓝图要的那个（换色的方块按阵营色比）。 */
    public static boolean matches(BlockState current, BlockState expected) {
        return com.gaodynasty.gdynworld.internal.building.Dyeables.matches(current, expected);
    }

    public static BlockState blockAt(BlockPos pos) {
        var level = Minecraft.getInstance().level;
        return level != null ? level.getBlockState(pos) : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
    }
}
