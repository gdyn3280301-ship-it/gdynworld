package com.gaodynasty.gdynworld.internal.exec;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Command;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.task.AttackTask;
import com.gaodynasty.gdynworld.internal.npc.task.MoveTask;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.TargetIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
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
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * 每个维度的分组，只提供<b>显式</b>入口：
 * <ul>
 *   <li>{@link #create}：新建（谁加入由调用方决定）；{@link #find} / {@link #query}：查已有的；</li>
 *   <li>{@link #join}：按 ID 加入，原子地检查还有效、资格、容量、重复加入；</li>
 *   <li>{@link #branch}：给一个 NPC 做一个「加入这个分组」的分支（排着时登记待加入，轮到时加入并跑成员子树，结束时退出）。</li>
 * </ul>
 * 双向索引：分组 → 成员（分组自己的成员表），NPC → 它参加 / 待加入的分组（{@link #groupsOf}），加入、退出、结束走同一个入口更新两边。
 * 分组没有父子关系：上层调度者按派单索引（{@link Dispatch}）管自己派出去的分支，不收养分组。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class Groups {
    private static final Map<ServerLevel, Groups> BY_LEVEL = PerLevel.map();

    private final ServerLevel level;
    private final Map<UUID, Group> byId = new LinkedHashMap<>();
    private final List<Group> snapshot = new ArrayList<>();
    private final List<Group> finished = new ArrayList<>();
    private final Map<UUID, Set<UUID>> byNpc = new HashMap<>();

    private Groups(ServerLevel level) {
        this.level = level;
    }

    public static Groups get(ServerLevel level) {
        return BY_LEVEL.computeIfAbsent(level, Groups::new);
    }

    // ---- 新建、查询 ----

    /** 登记一个已经建好的分组（工地这类自己 new 出来的）。 */
    public <T extends Group> T add(T g) {
        Group old = byId.put(g.id, g);
        if (old == g) return g;
        if (old instanceof com.gaodynasty.gdynworld.internal.npc.task.WorkSite site)
            com.gaodynasty.gdynworld.internal.npc.task.WorkSites.get(level).index(site, false);
        if (g instanceof com.gaodynasty.gdynworld.internal.npc.task.WorkSite site)
            com.gaodynasty.gdynworld.internal.npc.task.WorkSites.get(level).index(site, true);
        return g;
    }

    public <T extends Group> T create(Function<ServerLevel, T> factory) {
        return add(factory.apply(level));
    }

    @Nullable
    public Group byId(UUID id) {
        Group g = byId.get(id);
        return g != null && !g.ended() ? g : null;
    }

    @Nullable
    public Group find(String kind, Object identity) {
        for (Group g : byId.values()) {
            if (!g.ended() && g.key.kind().equals(kind) && g.key.identity().equals(identity)) {
                return g;
            }
        }
        return null;
    }

    public <T extends Group> List<T> query(Class<T> type, Predicate<T> filter) {
        List<T> out = new ArrayList<>();
        for (Group g : byId.values()) {
            if (type.isInstance(g) && !g.ended() && filter.test(type.cast(g))) {
                out.add(type.cast(g));
            }
        }
        return out;
    }

    public Collection<Group> all() {
        return Collections.unmodifiableCollection(byId.values());
    }

    /** 这个 NPC 参加或待加入的分组。 */
    public List<Group> groupsOf(UUID npc) {
        List<Group> out = new ArrayList<>();
        for (UUID id : byNpc.getOrDefault(npc, Set.of())) {
            Group g = byId.get(id);
            if (g != null) {
                out.add(g);
            }
        }
        return out;
    }

    // ---- 加入、退出 ----

    public void pend(Group g, GdynNpc npc) {
        g.pend(npc.getUUID());
        byNpc.computeIfAbsent(npc.getUUID(), k -> new LinkedHashSet<>()).add(g.id);
    }

    public void unpend(Group g, GdynNpc npc) {
        g.unpend(npc.getUUID());
        if (!g.members().contains(npc.getUUID())) {
            unindex(g, npc.getUUID());
        }
    }

    public record JoinResult(@Nullable Group group, @Nullable String reason) {
        public boolean ok() {
            return group != null;
        }
    }

    /** 按 ID 加入：还有效、资格、容量、没重复加入，都原子地检查。 */
    public JoinResult join(UUID groupId, GdynNpc npc) {
        Group g = byId.get(groupId);
        if (g == null || g.finished() || g.cancelled()) {
            return new JoinResult(null, "fail.gdynworld.task_gone");
        }
        if (g.members().contains(npc.getUUID())) {
            return new JoinResult(g, null);
        }
        String reason = g.eligible(npc);
        if (reason == null && g.members().size() >= g.capacity()) {
            reason = "fail.gdynworld.task_full";
        }
        if (reason != null) {
            unpend(g, npc);
            return new JoinResult(null, reason);
        }
        g.unpend(npc.getUUID());
        g.add(npc);
        byNpc.computeIfAbsent(npc.getUUID(), k -> new LinkedHashSet<>()).add(g.id);
        return new JoinResult(g, null);
    }

    public void leave(Group g, GdynNpc npc) {
        g.remove(npc);
        if (!g.isPending(npc.getUUID())) {
            unindex(g, npc.getUUID());
        }
    }

    private void unindex(Group g, UUID npc) {
        Set<UUID> s = byNpc.get(npc);
        if (s != null) {
            s.remove(g.id);
            if (s.isEmpty()) {
                byNpc.remove(npc);
            }
        }
    }

    /**
     * 给 {@code npc} 做一个「加入 {@code g}」的分支：现在登记待加入，轮到时按 ID 加入、跑成员子树；结束、被撤掉时退出（只清理自己那份）。
     * 分组结束了（目标死了），分支也跟着结束。
     */
    public static Branch<GdynNpc> branch(GdynNpc npc, Group g, @Nullable BlockPos where) {
        Groups m = get((ServerLevel) npc.level());
        m.pend(g, npc);
        return Branch.<GdynNpc>of(new Joining(g.id, where)).group(g).at(where).onEnd(() -> {
            m.unpend(g, npc);
            if (g.members().contains(npc.getUUID())) {
                m.leave(g, npc);
            }
        });
    }

    /** 加入分组的节点：开始时加入，跑成员子树。 */
    static final class Joining implements Node {
        private final UUID groupId;
        @Nullable
        private final BlockPos where;
        @Nullable
        private Node inner;
        @Nullable
        private String failed;
        private long predicted = Long.MIN_VALUE;

        Joining(UUID groupId, @Nullable BlockPos where) {
            this.groupId = groupId;
            this.where = where;
        }

        @Override
        public void start(GdynNpc npc) {
            JoinResult r = get((ServerLevel) npc.level()).join(groupId, npc);
            if (!r.ok()) {
                failed = r.reason();
                return;
            }
            inner = r.group().member(npc);
            inner.start(npc);
        }

        @Override
        public Status tick(GdynNpc npc) {
            return inner != null ? inner.tick(npc) : Status.FAILURE;
        }

        @Override
        public String work() {
            return inner != null ? inner.work() : null;
        }

        // 只读查看：已经建好的那个子节点（没开始时没有，报未展开；不调工厂、不推进）
        @Override
        public java.util.List<? extends com.gaodynasty.gdynworld.internal.exec.Behavior<GdynNpc>> children() {
            return inner != null ? java.util.List.of(inner) : java.util.List.of();
        }

        @Override
        public boolean expanded() {
            return inner != null;
        }


        @Override
        public void stop(GdynNpc npc) {
            if (inner != null) {
                inner.stop(npc);
            }
        }

        @Override
        public void resumed(GdynNpc npc) {
            if (inner != null) {
                inner.resumed(npc);
            }
        }

        @Override
        public String phase() {
            return inner != null ? inner.phase() : "";
        }

        @Override
        public long body() {
            return inner != null ? inner.body() : INHERIT;
        }

        @Override
        public long fullBody() {
            return inner != null ? inner.fullBody() : INHERIT;
        }

        /** 还没加入：按分组给这个人的子树预计一次（等待期间每刻仲裁都要问，不每次建子树）。 */
        @Override
        public long plannedBody(GdynNpc npc) {
            if (inner != null) {
                return inner.fullBody();
            }
            if (predicted == Long.MIN_VALUE) {
                Group g = get((ServerLevel) npc.level()).byId(groupId);
                predicted = g != null ? g.plannedBody(npc) : com.gaodynasty.gdynworld.api.script.BodyParts.whole();
            }
            return predicted;
        }

        @Override
        @Nullable
        public BlockPos displayTarget() {
            BlockPos t = inner != null ? inner.displayTarget() : null;
            return t != null ? t : where;
        }

        @Override
        @Nullable
        public NpcActivity activity() {
            return inner != null ? inner.activity() : NpcActivity.MOVING;
        }

        @Override
        @Nullable
        public String failReason() {
            return failed != null ? failed : inner != null ? inner.failReason() : null;
        }

        @Override
        public String label() {
            return inner != null ? inner.label() : "";
        }

        @Override
        public int color() {
            return inner != null ? inner.color() : 0;
        }

        @Override
        public boolean endless() {
            return inner != null && inner.endless();
        }
    }

    /** 这个 NPC 命令区里，加入分组后正在跑的那份子树是不是 {@code type}（比如施工），是就返回它。 */
    @Nullable
    public static <T> T memberNode(GdynNpc npc, Class<T> type) {
        for (Branch<GdynNpc> b : npc.exec().commands()) {
            if (b.node() instanceof Joining j && type.isInstance(j.inner)) {
                return type.cast(j.inner);
            }
        }
        return null;
    }

    /** 下令用：新建或复用（由调用方决定）以后，给这批人每人提交一个加入分支。 */
    public static void order(@Nullable net.minecraft.server.level.ServerPlayer player, List<GdynNpc> npcs, Group g, @Nullable BlockPos where) {
        for (GdynNpc npc : npcs) {
            com.gaodynasty.gdynworld.internal.npc.NpcCommands.order(player, npc, branch(npc, g, where));
        }
    }

    // ---- 推进 ----

    @SubscribeEvent
    static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Groups m = BY_LEVEL.get(level);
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
        snapshot.addAll(byId.values());   // 更新时新建的分组下一刻再更新
        try {
            long now = level.getGameTime();
            for (Group g : snapshot) {
                if (g.ended() || !g.everJoined() && now - g.createdAt > 200) {
                    finished.add(g);
                } else {
                    g.tickShared();
                }
            }
            for (Group g : finished) {
                if (byId.remove(g.id, g)) {
                    TargetIndex.get(level).groupEnded(g);
                    if (g instanceof com.gaodynasty.gdynworld.internal.npc.task.WorkSite site) {
                        com.gaodynasty.gdynworld.internal.npc.task.WorkSites.get(level).index(site, false);
                        com.gaodynasty.gdynworld.internal.npc.task.WorkSites.get(level).markDirty();   // 工地没了：客户端的红框跟着撤
                    }
                    for (UUID p : g.everyone()) {
                        unindex(g, p);
                    }
                }
            }
        } finally {
            snapshot.clear();
            finished.clear();
        }
    }

    // ---- 常用的几种分组 ----

    public static final String MOVE = "lordera:move", ATTACK = "lordera:attack";

    /** 移动（带命令修饰快照）：成员按加入顺序站阵位。身份参数是（目标方块，走法，修饰）。 */
    public static Function<ServerLevel, Group> move(Vec3 target, com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy policy, Set<String> modifiers) {
        return l -> new Move(l, target, policy, Set.copyOf(modifiers));
    }

    public static Function<ServerLevel, Group> attack(LivingEntity target) {
        return l -> new Attack(l, target);
    }

    /** 子树由函数给的分组（身份参数只用来查询）。 */
    public static Function<ServerLevel, Group> simple(String kind, Object identity, Function<GdynNpc, Node> member) {
        return l -> new Simple(l, kind, identity, member);
    }

    static final class Move extends Group {
        private static final double SPACING = 1.6;
        private static final List<int[]> SLOTS = slots();
        private final Vec3 target;
        private final com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy policy;
        private final Set<String> modifiers;
        private final Map<UUID, Integer> slotOf = new HashMap<>();

        Move(ServerLevel level, Vec3 target, com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy policy, Set<String> modifiers) {
            super(level, new Key(MOVE, List.of(BlockPos.containing(target), policy, modifiers)));
            this.target = target;
            this.policy = policy;
            this.modifiers = modifiers;
        }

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
        protected Node member(GdynNpc npc) {
            int[] s = SLOTS.get(Math.min(slotOf.getOrDefault(npc.getUUID(), 0), SLOTS.size() - 1));
            Vec3 slot = target.add(s[0] * SPACING, 0, s[1] * SPACING);
            Vec3 feet = com.gaodynasty.gdynworld.api.script.Footing.snap(level, slot);
            if (feet == null || Math.abs(feet.y - target.y) > 2.5) {
                feet = target;   // 旁边没地方站（高台边上）：去中心点
            }
            return new MoveTask(feet, policy, modifiers);
        }

        @Override
        public boolean finished() {
            return false;
        }
    }

    static final class Attack extends Group {
        private final LivingEntity target;

        Attack(ServerLevel level, LivingEntity target) {
            super(level, new Key(ATTACK, target.getUUID()));
            this.target = target;
            TargetIndex.get(level).addTarget(this, target);
        }

        @Override
        protected String eligible(GdynNpc npc) {
            return npc == target ? "fail.gdynworld.attack_self" : null;
        }

        @Override
        protected Node member(GdynNpc npc) {
            return new AttackTask(target, false);
        }

        @Override
        public boolean finished() {
            return !target.isAlive() || target.isRemoved();
        }
    }

    static final class Simple extends Group {
        private final Function<GdynNpc, Node> member;

        Simple(ServerLevel level, String kind, Object identity, Function<GdynNpc, Node> member) {
            super(level, new Key(kind, identity));
            this.member = member;
        }

        @Override
        protected Node member(GdynNpc npc) {
            return member.apply(npc);
        }

        @Override
        public boolean finished() {
            return false;
        }
    }

    /** 引擎用：玩家命令的来源。 */
    static Command playerCommand(@Nullable net.minecraft.server.level.ServerPlayer p) {
        return p != null ? com.gaodynasty.gdynworld.internal.npc.NpcCommands.command(p) : Command.script(Command.Enqueue.REPLACE);
    }
}
