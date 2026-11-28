package com.gaodynasty.gdynworld.internal.npc.ai.path;

import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.registry.GdynTags;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** The safety rules of path clearing, shared by the path finder (planning) and the navigation (doing). */
public final class Clearing {
    private Clearing() {}

    /** Kinds of path steps that change the world. */
    public enum Action {
        DIG("clearing_dig"), BRIDGE("clearing_bridge"), PILLAR("clearing_pillar");

        public final String phase;

        Action(String phase) {
            this.phase = "phase.gdynworld." + phase;
        }
    }

    public static boolean passable(BlockGetter level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        return s.getCollisionShape(level, pos).isEmpty() && s.getFluidState().isEmpty();
    }

    public static boolean solidFloor(BlockGetter level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        return !s.getCollisionShape(level, pos).isEmpty() && s.getFluidState().isEmpty(); // anything to stand on (stairs, slabs too)
    }

    /**
     * May this block be dug to clear a path: a natural block (tag), breakable, no block entity,
     * no liquid next to it (digging would let it flood in), not part of a building.
     */
    public static boolean diggable(BlockGetter level, ServerLevel server, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (!s.is(GdynTags.NPC_DIGGABLE) || s.hasBlockEntity() || s.getDestroySpeed(level, pos) < 0.0F) {
            return false;
        }
        for (Direction d : Direction.values()) {
            if (!level.getFluidState(pos.relative(d)).isEmpty()) {
                return false;
            }
        }
        return BuildingManager.get(server).at(pos) == null;
    }

    /** May a block be placed here to clear a path: an empty cell outside buildings. */
    public static boolean placeable(BlockGetter level, ServerLevel server, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        return s.canBeReplaced() && s.getFluidState().isEmpty() && BuildingManager.get(server).at(pos) == null;
    }

    /** A block the NPC may spend on bridging (tag), as a state to place; null if it carries none. */
    @Nullable
    public static BlockState bridgeBlock(GdynNpc npc) {
        var backpack = npc.backpack();
        for (int i = 0; i < backpack.getSlots(); i++) {
            ItemStack stack = backpack.getStackInSlot(i);
            if (stack.is(GdynTags.NPC_BRIDGE_BLOCKS) && stack.getItem() instanceof BlockItem item) {
                return item.getBlock().defaultBlockState();
            }
        }
        return null;
    }
}
