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
 * 建筑工地：目标方块状态每处位置。工人在他们附近增加下一个格位，只有在现在可能放置的地方：
 * <ul>
 * <li>格位是 empty/replaceable (永远不会覆盖固体块); </li>
 * <li>没有实体在其中站立 (从来没有推动任何人。现场工人自行离开未建的格位，见 {@link BuildTask}); </li>
 * <li>它触及支持：一个坚固的邻居，所以桥梁从边缘向外生长。</li>
 * <li>工人的背包里有对应的方块物品。</li>
 * </ul>
 * 当前无法放置的格位只会暂时跳过，之后会再尝试。优先选择最低层，再选最近的格位。工地可与建筑关联，用于修复或建造。
 */
public final class BuildOrder extends com.gaodynasty.gdynworld.internal.exec.Group implements WorkSite {
    public static final String KIND = "lordera:build";
    @Nullable
    private final UUID building;
    private final Map<BlockPos, BlockState> pending = new LinkedHashMap<>();
    private final Set<Integer> workers = new HashSet<>();
    private long lastProgress;

    public BuildOrder(ServerLevel level, Map<BlockPos, BlockState> targets) {
        this(level, targets, null);
    }

    public BuildOrder(ServerLevel level, Map<BlockPos, BlockState> targets, @Nullable UUID building) {
        super(level, new Key(KIND, building != null ? building : new Object()));
        this.building = building;
        this.lastProgress = level.getGameTime();
        targets.forEach((pos, state) -> pending.put(pos.immutable(), state));
    }

    public ServerLevel level() {
        return level;
    }

    /** 返回该工地对应的建筑。普通方块工地返回 null。 */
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
    public com.gaodynasty.gdynworld.internal.npc.ai.Node newTask() {
        return new BuildTask(this);
    }

    @Override
    public boolean finished() {
        return pending.isEmpty();
    }

    @Override
    protected boolean keepWhenEmpty() {
        return !workers.isEmpty();
    }

    @Override
    protected com.gaodynasty.gdynworld.internal.npc.ai.Node member(GdynNpc npc) {
        return newTask();
    }

    /** 建完、取消，或者没人了。 */
    @Override
    public boolean isFinished() {
        return ended();
    }

    @Override
    public Set<Integer> workerIds() {
        return workers;
    }

    @Override
    public void join(GdynNpc npc) {
        if (workers.isEmpty()) {
            lastProgress = level.getGameTime(); // 一个新的船员得到了新的耐心窗口
        }
        workers.add(npc.getId());
        WorkSites.get(level).markDirty();
        com.gaodynasty.gdynworld.internal.economy.Logistics.touchSite(level, id(), building());
    }

    @Override
    public void leave(GdynNpc npc) {
        workers.remove(npc.getId());
        WorkSites.get(level).markDirty();
        com.gaodynasty.gdynworld.internal.economy.Logistics.touchSite(level, id(), building());
    }

    @Override
    public List<BlockPos> remaining() {
        return new ArrayList<>(pending.keySet());
    }

    /** 在本网站上 (任何人) 放置的最后一个方块的比赛时间。 */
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

    /** 这盒子 (一个实体) 是否触及一个尚未建造的格位。 */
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

    /** 现在可以安置，忽略材料。 */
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
            return true; // 建筑物遵循其 蓝图 (它们可以浮动); 层次无论如何都会上升顺序
        }
        for (Direction side : Direction.values()) {
            if (!level.getBlockState(pos.relative(side)).canBeReplaced()) {
                return true; // 平板块需要支持：桥梁从边上长出来
            }
        }
        return false;
    }

    /**
     * 这位工人应该接下来提升的格位：现在可以放置，它有材料，在工作范围内。最低层首先，然后是最近的。已经构建的格位在路上被放下。
     */
    @Nullable
    public BlockPos next(GdynNpc npc, Map<BlockPos, Long> skipUntil, double range, double height) {
        return pick(npc, skipUntil, range, height);
    }

    /** 返回最近的、工人到场后可建造的格位，要求材料齐全且当前能放置。无合适格位时返回 null。 */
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

    /** 现在的工人还需要的材料。 */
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
     * 建房室持有错误的方块：首先取出(原版断裂，倒在工人的背包上),然后右侧进入。从不以内装物(切片...)或不可拆卸物挡住。
     */
    public boolean needsSwap(BlockPos pos, BlockState target) {
        if (building == null) {
            return false;
        }
        BlockState current = level.getBlockState(pos);
        return !current.canBeReplaced() && !com.gaodynasty.gdynworld.internal.building.Dyeables.matches(current, target) && !current.hasBlockEntity()
                && current.getDestroySpeed(level, pos) >= 0.0F;
    }

    /** 这堆是否适用于任何剩余的格位。 */
    public boolean wants(net.minecraft.world.item.ItemStack stack) {
        for (BlockState state : pending.values()) {
            if (com.gaodynasty.gdynworld.internal.building.Dyeables.fits(stack, state)) {
                return true;
            }
        }
        return false;
    }

    public int pendingCount() {
        return pending.size();
    }

    /** 这工人是否有任何剩余的格位。 */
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
