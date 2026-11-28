package com.gaodynasty.gdynworld.internal.npc.ai.path;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.BuildTask;
import com.gaodynasty.gdynworld.internal.npc.task.DigTask;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Vanilla ground navigation that also carries out the world-changing steps its path finder
 * ({@link NpcNodeEvaluator}) planned. Before walking into such a step it stops and does it — digs
 * the blocks in the way (vanilla dig speed, crack animation and drops into the backpack), places a
 * block below to bridge, or jumps and places one under itself — then walks on. While it works,
 * {@link #currentAction()} tells the UI (and the animation) what it is doing.
 */
public class NpcNavigation extends GroundPathNavigation {
    private final GdynNpc npc;
    private NpcNodeEvaluator evaluator;
    private Map<Long, Clearing.Action> actions = new HashMap<>();
    @Nullable
    private Clearing.Action current;
    @Nullable
    private BlockPos digging;
    private float digProgress;
    private int lastStage = -1;

    public NpcNavigation(GdynNpc npc, Level level) {
        super(npc, level);
        this.npc = npc;
    }

    @Override
    protected PathFinder createPathFinder(int maxVisitedNodes) {
        evaluator = new NpcNodeEvaluator();
        evaluator.setCanPassDoors(true);
        nodeEvaluator = evaluator;
        return new PathFinder(evaluator, maxVisitedNodes);
    }

    @Override
    @Nullable
    protected Path createPath(Set<BlockPos> targets, int regionOffset, boolean offsetUpward, int accuracy, float followRange) {
        Path path = super.createPath(targets, regionOffset, offsetUpward, accuracy, followRange);
        // Always a fresh mutable map: a block change while clearing can trigger a re-plan mid-step.
        actions = path != null && evaluator != null ? evaluator.actions() : new HashMap<>();
        return path;
    }

    /** What the NPC is doing to clear its way right now, or null while it just walks. */
    @Nullable
    public Clearing.Action currentAction() {
        return current;
    }

    @Override
    public void stop() {
        super.stop();
        resetAction();
    }

    @Override
    public void tick() {
        if (level instanceof ServerLevel server && !isDone() && clearing(server)) {
            return; // busy clearing the way; walk on once done
        }
        super.tick();
    }

    /** Does the action of the next path node, if it has one. Returns true while still busy with it. */
    private boolean clearing(ServerLevel server) {
        Path path = getPath();
        if (path == null || path.isDone()) {
            resetAction();
            return false;
        }
        BlockPos next = path.getNextNodePos();
        Clearing.Action action = actions.get(next.asLong());
        if (action == null) {
            resetAction();
            return false;
        }
        current = action;
        boolean busy = switch (action) {
            case DIG -> dig(server, next);
            case BRIDGE -> bridge(server, next);
            case PILLAR -> pillar(server, next);
        };
        if (!busy) {
            actions.remove(next.asLong());
            resetAction();
        }
        return busy;
    }

    /** Digs the feet cell, then the head cell, of the next node (only diggable blocks; otherwise gives up the path). */
    private boolean dig(ServerLevel server, BlockPos next) {
        for (BlockPos p : new BlockPos[] {next, next.above()}) {
            if (Clearing.passable(server, p)) {
                continue;
            }
            if (!Clearing.diggable(server, server, p)) {
                stop(); // something not ours to dig got in the way: plan again later
                return false;
            }
            holdStill(p);
            if (!p.equals(digging)) {
                digging = p;
                digProgress = 0.0F;
                lastStage = -1;
            }
            BlockState state = server.getBlockState(p);
            digProgress += DigTask.progressPerTick(npc, server, p, state);
            int stage = Math.min(9, (int) (digProgress * 10.0F));
            if (stage != lastStage) {
                server.destroyBlockProgress(npc.getId(), p, stage);
                lastStage = stage;
            }
            if (npc.tickCount % 5 == 0) {
                npc.swing(InteractionHand.MAIN_HAND);
            }
            if (digProgress >= 1.0F) {
                DigTask.breakBlock(npc, server, p, state);
                server.destroyBlockProgress(npc.getId(), p, -1);
                digging = null;
            }
            return true;
        }
        return false;
    }

    /** Places a bridge block under the next node. */
    private boolean bridge(ServerLevel server, BlockPos next) {
        BlockPos below = next.below();
        if (!server.getBlockState(below).canBeReplaced()) {
            return false; // already has a floor
        }
        holdStill(below);
        BlockState block = Clearing.bridgeBlock(npc);
        if (block == null || !Clearing.placeable(server, server, below) || !BuildTask.place(npc, server, below, block)) {
            stop();
            return false;
        }
        npc.swing(InteractionHand.MAIN_HAND);
        return false;
    }

    /** Jumps and, once above its old cell, places a block there to stand on. */
    private boolean pillar(ServerLevel server, BlockPos next) {
        BlockPos under = next.below();
        if (!server.getBlockState(under).canBeReplaced()) {
            return false; // block is there: step done
        }
        if (npc.onGround()) {
            npc.getJumpControl().jump();
            return true;
        }
        if (npc.getY() >= under.getY() + 1.0 - 0.05) {
            BlockState block = Clearing.bridgeBlock(npc);
            if (block == null || !BuildTask.place(npc, server, under, block)) {
                stop();
                return false;
            }
            npc.swing(InteractionHand.MAIN_HAND);
            return false;
        }
        return true; // still rising
    }

    private void holdStill(BlockPos lookAt) {
        npc.getMoveControl().setWantedPosition(npc.getX(), npc.getY(), npc.getZ(), 0.0);
        npc.getLookControl().setLookAt(Vec3.atCenterOf(lookAt));
    }

    private void resetAction() {
        if (digging != null && level instanceof ServerLevel server) {
            server.destroyBlockProgress(npc.getId(), digging, -1);
        }
        current = null;
        digging = null;
        digProgress = 0.0F;
        lastStage = -1;
    }

    /** Copy so actions can be removed as they are done. */
    @Override
    public boolean moveTo(@Nullable Path path, double speed) {
        boolean ok = super.moveTo(path, speed);
        if (!(actions instanceof HashMap)) {
            actions = new HashMap<>(actions);
        }
        return ok;
    }
}
