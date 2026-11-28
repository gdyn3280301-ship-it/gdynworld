package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectUtil;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Break the blocks of a shared {@link DigOrder}, one claimed block at a time, the vanilla way:
 * <ul>
 *   <li>walk into reach with vanilla pathfinding, look at the block, swing;</li>
 *   <li>break speed is the player formula (tool speed, Efficiency via the mining-efficiency
 *       attribute, Haste/Mining Fatigue, block-break-speed attribute, underwater, airborne);</li>
 *   <li>vanilla crack animation while breaking;</li>
 *   <li>drops come from the block's loot table with the NPC's tool (Fortune, Silk Touch, loot
 *       modifiers) and go into the backpack; what doesn't fit drops on the ground;</li>
 *   <li>the tool takes durability through the item's own {@code mineBlock} callback.</li>
 * </ul>
 */
public class DigTask implements NpcTask {

    private static final int STUCK_LIMIT = 100;
    private static final int REPATH_INTERVAL = 20;

    private final DigOrder order;
    /** Blocks this NPC couldn't reach; left for others. */
    private final Set<BlockPos> unreachable = new HashSet<>();
    @Nullable
    private BlockPos current;
    private String phase = "";
    private float progress;
    private int lastStage = -1;
    private int stuckTicks;
    private int repathIn;
    private double bestDistance = Double.MAX_VALUE;

    public DigTask(DigOrder order) {
        this.order = order;
    }

    public DigOrder order() {
        return order;
    }

    @Override
    public WorkSite workSite() {
        return order;
    }

    @Override
    public void start(GdynNpc npc) {
        npc.setPathPolicy(com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.DIG_AND_BRIDGE); // workers clear their way
        order.join(npc);
    }

    @Override
    public boolean tick(GdynNpc npc) {
        if (current == null || !order.wants(current)) {
            clearCurrent(npc, false);
            current = order.claim(npc.position(), unreachable);
            if (current == null) {
                return true; // nothing left that this NPC can do
            }
        }
        Vec3 center = Vec3.atCenterOf(current);
        double distance = npc.getEyePosition().distanceTo(center);
        phase = distance > npc.blockReach() ? "phase.gdynworld.walking_to_block" : "phase.gdynworld.mining";
        if (distance > npc.blockReach()) {
            walkTowards(npc);
            return false;
        }

        npc.getNavigation().stop();
        npc.getLookControl().setLookAt(center);
        ServerLevel level = order.level();
        BlockState state = level.getBlockState(current);
        progress += progressPerTick(npc, level, current, state);
        int stage = Math.min(9, (int) (progress * 10.0F));
        if (stage != lastStage) {
            level.destroyBlockProgress(npc.getId(), current, stage);
            lastStage = stage;
        }
        if (progress >= 1.0F) {
            breakBlock(npc, level, current, state);
            order.done(current);
            clearCurrent(npc, false);
        }
        return false;
    }

    private void walkTowards(GdynNpc npc) {
        double distance = npc.position().distanceTo(Vec3.atCenterOf(current));
        boolean clearing = npc.getNavigation() instanceof com.gaodynasty.gdynworld.internal.npc.ai.path.NpcNavigation nav
                && nav.currentAction() != null;
        if (clearing || distance < bestDistance - 0.25) { // clearing the way counts as progress
            bestDistance = distance;
            stuckTicks = 0;
        } else if (++stuckTicks > STUCK_LIMIT) {
            unreachable.add(current);
            clearCurrent(npc, true);
            return;
        }
        if (--repathIn <= 0 || npc.getNavigation().isDone()) {
            repathIn = REPATH_INTERVAL;
            npc.getNavigation().moveTo(npc.getNavigation().createPath(current, 1), 1.0);
        }
    }

    private void clearCurrent(GdynNpc npc, boolean release) {
        if (current != null) {
            order.level().destroyBlockProgress(npc.getId(), current, -1);
            if (release) {
                order.release(current);
            }
        }
        current = null;
        progress = 0.0F;
        lastStage = -1;
        stuckTicks = 0;
        bestDistance = Double.MAX_VALUE;
        repathIn = 0;
    }

    /** Same formula as {@code Player.getDigSpeed} / {@code getDestroyProgress}, for an NPC. */
    public static float progressPerTick(GdynNpc npc, ServerLevel level, BlockPos pos, BlockState state) {
        float hardness = state.getDestroySpeed(level, pos);
        if (hardness < 0.0F) {
            return 0.0F;
        }
        if (hardness == 0.0F) {
            return 1.0F;
        }
        ItemStack tool = npc.getMainHandItem();
        float speed = tool.getDestroySpeed(state);
        if (speed > 1.0F) {
            speed += (float) npc.getAttributeValue(Attributes.MINING_EFFICIENCY);
        }
        if (MobEffectUtil.hasDigSpeed(npc)) {
            speed *= 1.0F + (MobEffectUtil.getDigSpeedAmplification(npc) + 1) * 0.2F;
        }
        if (npc.hasEffect(MobEffects.DIG_SLOWDOWN)) {
            speed *= switch (npc.getEffect(MobEffects.DIG_SLOWDOWN).getAmplifier()) {
                case 0 -> 0.3F;
                case 1 -> 0.09F;
                case 2 -> 0.0027F;
                default -> 8.1E-4F;
            };
        }
        speed *= (float) npc.getAttributeValue(Attributes.BLOCK_BREAK_SPEED);
        if (npc.isEyeInFluid(FluidTags.WATER)) {
            speed *= (float) npc.getAttributeValue(Attributes.SUBMERGED_MINING_SPEED);
        }
        if (!npc.onGround()) {
            speed /= 5.0F;
        }
        return speed / hardness / (canHarvest(tool, state) ? 30.0F : 100.0F);
    }

    private static boolean canHarvest(ItemStack tool, BlockState state) {
        return !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state);
    }

    public static void breakBlock(GdynNpc npc, ServerLevel level, BlockPos pos, BlockState state) {
        ItemStack tool = npc.getMainHandItem();
        BlockEntity blockEntity = level.getBlockEntity(pos);
        boolean harvest = canHarvest(tool, state);
        List<ItemStack> drops = harvest ? Block.getDrops(state, level, pos, blockEntity, npc, tool) : List.of();

        // Vanilla removal: break particles + sound, neighbour updates, game event.
        level.destroyBlock(pos, false, npc);
        if (harvest) {
            state.spawnAfterBreak(level, pos, tool, true); // e.g. experience from ores
            for (ItemStack drop : drops) {
                ItemStack rest = npc.storeLoot(drop);
                if (!rest.isEmpty()) {
                    Block.popResource(level, pos, rest);
                }
            }
        }
        if (!tool.isEmpty()) {
            tool.getItem().mineBlock(tool, level, state, pos, npc); // vanilla durability callback
        }
    }

    @Override
    public void stop(GdynNpc npc) {
        clearCurrent(npc, true);
        npc.getNavigation().stop();
        order.leave(npc);
    }

    @Override
    public NpcActivity activity() {
        return NpcActivity.DIGGING;
    }

    @Override
    public String phase() {
        return phase;
    }

    @Override
    @Nullable
    public BlockPos displayTarget() {
        return current;
    }
}
