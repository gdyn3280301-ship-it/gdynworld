package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.exec.Authority;
import com.gaodynasty.gdynworld.internal.exec.Behavior;
import com.gaodynasty.gdynworld.internal.exec.Behaviors;
import com.gaodynasty.gdynworld.internal.exec.Branch;
import com.gaodynasty.gdynworld.internal.exec.Dispatch;
import com.gaodynasty.gdynworld.internal.exec.Executor;
import com.gaodynasty.gdynworld.internal.exec.Group;
import com.gaodynasty.gdynworld.internal.exec.Groups;
import com.gaodynasty.gdynworld.internal.exec.SharedResources;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 上层调度者（抽象的执行者）：战斗、攻城、主调度器这类不对应实体的行动。和 NPC 一样有自己的执行器和树
 * （{@link #root}，默认每 {@link #interval} 刻决策一次 {@link #decide}），通过派单（{@link #dispatch}）把个体动作交给 NPC，
 * NPC 的树只跑收到的个体动作。
 * <ul>
 *   <li>派单按自主的规则仲裁（比 NPC 手上冲突的都急才接、听令不接、玩家命令顶掉它）；每张单有回执（{@link #onReceipt}），
 *       撤单只撤那张单的分支（{@link #revoke}）。</li>
 *   <li>授权（{@link #authorize}）：临时接管一组 NPC，主调度器的普通派单避开它们；结束时收回，NPC 回到主调度器。
 *       没授权就派单时自动先申请授权（被别的上层拿着就派不了）。</li>
 *   <li>可以管一组区块（{@link #addChunk}，按区块查 {@link #covering}）：区块都在远处（逻辑 LOD 是 HIGH）时不决策，区块都卸载了就结束；
 *       卸载期间不派新单，重新加载后复核目标和人员再派。</li>
 *   <li>两个上层碰到一起可以合并（{@link #absorb}：区块、单子、授权都转过来）。</li>
 * </ul>
 * 开一个：{@code Coordinator.start(level, new MyBattle(level, chunks))}。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public abstract class Coordinator {
    private static final Map<ServerLevel, Map<UUID, Coordinator>> ALL = PerLevel.map();
    private static final Map<ServerLevel, Map<Long, Set<UUID>>> BY_CHUNK = PerLevel.map();

    public final UUID id;
    public final String kind;
    protected final ServerLevel level;
    private final Executor<Coordinator> exec;
    private final Set<Long> chunks = new LinkedHashSet<>();
    private final long phaseOffset;
    private boolean ended;
    private boolean started;

    protected Coordinator(ServerLevel level, String kind) {
        this(level, kind, UUID.randomUUID());
    }

    protected Coordinator(ServerLevel level, String kind, UUID id) {
        this.level = level;
        this.kind = kind;
        this.id = id;
        this.phaseOffset = Math.floorMod(id.hashCode(), 20);
        this.exec = new Executor<>(new Executor.Host<>() {
            @Override
            public Coordinator actor() {
                return Coordinator.this;
            }

            @Override
            public long whole() {
                return 1L;
            }

            @Override
            public SharedResources shared() {
                return SharedResources.get(level);
            }
        });
    }

    // ---- 开、结束 ----

    public static <T extends Coordinator> T start(ServerLevel level, T c) {
        ALL.computeIfAbsent(level, l -> new LinkedHashMap<>()).put(c.id, c);
        Coordinator self = c;
        self.started = true;
        self.exec.submit(Branch.of(self.root()).origin(Command.script(Command.Enqueue.APPEND)).key("lordera:root"));
        self.onStart();
        return c;
    }

    protected void onStart() {}

    protected void onEnd() {}

    /** 结束：撤掉派出去的全部单子，收回授权，撤掉区块索引。 */
    public final void end() {
        if (ended) {
            return;
        }
        ended = true;
        Dispatch.get(level).revokeAll(id);
        Authority.get(level).revokeAll(id);
        for (long c : List.copyOf(chunks)) {
            removeChunk(c);
        }
        exec.clear();
        onEnd();
    }

    public final boolean ended() {
        return ended;
    }

    public final ServerLevel level() {
        return level;
    }

    public final Executor<Coordinator> exec() {
        return exec;
    }

    /** 这一层的树。默认每 {@link #interval} 刻（错开）在区块不在远处时决策一次。 */
    protected Behavior<Coordinator> root() {
        return Behaviors.action("", c -> {
            if ((level.getGameTime() + phaseOffset) % Math.max(1, interval()) == 0) {
                c.tickDecide();
            }
            return Behavior.Status.RUNNING;
        });
    }

    protected int interval() {
        return 20;
    }

    /** 决策一次（默认树调）。 */
    protected void decide() {}

    /** 派出的单子状态变了（接受、开始、结束）。默认什么也不做。 */
    protected void onReceipt(Dispatch.Ticket ticket) {}

    private void tickDecide() {
        if (!chunks.isEmpty()) {
            chunks.removeIf(c -> {
                if (level.hasChunk(ChunkPos.getX(c), ChunkPos.getZ(c))) {
                    return false;
                }
                unindex(c);
                return true;
            });
            if (chunks.isEmpty()) {
                end();   // 区块都卸载了
                return;
            }
            boolean near = false;
            for (long c : chunks) {
                if (Lod.atChunk(level, c) != Lod.HIGH) {
                    near = true;
                    break;
                }
            }
            if (!near) {
                return;   // 都在远处：不决策
            }
        }
        decide();
    }

    // ---- 派单 ----

    /**
     * 派一个个体动作给 NPC（优先级和 {@link Autonomy} 同一把尺子）。不是主调度器的话先申请授权。
     * NPC 授权给了别人、在听令、手上有更急的冲突的事，返回 null。
     */
    @Nullable
    public final Dispatch.Ticket dispatch(GdynNpc npc, Node node, int priority) {
        return dispatch(npc, Branch.of(node), priority);
    }

    @Nullable
    public final Dispatch.Ticket dispatch(GdynNpc npc, Branch<GdynNpc> branch, int priority) {
        if (ended || !claims(npc)) {
            return null;
        }
        Dispatch.Ticket t = Dispatch.get(level).send(id, kind, npc, branch, priority, this::onReceipt);
        if (t == null && !main()) {
            releaseIfIdle(npc);
        }
        return t;
    }

    /** 派这个 NPC 加入一个分组（已经在里面的直接算成功）。 */
    public final boolean assign(GdynNpc npc, Group group, int priority) {
        return assign(npc, group, priority, null);
    }

    /** 同上，带任务类型（{@link Work}）。 */
    public final boolean assign(GdynNpc npc, Group group, int priority, @Nullable String work) {
        if (group.members().contains(npc.getUUID())) {
            return true;
        }
        return dispatch(npc, Groups.branch(npc, group, null).work(work), priority) != null;
    }

    /** 撤单（只撤这张单对应的分支）。 */
    public final void revoke(Dispatch.Ticket t) {
        Dispatch.get(level).revoke(t);
    }

    /** 撤掉派给这个 NPC 的全部单子。 */
    public final void revoke(GdynNpc npc) {
        for (Dispatch.Ticket t : Dispatch.get(level).between(id, npc.getUUID())) {
            revoke(t);
        }
    }

    /** 还有效的单子。 */
    public final List<Dispatch.Ticket> tickets() {
        return Dispatch.get(level).of(id);
    }

    /** 临时接管这个 NPC（主调度器的普通派单避开它）。被别的上层拿着返回 false。 */
    public final boolean authorize(GdynNpc npc) {
        return Authority.get(level).grant(id, npc.getUUID());
    }

    /** 交还一个 NPC。 */
    public final void release(GdynNpc npc) {
        Authority.get(level).revoke(id, npc.getUUID());
    }

    /** 主调度器（不申请授权，避开授权给别人的 NPC）。 */
    protected boolean main() {
        return false;
    }

    private boolean claims(GdynNpc npc) {
        Authority a = Authority.get(level);
        return main() ? a.allows(id, npc.getUUID()) : a.grant(id, npc.getUUID());
    }

    private void releaseIfIdle(GdynNpc npc) {
        if (Dispatch.get(level).between(id, npc.getUUID()).isEmpty()) {
            release(npc);
        }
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
            unindex(chunk);
        }
    }

    private void unindex(long chunk) {
        Map<Long, Set<UUID>> map = BY_CHUNK.get(level);
        Set<UUID> s = map != null ? map.get(chunk) : null;
        if (s != null && s.remove(id) && s.isEmpty()) {
            map.remove(chunk);
        }
    }

    public final boolean covers(long chunk) {
        return chunks.contains(chunk);
    }

    /** 这些区块的大致中心（y 是 0）。 */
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

    /** 这些区块里的活体（区块普查，按事件维护）。 */
    public final List<LivingEntity> living() {
        List<LivingEntity> out = new ArrayList<>();
        for (long c : chunks) {
            out.addAll(ChunkCensus.in(level, c));
        }
        return out;
    }

    public final List<GdynNpc> npcs() {
        List<GdynNpc> out = new ArrayList<>();
        for (LivingEntity e : living()) {
            if (e instanceof GdynNpc npc && npc.isAlive()) {
                out.add(npc);
            }
        }
        return out;
    }

    /** 合并：把 {@code other} 的区块、单子、授权都转到这里，然后结束 {@code other}（转过来的单子不撤）。 */
    public final void absorb(Coordinator other) {
        if (other == this || other.ended) {
            return;
        }
        Dispatch.get(level).transfer(other.id, id, this::onReceipt);
        Authority.get(level).transfer(other.id, id);
        for (long c : List.copyOf(other.chunks)) {
            other.removeChunk(c);
            addChunk(c);
        }
        other.end();
    }

    /** 管着这个区块的、这一种的上层（没有就是 null）。 */
    @Nullable
    public static <T extends Coordinator> T covering(ServerLevel level, Class<T> type, long chunk) {
        Map<Long, Set<UUID>> map = BY_CHUNK.get(level);
        Map<UUID, Coordinator> all = ALL.get(level);
        if (map == null || all == null) {
            return null;
        }
        for (UUID id : map.getOrDefault(chunk, Set.of())) {
            Coordinator c = all.get(id);
            if (type.isInstance(c) && !c.ended) {
                return type.cast(c);
            }
        }
        return null;
    }

    /** 这个维度里这一种的上层。 */
    public static <T extends Coordinator> List<T> all(ServerLevel level, Class<T> type) {
        List<T> out = new ArrayList<>();
        Map<UUID, Coordinator> all = ALL.get(level);
        if (all != null) {
            for (Coordinator c : all.values()) {
                if (type.isInstance(c) && !c.ended) {
                    out.add(type.cast(c));
                }
            }
        }
        return out;
    }

    @Nullable
    public static Coordinator byId(ServerLevel level, UUID id) {
        Map<UUID, Coordinator> all = ALL.get(level);
        return all != null ? all.get(id) : null;
    }

    // ---- 推进 ----

    @SubscribeEvent
    static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || com.gaodynasty.gdynworld.internal.npc.NpcClock.paused()) {
            return;
        }
        Map<UUID, Coordinator> all = ALL.get(level);
        if (all == null || all.isEmpty()) {
            return;
        }
        level.getProfiler().push("lordera:dispatch");
        try {
            for (Coordinator c : List.copyOf(all.values())) {
                if (!c.ended) {
                    c.exec.tick();
                    if (c.exec.idle()) {
                        c.end();   // 树跑完了
                    }
                }
                if (c.ended) {
                    all.remove(c.id);
                }
            }
        } finally {
            level.getProfiler().pop();
        }
    }
}
