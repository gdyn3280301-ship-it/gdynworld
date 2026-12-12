package com.gaodynasty.gdynworld.internal.exec;

import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * 通用的行为树组合（任何执行者都能用：NPC、建筑、上层调度者）。NPC 用 {@code Nodes} 里同名的方法，拿到的是 {@code Node}。
 * <ul>
 *   <li>顺序 {@link #sequence}、回退 {@link #fallback}、条件分支 {@link #select}；</li>
 *   <li>守卫 {@link #guard}（条件不满足就跳过）、限次重试 {@link #retry}、超时 {@link #timeout}、重复 {@link #repeat} / {@link #until} / {@link #every}；</li>
 *   <li>并行：宽松型 {@link #parallel}（只看当前阶段的资源，冲突的子节点等着）、严格型 {@link #parallelStrict}（按全程资源错开）；</li>
 *   <li>带自己参数表的子树 {@link #withParams}（读不到往外层找，写只写自己这张）、跨执行者的共享资源 {@link #reserve}。</li>
 * </ul>
 * 传播规则见 {@link Behavior}。
 */
public final class Behaviors {
    private Behaviors() {}

    public static final long INHERIT = Behavior.INHERIT;

    // ---- 叶子 ----

    public static <A> Behavior<A> action(String phase, Function<A, Behavior.Status> tick) {
        return new Behavior<>() {
            @Override
            public Status tick(A a) {
                return tick.apply(a);
            }

            @Override
            public String phase() {
                return phase;
            }
        };
    }

    public static <A> Behavior<A> run(String phase, Consumer<A> once) {
        return action(phase, a -> {
            once.accept(a);
            return Behavior.Status.SUCCESS;
        });
    }

    public static <A> Behavior<A> waitTicks(String phase, int ticks, Consumer<A> each) {
        return new Behavior<>() {
            private int left;

            @Override
            public void start(A a) {
                left = ticks;
            }

            @Override
            public Status tick(A a) {
                each.accept(a);
                return --left <= 0 ? Status.SUCCESS : Status.RUNNING;
            }

            @Override
            public String phase() {
                return phase;
            }

            @Override
            public long body() {
                return 0;   // 等待不占资源
            }
        };
    }

    /** 一直等到条件成立（成功）。不占资源。 */
    public static <A> Behavior<A> waitUntil(String phase, Predicate<A> done) {
        return new Behavior<>() {
            @Override
            public Status tick(A a) {
                return done.test(a) ? Status.SUCCESS : Status.RUNNING;
            }

            @Override
            public String phase() {
                return phase;
            }

            @Override
            public long body() {
                return 0;
            }
        };
    }

    // ---- 转发的基类 ----

    /** 包一个子节点、默认全部转发的装饰节点。 */
    public abstract static class Decorator<A> implements Behavior<A> {
        protected final Behavior<A> child;

        protected Decorator(Behavior<A> child) {
            this.child = Live.of(child);
        }

        @Override
        public void start(A a) {
            child.start(a);
        }

        @Override
        public Status tick(A a) {
            return child.tick(a);
        }

        @Override
        public void stop(A a) {
            child.stop(a);
        }

        @Override
        public String phase() {
            return child.phase();
        }

        @Override
        public long body() {
            return child.body();
        }

        @Override
        public long fullBody() {
            return child.fullBody();
        }

        @Override
        public void resumed(A a) {
            child.resumed(a);
        }

        @Override
        @Nullable
        public BlockPos displayTarget() {
            return child.displayTarget();
        }

        @Override
        @Nullable
        public NpcActivity activity() {
            return child.activity();
        }

        @Override
        @Nullable
        public String failReason() {
            return child.failReason();
        }

        @Override
        public long plannedBody(A a) {
            return child.plannedBody(a);
        }

        @Override
        public String label() {
            return child.label();
        }

        @Override
        public int color() {
            return child.color();
        }

        @Override
        public boolean endless() {
            return child.endless();
        }

        @Override
        public java.util.List<? extends Behavior<A>> children() {
            return java.util.List.of(child);
        }

        @Override
        public String kind() {
            return "decorator";
        }
    }

    /** 只读查看用：组合节点里的子节点现在什么状态（不是组合节点里的返回 null）。 */
    @Nullable
    public static String statusOf(Behavior<?> b) {
        if (!(b instanceof Live<?> l)) {
            return null;
        }
        if (l.live()) {
            return l.last == null || l.last == Behavior.Status.RUNNING ? "RUNNING" : l.last.name();
        }
        return l.last == null ? "IDLE" : l.last.name();
    }

    // ---- 只收尾一次 ----

    /**
     * 组合节点手里的每个子节点都包一层：开始过才停、停一次（失败后组合自己停了一次，外面再停组合时不再停第二次；
     * 池子对象、租约、预约都只还一次）。开始到一半抛异常也算开始过，停的时候照样清理。
     */
    static final class Live<A> implements Behavior<A> {
        Behavior<A> inner;
        private boolean live;
        /** 运行中替换（{@link #replace}）：下一次推进时先停旧的、再开始新的。 */
        @Nullable
        private Behavior<A> next;
        /** 上一刻的结果（只读查看用；没跑过是 null）。 */
        @Nullable
        Status last;

        private Live(Behavior<A> inner) {
            this.inner = inner;
        }

        static <A> Behavior<A> of(Behavior<A> b) {
            return b instanceof Live<A> ? b : new Live<>(b);
        }

        @SuppressWarnings("unchecked")
        static <A> Behavior<A>[] all(Behavior<A>[] bs) {
            Behavior<A>[] out = (Behavior<A>[]) new Behavior[bs.length];
            for (int i = 0; i < bs.length; i++) {
                out[i] = of(bs[i]);
            }
            return out;
        }

        @Override
        public void start(A a) {
            if (next != null) {
                inner = next;   // 还没开始就换了：直接用新的
                next = null;
            }
            live = true;
            last = null;
            inner.start(a);
        }

        @Override
        public Status tick(A a) {
            if (next != null) {
                // 安全点：自己这一格里换，父节点的子节点数组不动。旧的收尾（放资源、停导航、作废它下的异步单），新的从头开始
                Behavior<A> old = inner;
                inner = next;
                next = null;
                if (live) {
                    old.stop(a);
                    last = null;
                    inner.start(a);
                }
            }
            return last = inner.tick(a);
        }

        boolean live() {
            return live;
        }

        @Override
        public java.util.List<? extends Behavior<A>> children() {
            return inner.children();
        }

        @Override
        public String kind() {
            return inner.kind();
        }

        @Override
        @Nullable
        public String nodeId() {
            return inner.nodeId();
        }

        @Override
        public boolean expanded() {
            return inner.expanded();
        }

        @Override
        public java.util.Map<String, Object> params() {
            return inner.params();
        }

        @Override
        public void stop(A a) {
            if (live) {
                live = false;
                inner.stop(a);
            }
        }

        @Override
        public void resumed(A a) {
            if (live) {
                inner.resumed(a);
            }
        }

        @Override
        public String phase() {
            return inner.phase();
        }

        @Override
        public long body() {
            return inner.body();
        }

        @Override
        public long fullBody() {
            return inner.fullBody();
        }

        @Override
        public long plannedBody(A a) {
            return inner.plannedBody(a);
        }

        @Override
        @Nullable
        public BlockPos displayTarget() {
            return inner.displayTarget();
        }

        @Override
        @Nullable
        public NpcActivity activity() {
            return inner.activity();
        }

        @Override
        @Nullable
        public String failReason() {
            return inner.failReason();
        }

        @Override
        public String label() {
            return inner.label();
        }

        @Override
        public int color() {
            return inner.color();
        }

        @Override
        public boolean endless() {
            return inner.endless();
        }
    }

    // ---- 子树（节点本身也是一棵树） ----

    /**
     * 懒展开的子树：一个节点，里面是一整棵树，但<b>只在开始时才展开</b>（{@code expand} 造出来或者从池子里拿），
     * 结束、被打断时收起（{@code collapse} 放回池子）。没开始之前只报声明的身体部位 {@code declared}，不为了算部位把树展开。
     * <p>
     * 移动这种子节点很多的（找路、跟路、清障、最后一段、卡住判断）：一个 NPC 排了十个移动，只有正在走的那个展开，其余九个只是一个小壳子。
     */
    public static <A> Behavior<A> subtree(long declared, Function<A, Behavior<A>> expand, @Nullable Consumer<Behavior<A>> collapse) {
        return new Subtree<>(declared, expand, collapse);
    }

    /** 同上，不回收（每次开始新造一棵，结束丢掉）。 */
    public static <A> Behavior<A> subtree(long declared, Function<A, Behavior<A>> expand) {
        return new Subtree<>(declared, expand, null);
    }

    static final class Subtree<A> implements Behavior<A> {
        private final long declared;
        private final Function<A, Behavior<A>> expand;
        @Nullable
        private final Consumer<Behavior<A>> collapse;
        @Nullable
        private Behavior<A> tree;
        @Nullable
        private String lastFail;

        Subtree(long declared, Function<A, Behavior<A>> expand, @Nullable Consumer<Behavior<A>> collapse) {
            this.declared = declared;
            this.expand = expand;
            this.collapse = collapse;
        }

        @Override
        public void start(A a) {
            fold();
            tree = expand.apply(a);
            lastFail = null;
            tree.start(a);
        }

        @Override
        public Status tick(A a) {
            if (tree == null) {
                return Status.FAILURE;
            }
            Status s = tree.tick(a);
            if (s == Status.FAILURE) {
                lastFail = tree.failReason();
            }
            return s;
        }

        @Override
        public void stop(A a) {
            if (tree != null) {
                try {
                    tree.stop(a);
                } finally {
                    fold();
                }
            }
        }

        private void fold() {
            Behavior<A> t = tree;
            tree = null;
            if (t != null && collapse != null) {
                collapse.accept(t);
            }
        }

        @Override
        public void resumed(A a) {
            if (tree != null) {
                tree.resumed(a);
            }
        }

        @Override
        public String phase() {
            return tree != null ? tree.phase() : "";
        }

        @Override
        public long body() {
            return tree != null ? tree.body() : declared;
        }

        @Override
        public long fullBody() {
            return declared;
        }

        @Override
        public java.util.List<? extends Behavior<A>> children() {
            return tree != null ? java.util.List.of(tree) : java.util.List.of();
        }

        @Override
        public boolean expanded() {
            return tree != null;
        }

        @Override
        public String kind() {
            return "subtree";
        }

        @Override
        public long plannedBody(A a) {
            return declared;
        }

        @Override
        @Nullable
        public BlockPos displayTarget() {
            return tree != null ? tree.displayTarget() : null;
        }

        @Override
        @Nullable
        public NpcActivity activity() {
            return tree != null ? tree.activity() : null;
        }

        @Override
        @Nullable
        public String failReason() {
            return tree != null ? tree.failReason() : lastFail;
        }
    }

    // ---- 组合 ----

    /** 一步一步做：成功或跳过就下一步，失败就失败。换步时这一刻先让执行器按下一步的资源申请，下一刻拿到了再开始。 */
    @SafeVarargs
    public static <A> Behavior<A> sequence(Behavior<A>... raw) {
        Behavior<A>[] steps = Live.all(raw);
        return new Behavior<>() {
            @Override
            public String kind() {
                return "sequence";
            }

            @Override
            public java.util.List<? extends Behavior<A>> children() {
                return java.util.List.of(steps);
            }

            private int index;
            private boolean pending;
            private boolean anyDone;
            @Nullable
            private String failed;

            @Override
            public void start(A a) {
                index = 0;
                pending = false;
                anyDone = false;
                failed = null;
                if (steps.length > 0) {
                    steps[0].start(a);
                }
            }

            @Override
            public Status tick(A a) {
                if (steps.length == 0) {
                    return Status.SKIPPED;
                }
                if (pending) {
                    pending = false;   // 能跑到这里说明下一步要的资源已经拿到
                    steps[index].start(a);
                }
                Status s = steps[index].tick(a);
                if (s == Status.RUNNING) {
                    return s;
                }
                if (s == Status.FAILURE) {
                    failed = steps[index].failReason();
                    steps[index].stop(a);
                    return s;
                }
                anyDone |= s == Status.SUCCESS;
                steps[index].stop(a);
                if (++index >= steps.length) {
                    return anyDone ? Status.SUCCESS : Status.SKIPPED;
                }
                pending = true;
                return Status.RUNNING;
            }

            @Override
            public void stop(A a) {
                if (index < steps.length && !pending) {
                    steps[index].stop(a);
                }
                pending = false;
            }

            private Behavior<A> current() {
                return steps[Math.min(index, steps.length - 1)];
            }

            @Override
            public String phase() {
                return steps.length > 0 ? current().phase() : "";
            }

            @Override
            public long body() {
                return index < steps.length ? steps[index].body() : INHERIT;
            }

            @Override
            public long fullBody() {
                return union(steps);
            }

            @Override
            public void resumed(A a) {
                if (index < steps.length && !pending) {
                    steps[index].resumed(a);
                }
            }

            @Override
            @Nullable
            public BlockPos displayTarget() {
                return steps.length > 0 ? current().displayTarget() : null;
            }

            @Override
            @Nullable
            public NpcActivity activity() {
                return steps.length > 0 ? current().activity() : null;
            }

            @Override
            @Nullable
            public String failReason() {
                return failed;
            }
        };
    }

    /** 回退：按顺序试，成功就成功；失败或跳过就试下一个；都不行算失败。 */
    @SafeVarargs
    public static <A> Behavior<A> fallback(Behavior<A>... raw) {
        Behavior<A>[] options = Live.all(raw);
        return new Behavior<>() {
            @Override
            public String kind() {
                return "fallback";
            }

            @Override
            public java.util.List<? extends Behavior<A>> children() {
                return java.util.List.of(options);
            }

            private int index;
            private boolean pending;
            @Nullable
            private String failed;

            @Override
            public void start(A a) {
                index = 0;
                pending = false;
                failed = null;
                if (options.length > 0) {
                    options[0].start(a);
                }
            }

            @Override
            public Status tick(A a) {
                if (index >= options.length) {
                    return Status.FAILURE;
                }
                if (pending) {
                    pending = false;
                    options[index].start(a);
                }
                Status s = options[index].tick(a);
                if (s == Status.RUNNING) {
                    return s;
                }
                options[index].stop(a);
                if (s == Status.SUCCESS) {
                    return s;
                }
                if (s == Status.FAILURE) {
                    failed = options[index].failReason();
                }
                if (++index >= options.length) {
                    return Status.FAILURE;
                }
                pending = true;
                return Status.RUNNING;
            }

            @Override
            public void stop(A a) {
                if (index < options.length && !pending) {
                    options[index].stop(a);
                }
                pending = false;
            }

            @Override
            public String phase() {
                return options.length > 0 ? options[Math.min(index, options.length - 1)].phase() : "";
            }

            @Override
            public long body() {
                return index < options.length ? options[index].body() : INHERIT;
            }

            @Override
            public long fullBody() {
                return union(options);
            }

            @Override
            public void resumed(A a) {
                if (index < options.length && !pending) {
                    options[index].resumed(a);
                }
            }

            @Override
            @Nullable
            public BlockPos displayTarget() {
                return index < options.length ? options[index].displayTarget() : null;
            }

            @Override
            @Nullable
            public NpcActivity activity() {
                return index < options.length ? options[index].activity() : null;
            }

            @Override
            @Nullable
            public String failReason() {
                return failed;
            }
        };
    }

    /** {@link #select} 的一个分支：{@code when} 成立时跑 {@code node}（null = 总是）。 */
    public record Option<A>(@Nullable Predicate<A> when, Behavior<A> node) {
        public Option {
            node = Live.of(node);
        }
    }

    /**
     * 条件分支（每刻重新判断）：跑第一个条件成立的分支；换了分支先停旧的再开新的。没有分支成立就失败。
     */
    @SafeVarargs
    public static <A> Behavior<A> select(Option<A>... options) {
        List<Option<A>> list = List.of(options);
        return new Behavior<>() {
            @Override
            public String kind() {
                return "select";
            }

            @Override
            public java.util.List<? extends Behavior<A>> children() {
                java.util.List<Behavior<A>> out = new java.util.ArrayList<>(options.length);
                for (Option<A> o : options) {
                    out.add(o.node());
                }
                return out;
            }

            @Nullable
            private Option<A> active;
            @Nullable
            private String failed;

            @Override
            public Status tick(A a) {
                Option<A> pick = null;
                for (Option<A> o : list) {
                    if (o.when() == null || o.when().test(a)) {
                        pick = o;
                        break;
                    }
                }
                if (pick != active) {
                    if (active != null) {
                        active.node().stop(a);
                    }
                    active = pick;
                    if (active != null) {
                        active.node().start(a);
                    }
                }
                if (active == null) {
                    return Status.FAILURE;
                }
                Status s = active.node().tick(a);
                if (s != Status.RUNNING) {
                    if (s == Status.FAILURE) {
                        failed = active.node().failReason();
                    }
                    active.node().stop(a);
                    active = null;
                }
                return s;
            }

            @Override
            public void stop(A a) {
                if (active != null) {
                    active.node().stop(a);
                    active = null;
                }
            }

            @Override
            public String phase() {
                return active != null ? active.node().phase() : "";
            }

            @Override
            public long body() {
                return active != null ? active.node().body() : INHERIT;
            }

            @Override
            public long fullBody() {
                long m = 0;
                boolean any = false;
                for (Option<A> o : list) {
                    long b = o.node().fullBody();
                    if (b != INHERIT) {
                        m |= b;
                        any = true;
                    }
                }
                return any ? m : INHERIT;
            }

            @Override
            public void resumed(A a) {
                if (active != null) {
                    active.node().resumed(a);
                }
            }

            @Override
            @Nullable
            public BlockPos displayTarget() {
                return active != null ? active.node().displayTarget() : null;
            }

            @Override
            @Nullable
            public NpcActivity activity() {
                return active != null ? active.node().activity() : null;
            }

            @Override
            @Nullable
            public String failReason() {
                return failed;
            }
        };
    }

    /**
     * 守卫：条件成立才跑子节点。开始时不成立就跳过（SKIPPED，顺序节点接着走下一步）；
     * 跑到一半条件不成立了，马上停下子节点、判失败（{@code fail.gdynworld.condition_lost}），外面的回退 / 条件分支就去试下一个。
     * 每刻判断一次，条件要便宜。
     */
    public static <A> Behavior<A> guard(Predicate<A> when, Behavior<A> child) {
        return new Decorator<>(child) {
            @Override
            public String kind() {
                return "guard";
            }

            private boolean open;
            private boolean lost;

            @Override
            public void start(A a) {
                lost = false;
                open = when.test(a);
                if (open) {
                    child.start(a);
                }
            }

            @Override
            public Status tick(A a) {
                if (!open) {
                    return lost ? Status.FAILURE : Status.SKIPPED;
                }
                if (!when.test(a)) {
                    open = false;
                    lost = true;
                    child.stop(a);
                    return Status.FAILURE;
                }
                return child.tick(a);
            }

            @Override
            public void stop(A a) {
                if (open) {
                    child.stop(a);
                }
                open = false;
            }

            @Override
            public long body() {
                return open ? child.body() : 0;
            }

            @Override
            @Nullable
            public String failReason() {
                return lost ? "fail.gdynworld.condition_lost" : child.failReason();
            }
        };
    }

    /** 失败了重来，最多 {@code times} 次（第 times + 1 次失败才算失败）。 */
    public static <A> Behavior<A> retry(int times, Behavior<A> child) {
        return new Decorator<>(child) {
            @Override
            public String kind() {
                return "retry";
            }

            private int left;

            @Override
            public void start(A a) {
                left = times;
                child.start(a);
            }

            @Override
            public Status tick(A a) {
                Status s = child.tick(a);
                if (s == Status.FAILURE && left-- > 0) {
                    child.stop(a);
                    child.start(a);
                    return Status.RUNNING;
                }
                return s;
            }
        };
    }

    /** 超时：跑了 {@code ticks} 刻还没完就停下、算失败（原因 {@code fail.gdynworld.timeout}）。 */
    public static <A> Behavior<A> timeout(int ticks, Behavior<A> child) {
        return new Decorator<>(child) {
            @Override
            public String kind() {
                return "timeout";
            }

            private int age;
            private boolean timedOut;

            @Override
            public void start(A a) {
                age = 0;
                timedOut = false;
                child.start(a);
            }

            @Override
            public Status tick(A a) {
                if (++age > ticks) {
                    timedOut = true;
                    return Status.FAILURE;
                }
                return child.tick(a);
            }

            @Override
            @Nullable
            public String failReason() {
                return timedOut ? "fail.gdynworld.timeout" : child.failReason();
            }
        };
    }

    /** 一遍一遍地做，失败就失败，自己不会成功。 */
    public static <A> Behavior<A> repeat(Behavior<A> child) {
        return new Decorator<>(child) {
            @Override
            public String kind() {
                return "repeat";
            }

            @Override
            public Status tick(A a) {
                Status s = child.tick(a);
                if (s == Status.SUCCESS || s == Status.SKIPPED) {
                    child.stop(a);
                    child.start(a);
                    return Status.RUNNING;
                }
                return s;
            }
        };
    }

    /** 一直做子节点（结束了就重来），直到条件成立才成功。 */
    public static <A> Behavior<A> until(Predicate<A> done, Behavior<A> child) {
        return new Decorator<>(child) {
            @Override
            public String kind() {
                return "until";
            }

            @Override
            public Status tick(A a) {
                if (done.test(a)) {
                    return Status.SUCCESS;
                }
                Status s = child.tick(a);
                if (s != Status.RUNNING) {
                    child.stop(a);
                    child.start(a);
                }
                return Status.RUNNING;
            }
        };
    }

    /** 每 {@code interval} 刻做一次子节点（做完等下一次），永远不结束。等的时候不占资源。 */
    public static <A> Behavior<A> every(int interval, Behavior<A> child) {
        return new Decorator<>(child) {
            @Override
            public String kind() {
                return "every";
            }

            private int wait;
            private boolean running;

            @Override
            public void start(A a) {
                wait = 0;
                running = false;
            }

            @Override
            public Status tick(A a) {
                if (!running) {
                    if (--wait > 0) {
                        return Status.RUNNING;
                    }
                    running = true;
                    child.start(a);
                }
                Status s = child.tick(a);
                if (s != Status.RUNNING) {
                    child.stop(a);
                    running = false;
                    wait = Math.max(1, interval);
                }
                return Status.RUNNING;
            }

            @Override
            public void stop(A a) {
                if (running) {
                    child.stop(a);
                    running = false;
                }
            }

            @Override
            public long body() {
                return running ? child.body() : 0;
            }

            @Override
            public String phase() {
                return running ? child.phase() : "";
            }
        };
    }

    /** 这个子树占哪些资源（覆盖子节点自己的声明：子树沿用这份授权）。 */
    public static <A> Behavior<A> uses(long mask, Behavior<A> child) {
        return new Decorator<>(child) {
            @Override
            public String kind() {
                return "uses";
            }

            @Override
            public long body() {
                return mask;
            }

            @Override
            public long fullBody() {
                return mask;
            }
        };
    }

    /**
     * 带自己参数表的子树：开始时新建一张（外层是当前最近的那张），{@code params} 往里填；子树里 {@link Exec#board()} 拿到它，
     * 读不到往外层找，写只写这张。结束时丢掉。
     */
    public static <A> Behavior<A> withParams(Consumer<Blackboard> params, Behavior<A> child) {
        return new Decorator<>(child) {
            @Override
            public String kind() {
                return "withParams";
            }

            @Nullable
            private Blackboard table;

            @Override
            public void start(A a) {
                table = new Blackboard(Exec.board());
                params.accept(table);
                Blackboard before = Exec.enter(table);
                try {
                    child.start(a);
                } finally {
                    Exec.leave(before);
                }
            }

            @Override
            public Status tick(A a) {
                Blackboard before = table != null ? Exec.enter(table) : null;
                try {
                    return child.tick(a);
                } finally {
                    Exec.leave(before);
                }
            }

            @Override
            public void stop(A a) {
                Blackboard before = table != null ? Exec.enter(table) : null;
                try {
                    child.stop(a);
                } finally {
                    Exec.leave(before);
                    table = null;
                }
            }

            @Override
            public void resumed(A a) {
                Blackboard before = table != null ? Exec.enter(table) : null;
                try {
                    child.resumed(a);
                } finally {
                    Exec.leave(before);
                }
            }

            @Override
            public java.util.Map<String, Object> params() {
                return table != null ? table.ownValues() : java.util.Map.of();
            }
        };
    }

    /**
     * 运行中替换子树里的节点：找到稳定 ID 是 {@code nodeId} 的节点（{@code Nodes.id} 包过的），换成 {@code with.apply(旧节点)}。
     * 不马上换：在那个节点下一次被推进时（安全点）停旧的、开始新的；还没开始的直接换掉。只换组合节点下面的（根就是整个分支，
     * 换根用执行器的 REPLACE）。返回找到了几处。不展开懒子树、不调回调。
     */
    public static <A> int replace(Behavior<A> root, String nodeId, java.util.function.UnaryOperator<Behavior<A>> with) {
        int[] n = {0};
        replaceIn(root, nodeId, with, n, 0);
        return n[0];
    }

    @SuppressWarnings("unchecked")
    private static <A> void replaceIn(Behavior<A> node, String nodeId, java.util.function.UnaryOperator<Behavior<A>> with, int[] n, int depth) {
        if (depth > 64) {
            return;
        }
        for (Behavior<A> c : node.children()) {
            if (c instanceof Live<A> live && nodeId.equals(live.nodeId())) {
                live.next = with.apply(live.next != null ? live.next : live.inner);
                n[0]++;
                continue;   // 换掉的这棵不再往下找
            }
            replaceIn(c, nodeId, with, n, depth + 1);
        }
    }

    /** 并发策略：什么时候结束。 */
    public enum Policy {
        /** 全部成功（或跳过）才成功，任一失败就失败。 */
        ALL,
        /** 任一成功就成功，全部失败才失败。 */
        ANY
    }

    /**
     * 宽松型并发：每刻推进还在跑的子节点，只看<b>当前阶段</b>的资源——两个子节点这一刻要同一个资源时，后面的等着（不失败），
     * 前面的放开了再推进。比如「走过去」和「吃东西」并行：走路只占腿，吃只占手；到了地方要挖（要手）时等吃完。
     * 结束时停下还在跑的子节点（释放导航、资源）。
     */
    @SafeVarargs
    public static <A> Behavior<A> parallel(Policy policy, Behavior<A>... children) {
        return new Parallel<>(policy, false, children);
    }

    /**
     * 严格型并发：按子节点<b>全程</b>可能用的资源（{@link Behavior#fullBody}）错开。全程资源和前面还没结束的子节点重叠的，
     * 等它们结束才开始；不重叠的同时做。
     */
    @SafeVarargs
    public static <A> Behavior<A> parallelStrict(Policy policy, Behavior<A>... children) {
        return new Parallel<>(policy, true, children);
    }

    private static final class Parallel<A> implements Behavior<A> {
        private final Policy policy;
        private final boolean strict;
        private final Behavior<A>[] children;
        /** null = 还没开始，RUNNING = 在跑，其余 = 结束。 */
        private final Status[] state;
        /** 这一刻被同一并发组里前面的子节点挡住（宽松型）。 */
        private final boolean[] held;
        @Nullable
        private String failed;

        @Override
        public java.util.List<? extends Behavior<A>> children() {
            return java.util.List.of(children);
        }

        @Override
        public String kind() {
            return strict ? "parallel_strict" : "parallel";
        }

        Parallel(Policy policy, boolean strict, Behavior<A>[] children) {
            this.policy = policy;
            this.strict = strict;
            this.children = Live.all(children);
            this.state = new Status[children.length];
            this.held = new boolean[children.length];
        }

        @Override
        public void start(A a) {
            java.util.Arrays.fill(state, null);
            java.util.Arrays.fill(held, false);
            failed = null;
            admit(a);
        }

        /** 严格型：全程资源不和前面没结束的重叠才开始。宽松型：都马上开始。 */
        private void admit(A a) {
            long busy = 0;
            for (int i = 0; i < children.length; i++) {
                if (state[i] != null && state[i] != Status.RUNNING) {
                    continue;
                }
                long full = children[i].fullBody();
                long m = full == INHERIT ? -1L : full;
                if (state[i] == null) {
                    if (strict && (busy & m) != 0) {
                        busy |= m;
                        continue;   // 等前面的
                    }
                    state[i] = Status.RUNNING;
                    children[i].start(a);
                }
                busy |= m;
            }
        }

        @Override
        public Status tick(A a) {
            if (strict) {
                admit(a);
            }
            long seen = 0;
            for (int i = 0; i < children.length; i++) {
                held[i] = false;
                if (state[i] != Status.RUNNING) {
                    continue;
                }
                long b = children[i].body();
                long m = b == INHERIT ? -1L : b;
                if (!strict && (seen & m) != 0) {
                    held[i] = true;   // 这一刻要的资源被前面的子节点用着：等
                    continue;
                }
                seen |= m;
                Status s = children[i].tick(a);
                if (s != Status.RUNNING) {
                    if (s == Status.FAILURE && failed == null) {
                        failed = children[i].failReason();
                    }
                    children[i].stop(a);
                    state[i] = s;
                }
            }
            int success = 0, failure = 0, done = 0;
            for (Status s : state) {
                if (s == Status.SUCCESS) {
                    success++;
                    done++;
                } else if (s == Status.FAILURE) {
                    failure++;
                    done++;
                } else if (s == Status.SKIPPED) {
                    done++;
                }
            }
            Status result = switch (policy) {
                case ALL -> failure > 0 ? Status.FAILURE : done == children.length ? (success > 0 ? Status.SUCCESS : Status.SKIPPED) : Status.RUNNING;
                case ANY -> success > 0 ? Status.SUCCESS : done == children.length ? (failure > 0 ? Status.FAILURE : Status.SKIPPED) : Status.RUNNING;
            };
            if (result != Status.RUNNING) {
                stopRunning(a);
            }
            return result;
        }

        private void stopRunning(A a) {
            for (int i = 0; i < children.length; i++) {
                if (state[i] == Status.RUNNING) {
                    children[i].stop(a);
                    state[i] = Status.FAILURE;
                }
            }
        }

        @Override
        public void stop(A a) {
            stopRunning(a);
        }

        @Override
        public String phase() {
            for (int i = 0; i < children.length; i++) {
                if (state[i] == Status.RUNNING && !held[i]) {
                    return children[i].phase();
                }
            }
            return children.length > 0 ? children[0].phase() : "";
        }

        /** 这一刻要的资源：在跑的子节点要的并集（宽松型里被挡住的也算上，免得一直申请不到）。 */
        @Override
        public long body() {
            long mask = 0;
            boolean any = false;
            for (int i = 0; i < children.length; i++) {
                if (state[i] == Status.RUNNING) {
                    long b = children[i].body();
                    if (b != INHERIT) {
                        mask |= b;
                        any = true;
                    } else {
                        return INHERIT;
                    }
                }
            }
            return any ? mask : 0;
        }

        @Override
        public long fullBody() {
            return union(children);
        }

        @Override
        public void resumed(A a) {
            for (int i = 0; i < children.length; i++) {
                if (state[i] == Status.RUNNING) {
                    children[i].resumed(a);
                }
            }
        }

        @Override
        @Nullable
        public BlockPos displayTarget() {
            for (int i = 0; i < children.length; i++) {
                if (state[i] == Status.RUNNING && children[i].displayTarget() != null) {
                    return children[i].displayTarget();
                }
            }
            return null;
        }

        @Override
        @Nullable
        public NpcActivity activity() {
            for (int i = 0; i < children.length; i++) {
                if (state[i] == Status.RUNNING && children[i].activity() != null) {
                    return children[i].activity();
                }
            }
            return null;
        }

        @Override
        @Nullable
        public String failReason() {
            return failed;
        }
    }

    /**
     * 跨执行者的共享资源（法阵、建筑工位）：一次拿全 {@code ids} 才跑子节点。
     * <ul>
     *   <li>拿不到就登记等待：等待时自己不占任何资源（免得拿着手脚等别人），资源放开时被唤醒再试。</li>
     *   <li>拿到以后先按子节点要的部位让执行器仲裁，下一刻真拿到了手脚才开始子节点（和顺序节点换步一样）。</li>
     *   <li>不许拿着等：这个分支已经拿着别的预约（外层）时，内层只试一次，拿不到就失败（{@code fail.gdynworld.busy}），不登记等待。
     *       要好几样的写在同一个预约里。</li>
     *   <li>结束、取消、卸载时放开租约或撤掉等待（用拿的时候记下的分支和资源池，不依赖停的时候的上下文）。</li>
     * </ul>
     */
    public static <A> Behavior<A> reserve(Function<A, Set<String>> ids, Behavior<A> child) {
        return new Decorator<>(child) {
            @Override
            public String kind() {
                return "reserve";
            }

            @Nullable
            private SharedResources.Lease lease;
            @Nullable
            private SharedResources pool;
            private boolean pending;
            private boolean started;
            @Nullable
            private String failed;
            private Set<String> wanted = Set.of();

            @Override
            public void start(A a) {
                started = false;
                pending = false;
                lease = null;
                failed = null;
                pool = Exec.shared();
                wanted = ids.apply(a);
            }

            @Override
            public Status tick(A a) {
                if (lease == null) {
                    Branch<?> branch = Exec.branch();
                    if (branch == null || pool == null) {
                        return Status.FAILURE;
                    }
                    if (pool.holding(branch)) {
                        lease = pool.tryAcquire(this, branch, wanted);   // 拿着外层的：只试一次
                        if (lease == null) {
                            failed = "fail.gdynworld.busy";
                            return Status.FAILURE;
                        }
                    } else {
                        if (pool.waitingFor(this) && !pool.woken(this)) {
                            return Status.RUNNING;   // 登记过了，资源没变：不重试，等唤醒
                        }
                        lease = pool.acquire(this, branch, wanted);
                        if (lease == null) {
                            return Status.RUNNING;
                        }
                    }
                    pending = true;   // 这一刻先报子节点要的部位，下一刻拿到了再开始
                    return Status.RUNNING;
                }
                if (pending) {
                    pending = false;
                    started = true;
                    child.start(a);
                }
                return child.tick(a);
            }

            @Override
            public void stop(A a) {
                try {
                    if (started) {
                        started = false;
                        child.stop(a);
                    }
                } finally {
                    pending = false;
                    if (lease != null) {
                        lease.release();
                        lease = null;
                    } else if (pool != null) {
                        pool.cancelWait(this);
                    }
                }
            }

            @Override
            public void resumed(A a) {
                if (started) {
                    child.resumed(a);
                }
            }

            @Override
            public long body() {
                if (started) {
                    return child.body();
                }
                return pending ? child.fullBody() : 0;   // 等共享资源时不占自己的资源
            }

            @Override
            public String phase() {
                return started ? child.phase() : "phase.gdynworld.waiting_resource";
            }

            @Override
            @Nullable
            public String failReason() {
                return failed != null ? failed : child.failReason();
            }
        };
    }

    @SafeVarargs
    static <A> long union(Behavior<A>... nodes) {
        long m = 0;
        boolean any = false;
        for (Behavior<A> n : nodes) {
            long b = n.fullBody();
            if (b == INHERIT) {
                return INHERIT;
            }
            m |= b;
            any = true;
        }
        return any ? m : 0;
    }
}
