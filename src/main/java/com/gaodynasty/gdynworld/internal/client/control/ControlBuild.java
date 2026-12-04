package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.building.DeclareBuildingPayload;
import com.gaodynasty.gdynworld.internal.network.NpcCommandPayload;
import com.gaodynasty.gdynworld.internal.npc.task.QuickBuild;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 客户端控制模式的建筑状态。
 * <p>
 * 快速构建( 建置修饰符持有，默认的 Alt,或者建置按钮 ) :
 * <ul>
 * <li> 点击：点击面部的一个方块。</li>
 * <li>拖：从起点方块到终点方块的墙，站在起点方块的水平上。</li>
 * <li>转移+拖动：在起点块水平的地板/桥梁 (填满洞和空隙);</li>
 * <li>滚动：墙壁高度。中点击一个块：使用该块 (或是最载载的块).</li>
 * </ul>
 * 建筑位置 (在建筑窗口中选择):一个预览框跟随导向器，Shift + scroll 旋转，点击声明，右键 / Esc 取消。
 */
public final class ControlBuild {
    static int height = 3;
    /** 选择方块的物品 id,或"为"任何 NPC 携带大部分". */
    static String material = "";
    static boolean armed;

    @Nullable
    static BlockHitResult start;
    /** 现在的手势会填满格位。 */
    static List<BlockPos> preview = List.of();

    @Nullable
    static BuildingType placing;
    static int rotation;
    @Nullable
    static BoundingBox placeBox;
    @Nullable
    static BlockPos placeOrigin;
    static boolean placeValid;

    private ControlBuild() {}

    static boolean quickMode() {
        return placing == null && ControlCommands.bound(com.gaodynasty.gdynworld.api.script.client.ClientInputs.Gesture.QUICK_BUILD)
                && !ControlSelection.isEmpty() && (armed || ControlModeKeys.isHeld(ControlModeKeys.BUILD_MODIFIER));
    }

    public static boolean placeMode() {
        return placing != null;
    }

    static boolean busy() {
        return start != null || placing != null;
    }

    static void clearTransient() {
        start = null;
        preview = List.of();
        placeBox = null;
        placeOrigin = null;
        placeCells = java.util.Map.of();
        cellsType = null;
    }

    static void cancel() {
        armed = false;
        placing = null;
        clearTransient();
    }

    static void toggleArmed() {
        if (!ControlSelection.isEmpty()) {
            armed = !armed;
            placing = null;
        }
    }

    static void beginPlacing(BuildingType type) {
        placing = type;
        queryAt = 0;
        com.gaodynasty.gdynworld.internal.building.Materials.lastReport =
                new com.gaodynasty.gdynworld.internal.building.Materials.ReportPayload(type.id(), List.of());
        armed = false;
        start = null;
    }

    // ---- 快速构建 ----

    static void press(@Nullable BlockHitResult hit) {
        start = hit;
    }

    static void release(@Nullable BlockHitResult end, boolean shift) {
        BlockHitResult from = start;
        start = null;
        preview = List.of();
        armed = false;
        if (from == null) {
            return;
        }
        QuickBuild.Shape shape = shape(from, end, shift);
        BlockPos a = shape == QuickBuild.Shape.SINGLE ? from.getBlockPos().relative(from.getDirection()) : from.getBlockPos();
        BlockPos b = end != null ? end.getBlockPos() : a;
        ControlCommands.useGesture(com.gaodynasty.gdynworld.api.script.client.ClientInputs.Gesture.QUICK_BUILD, shape.name(),
                net.minecraft.world.phys.Vec3.atCenterOf(a), net.minecraft.world.phys.Vec3.atCenterOf(b), Integer.toString(height),
                material != null && !material.isEmpty() ? material : null);
    }

    private static QuickBuild.Shape shape(BlockHitResult from, @Nullable BlockHitResult end, boolean shift) {
        if (end == null || end.getBlockPos().equals(from.getBlockPos())) {
            return QuickBuild.Shape.SINGLE;
        }
        return shift ? QuickBuild.Shape.FLOOR : QuickBuild.Shape.WALL;
    }

    static void scroll(double amount) {
        height = Mth.clamp(height + (amount > 0 ? 1 : -1), 1, QuickBuild.MAX_HEIGHT);
    }

    /** 作为材料，使用缓冲器下面的方块 (一个没有项的方块重置为自动). */
    static void pick(@Nullable BlockPos pos) {
        Level level = Minecraft.getInstance().level;
        if (pos == null || level == null) {
            material = "";
            return;
        }
        Item item = level.getBlockState(pos).getBlock().asItem();
        material = item instanceof BlockItem ? BuiltInRegistries.ITEM.getKey(item).toString() : "";
    }

    static Component materialName() {
        if (material.isEmpty()) {
            return Component.translatable("gui.gdynworld.build.material_auto");
        }
        Item item = BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(material));
        return item.getDescription();
    }

    // ---- 建筑物放置 ----

    static void rotate(double amount) {
        rotation = Math.floorMod(rotation + (amount > 0 ? 1 : -1), 4);
    }

    static void place() {
        if (placing == null || placeOrigin == null) {
            return;
        }
        ControlCommands.sendOrder(new DeclareBuildingPayload(placing.id(), placeOrigin, rotation, ids()));
        placing = null;
        clearTransient();
    }

    // ---- 每个框架 ----

    /** 根据光标命中的方块重新计算预览。 */
    static void update(@Nullable BlockHitResult hit, boolean shift) {
        Level level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        if (placing != null) {
            updatePlacement(level, hit);
            return;
        }
        placeBox = null;
        if (start != null) {
            QuickBuild.Shape shape = shape(start, hit, shift);
            BlockPos a = shape == QuickBuild.Shape.SINGLE ? start.getBlockPos().relative(start.getDirection()) : start.getBlockPos();
            preview = QuickBuild.cells(shape, a, hit != null ? hit.getBlockPos() : a, height);
        } else if (quickMode() && hit != null) {
            preview = List.of(hit.getBlockPos().relative(hit.getDirection()));
        } else {
            preview = List.of();
        }
    }

    private static void updatePlacement(Level level, @Nullable BlockHitResult hit) {
        if (hit == null) {
            placeBox = null;
            placeOrigin = null;
            placeCells = java.util.Map.of();
            cellsType = null;
            return;
        }
        BlockPos base = hit.getDirection() == Direction.UP ? hit.getBlockPos().above() : hit.getBlockPos().relative(hit.getDirection());
        Rotation rot = Rotation.values()[rotation];
        StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(rot).setMirror(Mirror.NONE);
        var size = placing.size();
        // 以光标所指位置为中心放置建筑占地预览。
        BlockPos centre = StructureTemplate.calculateRelativePosition(settings, new BlockPos(size.getX() / 2, 0, size.getZ() / 2));
        BlockPos origin = base.subtract(centre);
        BlockPos far = origin.offset(StructureTemplate.calculateRelativePosition(settings,
                new BlockPos(Math.max(0, size.getX() - 1), Math.max(0, size.getY() - 1), Math.max(0, size.getZ() - 1))));
        if (!origin.equals(placeOrigin) || rotation != cellsRotation || placing != cellsType) {
            placeCells = com.gaodynasty.gdynworld.internal.building.BlueprintCells.placed(
                    ClientBuildings.blueprint(placing.id()), origin, rot);
            cellsRotation = rotation;
            cellsType = placing;
            queryAt = Math.min(queryAt, net.minecraft.Util.getMillis() + 150); // 快速地标定位后问
        }
        placeOrigin = origin;
        placeBox = BoundingBox.fromCorners(origin, far);
        placeValid = valid(level, placeBox);
        long now = net.minecraft.Util.getMillis();
        if (now >= queryAt) {
            queryAt = now + 1000;
            PacketDistributor.sendToServer(new com.gaodynasty.gdynworld.internal.building.Materials.QueryPayload(
                    placing.id(), origin, rotation, ids()));
        }
    }

    /** 建筑物将在线路标 (对于鬼魂) 设置的方块。 */
    static java.util.Map<BlockPos, net.minecraft.world.level.block.state.BlockState> placeCells = java.util.Map.of();

    /** 正在放的建筑的格位（世界坐标 → 方块）。 */
    public static java.util.Map<BlockPos, net.minecraft.world.level.block.state.BlockState> placeCells() {
        return placeCells;
    }
    private static int cellsRotation = -1;
    @Nullable
    private static BuildingType cellsType;
    private static long queryAt;

    /** 蓝图的格位可以建立：empty/replaceable,或已经正确的方块。 */
    public static boolean cellFree(Level level, BlockPos pos, net.minecraft.world.level.block.state.BlockState target) {
        var current = level.getBlockState(pos);
        return current.canBeReplaced() || com.gaodynasty.gdynworld.internal.building.Dyeables.matches(current, target);
    }

    /** 咨询检查 (服务器检查确切):没有其他建筑重叠，没有被封锁的蓝图格位。 */
    private static boolean valid(Level level, BoundingBox box) {
        for (ClientBuildings.View other : ClientBuildings.buildings()) {
            if (other.bounds().intersects(box)) {
                return false;
            }
        }
        for (var e : placeCells.entrySet()) {
            if (!cellFree(level, e.getKey(), e.getValue())) {
                return false;
            }
        }
        return true;
    }

    private static List<Integer> ids() {
        List<Integer> ids = ControlSelection.ids();
        return ids.size() > NpcCommandPayload.MAX_NPCS ? ids.subList(0, NpcCommandPayload.MAX_NPCS) : ids;
    }
}
