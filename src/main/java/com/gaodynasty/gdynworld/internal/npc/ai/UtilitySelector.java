package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/** 只在选招时评分。已选子节点继续执行，备用分支才会定期重试。 */
public final class UtilitySelector<C> implements Node {
    public record Choice(double score, Supplier<Node> action) {}

    private final Class<C> contextType;
    private final Function<GdynNpc, C> context;
    private final List<BiFunction<GdynNpc, C, Node>> overrides;
    private final List<BiFunction<GdynNpc, C, Choice>> candidates;
    private final Node fallback;
    private final int retryTicks;
    private final String hookId;
    private final int hookSlot;
    private Node active;
    private boolean started;
    private int retry;

    public UtilitySelector(Class<C> contextType, Function<GdynNpc, C> context, Node fallback, int retryTicks, String hookId) {
        this(contextType, context, fallback, retryTicks, hookId, List.of(), List.of());
    }

    private UtilitySelector(Class<C> contextType, Function<GdynNpc, C> context, Node fallback, int retryTicks, String hookId,
                            List<BiFunction<GdynNpc, C, Node>> overrides,
                            List<BiFunction<GdynNpc, C, Choice>> candidates) {
        this.contextType = contextType;
        this.context = context;
        this.fallback = fallback;
        this.retryTicks = Math.max(1, retryTicks);
        this.hookId = hookId;
        this.hookSlot = hookId == null ? -1 : ScriptRuntime.treeSlot(hookId);
        this.overrides = overrides;
        this.candidates = candidates;
    }

    /** 已知节点的上下文类型时，将通用树钩子的返回值恢复为类型化选择器。 */
    @SuppressWarnings("unchecked")
    public static <C> UtilitySelector<C> as(Node node, Class<C> contextType) {
        if (node instanceof UtilitySelector<?> selector && selector.contextType == contextType) {
            return (UtilitySelector<C>) selector;
        }
        return null;
    }

    /** 返回带有新候选的选择器。返回 null 或非正分表示本次不参与。 */
    public UtilitySelector<C> withCandidate(BiFunction<GdynNpc, C, Choice> candidate) {
        var next = new ArrayList<>(candidates);
        next.add(candidate);
        return new UtilitySelector<>(contextType, context, fallback, retryTicks, hookId, overrides, List.copyOf(next));
    }

    /** 用固定分数加入一个已有任务。任务工厂返回 null 时跳过。 */
    public UtilitySelector<C> withTask(double score, BiFunction<GdynNpc, C, NpcTask> candidate) {
        return withCandidate((npc, value) -> {
            NpcTask task = candidate.apply(npc, value);
            return task == null ? null : new Choice(score, () -> taskNode(task));
        });
    }

    private static Node taskNode(NpcTask task) {
        return new Node() {
            @Override public void start(GdynNpc npc) { task.start(npc); }
            @Override public Status tick(GdynNpc npc) {
                return !task.tick(npc) ? Status.RUNNING : task.succeeded() ? Status.SUCCESS : Status.FAILURE;
            }
            @Override public void stop(GdynNpc npc) { task.stop(npc); }
            @Override public String phase() { return task.phase(); }
            @Override public long body() { return task.body(); }
        };
    }

    /** 新规则先于已有规则执行。返回节点时立即选中，返回 null 时继续。 */
    public UtilitySelector<C> withOverride(BiFunction<GdynNpc, C, Node> rule) {
        var next = new ArrayList<BiFunction<GdynNpc, C, Node>>(overrides.size() + 1);
        next.add(rule);
        next.addAll(overrides);
        return new UtilitySelector<>(contextType, context, fallback, retryTicks, hookId, List.copyOf(next), candidates);
    }

    private Node choose(GdynNpc npc) {
        C value = context.apply(npc);
        if (value == null) {
            return null;
        }
        Node configured = hookId == null ? this : ScriptRuntime.wrapTreeNode(npc, hookSlot, this);
        UtilitySelector<C> selector = as(configured, contextType);
        return selector == null ? configured : selector.choose(npc, value);
    }

    private Node choose(GdynNpc npc, C value) {
        for (var rule : overrides) {
            Node forced = rule.apply(npc, value);
            if (forced != null) {
                return forced;
            }
        }
        Choice best = null;
        double score = 0;
        for (var candidate : candidates) {
            Choice choice = candidate.apply(npc, value);
            if (choice != null && choice.score() > score) {
                best = choice;
                score = choice.score();
            }
        }
        return best != null ? best.action().get() : fallback;
    }

    @Override
    public Status tick(GdynNpc npc) {
        if (active == null || active == fallback && --retry <= 0) {
            Node next = choose(npc);
            retry = retryTicks;
            if (next == null) {
                stop(npc);
                return Status.FAILURE;
            }
            if (next != active) {
                stop(npc);
                active = next;
                // 下一刻由任务仲裁器按新子节点申请身体部位，再开始执行。
                return Status.RUNNING;
            }
        }
        if (!started) {
            started = true;
            active.start(npc);
        }
        Status status = active.tick(npc);
        if (status != Status.RUNNING) {
            boolean tryFallback = active != fallback && fallback != null && status == Status.FAILURE;
            stop(npc);
            if (tryFallback) {
                active = fallback;
                retry = retryTicks;
                return Status.RUNNING;
            }
        }
        return status;
    }

    @Override
    public void stop(GdynNpc npc) {
        Node previous = active;
        boolean wasStarted = started;
        active = null;
        started = false;
        if (wasStarted) {
            previous.stop(npc);
        }
    }

    @Override
    public String phase() {
        return active != null ? active.phase() : "";
    }

    @Override
    public long body() {
        return active != null ? active.body() : 0L;
    }
}
