package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * NPC行为的组成部分。四种结合步骤的方法足以满足所有条件：
 * <ul>
 * <li>{@link #sequence}: 一步一步 (一旦失败就失败了);</li>
 * <li>{@link #select} 在每个游戏刻执行第一个条件满足的分支。切换分支会先中止原分支，用于替代 if/else 判断链。</li>
 * <li>{@link #repeat}:一次又一次的步骤 (直到它失败); </li>
 * <li>{@link #until}:继续做一个步骤，直到一个条件维持，然后成功。</li>
 * </ul>
 * 页面是小行动：{@link #action}, {@link #run}, {@link #waitTicks},加上运动和战斗步骤在其他地方。
 */
public final class Nodes {
    private Nodes() {}

    public static final String PREFIX = "phase.gdynworld.";

    // ---- 叶子 ----

    /** 一个步骤，在返回SUCCESS或FAILURE之前，执行{@code tick}每个tick。 */
    public static Node action(String phase, Function<GdynNpc, Node.Status> tick) {
        return new Node() {
            @Override
            public Node.Status tick(GdynNpc npc) {
                return tick.apply(npc);
            }

            @Override
            public String phase() {
                return PREFIX + phase;
            }
        };
    }

    /** 一步做一次，然后成功。 */
    public static Node run(String phase, Consumer<GdynNpc> once) {
        return action(phase, npc -> {
            once.accept(npc);
            return Node.Status.SUCCESS;
        });
    }

    /** 等待 {@code ticks} 游戏刻 (e.g.一个废除或恢复),同时做 {@code each}每 游戏刻。 */
    public static Node waitTicks(String phase, int ticks, Consumer<GdynNpc> each) {
        return new Node() {
            private int left;

            @Override
            public void start(GdynNpc npc) {
                left = ticks;
            }

            @Override
            public Node.Status tick(GdynNpc npc) {
                each.accept(npc);
                return --left <= 0 ? Node.Status.SUCCESS : Node.Status.RUNNING;
            }

            @Override
            public String phase() {
                return PREFIX + phase;
            }
        };
    }

    // ---- 组合 ----

    /**
     * 给节点一个稳定 ID，脚本可以在行为树建好以后包装或替换它：
     * {@code @Around("tree:lordera:move/path") Node swim(GdynNpc npc, Orig<Node> orig) { return ...orig.call()...; }}。
     * 每次节点开始时问一次当前 NPC（规则、维度、它自己挂的脚本）有没有包装；没有就是原节点。
     */
    /** 没有自己声明身体部位：沿用外层（任务）的。 */
    public static final long INHERIT = Node.INHERIT;

    /**
     * 这个子树占哪些身体部位（{@link com.gaodynasty.gdynworld.api.script.BodyParts} 掩码），覆盖子节点自己的声明：
     * 子树沿用这份授权，要更多的得先结束再统一申请。
     */
    public static Node uses(long mask, Node node) {
        return new Node() {
            @Override
            public void start(GdynNpc npc) {
                node.start(npc);
            }

            @Override
            public Node.Status tick(GdynNpc npc) {
                return node.tick(npc);
            }

            @Override
            public void stop(GdynNpc npc) {
                node.stop(npc);
            }

            @Override
            public String phase() {
                return node.phase();
            }

            @Override
            public long body() {
                return mask;
            }
        };
    }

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
            public Status tick(GdynNpc npc) {
                return inner.tick(npc);
            }

            @Override
            public void stop(GdynNpc npc) {
                inner.stop(npc);
            }

            @Override
            public String phase() {
                return inner.phase();
            }

            @Override
            public long body() {
                return inner.body();
            }
        };
    }

    /**
     * 供需节点：{@code child} 在跑的时候，声明「{@code owner} 这里需要 {@code amount} 个 {@code res}」（行为树只管执行；
     * 调度器读这些声明派人送：缺口 = 声明的量 - 实际库存）。比如铁匠铺打剑的分支：
     * {@code Nodes.needs(forge, Res.item(IRON_INGOT), 2, Urgency.NORMAL, Forge.work(200), Channel.HAUL)}。换了分支，声明自然换掉。
     */
    public static Node needs(com.gaodynasty.gdynworld.internal.building.BuildingInstance owner, com.gaodynasty.gdynworld.api.script.Res res,
                             long amount, com.gaodynasty.gdynworld.api.script.Urgency urgency, Node child,
                             com.gaodynasty.gdynworld.api.script.Channel... channels) {
        return declare(new com.gaodynasty.gdynworld.internal.economy.SupplyDemandBoard.Decl(
                com.gaodynasty.gdynworld.internal.economy.SupplyDemandBoard.Dir.NEED, owner, res, amount, urgency,
                java.util.Set.of(channels.length > 0 ? channels : new com.gaodynasty.gdynworld.api.script.Channel[] {
                        com.gaodynasty.gdynworld.api.script.Channel.HAUL, com.gaodynasty.gdynworld.api.script.Channel.REMOTE})), child);
    }

    /**
     * 预计产出：{@code child} 在跑的时候，声明「做完会产出 {@code amount} 个 {@code res}」。只是计划信息；做完东西进了库存，
     * 就是实际的供给（可交付以后才算数）。
     */
    public static Node provides(com.gaodynasty.gdynworld.internal.building.BuildingInstance owner, com.gaodynasty.gdynworld.api.script.Res res,
                                long amount, Node child) {
        return declare(new com.gaodynasty.gdynworld.internal.economy.SupplyDemandBoard.Decl(
                com.gaodynasty.gdynworld.internal.economy.SupplyDemandBoard.Dir.PREDICT, owner, res, amount,
                com.gaodynasty.gdynworld.api.script.Urgency.LOW, java.util.Set.of()), child);
    }

    private static Node declare(com.gaodynasty.gdynworld.internal.economy.SupplyDemandBoard.Decl decl, Node child) {
        return new Node() {
            @Override
            public void start(GdynNpc npc) {
                com.gaodynasty.gdynworld.internal.economy.SupplyDemandBoard.put(this, decl);
                child.start(npc);
            }

            @Override
            public Status tick(GdynNpc npc) {
                Status s = child.tick(npc);
                if (s != Status.RUNNING) {
                    com.gaodynasty.gdynworld.internal.economy.SupplyDemandBoard.remove(this);
                }
                return s;
            }

            @Override
            public void stop(GdynNpc npc) {
                com.gaodynasty.gdynworld.internal.economy.SupplyDemandBoard.remove(this);
                child.stop(npc);
            }

            @Override
            public String phase() {
                return child.phase();
            }

            @Override
            public long body() {
                return child.body();
            }
        };
    }

    public static Node sequence(Node... steps) {
        return new Node() {
            private int index;
            /** 换到下一步了但还没 start：这一刻先让仲裁按下一步的部位申请，下一刻拿到了再开始。 */
            private boolean pending;

            @Override
            public void start(GdynNpc npc) {
                index = 0;
                pending = false;
                steps[0].start(npc);
            }

            @Override
            public Node.Status tick(GdynNpc npc) {
                if (pending) {
                    pending = false;   // 能跑到这里说明下一步要的部位已经拿到
                    steps[index].start(npc);
                }
                Node.Status s = steps[index].tick(npc);
                if (s != Node.Status.SUCCESS) {
                    if (s == Node.Status.FAILURE) {
                        steps[index].stop(npc);
                    }
                    return s;
                }
                steps[index].stop(npc);
                if (++index >= steps.length) {
                    return Node.Status.SUCCESS;
                }
                pending = true;   // body() 现在报下一步的部位；下一刻仲裁拿到了才 start
                return Node.Status.RUNNING;
            }

            @Override
            public void stop(GdynNpc npc) {
                if (index < steps.length && !pending) {
                    steps[index].stop(npc);
                }
                pending = false;
            }

            @Override
            public String phase() {
                return steps[Math.min(index, steps.length - 1)].phase();
            }

            @Override
            public long body() {
                return index < steps.length ? steps[index].body() : INHERIT;
            }
        };
    }

    /** {@link #parallel} 什么时候结束。 */
    public enum Policy {
        /** 全部成功才成功，任一失败就失败。 */
        ALL,
        /** 任一成功就成功，全部失败才失败。 */
        ANY
    }

    /**
     * 并行：每刻把还在跑的子节点都推进一步，按 {@code policy} 结束；结束时停掉还在跑的子节点（释放它们的导航和占用）。
     * 身体部位是还在跑的子节点的并集，比如边走边射：{@code parallel(ALL, goTo(...)【腿】, shoot(...)【手】)}。
     * 子节点写同一样东西（都要导航、都要朝向）时由子节点自己约定，并行节点不仲裁。
     */
    public static Node parallel(Policy policy, Node... children) {
        return new Node() {
            private final Node.Status[] state = new Node.Status[children.length];

            @Override
            public void start(GdynNpc npc) {
                for (int i = 0; i < children.length; i++) {
                    state[i] = Node.Status.RUNNING;
                    children[i].start(npc);
                }
            }

            @Override
            public Node.Status tick(GdynNpc npc) {
                // 同时跑的子节点不能要同一个部位（比如两个都要手）：并行节点不仲裁，直接判失败
                long seen = 0;
                for (int i = 0; i < children.length; i++) {
                    if (state[i] == Node.Status.RUNNING) {
                        long b = children[i].body();
                        if (b != INHERIT) {
                            if ((seen & b) != 0) {
                                stopRunning(npc);
                                npc.fail("fail.gdynworld.parallel_conflict");
                                return Node.Status.FAILURE;
                            }
                            seen |= b;
                        }
                    }
                }
                int success = 0, failure = 0;
                for (int i = 0; i < children.length; i++) {
                    if (state[i] == Node.Status.RUNNING) {
                        Node.Status s = children[i].tick(npc);
                        if (s != Node.Status.RUNNING) {
                            children[i].stop(npc);
                            state[i] = s;
                        }
                    }
                    if (state[i] == Node.Status.SUCCESS) {
                        success++;
                    } else if (state[i] == Node.Status.FAILURE) {
                        failure++;
                    }
                }
                Node.Status result = switch (policy) {
                    case ALL -> failure > 0 ? Node.Status.FAILURE : success == children.length ? Node.Status.SUCCESS : Node.Status.RUNNING;
                    case ANY -> success > 0 ? Node.Status.SUCCESS : failure == children.length ? Node.Status.FAILURE : Node.Status.RUNNING;
                };
                if (result != Node.Status.RUNNING) {
                    stopRunning(npc);
                }
                return result;
            }

            private void stopRunning(GdynNpc npc) {
                for (int i = 0; i < children.length; i++) {
                    if (state[i] == Node.Status.RUNNING) {
                        children[i].stop(npc);
                        state[i] = Node.Status.FAILURE;
                    }
                }
            }

            @Override
            public void stop(GdynNpc npc) {
                stopRunning(npc);
            }

            @Override
            public String phase() {
                for (int i = 0; i < children.length; i++) {
                    if (state[i] == Node.Status.RUNNING) {
                        return children[i].phase();
                    }
                }
                return children.length > 0 ? children[0].phase() : "";
            }

            @Override
            public long body() {
                long mask = 0;
                boolean any = false;
                for (int i = 0; i < children.length; i++) {
                    if (state[i] == Node.Status.RUNNING) {
                        long b = children[i].body();
                        if (b != INHERIT) {
                            mask |= b;
                            any = true;
                        }
                    }
                }
                return any ? mask : INHERIT;
            }
        };
    }

    /** {@link #select} 的一个分支。在 {@code when} 条件满足时执行 {@code node}，条件为 null 时始终可执行。 */
    public record Branch(@Nullable Predicate<GdynNpc> when, Node node) {}

    public static Branch when(Predicate<GdynNpc> condition, Node node) {
        return new Branch(condition, node);
    }

    public static Branch otherwise(Node node) {
        return new Branch(null, node);
    }

    /**
     * 每个 游戏刻：第一个分支的状态保持运行。如果这是一个不同于上一个 游戏刻，旧分支被停止，新分支开始。恢复运行分支的状态 (FAILURE如果没有分支适用).
     */
    public static Node select(Branch... branches) {
        List<Branch> list = List.of(branches);
        return new Node() {
            @Nullable
            private Branch active;

            @Override
            public Node.Status tick(GdynNpc npc) {
                Branch pick = null;
                for (Branch b : list) {
                    if (b.when() == null || b.when().test(npc)) {
                        pick = b;
                        break;
                    }
                }
                if (pick != active) {
                    if (active != null) {
                        active.node().stop(npc);
                    }
                    active = pick;
                    if (active != null) {
                        active.node().start(npc);
                    }
                }
                if (active == null) {
                    return Node.Status.FAILURE;
                }
                Node.Status s = active.node().tick(npc);
                if (s != Node.Status.RUNNING) {
                    active.node().stop(npc);
                    active = null; // 重新启动它 (或其他分支) 下一个 游戏刻
                }
                return s;
            }

            @Override
            public void stop(GdynNpc npc) {
                if (active != null) {
                    active.node().stop(npc);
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
        };
    }

    /** 重复运行{@code node};失败时失败，永远不能自己成功。 */
    public static Node repeat(Node node) {
        return new Node() {
            @Override
            public void start(GdynNpc npc) {
                node.start(npc);
            }

            @Override
            public Node.Status tick(GdynNpc npc) {
                Node.Status s = node.tick(npc);
                if (s == Node.Status.SUCCESS) {
                    node.stop(npc);
                    node.start(npc);
                    return Node.Status.RUNNING;
                }
                return s;
            }

            @Override
            public void stop(GdynNpc npc) {
                node.stop(npc);
            }

            @Override
            public String phase() {
                return node.phase();
            }

            @Override
            public long body() {
                return node.body();
            }
        };
    }

    /** 持续执行 {@code node}，节点结束就重新启动。直到 {@code done} 满足时返回成功。 */
    public static Node until(Predicate<GdynNpc> done, Node node) {
        return new Node() {
            @Override
            public void start(GdynNpc npc) {
                node.start(npc);
            }

            @Override
            public Node.Status tick(GdynNpc npc) {
                if (done.test(npc)) {
                    return Node.Status.SUCCESS;
                }
                Node.Status s = node.tick(npc);
                if (s != Node.Status.RUNNING) {
                    node.stop(npc);
                    node.start(npc);
                }
                return Node.Status.RUNNING;
            }

            @Override
            public void stop(GdynNpc npc) {
                node.stop(npc);
            }

            @Override
            public String phase() {
                return node.phase();
            }

            @Override
            public long body() {
                return node.body();
            }
        };
    }
}
