package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A build work site: target block states per position. Workers raise the next cell near them,
 * only where placing is possible right now:
 * <ul>
 *   <li>the cell is empty/replaceable (never overwrites solid blocks);</li>
 *   <li>no entity stands in it (never pushes anyone; workers of the site step out of unbuilt
 *       cells on their own, see {@link BuildTask});</li>
 *   <li>it touches support: a solid neighbour, so bridges grow outward from an edge;</li>
 *   <li>the worker has the block's item in its backpack.</li>
 * </ul>
 * A cell that can't be placed right now is only skipped for a while, never forever. Lowest layer
 * first, then nearest. A site may belong to a building (repair / construction of it).
 */
public final class BuildOrder implements WorkSite {
    private final UUID id = UUID.randomUUID();
    private final ServerLevel level;
    @Nullable
    private final UUID building;
    private final Map<BlockPos, BlockState> pending = new LinkedHashMap<>();
    private final Set<Integer> workers = new HashSet<>();
    private long lastProgress;

    public BuildOrder(ServerLevel level, Map<BlockPos, BlockState> targets) {
        this(level, targets, null);
    }

    public BuildOrder(ServerLevel level, Map<BlockPos, BlockState> targets, @Nullable UUID building) {
        this.level = level;
        this.building = building;
        this.lastProgress = level.getGameTime();
        targets.forEach((pos, state) -> pending.put(pos.immutable(), state));
    }

    public ServerLevel level() {
        return level;
    }

    /** The building this site constructs, or null for plain blocks. */
    @Nullable
    public UUID building() {
        return building;
    }

    @Override
    public UUID id() {
        return id;
    }

    @Override
    public Kind kind() {
        return Kind.BUILD;
    }

    @Override
    public NpcTask newTask() {
        return new BuildTask(this);
    }

    @Override
    public boolean isFinished() {
        return pending.isEmpty() || workers.isEmpty();
    }

    @Override
    public Set<Integer> workerIds() {
        return workers;
    }

    @Override
    public void join(GdynNpc npc) {
        if (workers.isEmpty()) {
            lastProgress = level.getGameTime(); // a fresh crew gets a fresh patience window
        }
        workers.add(npc.getId());
        WorkSites.get(level).markDirty();
    }

    @Override
    public void leave(GdynNpc npc) {
        workers.remove(npc.getId());
        WorkSites.get(level).markDirty();
    }

    @Override
    public List<BlockPos> remaining() {
        return new ArrayList<>(pending.keySet());
    }

    /** Game time of the last block placed (by anyone) on this site. */
    public long lastProgress() {
        return lastProgress;
    }

    @Nullable
    public BlockState target(BlockPos pos) {
        return pending.get(pos);
    }

    public boolean isPending(BlockPos pos) {
        return pending.containsKey(pos);
    }

    /** Whether this box (an entity) touches a cell that still has to be built. */
    public boolean overlapsPending(AABB box) {
        for (BlockPos pos : BlockPos.betweenClosed(
                BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX - 1.0E-4, box.maxY - 1.0E-4, box.maxZ - 1.0E-4))) {
            if (pending.containsKey(pos)) {
                return true;
            }
        }
        return false;
    }

    /** Placeable right now, ignoring materials. */
    public boolean canPlaceNow(BlockPos pos, BlockState state) {
        if (!level.isLoaded(pos)) {
            return false;
        }
        BlockState current = level.getBlockState(pos);
        if (!current.canBeReplaced() && !needsSwap(pos, state)) {
            return false;
        }
        if (!level.isUnobstructed(state, pos, CollisionContext.empty()) || !state.canSurvive(level, pos)) {
            return false;
        }
        if (building != null) {
            return true; // buildings follow their blueprint (they may float); layers go up in order anyway
        }
        for (Direction side : Direction.values()) {
            if (!level.getBlockState(pos.relative(side)).canBeReplaced()) {
                return true; // plain blocks need support: bridges grow out from an edge
            }
        }
        return false;
    }

    /**
     * The cell this worker should raise next: placeable now, it has the material, within its work
     * range. Lowest layer first, then nearest. Already-built cells are dropped on the way.
     */
    @Nullable
    public BlockPos next(GdynNpc npc, Map<BlockPos, Long> skipUntil, double range, double height) {
        return pick(npc, skipUntil, range, height);
    }

    /** Nearest cell this worker could raise if it walked there (has material, placeable now), or null. */
    @Nullable
    public BlockPos nearestPlaceable(GdynNpc npc, Map<BlockPos, Long> skipUntil) {
        return pick(npc, skipUntil, Double.MAX_VALUE, Double.MAX_VALUE);
    }

    @Nullable
    private BlockPos pick(GdynNpc npc, Map<BlockPos, Long> skipUntil, double range, double height) {
        List<BlockPos> satisfied = new ArrayList<>();
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        Vec3 from = npc.position();
        boolean nearOnly = range != Double.MAX_VALUE;
        for (Map.Entry<BlockPos, BlockState> entry : pending.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState state = entry.getValue();
            if (level.isLoaded(pos) && com.gaodynasty.gdynworld.internal.building.Dyeables.matches(level.getBlockState(pos), state)) {
                satisfied.add(pos);
                continue;
            }
            double flat = BuildTask.horizontal(from, pos);
            if (flat > range || Math.abs(pos.getY() + 0.5 - from.y) > height || skipUntil.containsKey(pos)) {
                continue;
            }
            if (!hasItem(npc, state) || !canPlaceNow(pos, state)) {
                continue;
            }
            double score = nearOnly ? pos.getY() * 1000.0 + flat : flat * 1000.0 + pos.getY();
            if (score < bestScore) {
                bestScore = score;
                best = pos;
            }
        }
        if (!satisfied.isEmpty()) {
            satisfied.forEach(pending::remove);
            lastProgress = level.getGameTime();
            WorkSites.get(level).markDirty();
        }
        return best;
    }

    /** Materials still needed vs. what the current workers carry. */
    public List<com.gaodynasty.gdynworld.internal.building.Materials.Entry> materials() {
        List<GdynNpc> crew = new ArrayList<>();
        for (int workerId : workers) {
            if (level.getEntity(workerId) instanceof GdynNpc npc) {
                crew.add(npc);
            }
        }
        return com.gaodynasty.gdynworld.internal.building.Materials.compare(
                com.gaodynasty.gdynworld.internal.building.Materials.required(pending.values()),
                com.gaodynasty.gdynworld.internal.building.Materials.carried(crew));
    }

    /**
     * A building cell holding the wrong block: it is taken out first (vanilla break, drops to the
     * worker's backpack), then the right one goes in. Never blocks with contents (chests...) or unbreakable ones.
     */
    public boolean needsSwap(BlockPos pos, BlockState target) {
        if (building == null) {
            return false;
        }
        BlockState current = level.getBlockState(pos);
        return !current.canBeReplaced() && !com.gaodynasty.gdynworld.internal.building.Dyeables.matches(current, target) && !current.hasBlockEntity()
                && current.getDestroySpeed(level, pos) >= 0.0F;
    }

    /** Whether any remaining cell is one this worker has material for. */
    public boolean hasWorkFor(GdynNpc npc) {
        for (BlockState state : pending.values()) {
            if (hasItem(npc, state)) {
                return true;
            }
        }
        return false;
    }

    static boolean hasItem(GdynNpc npc, BlockState state) {
        Item item = state.getBlock().asItem();
        var backpack = npc.backpack();
        for (int i = 0; i < backpack.getSlots(); i++) {
            if (com.gaodynasty.gdynworld.internal.building.Dyeables.fits(backpack.getStackInSlot(i), state)) {
                return true;
            }
        }
        return false;
    }

    public void done(BlockPos pos) {
        pending.remove(pos);
        lastProgress = level.getGameTime();
        WorkSites.get(level).markDirty();
    }
}
