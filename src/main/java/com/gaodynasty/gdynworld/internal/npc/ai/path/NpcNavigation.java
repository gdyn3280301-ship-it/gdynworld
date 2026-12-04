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
 * 原版地面导航同样执行它计划中的改变世界的寻路器({@link NpcNodeEvaluator}),在走进这样的一步之前，
 * 它会停下来并做它的工作——在路上挖块(原版挖掘速度、裂解动画和掉进背包),在下面放置一个方块来桥，或者跳跃，然后在下面放置一个块——然后走下去。它工作的同时，
 * {@link #currentAction()}告诉了UI(和动画)它在做什么。
 */
public class NpcNavigation extends GroundPathNavigation {
    // 原版默认用 FOLLOW_RANGE 定寻路范围和搜索预算。NPC 的索敌距离单独调整。
    private static final int PATH_RANGE = 64;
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

    /** 这一次寻路能不能开门（寻路事件定）。 */
    public void setOpenDoors(boolean open) {
        if (evaluator != null) {
            evaluator.setCanOpenDoors(open);
        }
    }

    @Override
    protected PathFinder createPathFinder(int ignoredMaxVisitedNodes) {
        evaluator = new NpcNodeEvaluator();
        evaluator.setCanPassDoors(true);
        nodeEvaluator = evaluator;
        return new PathFinder(evaluator, PATH_RANGE * 16);
    }

    @Override
    @Nullable
    protected Path createPath(Set<BlockPos> targets, int regionOffset, boolean offsetUpward, int accuracy) {
        return createPath(targets, regionOffset, offsetUpward, accuracy, PATH_RANGE);
    }

    @Override
    @Nullable
    protected Path createPath(Set<BlockPos> targets, int regionOffset, boolean offsetUpward, int accuracy, float followRange) {
        Path path = super.createPath(targets, regionOffset, offsetUpward, accuracy, followRange);
        // 清除过程中的方块变化可能会引发重定计划。
        actions = path != null && evaluator != null ? evaluator.actions() : new HashMap<>();
        return path;
    }

    /** 现在 NPC正在做什么来清理自己的道路，或者 null当它只是走路。 */
    @Nullable
    public Clearing.Action currentAction() {
        return current;
    }

    /**
     * 挖障碍、垫方块要用手：管身体部位的移动节点（{@code Moves.goTo}）拿到手以后才放行，没拿到就原地等。
     * 不管这个的调用方保持默认 true。
     */
    private boolean handsGranted = true;

    public void allowHands(boolean granted) {
        handsGranted = granted;
    }

    @Override
    public void stop() {
        super.stop();
        resetAction();
    }

    @Override
    public void tick() {
        if (level instanceof ServerLevel server && !isDone() && clearing(server)) {
            return; // 忙于清理道路。一旦完成，就继续走
        }
        super.tick();
    }

    /** 返回 true,同时还忙于它。 */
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
        if (!handsGranted) {
            return true;   // 等手：先让移动节点按新的部位申请，拿到了再动手
        }
        boolean busy = switch (action) {
            case DIG, DIG_DOWN -> dig(server, next);   // 往下挖：next 就是脚下那格，头上那格是自己站的地方
            case BRIDGE -> bridge(server, next);
            case PILLAR -> pillar(server, next);
        };
        if (!busy) {
            actions.remove(next.asLong());
            resetAction();
        }
        return busy;
    }

    /** 挖掘下一个节点的脚格位，然后是头格位 (仅挖掘的方块。否则会放弃路径). */
    private boolean dig(ServerLevel server, BlockPos next) {
        for (BlockPos p : new BlockPos[] {next, next.above()}) {
            if (Clearing.passable(server, p)) {
                continue;
            }
            if (!Clearing.diggable(server, server, p)) {
                stop(); // 我们不需要挖掘的东西妨碍了我们：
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
            DigTask.digEffects(npc, server, p, state);
            if (digProgress >= 1.0F) {
                DigTask.breakBlock(npc, server, p, state);
                server.destroyBlockProgress(npc.getId(), p, -1);
                digging = null;
            }
            return true;
        }
        return false;
    }

    /** 在下一个路径节点下方放置用于搭桥的方块。 */
    private boolean bridge(ServerLevel server, BlockPos next) {
        BlockPos below = next.below();
        if (!server.getBlockState(below).canBeReplaced()) {
            return false; // 此处已经有可站立的地面。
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

    /** 跳起来，一旦高于旧的格位， */
    private boolean pillar(ServerLevel server, BlockPos next) {
        BlockPos under = next.below();
        if (!server.getBlockState(under).canBeReplaced()) {
            return false; // 方块已经完成：步骤完成
        }
        double cx = under.getX() + 0.5, cz = under.getZ() + 0.5;
        if (npc.onGround()) {
            // 首先进入格位中部，然后直接跳上去 (没有跑步，没有漂移).
            if (Math.hypot(npc.getX() - cx, npc.getZ() - cz) > 0.15) {
                npc.getMoveControl().setWantedPosition(cx, npc.getY(), cz, 0.6);
                return true;
            }
            npc.setDeltaMovement(0.0, npc.getDeltaMovement().y, 0.0);
            npc.getJumpControl().jump();
            return true;
        }
        npc.setDeltaMovement(0.0, npc.getDeltaMovement().y, 0.0); // 在空中，直升
        npc.getMoveControl().setWantedPosition(cx, npc.getY(), cz, 0.0);
        if (npc.getY() >= under.getY() + 1.0 - 0.05) {
            BlockState block = Clearing.bridgeBlock(npc);
            if (block == null || !BuildTask.place(npc, server, under, block)) {
                stop();
                return false;
            }
            npc.swing(InteractionHand.MAIN_HAND);
            return false;
        }
        return true; // 还在上升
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

    /** 复制，以便在完成时删除操作。 */
    @Override
    public boolean moveTo(@Nullable Path path, double speed) {
        boolean ok = super.moveTo(path, speed);
        if (!(actions instanceof HashMap)) {
            actions = new HashMap<>(actions);
        }
        return ok;
    }
}
