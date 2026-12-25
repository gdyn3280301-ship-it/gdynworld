package com.gaodynasty.gdynworld.internal.exec;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.api.script.Command;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 上下层派单的双向索引（每个维度一份）：「上层执行实例、NPC、下层执行实例（NPC 的分支）」。
 * <ul>
 *   <li>派单（{@link #send}）时登记一张 {@link Ticket}，NPC 的分支状态变了就发回执给上层（只发这张单对应的分支，按版本）；</li>
 *   <li>分支结束、被撤掉、被顶替，或者 NPC 没了，单子就清掉；</li>
 *   <li>撤单（{@link #revoke}）只撤这张单对应的那个分支：旧单子的撤销不会碰到同一个 NPC 后来接的新指令；</li>
 *   <li>同一个 NPC 可以同时挂着几个上层的单（部位不冲突时并发），各自独立追踪、撤销。</li>
 * </ul>
 * 派单要过授权（{@link Authority}）：NPC 授权给了别的上层，就派不了。
 */
public final class Dispatch {
    private static final Map<ServerLevel, Dispatch> BY_LEVEL = PerLevel.map();

    public static Dispatch get(ServerLevel level) {
        return BY_LEVEL.computeIfAbsent(level, l -> new Dispatch());
    }

    /** 一张派单。 */
    public static final class Ticket {
        private UUID upper;
        public final UUID npc;
        public final UUID branch;
        public final long version;
        private Branch.State state = Branch.State.IDLE;
        @Nullable
        private String reason;
        @Nullable
        private Consumer<Ticket> listener;
        private final Branch<GdynNpc> ref;

        Ticket(UUID upper, UUID npc, Branch<GdynNpc> ref) {
            this.upper = upper;
            this.npc = npc;
            this.branch = ref.id();
            this.version = ref.version();
            this.ref = ref;
        }

        public UUID upper() {
            return upper;
        }

        public Branch.State state() {
            return state;
        }

        @Nullable
        public String reason() {
            return reason;
        }

        public boolean active() {
            return !state.terminal();
        }

        /** NPC 那边的分支（读黑板、阶段用）。 */
        public Branch<GdynNpc> branchRef() {
            return ref;
        }
    }

    private final Map<UUID, List<Ticket>> byUpper = new HashMap<>();
    private final Map<UUID, List<Ticket>> byNpc = new HashMap<>();

    /**
     * 派一个分支给 NPC（优先级 {@code priority}）。按自主的规则仲裁（比手上冲突的都急才接、听令不接）。
     * 授权给了别的上层、或者没接受，返回 null。{@code onChange} 收这张单的回执（接受、开始、结束）。
     */
    @Nullable
    public Ticket send(UUID upper, String upperKind, GdynNpc npc, Branch<GdynNpc> branch, int priority, @Nullable Consumer<Ticket> onChange) {
        if (!(npc.level() instanceof ServerLevel level) || !Authority.get(level).allows(upper, npc.getUUID())) {
            return null;
        }
        Ticket t = new Ticket(upper, npc.getUUID(), branch);
        t.listener = onChange;
        branch.origin(Command.scheduler(upperKind)).priority(priority).onReceipt(r -> receipt(t, r));
        index(t);
        if (!npc.exec().submit(branch)) {
            unindex(t);
            return null;
        }
        return t;
    }

    private void receipt(Ticket t, Branch.Receipt r) {
        if (r.version() != t.version) {
            return;   // 不是这张单的分支（不会发生，保险）
        }
        t.state = r.state();
        t.reason = r.reason();
        if (r.state().terminal()) {
            unindex(t);
        }
        if (t.listener != null) {
            t.listener.accept(t);
        }
    }

    /** 撤这张单：只撤它对应的分支（NPC 后来接的别的指令不受影响）。 */
    public void revoke(Ticket t) {
        if (!t.active()) {
            return;
        }
        Branch<GdynNpc> b = t.ref;
        Executor<GdynNpc> owner = b.owner();
        if (owner != null) {
            owner.abortWhere(x -> x == b, null);
        } else {
            unindex(t);
        }
    }

    /** 撤这个上层的全部单子（它结束了）。 */
    public void revokeAll(UUID upper) {
        for (Ticket t : List.copyOf(byUpper.getOrDefault(upper, List.of()))) {
            revoke(t);
        }
    }

    /** 合并：{@code from} 的单子转给 {@code to}（回执以后发给新的上层的监听）。 */
    public void transfer(UUID from, UUID to, @Nullable Consumer<Ticket> listener) {
        List<Ticket> ts = byUpper.remove(from);
        if (ts == null) {
            return;
        }
        for (Ticket t : ts) {
            t.upper = to;
            t.listener = listener;
            byUpper.computeIfAbsent(to, k -> new ArrayList<>()).add(t);
        }
    }

    /** 这个上层还有效的单子。 */
    public List<Ticket> of(UUID upper) {
        return List.copyOf(byUpper.getOrDefault(upper, List.of()));
    }

    /** 这个 NPC 身上还有效的单子（谁派的、哪个分支）。 */
    public List<Ticket> on(UUID npc) {
        return List.copyOf(byNpc.getOrDefault(npc, List.of()));
    }

    /** 这个上层派给这个 NPC 的、还有效的单子（最新的在后）。 */
    public List<Ticket> between(UUID upper, UUID npc) {
        List<Ticket> out = new ArrayList<>();
        for (Ticket t : byNpc.getOrDefault(npc, List.of())) {
            if (t.upper.equals(upper)) {
                out.add(t);
            }
        }
        return out;
    }

    private void index(Ticket t) {
        byUpper.computeIfAbsent(t.upper, k -> new ArrayList<>()).add(t);
        byNpc.computeIfAbsent(t.npc, k -> new ArrayList<>()).add(t);
    }

    private void unindex(Ticket t) {
        remove(byUpper, t.upper, t);
        remove(byNpc, t.npc, t);
    }

    private static void remove(Map<UUID, List<Ticket>> map, UUID key, Ticket t) {
        List<Ticket> l = map.get(key);
        if (l != null && l.remove(t) && l.isEmpty()) {
            map.remove(key);
        }
    }
}
