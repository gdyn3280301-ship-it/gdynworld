package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * 每个维度的共享任务，只提供<b>显式</b>入口：
 * <ul>
 *   <li>{@link #create}：新建一个任务（谁加入由调用方决定）；</li>
 *   <li>{@link #find} / {@link #query}：查已有任务（比如「有没有在打这个目标的攻击任务」）；</li>
 *   <li>{@link #join}：按任务 ID 加入，原子地检查任务还有效、资格、容量、重复加入。</li>
 * </ul>
 * 复用不复用同目标的任务由调用方定：玩家命令由命令处理定，技能由 {@code cast} 定，自动调度由调度规则定。
 * 下命令时排队的人先登记为「待加入」（{@link #pend}），轮到时才真正加入；待加入的人也让任务保持存活。
 * <p>
 * 双向索引：任务 → 参与者（任务自己的成员表），NPC → 它参加 / 待加入的任务（{@link #tasksOf}），加入、退出、结束走同一个入口更新两边。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class TaskManager {
    private static final Map<ServerLevel, TaskManager> BY_LEVEL = new WeakHashMap<>();

    private final ServerLevel level;
    private final Map<UUID, Task> byId = new LinkedHashMap<>();
    private final List<Task> tickSnapshot = new ArrayList<>();
    private final List<Task> finishedThisTick = new ArrayList<>();
    /** NPC → 它参加或待加入的任务 ID。 */
    private final Map<UUID, Set<UUID>> byNpc = new HashMap<>();
    /** 父任务 → 它派出的子任务。 */
    private final Map<UUID, Set<UUID>> children = new HashMap<>();

    private TaskManager(ServerLevel level) {
        this.level = level;
    }

    public static TaskManager get(ServerLevel level) {
        return BY_LEVEL.computeIfAbsent(level, TaskManager::new);
    }

    // ---- 新建、查询 ----

    /** 登记一个已经建好的任务（工地这类自己 new 出来的）。 */
    public <T extends Task> T add(T t) {
        byId.put(t.id, t);
        return t;
    }

    /** 新建一个任务（还没有人）。 */
    public <T extends Task> T create(Function<ServerLevel, T> factory) {
        T t = factory.apply(level);
        byId.put(t.id, t);
        return t;
    }

    /** 新建一个子任务（上层任务派的）：它的父任务都结束时它一起取消。 */
    public <T extends Task> T createChild(Task parent, Function<ServerLevel, T> factory) {
        T t = create(factory);
        adopt(parent, t);
        return t;
    }

    /** 让 {@code parent} 也成为 {@code child} 的父任务（一个任务可以有好几个父任务；合并时把子任务转过去也用它）。 */
    public void adopt(Task parent, Task child) {
        if (parent == child) {
            return;
        }
        child.parents.add(parent.id);
        children.computeIfAbsent(parent.id, k -> new LinkedHashSet<>()).add(child.id);
    }

    /** {@code parent} 不再管 {@code child}（child 没有别的父任务了也不取消，它照常做完）。 */
    public void disown(Task parent, Task child) {
        child.parents.remove(parent.id);
        Set<UUID> kids = children.get(parent.id);
        if (kids != null && kids.remove(child.id) && kids.isEmpty()) {
            children.remove(parent.id);
        }
    }

    /** 这个任务派出的、还有效的子任务。 */
    public List<Task> children(Task parent) {
        List<Task> out = new ArrayList<>();
        for (UUID id : children.getOrDefault(parent.id, Set.of())) {
            Task t = byId(id);
            if (t != null) {
                out.add(t);
            }
        }
        return out;
    }

    @Nullable
    public Task byId(UUID id) {
        Task t = byId.get(id);
        return t != null && !t.dead() ? t : null;
    }

    /** 按种类和身份参数查一个还有效的任务（调用方自己决定要不要加入它）。 */
    @Nullable
    public Task find(String kind, Object identity) {
        for (Task t : byId.values()) {
            if (!t.dead() && t.key.kind().equals(kind) && t.key.identity().equals(identity)) {
                return t;
            }
        }
        return null;
    }

    /** 按类型和条件查还有效的任务。 */
    public <T extends Task> List<T> query(Class<T> type, Predicate<T> filter) {
        List<T> out = new ArrayList<>();
        for (Task t : byId.values()) {
            if (type.isInstance(t) && !t.dead() && filter.test(type.cast(t))) {
                out.add(type.cast(t));
            }
        }
        return out;
    }

    public Collection<Task> all() {
        return Collections.unmodifiableCollection(byId.values());
    }

    /** 这个 NPC 参加或待加入的任务。 */
    public List<Task> tasksOf(UUID npc) {
        List<Task> out = new ArrayList<>();
        for (UUID id : byNpc.getOrDefault(npc, Set.of())) {
            Task t = byId.get(id);
            if (t != null) {
                out.add(t);
            }
        }
        return out;
    }

    // ---- 加入、退出 ----

    /** 下命令时登记「待加入」（排在队里还没轮到）。 */
    public void pend(Task t, GdynNpc npc) {
        t.pend(npc.getUUID());
        byNpc.computeIfAbsent(npc.getUUID(), k -> new LinkedHashSet<>()).add(t.id);
    }

    /** 没轮到就被清掉了（队列被替换、删掉）：撤掉待加入。 */
    public void unpend(Task t, GdynNpc npc) {
        t.unpend(npc.getUUID());
        unindex(t, npc.getUUID());
    }

    /** 加入的结果：成没成，不成的原因（语言键）。 */
    public record JoinResult(@Nullable Task task, @Nullable String reason) {
        public boolean ok() {
            return task != null;
        }
    }

    /** 按 ID 加入：任务还有效、资格、容量、没重复加入，都原子地检查。 */
    public JoinResult join(UUID taskId, GdynNpc npc) {
        Task t = byId.get(taskId);
        if (t == null || t.finished() || t.cancelled()) {
            return new JoinResult(null, "fail.gdynworld.task_gone");
        }
        if (t.participants().contains(npc.getUUID())) {
            return new JoinResult(t, null);   // 已经在里面
        }
        String reason = t.eligible(npc);
        if (reason == null && t.participants().size() >= t.capacity()) {
            reason = "fail.gdynworld.task_full";
        }
        if (reason != null) {
            unpend(t, npc);
            return new JoinResult(null, reason);
        }
        t.unpend(npc.getUUID());
        t.add(npc);
        byNpc.computeIfAbsent(npc.getUUID(), k -> new LinkedHashSet<>()).add(t.id);
        return new JoinResult(t, null);
    }

    public void leave(Task t, GdynNpc npc) {
        t.remove(npc);
        if (!t.isPending(npc.getUUID())) {
            unindex(t, npc.getUUID());
        }
    }

    private void unindex(Task t, UUID npc) {
        Set<UUID> s = byNpc.get(npc);
        if (s != null) {
            s.remove(t.id);
            if (s.isEmpty()) {
                byNpc.remove(npc);
            }
        }
    }

    @SubscribeEvent
    static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        TaskManager m = BY_LEVEL.get(level);
        if (m == null || m.byId.isEmpty() || com.gaodynasty.gdynworld.internal.npc.NpcClock.paused()) {
            return;
        }
        level.getProfiler().push("lordera:tasks");
        try {
            m.tickAll(level);
        } finally {
            level.getProfiler().pop();
        }
    }

    private void tickAll(ServerLevel level) {
        // 共享任务更新时可以创建子任务。先收集这一刻要更新的任务，新建的任务下刻再更新。
        for (Task t : byId.values()) {
            tickSnapshot.add(t);
        }
        try {
            long now = level.getGameTime();
            for (Task t : tickSnapshot) {
                if (t.dead() || !t.everJoined() && now - t.createdAt > 200) {   // 建了 10 秒还没人用的也清掉
                    finishedThisTick.add(t);
                } else {
                    t.tickShared();
                }
            }
            for (Task t : finishedThisTick) {
                removeFinished(level, t);
            }
        } finally {
            tickSnapshot.clear();
            finishedThisTick.clear();
        }
    }

    private void removeFinished(ServerLevel level, Task t) {
        if (!byId.remove(t.id, t)) {
            return;
        }
        Set<UUID> kids = children.remove(t.id);   // 上层任务结束：子任务没有别的父任务了就一起取消
        if (kids != null) {
            for (UUID k : kids) {
                Task c = byId.get(k);
                if (c != null) {
                    c.parents.remove(t.id);
                    if (c.parents.isEmpty()) {
                        c.cancel();
                    }
                }
            }
        }
        for (UUID p : t.parents) {   // 自己结束：从父任务的子任务表里撤掉
            Set<UUID> siblings = children.get(p);
            if (siblings != null && siblings.remove(t.id) && siblings.isEmpty()) {
                children.remove(p);
            }
        }
        TargetIndex.get(level).taskEnded(t);   // 任务登记的目标一起撤掉
        for (UUID p : t.everyone()) {
            unindex(t, p);   // 任务结束：反查表也清掉
        }
    }

    // ---- 常用的几种任务（调用方用 create 建，自己决定复用）----

    public static final String MOVE = "lordera:move", ATTACK = "lordera:attack", ATTACK_MOVE = "lordera:attack_move";

    /** 移动：参与者按加入顺序站阵位（阵位稳定，后来的人往外排）。 */
    public static Function<ServerLevel, Task> move(net.minecraft.world.phys.Vec3 target, com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy policy) {
        return move(target, policy, java.util.Set.of());
    }

    /** 同上，带命令修饰快照（挂到每个人的移动节点上，寻路事件里给规则脚本看）。身份参数是（目标方块，走法，修饰）。 */
    public static Function<ServerLevel, Task> move(net.minecraft.world.phys.Vec3 target, com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy policy,
                                                   java.util.Set<String> modifiers) {
        return l -> new Move(l, target, policy, java.util.Set.copyOf(modifiers));
    }

    /** 攻击一个目标。 */
    public static Function<ServerLevel, Task> attack(net.minecraft.world.entity.LivingEntity target) {
        return l -> new Attack(l, target);
    }

    /** 攻击移动到一个点。 */
    /** 攻击移动，移动分支带命令修饰。每批一个（身份参数是新对象）。 */
    public static Function<ServerLevel, Task> attackMove(net.minecraft.world.phys.Vec3 target, java.util.Set<String> modifiers) {
        java.util.Set<String> mods = java.util.Set.copyOf(modifiers);
        return l -> new Simple(l, ATTACK_MOVE, new Object(), npc -> new AttackMoveTask(target, mods));
    }

    public static Function<ServerLevel, Task> attackMove(net.minecraft.world.phys.Vec3 target) {
        return l -> new Simple(l, ATTACK_MOVE, BlockPos.containing(target), npc -> new AttackMoveTask(target));
    }

    /** 行为由函数给的任务（身份参数只用来查询）。 */
    public static Function<ServerLevel, Task> simple(String kind, Object identity, Function<GdynNpc, NpcTask> behaviour) {
        return l -> new Simple(l, kind, identity, behaviour);
    }

    static final class Move extends Task {
        private static final double SPACING = 1.6;
        private static final List<int[]> SLOTS = slots();
        private final net.minecraft.world.phys.Vec3 target;
        private final com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy policy;
        private final java.util.Set<String> modifiers;
        private final Map<UUID, Integer> slotOf = new HashMap<>();

        Move(ServerLevel level, net.minecraft.world.phys.Vec3 target, com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy policy, java.util.Set<String> modifiers) {
            super(level, new Key(MOVE, List.of(BlockPos.containing(target), policy, modifiers)));
            this.target = target;
            this.policy = policy;
            this.modifiers = modifiers;
        }

        /** 按离中心远近排好的格子（稳定：后来的人不会让前面的人换位置）。 */
        private static List<int[]> slots() {
            List<int[]> out = new ArrayList<>();
            for (int x = -8; x <= 8; x++) {
                for (int z = -8; z <= 8; z++) {
                    out.add(new int[] {x, z});
                }
            }
            out.sort((a, b) -> Integer.compare(a[0] * a[0] + a[1] * a[1], b[0] * b[0] + b[1] * b[1]));
            return out;
        }

        @Override
        protected void onJoin(GdynNpc npc) {
            int i = 0;
            while (slotOf.containsValue(i)) {
                i++;
            }
            slotOf.put(npc.getUUID(), i);
        }

        @Override
        protected void onLeave(GdynNpc npc) {
            slotOf.remove(npc.getUUID());
        }

        @Override
        protected NpcTask behaviour(GdynNpc npc) {
            int[] s = SLOTS.get(Math.min(slotOf.getOrDefault(npc.getUUID(), 0), SLOTS.size() - 1));
            var slot = target.add(s[0] * SPACING, 0, s[1] * SPACING);
            var feet = com.gaodynasty.gdynworld.api.script.Footing.snap(level, slot);   // 阵位也落到有效踏面
            if (feet == null || Math.abs(feet.y - target.y) > 2.5) {
                feet = target;   // 旁边没地方站（高台边上、悬崖边）：不要落在半空，就去中心点
            }
            return new MoveTask(feet, policy, modifiers);
        }

        @Override
        public boolean finished() {
            return false; // 每个人走到就结束自己那份；没人了任务就没了
        }
    }

    static final class Attack extends Task {
        private final net.minecraft.world.entity.LivingEntity target;

        Attack(ServerLevel level, net.minecraft.world.entity.LivingEntity target) {
            super(level, new Key(ATTACK, target.getUUID()));
            this.target = target;
            TargetIndex.get(level).addTarget(this, target);   // 目标索引：这个任务以它为目标
        }

        @Override
        protected String eligible(GdynNpc npc) {
            return npc == target ? "fail.gdynworld.attack_self" : null;
        }

        @Override
        protected NpcTask behaviour(GdynNpc npc) {
            return new AttackTask(target, false);
        }

        @Override
        public boolean finished() {
            return !target.isAlive() || target.isRemoved();
        }
    }

    /** 行为由函数给出的任务。 */
    static final class Simple extends Task {
        private final Function<GdynNpc, NpcTask> behaviour;

        Simple(ServerLevel level, String kind, Object identity, Function<GdynNpc, NpcTask> behaviour) {
            super(level, new Key(kind, identity));
            this.behaviour = behaviour;
        }

        @Override
        protected NpcTask behaviour(GdynNpc npc) {
            return behaviour.apply(npc);
        }

        @Override
        public boolean finished() {
            return false;
        }
    }

    /** 下令用：新建或复用（由调用方决定）以后，给这批人排上「加入这个任务」的步骤。 */
    public static void orderJoin(net.minecraft.server.level.ServerPlayer player, List<GdynNpc> npcs, Task task, @Nullable BlockPos where) {
        TaskManager m = get(player.serverLevel());
        for (GdynNpc npc : npcs) {
            m.pend(task, npc);
            com.gaodynasty.gdynworld.internal.npc.NpcCommands.order(player, npc, new JoinTask(task.id, where), where);
        }
    }
}
