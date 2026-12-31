package com.gaodynasty.gdynworld.internal.npc.ai.path;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import java.util.concurrent.atomic.AtomicReference;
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
    static final int MAX_NODES = PATH_RANGE * 16;
    /** 没找到路以后，同一个终点多久内不再找（刻）。 */
    private static final int FAIL_BACKOFF = 10;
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
    public boolean deckDoorPending() {
        return deckPath != null && deckPath.doorPending();
    }

    public boolean openDeckDoor() {
        return handsGranted && deckDoorPending() && evaluator != null && evaluator.canOpenDoors()
                && deckPath.openDoor(npc);
    }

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
        return new PathFinder(evaluator, MAX_NODES);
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
        deckPath = null;
        retryDeckAt = 0;
        super.stop();
        cancelPending();
        recomputeLater = false;
        resetAction();
    }

    // ---- 后台寻路 ----

    /** 正在后台找的那一单（null = 没有）。 */
    @Nullable
    private PathJob pending;
    private DeckPath deckPath;
    private int retryDeckAt;
    private boolean marchSharing = true;
    private Ticket queued;
    private long rescueAt;
    private boolean retry;
    private static int retryTick, retryCount;

    // A cancelled ticket must not retain the navigator or its chunk snapshot in either queue.
    private record Request(NpcNavigation owner, PathJob job) {}
    private static final class Ticket implements java.util.function.Supplier<Void>, Runnable {
        private final AtomicReference<Request> request;
        private final long start = System.nanoTime();
        private volatile long runningSince;
        private volatile boolean ready;
        private boolean rescueSubmitted;

        Ticket(NpcNavigation owner, PathJob job) {
            request = new AtomicReference<>(new Request(owner, job));
        }

        void cancel() {
            if (request.getAndSet(null) != null) PathStats.cancelled();
        }

        @Override public Void get() { compute(false); return null; }
        @Override public void run() { compute(true); }

        private void compute(boolean rescue) {
            Request claimed = request.getAndSet(null);
            if (claimed == null) return;
            runningSince = System.nanoTime();
            PathStats.started(rescue);
            try {
                claimed.job.run();
            } finally {
                long done = System.nanoTime();
                ready = true;
                PathStats.ready(runningSince - start, done - runningSince);
                Workers.onServer(() -> {
                    PathStats.delivered(System.nanoTime() - done);
                    claimed.owner.deliver(claimed.job);
                });
            }
        }
    }

    private void cancelPending() {
        if (pending != null) pending.cancelled = true;
        if (queued != null) queued.cancel();
        queued = null;
        pending = null;
    }

    /** Server thread. Applies to this navigator's future requests and pending deliveries.
     * Does not interrupt a route already being walked. stop() still cancels an individual order. */
    public void setMarchSharing(boolean enabled) { marchSharing = enabled; }
    public boolean marchSharing() { return marchSharing; }
    private double pendingSpeed;
    @Nullable
    private BlockPos failedGoal;
    private long failedUntil;
    boolean hasFailureBounds() { return failedGoal != null && level.getGameTime() < failedUntil; }
    private net.minecraft.world.level.levelgen.structure.BoundingBox failedBounds;

    /**
     * 找路并开始走，路在后台线程找（{@link PathJob}）：下单后马上返回，NPC 原地等（一般就一刻），找到了下一刻开始走。
     * 等的时候 {@link #idle()} 是 false（移动树不会重复下单）；同一个终点再叫只改速度。没找到的终点 {@link #FAIL_BACKOFF} 刻内不重找。
     * 服务端设置关了后台寻路时照原版同步找。
     */
    public boolean moveToAsync(double x, double y, double z, int accuracy, double speed) {
        if (getClass() == NpcNavigation.class) {
            var deck = DeckPath.bind(npc, new net.minecraft.world.phys.Vec3(x,y,z));
            if (deck != null) {
                stop();
                deckPath = DeckPath.start(npc, deck, accuracy, speed, evaluator != null && evaluator.canOpenDoors());
                return deckPath != null;
            }
        }
        deckPath = null;
        retryDeckAt = 0;
        if (!(level instanceof ServerLevel server) || !com.gaodynasty.gdynworld.internal.config.GdynServerConfig.asyncPathfinding()) {
            return moveTo(x, y, z, accuracy, speed);
        }
        BlockPos goal = BlockPos.containing(x, y, z);
        if (pending != null && pending.goal.equals(goal) && pending.accuracy == accuracy) {
            pendingSpeed = speed;
            return true;
        }
        if (path != null && !path.isDone() && goal.equals(getTargetPos())) {
            return super.moveTo(path, speed);   // 原版：同一个终点的路还在走就接着走
        }
        if (goal.equals(failedGoal) && level.getGameTime() < failedUntil) {
            return false;
        }
        if (mob.getY() < level.getMinBuildHeight() || !canUpdatePath()) {
            return false;
        }
        if (evaluator == null) {
            return moveTo(x, y, z, accuracy, speed);
        }
        submit(server, goal, accuracy, speed);
        return true;
    }

    private void submit(ServerLevel server, BlockPos goal, int accuracy, double speed) {
        submit(server, goal, accuracy, speed, marchSharing && getClass() == NpcNavigation.class);
    }

    private void submit(ServerLevel server, BlockPos goal, int accuracy, double speed, boolean share) {
        PathJob job = PathJob.create(npc, server, goal, accuracy, PATH_RANGE, MAX_NODES, evaluator);
        if (share) job.trySharing(server);
        cancelPending();
        pending = job;
        pendingSpeed = speed;
        PathStats.submitted(job.sections());
        retry = false;
        queued = new Ticket(this, job);
        rescueAt = level.getGameTime() + 20;
        Workers.async(queued);
    }

    /** 路上的方块变了，原版要求重算，但上次重算不到 20 刻：等到点再算（原版的做法）。 */
    private boolean recomputeLater;

    /**
     * 原版的通知：路附近的方块变了（{@code ServerLevel.sendBlockUpdated} → {@code shouldRecomputePath}）就叫这里。
     * 原版在主线程当场同步重找；这里改成后台找，旧路接着走到新路送来为止。和原版一样同一条路 20 刻内最多重算一次。
     */
    @Override
    public void recomputePath() {
        if (deckPath != null) return;
        if (!(level instanceof ServerLevel server) || !com.gaodynasty.gdynworld.internal.config.GdynServerConfig.asyncPathfinding() || evaluator == null) {
            super.recomputePath();
            return;
        }
        BlockPos goal = targetPos;
        if (goal == null) {
            return;
        }
        if (pending != null || level.getGameTime() - timeLastRecompute <= 20L) {
            recomputeLater = true;   // 正在找（用的是变之前的方块）或刚找过：到点再找一次
            return;
        }
        recomputeLater = false;
        timeLastRecompute = level.getGameTime();
        submit(server, goal, reachRange, speedModifier);
    }

    @Override
    public boolean shouldRecomputePath(BlockPos pos) {
        if (deckPath != null) return false;
        // Vanilla already notifies navigations on collision shape changes. Also wake a failed search:
        // no current path exists for vanilla to invalidate, and the obstruction may have disappeared.
        if (failedGoal != null && failedBounds != null && failedBounds.isInside(pos)
                && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.reactiveOptimization()) {
            failedGoal = null;
            failedBounds = null;
        }
        return !recomputeLater && super.shouldRecomputePath(pos);
    }

    /** 主线程：后台找完了。已经撤了（停下、换了终点、NPC 没了、换了导航）就扔掉。 */
    private void deliver(PathJob job) {
        if (pending != job || npc.isRemoved() || npc.getNavigation() != this) {
            PathStats.dropped();
            return;
        }
        queued = null;
        pending = null;
        if (!job.validRoute((ServerLevel)level, marchSharing)) {
            PathStats.dropped();
            submit((ServerLevel)level, job.goal, job.accuracy, pendingSpeed, false);
            return;
        }
        Path found = job.path;
        if (found == null || found.getTarget() == null) {
            NavigationIndex.changed(npc);
            failedGoal = job.goal;
            failedBounds = job.searchBounds();
            failedUntil = level.getGameTime() + FAIL_BACKOFF;
            return;
        }
        failedGoal = null;
        failedBounds = null;
        targetPos = found.getTarget();
        reachRange = job.accuracy;
        resetStuckTimeout();
        actions = new HashMap<>(job.actions);
        if (super.moveTo(found, pendingSpeed) && job.usedField()) PathStats.fieldUsed();
    }

    /**
     * 后台还在找路。原版的 {@code isDone()} 不改（原版导航每刻按它决定要不要沿路走，没有路时必须是 true），
     * 移动方式问「这一段走完没有」时用 {@link #idle()}。
     */
    public boolean finding() {
        return pending != null || deckPath != null && deckPath.searching();
    }

    /** 这一段走完了、也没在后台找路。 */
    public boolean idle() {
        return deckPath == null && pending == null && isDone() && npc.tickCount >= retryDeckAt;
    }

    private void checkDelay(ServerLevel server) {
        long tick = server.getGameTime();
        if (queued == null || tick < rescueAt || queued.ready) return;
        rescueAt = tick + 10;
        if (queued.request.get() != null) {
            if (!queued.rescueSubmitted) queued.rescueSubmitted = Workers.tryRescue(queued);
            return;
        }
        long since = queued.runningSince;
        if (since == 0 || System.nanoTime() - since < 3_000_000_000L || queued.ready) return;
        // A running search owns its evaluator. Never run it twice or interrupt a shared worker.
        // Rebuild once from current terrain, with a per-server budget, bypassing a stalled field.
        int frame = server.getServer().getTickCount();
        if (retryTick != frame) { retryCount = 0; retryTick = frame; }
        if (retryCount >= 2) return;
        retryCount++;
        if (retry) {
            PathStats.expired();
            failedGoal = pending.goal;
            failedBounds = pending.searchBounds();
            failedUntil = tick + FAIL_BACKOFF;
            cancelPending();
            NavigationIndex.changed(npc);
            return;
        }
        PathStats.retry();
        submit(server, pending.goal, pending.accuracy, pendingSpeed, false);
        retry = true;
        queued.rescueSubmitted = Workers.tryRescue(queued);
    }

    @Override
    public void tick() {
        if (deckPath != null) {
            if (!deckPath.tick(npc)) {
                if (!deckPath.completed()) retryDeckAt = npc.tickCount + FAIL_BACKOFF;
                deckPath = null;
            }
            return;
        }
        if (queued != null && level instanceof ServerLevel server) checkDelay(server);
        if (recomputeLater && pending == null && level.getGameTime() - timeLastRecompute > 20L) {
            recomputePath();
        }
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
            if (!Clearing.diggable(server, Clearing.buildings(server), p)) {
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
        if (block == null || !Clearing.placeable(server, Clearing.buildings(server), below) || !BuildTask.place(npc, server, below, block)) {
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
        deckPath = null;
        retryDeckAt = 0;
        cancelPending();   // 别处直接给了路：撤掉后台那一单
        boolean ok = super.moveTo(path, speed);
        if (!(actions instanceof HashMap)) {
            actions = new HashMap<>(actions);
        }
        return ok;
    }
}
