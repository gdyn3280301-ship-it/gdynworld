package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.building.DeclareBuildingPayload;
import com.gaodynasty.gdynworld.internal.network.BuildOrderPayload;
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
 * Client state of building from control mode.
 * <p>
 * Quick build (build modifier held, default Alt, or the build button armed; plain blocks, not
 * a registered building):
 * <ul>
 *   <li>click: one block on the clicked face;</li>
 *   <li>drag: a wall from the start block to the end block, standing on the start block's level;</li>
 *   <li>Shift + drag: a floor / bridge at the start block's level (fills holes and gaps);</li>
 *   <li>scroll: wall height; middle-click a block: use that block (else the most-carried block).</li>
 * </ul>
 * Building placement (chosen in the building window): a preview box follows the cursor,
 * Shift + scroll rotates, click declares it, right-click / Esc cancels.
 */
final class ControlBuild {
    static int height = 3;
    /** Item id of the chosen block, or "" for "whatever the NPCs carry most of". */
    static String material = "";
    static boolean armed;

    @Nullable
    static BlockHitResult start;
    /** Cells the current gesture would fill. */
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
        return placing == null && !ControlSelection.isEmpty() && (armed || ControlModeKeys.isHeld(ControlModeKeys.BUILD_MODIFIER));
    }

    static boolean placeMode() {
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

    // ---- quick build ----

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
        List<Integer> ids = ids();
        if (!ids.isEmpty()) {
            PacketDistributor.sendToServer(new BuildOrderPayload(shape, ids, a, b, height, material));
            ControlCommands.bark("order_build");
        }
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

    /** Use the block under the cursor as the material (a block without an item resets to auto). */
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

    // ---- building placement ----

    static void rotate(double amount) {
        rotation = Math.floorMod(rotation + (amount > 0 ? 1 : -1), 4);
    }

    static void place() {
        if (placing == null || placeOrigin == null) {
            return;
        }
        PacketDistributor.sendToServer(new DeclareBuildingPayload(placing.id(), placeOrigin, rotation, ids()));
        ControlCommands.bark("order_build");
        placing = null;
        clearTransient();
    }

    // ---- per frame ----

    /** Recomputes the preview for the cursor's block hit. */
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
        // Centre the footprint on the cursor.
        BlockPos centre = StructureTemplate.calculateRelativePosition(settings, new BlockPos(size.getX() / 2, 0, size.getZ() / 2));
        BlockPos origin = base.subtract(centre);
        BlockPos far = origin.offset(StructureTemplate.calculateRelativePosition(settings,
                new BlockPos(Math.max(0, size.getX() - 1), Math.max(0, size.getY() - 1), Math.max(0, size.getZ() - 1))));
        if (!origin.equals(placeOrigin) || rotation != cellsRotation || placing != cellsType) {
            placeCells = com.gaodynasty.gdynworld.internal.building.BlueprintCells.placed(
                    ClientBuildings.blueprint(placing.id()), origin, rot);
            cellsRotation = rotation;
            cellsType = placing;
            queryAt = Math.min(queryAt, net.minecraft.Util.getMillis() + 150); // ask soon after the cursor settles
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

    /** Blocks the building being placed would consist of, at the cursor (for ghosts). */
    static java.util.Map<BlockPos, net.minecraft.world.level.block.state.BlockState> placeCells = java.util.Map.of();
    private static int cellsRotation = -1;
    @Nullable
    private static BuildingType cellsType;
    private static long queryAt;

    /** A cell of the blueprint can be built: empty/replaceable, or already the right block. */
    static boolean cellFree(Level level, BlockPos pos, net.minecraft.world.level.block.state.BlockState target) {
        var current = level.getBlockState(pos);
        return current.canBeReplaced() || com.gaodynasty.gdynworld.internal.building.Dyeables.matches(current, target);
    }

    /** Advisory check (the server checks exactly): no other building overlaps, no blueprint cell is blocked. */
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
