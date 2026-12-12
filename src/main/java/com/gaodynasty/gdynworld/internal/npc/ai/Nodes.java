package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.internal.exec.Behavior;
import com.gaodynasty.gdynworld.internal.exec.Behaviors;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * NPC 行为树的节点（组合是 {@link Behaviors} 里通用的那一套，这里给 NPC 用的现成写法，拿到的都是 {@link Node}）：
 * <ul>
 *   <li>{@link #sequence} 一步一步（失败就失败，跳过的接着下一步）；{@link #fallback} 一个不行换下一个；</li>
 *   <li>{@link #select} 每刻执行第一个条件成立的分支（换分支先停旧的）；{@link #guard} 条件不成立就跳过；</li>
 *   <li>{@link #repeat} / {@link #until} / {@link #every} 重复；{@link #retry} 限次重试；{@link #timeout} 超时；</li>
 *   <li>{@link #parallel} 宽松型并发（只看当前阶段的身体部位：走路时吃东西）、{@link #parallelStrict} 严格型（按全程部位错开）；</li>
 *   <li>{@link #uses} 声明子树占的部位，{@link #reserve} 跨执行者的共享资源（法阵、工位），{@link #withParams} 带参数的子树。</li>
 * </ul>
 * 叶子：{@link #action}、{@link #run}、{@link #waitTicks}、{@link #waitUntil}，移动和战斗在 {@link Moves} / {@link Fight}。
 */
public final class Nodes {
    private Nodes() {}

    public static final String PREFIX = "phase.gdynworld.";
    /** 没有自己声明身体部位：沿用外层的。 */
    public static final long INHERIT = Node.INHERIT;

    // ---- 叶子 ----

    /** 每刻做 {@code tick}，返回 SUCCESS / FAILURE / SKIPPED 就结束。阶段语言键是 {@code phase.gdynworld.<phase>}。 */
    public static Node action(String phase, Function<GdynNpc, Node.Status> tick) {
        return Node.of(Behaviors.action(PREFIX + phase, tick));
    }

    /** 做一次，然后成功。 */
    public static Node run(String phase, Consumer<GdynNpc> once) {
        return Node.of(Behaviors.run(PREFIX + phase, once));
    }

    /** 等 {@code ticks} 刻，每刻做 {@code each}。不占身体部位。 */
    public static Node waitTicks(String phase, int ticks, Consumer<GdynNpc> each) {
        return Node.of(Behaviors.waitTicks(PREFIX + phase, ticks, each));
    }

    /** 一直等到条件成立（成功）。不占身体部位。 */
    public static Node waitUntil(String phase, Predicate<GdynNpc> done) {
        return Node.of(Behaviors.waitUntil(PREFIX + phase, done));
    }

    // ---- 组合 ----

    public static Node sequence(Node... steps) {
        return Node.of(Behaviors.sequence(steps));
    }

    public static Node fallback(Node... options) {
        return Node.of(Behaviors.fallback(options));
    }

    /** {@link #select} 的一个分支。 */
    public static Behaviors.Option<GdynNpc> when(Predicate<GdynNpc> condition, Node node) {
        return new Behaviors.Option<>(condition, node);
    }

    public static Behaviors.Option<GdynNpc> otherwise(Node node) {
        return new Behaviors.Option<>(null, node);
    }

    @SafeVarargs
    public static Node select(Behaviors.Option<GdynNpc>... options) {
        return Node.of(Behaviors.select(options));
    }

    public static Node guard(Predicate<GdynNpc> when, Node node) {
        return Node.of(Behaviors.guard(when, node));
    }

    public static Node retry(int times, Node node) {
        return Node.of(Behaviors.retry(times, node));
    }

    public static Node timeout(int ticks, Node node) {
        return Node.of(Behaviors.timeout(ticks, node));
    }

    public static Node repeat(Node node) {
        return Node.of(Behaviors.repeat(node));
    }

    public static Node until(Predicate<GdynNpc> done, Node node) {
        return Node.of(Behaviors.until(done, node));
    }

    public static Node every(int interval, Node node) {
        return Node.of(Behaviors.every(interval, node));
    }

    /** 并发策略。 */
    public enum Policy { ALL, ANY }

    private static Behaviors.Policy p(Policy policy) {
        return policy == Policy.ALL ? Behaviors.Policy.ALL : Behaviors.Policy.ANY;
    }

    /** 宽松型并发：只看当前阶段的身体部位，这一刻冲突的子节点等着（走路时吃东西，到了要挖时等吃完）。 */
    public static Node parallel(Policy policy, Node... children) {
        return Node.of(Behaviors.parallel(p(policy), children));
    }

    /** 严格型并发：全程部位和前面没结束的子节点重叠的，等它们结束再开始。 */
    public static Node parallelStrict(Policy policy, Node... children) {
        return Node.of(Behaviors.parallelStrict(p(policy), children));
    }

    /**
     * 这个子树占哪些身体部位（{@link com.gaodynasty.gdynworld.api.script.BodyParts} 掩码），覆盖子节点自己的声明：
     * 子树沿用这份授权，要更多的得先结束再统一申请。
     */
    public static Node uses(long mask, Node node) {
        return Node.of(Behaviors.uses(mask, node));
    }

    /** 跨执行者的共享资源：一次拿全 {@code ids}（法阵、工位的实例 ID）才跑子树，拿不到就等（等的时候不占身体部位）。 */
    public static Node reserve(Function<GdynNpc, java.util.Set<String>> ids, Node node) {
        return Node.of(Behaviors.reserve(ids, node));
    }

    /**
     * 懒展开的子树：开始时才把整棵树造出来（或从池子里拿），结束收起。没开始前只报声明的部位 {@code declared}。
     * 见 {@link Behaviors#subtree}。
     */
    public static Node subtree(long declared, Function<GdynNpc, Node> expand,
                               @Nullable Consumer<com.gaodynasty.gdynworld.internal.exec.Behavior<GdynNpc>> collapse) {
        return Node.of(Behaviors.subtree(declared, expand::apply, collapse));
    }

    /** 带参数的子树：开始时把参数写进分支的黑板。 */
    public static Node withParams(Consumer<com.gaodynasty.gdynworld.internal.exec.Blackboard> params, Node node) {
        return Node.of(Behaviors.withParams(params, node));
    }

    /**
     * 给节点一个稳定 ID，脚本可以在行为树建好以后包装或替换它：
     * {@code @Around("tree:lordera:move/path") Node swim(GdynNpc npc, Orig<Node> orig) { return ...orig.call()...; }}。
     * 每次节点开始时问一次当前 NPC（规则、维度、它自己挂的脚本）有没有包装；没有就是原节点。
     */
    public static Node id(String id, Node node) {
        int slot = com.gaodynasty.gdynworld.internal.script.ScriptRuntime.treeSlot(id);
        return new Node() {
            private Node inner = node;

            @Override
            public void start(GdynNpc npc) {
                inner = com.gaodynasty.gdynworld.internal.script.ScriptRuntime.wrapTreeNode(npc, slot, node);
                inner.start(npc);
            }

            @Override
            public String nodeId() {
                return id;
            }

            @Override
            public String kind() {
                return inner.kind();
            }

            @Override
            public java.util.List<? extends com.gaodynasty.gdynworld.internal.exec.Behavior<GdynNpc>> children() {
                return java.util.List.of(inner);
            }

            @Override
            public Status tick(GdynNpc npc) {
                return inner.tick(npc);
            }

            @Override
            public void stop(GdynNpc npc) {
                inner.stop(npc);
            }

            @Override
            public void resumed(GdynNpc npc) {
                inner.resumed(npc);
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
            @Nullable
            public net.minecraft.core.BlockPos displayTarget() {
                return inner.displayTarget();
            }

            @Override
            @Nullable
            public String failReason() {
                return inner.failReason();
            }
        };
    }

    /**
     * 供需节点：{@code child} 在跑的时候，声明「{@code owner} 这里需要 {@code amount} 个 {@code res}」（行为树只管执行；
     * 调度器读这些声明派人送：缺口 = 声明的量 - 实际库存）。换了分支，声明自然换掉。
     */
    public static Node needs(com.gaodynasty.gdynworld.internal.building.BuildingInstance owner, com.gaodynasty.gdynworld.api.script.Res res,
                             long amount, com.gaodynasty.gdynworld.api.script.Urgency urgency, Node child,
                             com.gaodynasty.gdynworld.api.script.Channel... channels) {
        return declare(new com.gaodynasty.gdynworld.internal.economy.SupplyDemandBoard.Decl(
                com.gaodynasty.gdynworld.internal.economy.SupplyDemandBoard.Dir.NEED, owner, res, amount, urgency,
                java.util.Set.of(channels.length > 0 ? channels : new com.gaodynasty.gdynworld.api.script.Channel[] {
                        com.gaodynasty.gdynworld.api.script.Channel.HAUL, com.gaodynasty.gdynworld.api.script.Channel.REMOTE})), child);
    }

    /** 预计产出：{@code child} 在跑的时候，声明「做完会产出 {@code amount} 个 {@code res}」。做完进了库存才是实际供给。 */
    public static Node provides(com.gaodynasty.gdynworld.internal.building.BuildingInstance owner, com.gaodynasty.gdynworld.api.script.Res res,
                                long amount, Node child) {
        return declare(new com.gaodynasty.gdynworld.internal.economy.SupplyDemandBoard.Decl(
                com.gaodynasty.gdynworld.internal.economy.SupplyDemandBoard.Dir.PREDICT, owner, res, amount,
                com.gaodynasty.gdynworld.api.script.Urgency.LOW, java.util.Set.of()), child);
    }

    private static Node declare(com.gaodynasty.gdynworld.internal.economy.SupplyDemandBoard.Decl decl, Node child) {
        return Node.of(new Behaviors.Decorator<GdynNpc>(child) {
            @Override
            public void start(GdynNpc npc) {
                com.gaodynasty.gdynworld.internal.economy.SupplyDemandBoard.put(this, decl);
                child.start(npc);
            }

            @Override
            public Behavior.Status tick(GdynNpc npc) {
                Behavior.Status s = child.tick(npc);
                if (s != Behavior.Status.RUNNING) {
                    com.gaodynasty.gdynworld.internal.economy.SupplyDemandBoard.remove(this);
                }
                return s;
            }

            @Override
            public void stop(GdynNpc npc) {
                com.gaodynasty.gdynworld.internal.economy.SupplyDemandBoard.remove(this);
                child.stop(npc);
            }
        });
    }
}
