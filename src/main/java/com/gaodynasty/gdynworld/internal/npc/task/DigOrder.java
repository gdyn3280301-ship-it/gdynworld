package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * A dig work site: a set of blocks to break, registered in {@link WorkSites} so other NPCs can
 * join it and players can see/cancel it. Each worker claims one block at a time (top layers
 * first, then nearest). The site ends when it's dug out or its last worker leaves.
 */
public final class DigOrder implements WorkSite {
    private final UUID id = UUID.randomUUID();
    private final ServerLevel level;
    private final Set<BlockPos> pending = new LinkedHashSet<>();
    private final Set<BlockPos> claimed = new HashSet<>();
    private final Set<Integer> workers = new HashSet<>();

    /** The building this site takes down, or null. */
    @Nullable
    private UUID building;

    @Nullable
    public UUID building() {
        return building;
    }

    /** A dig site that demolishes a building. */
    public DigOrder(ServerLevel level, Collection<BlockPos> blocks, UUID building) {
        this(level, blocks);
        this.building = building;
    }

    public DigOrder(ServerLevel level, Collection<BlockPos> blocks) {
        this.level = level;
        for (BlockPos pos : blocks) {
            pending.add(pos.immutable());
        }
    }

    @Override
    public UUID id() {
        return id;
    }

    public ServerLevel level() {
        return level;
    }

    @Override
    public Kind kind() {
        return Kind.DIG;
    }

    @Override
    public NpcTask newTask() {
        return new DigTask(this);
    }

    /** Ended: nothing left, or nobody working on it. */
    @Override
    public boolean isFinished() {
        return pending.isEmpty() || workers.isEmpty();
    }

    @Override
    public void join(GdynNpc npc) {
        workers.add(npc.getId());
        WorkSites.get(level).markDirty();
    }

    @Override
    public void leave(GdynNpc npc) {
        workers.remove(npc.getId());
        WorkSites.get(level).markDirty();
    }

    @Override
    public Set<Integer> workerIds() {
        return workers;
    }

    /** Remaining blocks (for syncing to clients). */
    @Override
    public List<BlockPos> remaining() {
        return new ArrayList<>(pending);
    }

    public boolean contains(BlockPos pos) {
        return pending.contains(pos);
    }

    /** True if this block still needs breaking. */
    public boolean wants(BlockPos pos) {
        return pending.contains(pos) && breakable(level, pos);
    }

    /** Can an NPC break this block at all? (not air, not a fluid, not bedrock-like) */
    public static boolean breakable(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return !state.isAir() && !(state.getBlock() instanceof LiquidBlock) && state.getDestroySpeed(level, pos) >= 0.0F;
    }

    /**
     * Claims the best free block for an NPC at {@code from}: highest layer first (so nobody digs
     * out the ground under the others), then the closest. Returns null when nothing is left.
     */
    @Nullable
    public BlockPos claim(Vec3 from, Set<BlockPos> skip) {
        List<BlockPos> gone = new ArrayList<>();
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (BlockPos pos : pending) {
            if (!level.isLoaded(pos)) {
                continue;
            }
            if (!breakable(level, pos)) {
                gone.add(pos);
                continue;
            }
            if (claimed.contains(pos) || skip.contains(pos)) {
                continue;
            }
            double score = -pos.getY() * 10000.0 + pos.distToCenterSqr(from);
            if (score < bestScore) {
                bestScore = score;
                best = pos;
            }
        }
        if (!gone.isEmpty()) {
            gone.forEach(pending::remove);
            WorkSites.get(level).markDirty();
        }
        if (best != null) {
            claimed.add(best);
        }
        return best;
    }

    public void release(BlockPos pos) {
        claimed.remove(pos);
    }

    public void done(BlockPos pos) {
        claimed.remove(pos);
        pending.remove(pos);
        WorkSites.get(level).markDirty();
    }
}
