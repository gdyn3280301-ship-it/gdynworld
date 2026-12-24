package com.gaodynasty.gdynworld.internal.exec;

import com.gaodynasty.gdynworld.api.script.Autonomy;
import com.gaodynasty.gdynworld.api.script.Command;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 执行器根下的一个第一层分支（客户端任务栏里的一项）：一棵子树加上它自己的运行状态。
 * <ul>
 *   <li>区：命令区（玩家命令、上层派单、自主的事）按顺序、按身体部位并发；常驻区（需求子树、反射）平时等着，要动手时按优先级抢。</li>
 *   <li>状态分三份：总体 {@link State}、执行阶段 {@link Phase}、资源申请 {@link Claim}。允许恢复的挂起仍是 RUNNING（阶段 WAITING）。
 *       终态在清理之后发布（回执）。</li>
 *   <li>私有黑板 {@link #board()}；所在分组 {@link #group()}（只用来归类、按组撤销）；来源 {@link #origin()}（转交保留原始来源）。</li>
 *   <li>版本 {@link #version()}：派单的回执带上它，过期的回执丢掉。</li>
 * </ul>
 */
public final class Branch<A> {
    public enum Zone { COMMAND, RESIDENT }

    public enum State { IDLE, RUNNING, SUCCESS, FAILURE, ABORTED, SKIPPED;

        public boolean terminal() {
            return this != IDLE && this != RUNNING;
        }
    }

    public enum Phase { INITIALIZING, PREPARING, ACQUIRING, EXECUTING, WAITING, FINALIZING }

    public enum Claim { NOT_REQUESTED, WAITING, GRANTED, RELEASED, REJECTED, CANCELED }

    /** 回执：这个分支的状态变了（接受、开始、结束）。 */
    public record Receipt(UUID branch, long version, State state, @Nullable String reason) {}

    private static long versions;

    private final UUID id = UUID.randomUUID();
    private final long version = ++versions;
    final Behavior<A> node;
    private final Blackboard board = new Blackboard();
    Zone zone = Zone.COMMAND;
    Command origin = Command.autonomy();
    int priority = Autonomy.ORDER;
    @Nullable
    private Group group;
    private Set<String> marks = Set.of();
    private String key = "";
    @Nullable
    private BlockPos where;
    private final List<Consumer<Receipt>> listeners = new ArrayList<>(1);
    private final List<Runnable> cleanup = new ArrayList<>(1);
    @Nullable
    Executor<A> owner;
    @Nullable
    private String work;
    /** 开始那一刻的游戏刻（没开始过是 -1）。 */
    long startedAt = -1;

    State state = State.IDLE;
    Phase phase = Phase.INITIALIZING;
    Claim claim = Claim.NOT_REQUESTED;
    boolean started;
    boolean suspended;
    /** 上一刻拿到的资源（掩码）。 */
    long held;
    /** 之前几段一共等了多少刻资源（防饥饿）；正在等的这一段从执行器的第 {@code since} 刻算起（没在等是 -1）。 */
    long waited, since = -1;
    /** 预计全程资源（第一次问的时候算好）。 */
    long planned = Long.MIN_VALUE;
    /** 上次仲裁时它的全程资源（变了要重新仲裁）。 */
    long plan;
    @Nullable
    String reason;

    private Branch(Behavior<A> node) {
        this.node = node;
    }

    public static <A> Branch<A> of(Behavior<A> node) {
        return new Branch<>(node);
    }

    // ---- 构造 ----

    /** 放进常驻区（需求子树、反射：平时等着，不显示在任务栏）。 */
    public Branch<A> resident() {
        zone = Zone.RESIDENT;
        return this;
    }

    /** 标识（常驻区里同一个 key 的分支只留新的一个；脚本按它找自己的分支）。 */
    public Branch<A> key(String k) {
        key = k;
        return this;
    }

    public String key() {
        return key;
    }

    public Branch<A> priority(int p) {
        priority = p;
        return this;
    }

    public Branch<A> origin(Command c) {
        origin = c;
        return this;
    }

    public Branch<A> group(@Nullable Group g) {
        group = g;
        return this;
    }

    public Branch<A> marks(Set<String> m) {
        marks = Set.copyOf(m);
        return this;
    }

    public Branch<A> at(@Nullable BlockPos pos) {
        where = pos;
        return this;
    }

    /** 任务类型（{@code api.script.Work}）：打分、任务结束事件、职业都按它。 */
    public Branch<A> work(@Nullable String w) {
        work = w;
        return this;
    }

    /** 任务类型：写了的用写的，否则问树（技能报自己声明的）。 */
    @Nullable
    public String work() {
        return work != null ? work : node.work();
    }

    /** 开始那一刻的游戏刻（没开始过 -1）。 */
    public long startedAt() {
        return startedAt;
    }

    /** 状态变了（接受、开始、结束）时通知。 */
    public Branch<A> onReceipt(Consumer<Receipt> l) {
        listeners.add(l);
        return this;
    }

    /** 分支结束时（不管开没开始、怎么结束）做的清理（撤销待加入、预约……）。 */
    public Branch<A> onEnd(Runnable r) {
        cleanup.add(r);
        return this;
    }

    // ---- 读 ----

    public UUID id() {
        return id;
    }

    public long version() {
        return version;
    }

    public Behavior<A> node() {
        return node;
    }

    public Blackboard board() {
        return board;
    }

    public Zone zone() {
        return zone;
    }

    public Command origin() {
        return origin;
    }

    public int priority() {
        return priority;
    }

    /** 节点运行中改优先级（需求变急了）。下一次仲裁生效。 */
    public void setPriority(int p) {
        priority = p;
        if (owner != null) {
            owner.wake();
        }
    }

    @Nullable
    public Group group() {
        return group;
    }

    public Set<String> marks() {
        return marks;
    }

    public State state() {
        return state;
    }

    public Phase phase() {
        return phase;
    }

    public Claim claim() {
        return claim;
    }

    /** 这一刻拿着的身体部位（掩码）。 */
    public long held() {
        return held;
    }

    public boolean started() {
        return started;
    }

    public boolean suspended() {
        return suspended;
    }

    public boolean ended() {
        return state.terminal();
    }

    @Nullable
    public String reason() {
        return reason;
    }

    @Nullable
    public Executor<A> owner() {
        return owner;
    }

    /** 是不是玩家命令这一档（玩家下的，或者优先级到了命令档）。 */
    public boolean isOrder() {
        return priority >= Autonomy.ORDER;
    }

    /** 自主的（自己决定的、上层派的）：听令（H）时停掉。 */
    public boolean autonomous() {
        return origin.source() != Command.Source.PLAYER && priority < Autonomy.ORDER;
    }

    /** 画在地图上的位置：节点报的，没有就用下令时记的。 */
    @Nullable
    public BlockPos where() {
        BlockPos p = node.displayTarget();
        return p != null ? p : where;
    }

    public NpcActivity activity() {
        NpcActivity a = node.activity();
        return a != null ? a : NpcActivity.IDLE;
    }

    public String label() {
        return node.label();
    }

    public int color() {
        return node.color();
    }

    public boolean endless() {
        return node.endless();
    }

    long planned(A actor, long whole) {
        if (planned == Long.MIN_VALUE) {
            long p = node.plannedBody(actor);
            planned = p == Behavior.INHERIT ? whole : p;
        }
        return started ? fullNow(whole) : planned;
    }

    /** 开始以后按节点当前报的全程资源（子树换了分支可能变小）。 */
    private long fullNow(long whole) {
        long f = node.fullBody();
        return f == Behavior.INHERIT ? whole : f;
    }

    // ---- 执行器用 ----

    void publish() {
        Receipt r = new Receipt(id, version, state, reason);
        for (Consumer<Receipt> l : List.copyOf(listeners)) {
            l.accept(r);
        }
    }

    void runCleanup() {
        for (Runnable r : List.copyOf(cleanup)) {
            r.run();
        }
        cleanup.clear();
    }
}
