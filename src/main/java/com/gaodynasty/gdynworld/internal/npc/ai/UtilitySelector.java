package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 只在选招时评分。已选子节点继续执行，备用分支才会定期重试。
 * 防连放：刚用过的招减分，{@code 分数 × (1 - 力度 × 剩余比例)}，在窗口内线性恢复（默认力度 0.5、窗口 100 刻，
 * {@link #withRepeatPenalty} 改）。招按 {@link Choice#key} 认，没写就按候选函数（同一处写的 lambda 是同一个）。
 */
public final class UtilitySelector<C> implements Node {
    public record Choice(double score, Supplier<Node> action, Object key) {
        public Choice(double score, Supplier<Node> action) {
            this(score, action, null);
        }

        /** 给这一招一个键（同一个键共用防连放的减分；不写按候选函数认）。 */
        public Choice key(Object k) {
            return new Choice(score, action, k);
        }
    }

    private double penalty = 0.5;
    private int window = 100;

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

    /** 用固定分数加一个现成的子树当候选（比如效果的施法节点）。工厂返回 null 时跳过。 */
    public UtilitySelector<C> withTask(double score, BiFunction<GdynNpc, C, Node> candidate) {
        return withCandidate((npc, value) -> {
            Node node = candidate.apply(npc, value);
            return node == null ? null : new Choice(score, () -> node);
        });
    }

    /** 防连放：{@code strength} 0～1（0 = 不减分），{@code ticks} 多久恢复满分。 */
    public UtilitySelector<C> withRepeatPenalty(double strength, int ticks) {
        var next = new UtilitySelector<>(contextType, context, fallback, retryTicks, hookId, overrides, candidates);
        next.penalty = Math.max(0, Math.min(1, strength));
        next.window = Math.max(1, ticks);
        return next;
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
        Object bestKey = null;
        double score = 0;
        long now = npc.tickCount;
        for (var candidate : candidates) {
            Choice choice = candidate.apply(npc, value);
            if (choice == null || choice.score() <= 0) {
                continue;
            }
            Object key = choice.key() != null ? choice.key() : candidate.getClass();
            double s = choice.score();
            if (penalty > 0 && npc.recentPicks.containsKey(key)) {
                long age = now - npc.recentPicks.getLong(key);
                if (age >= 0 && age < window) {
                    s *= 1.0 - penalty * (1.0 - (double) age / window);   // 刚用过：减分，随时间恢复
                }
            }
            if (s > score) {
                best = choice;
                bestKey = key;
                score = s;
            }
        }
        if (best == null) {
            return fallback;
        }
        npc.recentPicks.put(bestKey, now);
        if (npc.recentPicks.size() > 32) {
            npc.recentPicks.object2LongEntrySet().removeIf(e -> now - e.getLongValue() >= window);   // 过期的清掉
        }
        return best.action().get();
    }

    /** 只读查看：现在选中的那个动作（还没选是未展开）。 */
    @Override
    public java.util.List<? extends com.gaodynasty.gdynworld.internal.exec.Behavior<GdynNpc>> children() {
        return active != null ? java.util.List.of(active) : java.util.List.of();
    }

    @Override
    public boolean expanded() {
        return active != null;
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

    /**
     * 全程可能用到的：战斗都要走位，按腿算（具体哪招要手由那一招自己在这一刻报）。以前跟着 {@link #body()} 在开始前报 0，
     * 攻击命令就和谁都不冲突：替换时顶不掉正在做的事，被排到后面等（看着像按了 Shift）。
     */
    @Override
    public long fullBody() {
        return active != null ? active.fullBody() | com.gaodynasty.gdynworld.api.script.BodyParts.LEGS.bit()
                : com.gaodynasty.gdynworld.api.script.BodyParts.LEGS.bit();
    }
}
