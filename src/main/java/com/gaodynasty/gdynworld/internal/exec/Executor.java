package com.gaodynasty.gdynworld.internal.exec;

import com.gaodynasty.gdynworld.api.script.Autonomy;
import com.gaodynasty.gdynworld.api.script.Command;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * 统一执行器：一个执行者（NPC、建筑、上层调度者）持有一个，根下分两个区。
 * <ul>
 *   <li><b>命令区</b>：玩家命令、上层派单、自主的事，按顺序放。一个分支要等前面<b>身体部位冲突</b>（按预计全程资源）的分支都结束才开始，
 *       不冲突的同时做（走路时吃东西）。所以全身的命令一个接一个，部位不冲突的马上并发。</li>
 *   <li><b>常驻区</b>：需求子树、反射这类平时等着（不占资源）的分支。要动手时（报了资源）和命令区按同一把优先级尺子抢。</li>
 * </ul>
 * 每刻的仲裁：先在命令区按顺序算出能跑的，再和常驻区一起按有效优先级（等待加成防饥饿，自主的加成不越过命令档）从高到低整组授予资源：
 * 一个分支这一刻要的资源一次拿全才推进，拿不到就一个都不占、等着；开始过的被挤掉就暂停（交出导航），拿回来时 {@code resumed}。
 * 资源每刻重新整组授予，所以阶段变了先放掉旧的、再申请新的；等待中的分支不持有任何资源，不会死锁。
 * <p>
 * 结构修改（{@link #submit}）先过 {@link Arbiter}，推进期间收到的在这一刻结束的安全点提交。
 * 听令（H）：命令区里自主的和上层派的分支被撤掉（回执 ABORTED），常驻区暂停，关掉 H 后接着跑。
 */
public final class Executor<A> {
    private static final Logger LOG = LoggerFactory.getLogger("lordera/exec");
    /** 等多少刻优先级加一档（防饥饿），最多加几档。 */
    private static final int AGING_TICKS = 100, AGING_CAP = 4;

    /** 执行者这一侧要提供的东西。 */
    public interface Host<A> {
        A actor();

        /** 执行者全部资源（NPC 是全身；建筑是全部工位）。 */
        long whole();

        /** 听令中：常驻区暂停。 */
        default boolean obeying() {
            return false;
        }

        @Nullable
        default SharedResources shared() {
            return null;
        }

        /** 资源被收回（暂停、结束）：NPC 收回腿时停下导航。 */
        default void released(long mask) {}

        /** 分支失败了（原因是语言键）：告诉下令的人。 */
        default void failed(Branch<A> branch, String reason) {}

        /** 显示要更新（任务栏、路线）。 */
        default void changed() {}

        /** 命令区的分支第一次开始之前（NPC 在这里把走法重置成默认，由节点自己设）。 */
        default void starting(Branch<A> branch) {}
    }

    private final Host<A> host;
    private final List<Branch<A>> command = new ArrayList<>();
    private final List<Branch<A>> resident = new ArrayList<>();
    private final List<Runnable> edits = new ArrayList<>();
    private boolean ticking;
    private boolean dirty;
    private long seq;

    public Executor(Host<A> host) {
        this.host = host;
    }

    public A actor() {
        return host.actor();
    }

    // ---- 查询 ----

    public List<Branch<A>> commands() {
        return Collections.unmodifiableList(command);
    }

    public List<Branch<A>> residents() {
        return Collections.unmodifiableList(resident);
    }

    /** 当前（显示为「正在做」的）分支：命令区第一个正在跑的，没有就是第一个开始过的。 */
    @Nullable
    public Branch<A> current() {
        Branch<A> first = null;
        for (Branch<A> b : command) {
            if (b.started && !b.suspended) {
                return b;
            }
            if (first == null && b.started) {
                first = b;
            }
        }
        return first;
    }

    /** 命令区里正在做（开始过）的最高优先级，空闲是 -1。 */
    public int busyPriority() {
        int p = -1;
        for (Branch<A> b : command) {
            if (b.started) {
                p = Math.max(p, b.priority);
            }
        }
        return p;
    }

    /** 有东西要推进（命令区或常驻区不空）。 */
    public boolean hasWork() {
        return !command.isEmpty() || !resident.isEmpty();
    }

    /** 忙着（命令区有分支，或者常驻区有分支正拿着资源）：NPC 这时不随便东张西望。 */
    public boolean engaged() {
        if (!command.isEmpty()) {
            return true;
        }
        for (Branch<A> b : resident) {
            if (b.held != 0) {
                return true;
            }
        }
        return false;
    }

    /** 命令区是空的。 */
    public boolean idle() {
        return command.isEmpty();
    }

    /** 有玩家命令这一档的分支（开始了的或排着的）。 */
    public boolean hasOrders() {
        for (Branch<A> b : command) {
            if (b.isOrder()) {
                return true;
            }
        }
        return false;
    }

    /**
     * 一件优先级 {@code priority}、预计要 {@code mask} 的自主的事现在能不能接：比命令区里部位冲突的分支都急才行
     * （{@link Autonomy#beats}）。调度挑人时先问这个。
     */
    public boolean accepts(int priority, long mask) {
        long m = mask == Behavior.INHERIT ? host.whole() : mask;
        A a = host.actor();
        for (Branch<A> b : command) {
            if ((b.planned(a, host.whole()) & m) != 0 && !Autonomy.beats(priority, b.priority)) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    public Branch<A> byKey(String key) {
        for (Branch<A> b : command) {
            if (b.key().equals(key)) {
                return b;
            }
        }
        for (Branch<A> b : resident) {
            if (b.key().equals(key)) {
                return b;
            }
        }
        return null;
    }

    @Nullable
    public Branch<A> byId(java.util.UUID id) {
        for (Branch<A> b : command) {
            if (b.id().equals(id)) {
                return b;
            }
        }
        for (Branch<A> b : resident) {
            if (b.id().equals(id)) {
                return b;
            }
        }
        return null;
    }

    // ---- 结构修改 ----

    /** 放一个分支进来（入队方式按命令的；常驻分支按 RESIDENT；自主的按 RUN）。返回仲裁接受没有。 */
    public boolean submit(Branch<A> b) {
        Edit.Op op;
        if (b.zone == Branch.Zone.RESIDENT) {
            op = Edit.Op.RESIDENT;
        } else if (b.origin.source() == Command.Source.AUTONOMY || b.origin.source() == Command.Source.SCHEDULER) {
            op = Edit.Op.RUN;
        } else {
            op = switch (b.origin.enqueue()) {
                case REPLACE -> Edit.Op.REPLACE;
                case APPEND -> Edit.Op.APPEND;
                case FRONT -> Edit.Op.FRONT;
            };
        }
        return submit(b, op);
    }

    public boolean submit(Branch<A> b, Edit.Op op) {
        Edit e = new Edit(host.actor(), op, b, b.origin, 0);
        if (!Arbiter.arbitrate(e)) {
            b.reason = e.reason();
            b.state = Branch.State.ABORTED;
            b.claim = Branch.Claim.REJECTED;
            b.runCleanup();
            b.publish();
            return false;
        }
        b.origin = e.command();
        Edit.Op finalOp = e.op();
        if (finalOp == Edit.Op.RUN && !accepts(b.priority, b.planned(host.actor(), host.whole()))) {
            b.reason = "fail.gdynworld.busy";
            b.state = Branch.State.ABORTED;
            b.claim = Branch.Claim.REJECTED;
            b.runCleanup();
            b.publish();
            return false;
        }
        b.owner = this;
        b.state = Branch.State.IDLE;
        b.phase = Branch.Phase.PREPARING;
        b.publish();   // 接受了（IDLE）
        int index = e.index();
        defer(() -> apply(b, finalOp, index));
        return true;
    }

    /** 撤掉一个分支（经仲裁）。 */
    public boolean remove(Branch<A> b, Command by) {
        Edit e = new Edit(host.actor(), Edit.Op.REMOVE, b, by, 0);
        if (!Arbiter.arbitrate(e)) {
            return false;
        }
        defer(() -> abort(b, null));
        return true;
    }

    /** 挪位置（经仲裁）。 */
    public boolean reorder(Branch<A> b, int index, Command by) {
        Edit e = new Edit(host.actor(), Edit.Op.REORDER, b, by, index);
        if (!Arbiter.arbitrate(e)) {
            return false;
        }
        int to = e.index();
        defer(() -> {
            if (command.remove(b)) {
                command.add(Math.max(0, Math.min(to, command.size())), b);
                dirty = true;
            }
        });
        return true;
    }

    /**
     * 深层改树（经仲裁）：把分支 {@code b} 里稳定 ID 是 {@code nodeId} 的节点换成 {@code with.apply(旧节点)}，
     * 在那个节点下一次推进时换（见 {@link Behaviors#replace}）。返回仲裁接受没有。
     */
    public boolean swap(Branch<A> b, String nodeId, java.util.function.UnaryOperator<Behavior<A>> with, Command by) {
        Edit e = new Edit(host.actor(), Edit.Op.SWAP, b, by, 0).nodeId(nodeId);
        if (!Arbiter.arbitrate(e)) {
            return false;
        }
        defer(() -> {
            if (!b.ended() && Behaviors.replace(b.node, nodeId, with) > 0) {
                dirty = true;
            }
        });
        return true;
    }

    /** 撤掉整个命令区（停止命令，经仲裁）。 */
    public boolean stop(Command by) {
        Edit e = new Edit(host.actor(), Edit.Op.STOP, null, by, 0);
        if (!Arbiter.arbitrate(e)) {
            return false;
        }
        defer(() -> List.copyOf(command).forEach(b -> abort(b, null)));
        return true;
    }

    /** 按条件撤掉（按分组撤销、听令时撤掉自主的、派单收回）。不经仲裁（引擎内部的清理）。 */
    public void abortWhere(Predicate<Branch<A>> which, @Nullable String reason) {
        defer(() -> {
            for (Branch<A> b : List.copyOf(command)) {
                if (which.test(b)) {
                    abort(b, reason);
                }
            }
            for (Branch<A> b : List.copyOf(resident)) {
                if (which.test(b)) {
                    abort(b, reason);
                }
            }
        });
    }

    /** 执行者没了（卸载、死了、进屋）：全部撤掉，清理资源和等待。 */
    public void clear() {
        edits.clear();
        for (Branch<A> b : List.copyOf(command)) {
            abort(b, null);
        }
        for (Branch<A> b : List.copyOf(resident)) {
            abort(b, null);
        }
    }

    /** 拿出命令区里玩家这一档的、还没结束的分支（进屋时收起来，出屋接着做）；拿出来的不算结束，不发回执。 */
    public List<Branch<A>> stash() {
        List<Branch<A>> out = new ArrayList<>();
        for (Branch<A> b : List.copyOf(command)) {
            if (b.isOrder() && !b.started) {
                command.remove(b);
                b.owner = null;
                out.add(b);
            }
        }
        dirty = true;
        return out;
    }

    /** 放回收起来的分支（排到队尾）。 */
    public void unstash(List<Branch<A>> branches) {
        for (Branch<A> b : branches) {
            b.owner = this;
            b.state = Branch.State.IDLE;
            command.add(b);
        }
        dirty = true;
    }

    /** 听令切换了：打开时撤掉命令区里自主的和上层派的（发 ABORTED 回执）。常驻区在仲裁里暂停。 */
    public void obeyChanged(boolean on) {
        if (on) {
            abortWhere(Branch::autonomous, null);
        }
        dirty = true;
    }

    private void defer(Runnable r) {
        if (ticking) {
            edits.add(r);
        } else {
            r.run();
            flushChanged();
        }
    }

    private void apply(Branch<A> b, Edit.Op op, int index) {
        if (b.ended()) {
            return;
        }
        long whole = host.whole();
        A a = host.actor();
        long plan = b.planned(a, whole);
        switch (op) {
            case REPLACE -> {
                for (Branch<A> o : List.copyOf(command)) {
                    if ((o.planned(a, whole) & plan) != 0) {
                        abort(o, null);
                    }
                }
                command.add(b);
            }
            case APPEND -> {
                dropEndless(plan);
                command.add(b);
            }
            case FRONT -> {
                dropEndless(plan);
                int at = 0;
                while (at < command.size() && command.get(at).started) {
                    at++;
                }
                command.add(at, b);
            }
            case RUN -> {
                for (Branch<A> o : List.copyOf(command)) {
                    if (o.priority < Autonomy.ORDER && o.priority < b.priority && (o.planned(a, whole) & plan) != 0) {
                        abort(o, null);   // 比它不急的自主分支：被顶掉
                    }
                }
                command.add(0, b);
            }
            case RESIDENT -> {
                if (!b.key().isEmpty()) {
                    for (Branch<A> o : List.copyOf(resident)) {
                        if (o.key().equals(b.key())) {
                            abort(o, null);
                        }
                    }
                }
                resident.add(b);
            }
            case REORDER -> {
                if (command.remove(b)) {
                    command.add(Math.max(0, Math.min(index, command.size())), b);
                }
            }
            default -> {}
        }
        dirty = true;
    }

    /** 冲突的、不会自己结束的分支（待命、巡逻）被顶替。 */
    private void dropEndless(long plan) {
        A a = host.actor();
        for (Branch<A> o : List.copyOf(command)) {
            if (o.endless() && (o.planned(a, host.whole()) & plan) != 0) {
                abort(o, null);
            }
        }
    }

    private void abort(Branch<A> b, @Nullable String reason) {
        if (b.ended() || !command.contains(b) && !resident.contains(b)) {
            return;
        }
        end(b, Branch.State.ABORTED, reason);
    }

    private void end(Branch<A> b, Branch.State state, @Nullable String reason) {
        b.phase = Branch.Phase.FINALIZING;
        if (b.started) {
            b.started = false;   // 收尾只做一次
            Exec.push(b, host.shared());   // 取消、卸载时也在这个分支的上下文里停（共享资源的等待项靠它撤掉）
            try {
                b.node.stop(host.actor());
            } catch (RuntimeException e) {
                LOG.error("branch {} failed to stop", b.node.getClass().getName(), e);
            } finally {
                Exec.pop();
            }
        }
        if (b.held != 0) {
            host.released(b.held);
            b.held = 0;
        }
        b.claim = b.claim == Branch.Claim.GRANTED ? Branch.Claim.RELEASED : b.claim == Branch.Claim.WAITING ? Branch.Claim.CANCELED : b.claim;
        command.remove(b);
        resident.remove(b);
        b.runCleanup();
        if (host.actor() instanceof com.gaodynasty.gdynworld.internal.npc.GdynNpc npc) {
            com.gaodynasty.gdynworld.internal.economy.Logistics.touch(npc);   // 空下来了：调度可以再派
        }
        b.state = state;
        b.reason = reason;
        dirty = true;
        if (state == Branch.State.FAILURE && reason != null) {
            host.failed(b, reason);
        }
        b.publish();   // 终态在清理之后发布
        if (b.startedAt >= 0 && b.zone == Branch.Zone.COMMAND && host.actor() instanceof com.gaodynasty.gdynworld.internal.npc.GdynNpc npc) {
            String w = b.work();
            if (w != null) {
                com.gaodynasty.gdynworld.api.script.WorkDone.fire(npc, w, b, npc.level().getGameTime() - b.startedAt);
            }
        }
    }

    // ---- 推进 ----

    private record Cand<A>(Branch<A> branch, long mask, int effective, int order) {}

    /** 每刻一次。 */
    public void tick() {
        ticking = true;
        try {
            runEdits();
            arbitrateAndTick();
        } finally {
            ticking = false;
        }
        runEdits();
        flushChanged();
    }

    private void runEdits() {
        while (!edits.isEmpty()) {
            List<Runnable> now = List.copyOf(edits);
            edits.clear();
            now.forEach(Runnable::run);
        }
    }

    private void flushChanged() {
        if (dirty) {
            dirty = false;
            host.changed();
        }
    }

    private void arbitrateAndTick() {
        if (command.isEmpty() && resident.isEmpty()) {
            return;
        }
        A a = host.actor();
        long whole = host.whole();
        if (command.size() + resident.size() == 1) {
            // 只有一个分支（最常见）：没有谁和它争，不建候选表、不排序
            boolean isCommand = !command.isEmpty();
            Branch<A> b = isCommand ? command.get(0) : resident.get(0);
            Group g = isCommand ? b.group() : null;
            if (g != null && g.ended()) {
                end(b, g.cancelled() ? Branch.State.ABORTED : Branch.State.SUCCESS, null);
                return;
            }
            if (!isCommand && host.obeying()) {
                hold(b, false);
                return;
            }
            b.held = mask(b, whole);
            step(b, a, host.shared());
            return;
        }
        List<Cand<A>> cands = new ArrayList<>(command.size() + resident.size());
        long blocked = 0;
        int order = 0;
        for (Branch<A> b : List.copyOf(command)) {
            Group g = b.group();
            if (g != null && g.ended()) {
                end(b, g.cancelled() ? Branch.State.ABORTED : Branch.State.SUCCESS, null);   // 共享目标完成了（目标死了）或被撤销
                continue;
            }
            long plan = b.planned(a, whole);
            if ((plan & blocked) != 0) {
                hold(b, false);   // 排在前面、部位冲突的还没结束
                blocked |= plan;
                continue;
            }
            blocked |= plan;
            cands.add(new Cand<>(b, mask(b, whole), effective(b), order++));
        }
        boolean paused = host.obeying();
        for (Branch<A> b : List.copyOf(resident)) {
            if (paused) {
                hold(b, false);
                continue;
            }
            cands.add(new Cand<>(b, mask(b, whole), effective(b), order++));
        }
        cands.sort(Comparator.comparingInt((Cand<A> c) -> -c.effective()).thenComparingInt(Cand::order));
        long granted = 0;
        List<Branch<A>> run = new ArrayList<>(cands.size());
        for (Cand<A> c : cands) {
            if ((c.mask() & granted) == 0) {
                granted |= c.mask();
                c.branch().held = c.mask();
                run.add(c.branch());
            } else {
                hold(c.branch(), true);
            }
        }
        SharedResources shared = host.shared();
        for (Branch<A> b : run) {
            if (b.ended()) {
                continue;
            }
            step(b, a, shared);
        }
    }

    /** 这一刻要的资源（没开始的按开始时要的）。 */
    private long mask(Branch<A> b, long whole) {
        long m;
        try {
            m = b.node.body();
        } catch (RuntimeException e) {
            m = Behavior.INHERIT;
        }
        if (m == Behavior.INHERIT) {
            return b.started ? whole : b.planned(host.actor(), whole);
        }
        return m;
    }

    private static <A> int effective(Branch<A> b) {
        int bonus = Math.min(AGING_CAP, b.waited / AGING_TICKS);
        int p = b.priority + bonus;
        return b.priority < Autonomy.ORDER ? Math.min(p, Autonomy.ORDER - 1) : p;   // 自主的加成不越过命令档
    }

    /** 这一刻不推进：开始过、还拿着资源的暂停（交出资源），其余等着。{@code acquiring}：能跑但资源被更急的占着。 */
    private void hold(Branch<A> b, boolean acquiring) {
        if (b.started && b.held != 0) {
            host.released(b.held);
            b.held = 0;
        }
        if (b.started) {
            b.suspended = true;
            b.phase = Branch.Phase.WAITING;
        } else {
            b.phase = acquiring ? Branch.Phase.ACQUIRING : Branch.Phase.PREPARING;
        }
        b.claim = acquiring ? Branch.Claim.WAITING : b.started ? Branch.Claim.RELEASED : Branch.Claim.NOT_REQUESTED;
        if (acquiring) {
            b.waited++;
        }
    }

    private void step(Branch<A> b, A a, @Nullable SharedResources shared) {
        b.claim = Branch.Claim.GRANTED;
        b.waited = 0;
        Exec.push(b, shared);
        try {
            if (!b.started) {
                b.started = true;
                if (b.startedAt < 0 && a instanceof net.minecraft.world.entity.Entity ent) {
                    b.startedAt = ent.level().getGameTime();
                }
                b.phase = Branch.Phase.INITIALIZING;
                b.state = Branch.State.RUNNING;
                dirty = true;
                try {
                    if (b.zone == Branch.Zone.COMMAND) {
                        host.starting(b);
                    }
                    b.node.start(a);
                } catch (RuntimeException e) {
                    LOG.error("branch {} failed to start", b.node.getClass().getName(), e);
                    end(b, Branch.State.FAILURE, "fail.gdynworld.task_error");
                    return;
                }
                b.publish();   // 开始了（RUNNING）
            } else if (b.suspended) {
                b.suspended = false;
                try {
                    b.node.resumed(a);   // 恢复原动作或重算路径
                } catch (RuntimeException e) {
                    LOG.error("branch {} failed to resume", b.node.getClass().getName(), e);
                }
            }
            b.phase = Branch.Phase.EXECUTING;
            Behavior.Status s;
            try {
                s = b.node.tick(a);
            } catch (RuntimeException e) {
                LOG.error("branch {} failed while running", b.node.getClass().getName(), e);
                end(b, Branch.State.FAILURE, "fail.gdynworld.task_error");
                return;
            }
            if (s != Behavior.Status.RUNNING && !b.ended()) {
                Branch.State st = switch (s) {
                    case SUCCESS -> Branch.State.SUCCESS;
                    case SKIPPED -> Branch.State.SKIPPED;
                    default -> Branch.State.FAILURE;
                };
                String reason = st == Branch.State.FAILURE ? b.node.failReason() : null;
                end(b, st, reason);
            }
        } finally {
            Exec.pop();
        }
    }

    long nextSeq() {
        return ++seq;
    }
}
