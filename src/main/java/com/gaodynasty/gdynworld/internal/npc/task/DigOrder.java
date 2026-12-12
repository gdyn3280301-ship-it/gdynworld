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
 * 挖掘 工地：一组要破碎的方块，注册在 {@link WorkSites},这样其他NPC可以加入它，玩家可以 see/cancel它。每个工人一次要求一个块 (顶层先，
 * 然后最接近).当它被挖出来或最后一个工人离开时，该网站结束。
 */
public final class DigOrder extends com.gaodynasty.gdynworld.internal.exec.Group implements WorkSite {
    public static final String KIND = "lordera:dig";
    private final Set<BlockPos> pending = new LinkedHashSet<>();
    private final Set<BlockPos> claimed = new HashSet<>();
    private final Set<Integer> workers = new HashSet<>();

    /** 这座场地的建筑被拆除，或null。 */
    @Nullable
    private UUID building;

    @Nullable
    public UUID building() {
        return building;
    }

    /** 一个挖掘场地，摧毁了一个建筑物。 */
    public DigOrder(ServerLevel level, Collection<BlockPos> blocks, UUID building) {
        this(level, blocks);
        this.building = building;
    }

    /** 框选出来的区域（同一区域再提交复用这个工地）；拆建筑这类不是框选的是 null。 */
    @Nullable
    private net.minecraft.world.level.levelgen.structure.BoundingBox box;

    @Nullable
    public net.minecraft.world.level.levelgen.structure.BoundingBox box() {
        return box;
    }

    /** 框选的挖掘工地。 */
    public DigOrder(ServerLevel level, Collection<BlockPos> blocks, net.minecraft.world.level.levelgen.structure.BoundingBox box) {
        this(level, blocks);
        this.box = box;
    }

    public DigOrder(ServerLevel level, Collection<BlockPos> blocks) {
        super(level, new Key(KIND, new Object()));
        for (BlockPos pos : blocks) {
            pending.add(pos.immutable());
        }
    }

    @Override
    public UUID id() {
        return id;
    }

    /** 包含这个方块（还没挖）。 */
    public boolean covers(BlockPos pos) {
        return pending.contains(pos);
    }

    public ServerLevel level() {
        return level;
    }

    @Override
    public Kind kind() {
        return Kind.DIG;
    }

    @Override
    public com.gaodynasty.gdynworld.internal.npc.ai.Node newTask() {
        return new DigTask(this);
    }

    /** 方块都挖完了。 */
    @Override
    public boolean finished() {
        return pending.isEmpty();
    }

    /** 还有人在挖（直接领了挖掘任务的也算）就留着。 */
    @Override
    protected boolean keepWhenEmpty() {
        return !workers.isEmpty();
    }

    @Override
    protected com.gaodynasty.gdynworld.internal.npc.ai.Node member(GdynNpc npc) {
        return newTask();
    }

    /** 挖完、取消，或者没人了。 */
    @Override
    public boolean isFinished() {
        return ended();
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

    /** 剩余块 (用于同步客户端). */
    @Override
    public List<BlockPos> remaining() {
        return new ArrayList<>(pending);
    }

    public boolean contains(BlockPos pos) {
        return pending.contains(pos);
    }

    /** 如果这个块还需要破裂的话，这是真的。 */
    public boolean wants(BlockPos pos) {
        return pending.contains(pos) && breakable(level, pos);
    }

    /** 一个 NPC能打破这个块吗? */
    public static boolean breakable(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return !state.isAir() && !(state.getBlock() instanceof LiquidBlock) && state.getDestroySpeed(level, pos) >= 0.0F;
    }

    /**
     * 为位于 {@code from} 的 NPC 认领最合适的未分配方块。优先挖最高一层，避免挖空其他 NPC 脚下的地面，再按距离选最近的方块。没有剩余目标时返回 null。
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
