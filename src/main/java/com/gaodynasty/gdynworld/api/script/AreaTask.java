package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.JoinTask;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import com.gaodynasty.gdynworld.internal.npc.task.Task;
import com.gaodynasty.gdynworld.internal.npc.task.TaskManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Function;

/**
 * 上层任务（分层任务的上一层）：管<b>一组区块</b>（比如「这几个区块是战斗区块」），不直接控制任何 NPC，低频看一眼这些区块，再派底层任务。
 * <ul>
 *   <li>区块可以加减（{@link #addChunk} / {@link #removeChunk}），两个上层任务碰到一起可以合并（{@link #absorb}：区块和派出的子任务都转过来）。</li>
 *   <li>底层任务照旧是 {@link Task}（每人自己的行为树）。上层用 {@link #child} 派子任务、{@link #assign} 让 NPC 自主加入。
 *       一个任务可以有好几个父任务，上层任务自己也可以有父任务（{@link #parentOf}），所有父任务都结束了子任务才取消。</li>
 *   <li>派的活算 NPC 的<b>自主</b>决策（{@code Autonomy}，同一把优先级尺子）：玩家的命令马上顶掉它，听令（H）的 NPC 不派。</li>
 *   <li>所有区块都在远处（逻辑 LOD 是 HIGH）时不决策；区块都卸载了就结束。</li>
 *   <li>读有谁用 {@link #living()}（区块普查，大家共用一份），读谁在打谁用 {@code Targets}。</li>
 * </ul>
 * 和区块脚本没有绑定：谁都可以开（区块脚本 {@code onWake} 里、世界脚本、技能的 cast……）。按区块查用 {@link #covering}。
 */
public abstract class AreaTask extends Task {
    /** 每个维度：区块 → 管着它的上层任务。 */
    private static final Map<ServerLevel, Map<Long, Set<UUID>>> BY_CHUNK = new WeakHashMap<>();

    private final Set<Long> chunks = new LinkedHashSet<>();
    private boolean done;
    private final long phase;

    protected AreaTask(ServerLevel level, String kind, Set<Long> chunks) {
        super(level, new Key(kind, new Object()));
        this.phase = Math.floorMod(id.hashCode(), 20);   // 错开各个上层任务决策的那一刻
        markInUse();   // 没人「加入」它，别当成空任务清掉
        chunks.forEach(this::addChunk);
    }

    /** 多少刻决策一次（默认 20 刻 = 1 秒）。 */
    protected int interval() {
        return 20;
    }

    /** 决策一次：看这些区块里的情况，派子任务、加减区块、合并。 */
    protected abstract void decide();

    /** 结束（派的子任务没有别的父任务了就一起取消）。 */
    protected final void end() {
        done = true;
        unindexAll();
    }

    // ---- 区块 ----

    public final Set<Long> chunks() {
        return Collections.unmodifiableSet(chunks);
    }

    public final void addChunk(long chunk) {
        if (chunks.add(chunk)) {
            BY_CHUNK.computeIfAbsent(level, l -> new HashMap<>()).computeIfAbsent(chunk, k -> new LinkedHashSet<>()).add(id);
        }
    }

    public final void removeChunk(long chunk) {
        if (chunks.remove(chunk)) {
            Map<Long, Set<UUID>> map = BY_CHUNK.get(level);
            Set<UUID> s = map != null ? map.get(chunk) : null;
            if (s != null && s.remove(id) && s.isEmpty()) {
                map.remove(chunk);
            }
        }
    }

    public final boolean covers(long chunk) {
        return chunks.contains(chunk);
    }

    /** 这些区块的大致中心（区块中心的平均，y 是 0）。 */
    public final Vec3 center() {
        if (chunks.isEmpty()) {
            return Vec3.ZERO;
        }
        double x = 0, z = 0;
        for (long c : chunks) {
            x += (ChunkPos.getX(c) << 4) + 8;
            z += (ChunkPos.getZ(c) << 4) + 8;
        }
        return new Vec3(x / chunks.size(), 0, z / chunks.size());
    }

    /**
     * 合并：把 {@code other} 的区块、它派的子任务都转到这里，然后结束 {@code other}（它的子任务不会因此取消，因为这里也是它们的父任务了）。
     */
    public final void absorb(AreaTask other) {
        if (other == this || other.done) {
            return;
        }
        TaskManager m = TaskManager.get(level);
        for (Task c : other.children()) {
            m.adopt(this, c);
            m.disown(other, c);
        }
        for (long c : List.copyOf(other.chunks)) {
            other.removeChunk(c);
            addChunk(c);
        }
        other.end();
    }

    /** 管着这个区块的、这一种的上层任务（没有就是 null；有好几个时给第一个）。 */
    @Nullable
    public static <T extends AreaTask> T covering(ServerLevel level, Class<T> type, long chunk) {
        Map<Long, Set<UUID>> map = BY_CHUNK.get(level);
        if (map == null) {
            return null;
        }
        TaskManager m = TaskManager.get(level);
        for (UUID id : map.getOrDefault(chunk, Set.of())) {
            Task t = m.byId(id);
            if (type.isInstance(t)) {
                return type.cast(t);
            }
        }
        return null;
    }

    /** 管着这个区块的所有上层任务。 */
    public static List<AreaTask> covering(ServerLevel level, long chunk) {
        List<AreaTask> out = new ArrayList<>();
        Map<Long, Set<UUID>> map = BY_CHUNK.get(level);
        if (map != null) {
            TaskManager m = TaskManager.get(level);
            for (UUID id : map.getOrDefault(chunk, Set.of())) {
                if (m.byId(id) instanceof AreaTask a) {
                    out.add(a);
                }
            }
        }
        return out;
    }

    // ---- 读 ----

    public final ServerLevel level() {
        return level;
    }

    /** 这些区块里的活体（区块普查，最多晚半秒）。 */
    public final List<LivingEntity> living() {
        List<LivingEntity> out = new ArrayList<>();
        for (long c : chunks) {
            out.addAll(ChunkCensus.in(level, c));
        }
        return out;
    }

    /** 这些区块里活着的 NPC。 */
    public final List<GdynNpc> npcs() {
        List<GdynNpc> out = new ArrayList<>();
        for (LivingEntity e : living()) {
            if (e instanceof GdynNpc npc && npc.isAlive()) {
                out.add(npc);
            }
        }
        return out;
    }

    // ---- 派活 ----

    /** 派一个子任务。 */
    public final <T extends Task> T child(Function<ServerLevel, T> factory) {
        return TaskManager.get(level).createChild(this, factory);
    }

    /** 让一个已有的任务也归自己管（多一个父任务）。 */
    public final void adopt(Task task) {
        TaskManager.get(level).adopt(this, task);
    }

    /** 让自己也归 {@code parent} 管（上层任务的上层，比如整条战线）。 */
    public final void parentOf(AreaTask parent) {
        TaskManager.get(level).adopt(parent, this);
    }

    /** 自己派的（或收养的）、还有效的子任务。 */
    public final List<Task> children() {
        return TaskManager.get(level).children(this);
    }

    /** 子任务里种类和身份是这个的（比如「打这个敌人的那个攻击任务」）。 */
    @Nullable
    public final Task childOf(String kind, Object identity) {
        for (Task t : children()) {
            if (t.key.kind().equals(kind) && t.key.identity().equals(identity)) {
                return t;
            }
        }
        return null;
    }

    /**
     * 让这个 NPC 自主加入一个任务（优先级 {@code priority}，和 {@code Autonomy} 同一把尺子）。比手上的事不急、在听令就不加入，返回 false。
     * 已经在这个任务里的直接返回 true。
     */
    public final boolean assign(GdynNpc npc, Task task, int priority) {
        if (task.participants().contains(npc.getUUID())) {
            return true;
        }
        TaskManager m = TaskManager.get(level);
        m.pend(task, npc);
        if (npc.runAutonomous(new JoinTask(task.id, null), priority)) {
            return true;
        }
        m.unpend(task, npc);
        return false;
    }

    /** 让这个 NPC 自主做一件不属于共享任务的事（撤退、站位这类）。 */
    public final boolean order(GdynNpc npc, NpcTask task, int priority) {
        return npc.runAutonomous(task, priority);
    }

    @Override
    public void cancel() {   // 被父任务取消：区块索引也撤掉
        super.cancel();
        unindexAll();
    }

    // ---- 引擎 ----

    private void unindexAll() {
        for (long c : List.copyOf(chunks)) {
            removeChunk(c);
        }
    }

    @Override
    protected final void tickShared() {
        if (done) {
            return;
        }
        long now = level.getGameTime();
        if ((now + phase) % Math.max(1, interval()) != 0) {
            return;
        }
        chunks.removeIf(c -> {   // 卸载了的区块不管了
            if (level.hasChunk(ChunkPos.getX(c), ChunkPos.getZ(c))) {
                return false;
            }
            Map<Long, Set<UUID>> map = BY_CHUNK.get(level);
            Set<UUID> s = map != null ? map.get(c) : null;
            if (s != null && s.remove(id) && s.isEmpty()) {
                map.remove(c);
            }
            return true;
        });
        if (chunks.isEmpty()) {
            done = true;
            return;
        }
        boolean near = false;
        for (long c : chunks) {
            if (Lod.atChunk(level, c) != Lod.HIGH) {
                near = true;
                break;
            }
        }
        if (near) {
            decide();
        }
    }

    @Override
    protected final NpcTask behaviour(GdynNpc npc) {
        return null;   // 上层任务没人「加入」，它只派子任务
    }

    @Override
    public final boolean finished() {
        return done;
    }

    @Override
    protected final boolean keepWhenEmpty() {
        return true;
    }
}
