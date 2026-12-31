package com.gaodynasty.gdynworld.internal.npc.ai.path;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.DigTask;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.PathType;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 一次后台寻路。主线程下单时（{@link #create}）把要用的东西全拍下来：区块段拷贝、寻路代价、能跨多高、能摔多深、走法、垫脚方块、
 * 附近建筑的范围和门、挖掘速度。后台线程（{@link #run}）只读这些，跑原版 {@code PathFinder}。
 * <p>
 * 原版寻路器跑的时候还会问 NPC 几样东西（大小、位置、在不在水里）：这些是普通字段，读到的最多差一刻；
 * 会被脚本改的几样（代价、台阶高度、摔落距离）由 {@code GdynNpc} 在后台线程上转来问这里（{@link #forThread}），
 * 脚本钩子在后台线程上一律不跑（见 {@code GdynNpc.hooked}）。
 */
public final class PathJob implements PathWorld {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ThreadLocal<PathJob> CURRENT = new ThreadLocal<>();
    /** 区域在起点、终点外面再留多少格（水平 / 竖直）：绕路的余地。 */
    private static final int MARGIN_XZ = 20, MARGIN_Y = 12;

    final GdynNpc npc;
    final BlockPos goal;
    private final BlockPos start;
    private MarchField field;
    private boolean shared;
    volatile boolean cancelled;
    private static final PathType[] TYPES = PathType.values();
    private static final BoundingBox[] NO_BUILDINGS = new BoundingBox[0];
    private static final boolean[] NO_DOORS = new boolean[0];

    void trySharing(ServerLevel level) {
        if (buildings.length == 0 && policy == PathPolicy.NONE
                && com.gaodynasty.gdynworld.api.script.Movement.current() instanceof com.gaodynasty.gdynworld.internal.npc.ai.move.MoveTree tree
                && tree.permitsMarchField())
            field = MarchField.request(level, npc, start, goal, range, tree.groupedCombat());
    }

    BoundingBox searchBounds() { return region.box(); }

    boolean usedField() { return shared; }

    boolean validRoute(ServerLevel level, boolean sharing) {
        return !shared || (sharing && start.equals(npc.blockPosition()) && npc.pathPolicy() == policy
                && npc.getBbWidth() <= .95f && npc.getBbHeight() <= 2 && field.current(level));
    }
    final int accuracy;
    private final float range;
    private final SnapshotRegion region;
    private final float[] malus;
    private final float maxUpStep;
    private final int maxFall;
    private final PathPolicy policy;
    private final boolean bridge;
    private final BoundingBox[] buildings;
    private final boolean[] doors;
    private final DigTask.DigSpeed dig;
    private final boolean canPassDoors, canOpenDoors, canFloat, canWalkOverFences;
    private final int maxNodes;

    @Nullable
    Path path;
    Map<Long, Clearing.Action> actions = Map.of();

    private PathJob(GdynNpc npc, ServerLevel level, BlockPos goal, int accuracy, float range, int maxNodes, NodeEvaluator flags) {
        this.npc = npc;
        this.goal = goal;
        this.accuracy = accuracy;
        this.range = range;
        this.maxNodes = maxNodes;
        BlockPos from = npc.blockPosition();
        start = from.immutable();
        int reach = (int) range + 8;   // 原版的区域：起点四周 range + 8
        BoundingBox box = new BoundingBox(
                Math.max(from.getX() - reach, Math.min(from.getX(), goal.getX()) - MARGIN_XZ),
                Math.max(from.getY() - reach, Math.min(from.getY(), goal.getY()) - MARGIN_Y),
                Math.max(from.getZ() - reach, Math.min(from.getZ(), goal.getZ()) - MARGIN_XZ),
                Math.min(from.getX() + reach, Math.max(from.getX(), goal.getX()) + MARGIN_XZ),
                Math.min(from.getY() + reach, Math.max(from.getY(), goal.getY()) + MARGIN_Y),
                Math.min(from.getZ() + reach, Math.max(from.getZ(), goal.getZ()) + MARGIN_XZ));
        region = new SnapshotRegion(level, from, box);
        PathType[] types = TYPES;
        malus = new float[types.length];
        for (PathType t : types) {
            malus[t.ordinal()] = npc.getPathfindingMalus(t);
        }
        maxUpStep = npc.maxUpStep();
        maxFall = npc.getMaxFallDistance();
        policy = npc.pathPolicy();
        bridge = policy.place && Clearing.bridgeBlock(npc) != null;
        var candidates = candidates(BuildingManager.get(level), box);
        if (candidates.isEmpty()) {
            buildings = NO_BUILDINGS;
            doors = NO_DOORS;
        } else {
            buildings = new BoundingBox[candidates.size()];
            doors = new boolean[buildings.length];
            int i = 0;
            for (BuildingInstance b : candidates) {
                buildings[i] = b.bounds();
                doors[i++] = allowedDoor(level, b);
            }
        }
        dig = DigTask.DigSpeed.of(npc, true);
        canPassDoors = flags.canPassDoors();
        canOpenDoors = flags.canOpenDoors();
        canFloat = flags.canFloat();
        canWalkOverFences = flags.canWalkOverFences();
    }

    private boolean allowedDoor(ServerLevel level, BuildingInstance b) {
        return PathWorld.allowed(npc, level, b);
    }

    /** 主线程下单。 */
    static PathJob create(GdynNpc npc, ServerLevel level, BlockPos goal, int accuracy, float range, int maxNodes, NodeEvaluator flags) {
        return new PathJob(npc, level, goal, accuracy, range, maxNodes, flags);
    }

    // BuildingManager.near deduplicates chunk buckets but may change the order of
    // equal-volume overlaps. Preserve the original door priority in that rare case.
    private static List<BuildingInstance> candidates(BuildingManager manager, BoundingBox box) {
        var all = manager.all();
        if (all.isEmpty()) return List.of();
        if (all.size() > 16) {
            double radius = Math.max(box.getXSpan(), box.getZSpan()) * 0.5;
            var local = manager.near(net.minecraft.world.phys.Vec3.atCenterOf(box.getCenter()), radius + 1);
            local.removeIf(b -> !b.bounds().intersects(box));
            if (local.size() < 2) return local;
            if (local.size() <= 16) {
                boolean tie = false;
                for (int i = 1; i < local.size() && !tie; i++) {
                    var a = local.get(i).bounds();
                    for (int j = 0; j < i; j++) {
                        var b = local.get(j).bounds();
                        if (a.intersects(b) && volume(a) == volume(b)) { tie = true; break; }
                    }
                }
                if (!tie) return local;
            }
        }
        List<BuildingInstance> matches = new ArrayList<>();
        for (BuildingInstance b : all) if (b.bounds().intersects(box)) matches.add(b);
        return matches;
    }

    private static long volume(BoundingBox b) {
        return (long)b.getXSpan() * b.getYSpan() * b.getZSpan();
    }

    /** 后台线程：跑原版寻路。不会抛出（出错当没找到路）。 */
    PathJob run() {
        CURRENT.set(this);
        try {
            if (cancelled) return this;
            if (field != null) {
                path = field.route(start, goal, range, accuracy);
                if (path != null) {
                    shared = true;
                    return this;
                }
            }
            if (cancelled) return this;
            NpcNodeEvaluator evaluator = new NpcNodeEvaluator();
            evaluator.setCanPassDoors(canPassDoors);
            evaluator.setCanOpenDoors(canOpenDoors);
            evaluator.setCanFloat(canFloat);
            evaluator.setCanWalkOverFences(canWalkOverFences);
            path = new PathFinder(evaluator, maxNodes).findPath(region, npc, Set.of(goal), range, accuracy, 1.0F);
            actions = path != null ? evaluator.actions() : Map.of();
        } catch (Throwable t) {
            LOGGER.warn("Background pathfinding failed for {}", npc, t);
            path = null;
            actions = Map.of();
        } finally {
            CURRENT.remove();
        }
        return this;
    }

    /** 后台线程上正在给这个 NPC 寻路的那一单（不在后台线程、或者不是它返回 null）。 */
    @Nullable
    public static PathJob forThread(GdynNpc npc) {
        if (!Workers.onWorker()) {
            return null;
        }
        PathJob j = CURRENT.get();
        return j != null && j.npc == npc ? j : null;
    }

    /** 这一单正在跑（给寻路器用）。 */
    @Nullable
    static PathJob current() {
        return Workers.onWorker() ? CURRENT.get() : null;
    }

    public float malus(PathType type) {
        return malus[type.ordinal()];
    }

    public float maxUpStep() {
        return maxUpStep;
    }

    public int maxFall() {
        return maxFall;
    }

    // ---- PathWorld ----

    @Override
    public PathPolicy policy() {
        return policy;
    }

    @Override
    public boolean hasBridgeBlock() {
        return bridge;
    }

    /** 包含它的最小建筑（和 {@code BuildingManager.at} 一样取最小的），-1 = 没有。 */
    private int buildingAt(BlockPos pos) {
        int best = -1;
        long bestVolume = Long.MAX_VALUE;
        for (int i = 0; i < buildings.length; i++) {
            BoundingBox b = buildings[i];
            if (b.isInside(pos)) {
                long v = volume(b);
                if (v < bestVolume) {
                    best = i;
                    bestVolume = v;
                }
            }
        }
        return best;
    }

    @Override
    public boolean inBuilding(BlockPos pos) {
        return buildingAt(pos) >= 0;
    }

    @Override
    public boolean doorAllowed(BlockPos pos) {
        int i = buildingAt(pos);
        return i < 0 || doors[i];
    }

    @Override
    public float digPerTick(BlockGetter level, BlockPos pos, BlockState state) {
        return dig.perTick(level, pos, state);
    }

    int sections() {
        return region.sectionCount();
    }

    static Map<Long, Clearing.Action> copy(Map<Long, Clearing.Action> m) {
        return new HashMap<>(m);
    }
}
