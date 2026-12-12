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

/** 路径清除的安全规则，由寻路者 (规划) 和导航者 (执行) 分享。 */
public final class Clearing {
    private Clearing() {}

    /** 改变世界的一些步骤。 */
    public enum Action {
        DIG("clearing_dig"), /** 挖脚下那格下去（下面一格得是实地）。 */ DIG_DOWN("clearing_dig"), BRIDGE("clearing_bridge"), PILLAR("clearing_pillar");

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
        return !s.getCollisionShape(level, pos).isEmpty() && s.getFluidState().isEmpty(); // 任何可以站立的东西 (楼层，板块也)
    }

    /**
     * 这块块可以挖掘，以清除道路：一个自然的块 (标签),可破裂，没有方块实体，没有液体旁边 (挖掘会让它流入),不是建筑的一部分。
     */
    public static boolean diggable(BlockGetter level, java.util.function.Predicate<BlockPos> inBuilding, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (!s.is(GdynTags.NPC_DIGGABLE) || s.hasBlockEntity() || s.getDestroySpeed(level, pos) < 0.0F) {
            return false;
        }
        for (Direction d : Direction.values()) {
            if (!level.getFluidState(pos.relative(d)).isEmpty()) {
                return false;
            }
        }
        return !inBuilding.test(pos);
    }

    /** 主线程：直接查建筑。 */
    public static java.util.function.Predicate<BlockPos> buildings(ServerLevel server) {
        return p -> BuildingManager.get(server).at(p) != null;
    }

    /** 让一个方块在这里开辟一条路径： */
    public static boolean placeable(BlockGetter level, java.util.function.Predicate<BlockPos> inBuilding, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        return s.canBeReplaced() && s.getFluidState().isEmpty() && !inBuilding.test(pos);
    }

    /** 一个方块 NPC可以用于桥梁 (标签),作为一个国家放置。null如果它没有。 */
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
