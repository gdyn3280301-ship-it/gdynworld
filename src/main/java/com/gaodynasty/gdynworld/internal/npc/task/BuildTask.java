package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Work on a shared {@link BuildOrder}, construction-site style: the builder walks to the site and,
 * while it is near the unbuilt cells, raises the next block every few ticks from its own backpack
 * (lowest layer first). It does not need to stand next to each block, so tall and floating parts
 * get built too, and several builders never fight over standing spots.
 * <p>
 * Each block still goes in the vanilla way: one item out of the backpack, NeoForge's block-place
 * event (a veto refunds the item), {@code setPlacedBy}, place sound and game event. A cell where
 * someone stands is skipped until they leave (nobody is pushed), and builders step out of unbuilt
 * cells themselves.
 */
public class BuildTask implements NpcTask {
    /**
     * Horizontal distance from a cell within which a builder works on it: its vanilla block reach
     * (block_interaction_range attribute) plus this much, since a construction site is worked as a whole.
     */
    static final double SITE_EXTRA = 1.5;
    /** Vertical distance a builder works across (tall buildings). */
    static final double WORK_HEIGHT = 24.0;
    static double workRange(GdynNpc npc) {
        return npc.blockReach() + SITE_EXTRA;
    }

    /** Ticks between two blocks of one builder. */
    private static final int PLACE_INTERVAL = 8;
    private static final int STUCK_LIMIT = 60;
    private static final int REPATH_INTERVAL = 20;
    private static final int RETRY_DELAY = 40;
    /** Give up when the whole site placed nothing for this long (30 s). */
    private static final int STALL_LIMIT = 600;

    private final BuildOrder order;
    private final Map<BlockPos, Long> skipUntil = new HashMap<>();
    @Nullable
    private BlockPos walkTarget;
    @Nullable
    private BlockPos lastPlaced;
    @Nullable
    private BlockPos aside;
    @Nullable
    private BlockPos current;
    private boolean working;
    private String phase = "";
    private int cooldown;
    private int stuckTicks;
    private int repathIn;
    private double bestDistance = Double.MAX_VALUE;

    public BuildTask(BuildOrder order) {
        this.order = order;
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
        ServerLevel level = order.level();
        long now = level.getGameTime();
        skipUntil.values().removeIf(until -> until <= now);

        // Never stand in a cell that still has to be built.
        if (order.overlapsPending(npc.getBoundingBox()) || (aside != null && !npc.getNavigation().isDone())) {
            phase = "phase.gdynworld.making_way";
            stepAside(npc);
            working = false;
            return false;
        }
        aside = null;

        // While the place animation runs, keep the chosen cell (no rescan every tick).
        BlockPos next = working && cooldown > 1 && current != null && order.isPending(current)
                ? current : order.next(npc, skipUntil, workRange(npc), WORK_HEIGHT);
        current = next;
        if (next != null) {
            phase = "phase.gdynworld.placing";
            working = true;
            walkTarget = null;
            npc.getNavigation().stop();
            npc.getLookControl().setLookAt(Vec3.atCenterOf(next));
            if (--cooldown > 0) {
                return false; // the build animation plays meanwhile
            }
            cooldown = PLACE_INTERVAL;
            BlockState target = order.target(next);
            if (target != null && order.canPlaceNow(next, target) && order.needsSwap(next, target)) {
                DigTask.breakBlock(npc, level, next, level.getBlockState(next)); // wrong block out first
            }
            if (target != null && order.canPlaceNow(next, target) && place(npc, level, next, target)) {
                order.done(next);
                lastPlaced = next;
                npc.swing(InteractionHand.MAIN_HAND);
            } else {
                skipUntil.put(next, now + RETRY_DELAY);
            }
            return false;
        }

        working = false;
        if (!order.hasWorkFor(npc) || now - order.lastProgress() > STALL_LIMIT) {
            return true; // nothing left this builder has material for, or the site is stuck for good
        }
        // Nothing placeable nearby: walk toward the nearest cell that is placeable.
        BlockPos far = order.nearestPlaceable(npc, skipUntil);
        if (far == null) {
            phase = "phase.gdynworld.waiting";
            npc.getNavigation().stop(); // wait (e.g. someone stands in the way)
            return false;
        }
        phase = "phase.gdynworld.walking_to_site";
        walkToward(npc, far, now);
        return false;
    }

    private void walkToward(GdynNpc npc, BlockPos cell, long now) {
        if (!cell.equals(walkTarget)) {
            walkTarget = cell;
            bestDistance = Double.MAX_VALUE;
            stuckTicks = 0;
            repathIn = 0;
        }
        double distance = horizontal(npc.position(), cell);
        boolean clearing = npc.getNavigation() instanceof com.gaodynasty.gdynworld.internal.npc.ai.path.NpcNavigation nav
                && nav.currentAction() != null;
        if (clearing || distance < bestDistance - 0.25) { // clearing the way counts as progress
            bestDistance = distance;
            stuckTicks = 0;
        } else if (++stuckTicks > STUCK_LIMIT) {
            skipUntil.put(cell, now + RETRY_DELAY * 3); // can't get there now; try other cells first
            walkTarget = null;
            return;
        }
        if (--repathIn <= 0 || npc.getNavigation().isDone()) {
            repathIn = REPATH_INTERVAL;
            Path path = npc.getNavigation().createPath(cell, Math.max(1, (int) workRange(npc) - 2));
            npc.getNavigation().moveTo(path, 1.0);
        }
    }

    /** Walk to the nearest spot outside the unbuilt cells. */
    private void stepAside(GdynNpc npc) {
        if (aside != null && !npc.getNavigation().isDone()) {
            return;
        }
        aside = null;
        ServerLevel level = order.level();
        BlockPos at = npc.blockPosition();
        double best = Double.MAX_VALUE;
        BlockPos.MutableBlockPos feet = new BlockPos.MutableBlockPos();
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                for (int dz = -4; dz <= 4; dz++) {
                    feet.set(at.getX() + dx, at.getY() + dy, at.getZ() + dz);
                    if (!standable(level, feet)) {
                        continue;
                    }
                    double d = feet.distToCenterSqr(npc.position());
                    if (d < best) {
                        best = d;
                        aside = feet.immutable();
                    }
                }
            }
        }
        if (aside != null) {
            npc.getNavigation().moveTo(aside.getX() + 0.5, aside.getY(), aside.getZ() + 0.5, 1.0);
        }
    }

    private boolean standable(ServerLevel level, BlockPos feet) {
        if (!level.isLoaded(feet) || order.isPending(feet) || order.isPending(feet.above())) {
            return false;
        }
        BlockPos below = feet.below();
        return !level.getBlockState(below).getCollisionShape(level, below).isEmpty()
                && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()
                && level.getFluidState(feet).isEmpty();
    }

    static double horizontal(Vec3 from, BlockPos cell) {
        double dx = cell.getX() + 0.5 - from.x, dz = cell.getZ() + 0.5 - from.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Takes one item from the backpack and places the block. Returns false if it couldn't. */
    public static boolean place(GdynNpc npc, ServerLevel level, BlockPos pos, BlockState state) {
        var backpack = npc.backpack();
        int slot = -1;
        for (int i = 0; i < backpack.getSlots(); i++) {
            if (com.gaodynasty.gdynworld.internal.building.Dyeables.fits(backpack.getStackInSlot(i), state)) {
                slot = i;
                break;
            }
        }
        if (slot < 0) {
            return false;
        }
        ItemStack item = backpack.extractItem(slot, 1, false);
        BlockSnapshot snapshot = BlockSnapshot.create(level.dimension(), level, pos);
        if (!level.setBlock(pos, state, Block.UPDATE_ALL)) {
            backpack.insertItem(slot, item, false);
            return false;
        }
        if (EventHooks.onBlockPlace(npc, snapshot, Direction.UP)) {
            snapshot.restore(Block.UPDATE_ALL); // vetoed (e.g. a protection mod): undo and refund
            backpack.insertItem(slot, item, false);
            return false;
        }
        state.getBlock().setPlacedBy(level, pos, state, npc, item);
        SoundType sound = state.getSoundType(level, pos, npc);
        level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
        level.gameEvent(GameEvent.BLOCK_PLACE, pos, GameEvent.Context.of(npc, state));
        return true;
    }

    @Override
    public void stop(GdynNpc npc) {
        npc.getNavigation().stop();
        order.leave(npc);
    }

    /** Building animation only while actually at work; walking otherwise. */
    @Override
    public String phase() {
        return phase;
    }

    @Override
    public NpcActivity activity() {
        return working ? NpcActivity.BUILDING : NpcActivity.MOVING;
    }

    @Override
    @Nullable
    public BlockPos displayTarget() {
        return working ? lastPlaced : walkTarget;
    }
}
