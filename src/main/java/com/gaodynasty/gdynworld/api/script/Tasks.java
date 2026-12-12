package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.Interactions;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Moves;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.Nodes;
import com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy;
import com.gaodynasty.gdynworld.internal.npc.task.MoveTask;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * 供脚本调用的常用任务和仓储操作，可用于 {@link Interaction} 方法以及会下达指令的技能。任务表示 NPC 正在做的事，例如移动。
 * 可用 {@link #order} 或 {@link #queue} 下达任务，也可从 {@code @Interaction} 方法返回任务。
 * <p>
 * 自定义行为时，使用 {@link Nodes}（sequence、select、parallel、repeat、until、run、waitTicks、action）和 {@link Moves}（goTo、approach、guard）组合步骤，再用 {@link #of} 封装为任务。
 */
public final class Tasks {
    private Tasks() {}

    /** 自己找的攻击（反应、自动用）：打到它死或者寻敌策略说不追了为止；玩家的命令会顶掉它。 */
    public static Node attack(net.minecraft.world.entity.LivingEntity target) {
        return new com.gaodynasty.gdynworld.internal.npc.task.AttackTask(target, true);
    }

    /**
     * 走到建筑入口，随后对建筑仓储执行 {@code action}。仓储由蓝图中的容器合并而成，建筑运作时才能执行操作。{@code phase} 是显示给玩家的 NPC 活动阶段，
     * 语言键为 {@code phase.gdynworld.<phase>}。
     */
    public static Node visit(BuildingInstance building, String phase, Interactions.StorageAction action) {
        return Interactions.visit(building, phase, action);
    }

    /** 将 NPC 背包中除食物外的物品存入这座建筑的仓储，存入量受可用空间限制；每组都经 {@link Holdings}（修改点、事件）。 */
    public static void deposit(GdynNpc npc, BuildingInstance building, IItemHandler storage) {
        Interactions.deposit(npc, building, storage);
    }

    /** 从这座建筑的仓储取出满足条件的物品，数量受背包空间和 {@code limit} 限制；每组都经 {@link Holdings}。返回实际取出的数量。 */
    public static int withdraw(GdynNpc npc, BuildingInstance building, IItemHandler storage, Predicate<ItemStack> wanted, int limit) {
        return Interactions.withdraw(npc, building, storage, wanted, limit);
    }

    /** 移动到指定位置，可像普通移动指令一样垫方块过沟。 */
    public static Node moveTo(Vec3 target) {
        return new MoveTask(target);
    }

    /** 纯步行任务，只占腿。按现有地形寻路。 */
    public static Node walkTo(Vec3 target) {
        return new MoveTask(target, PathPolicy.NONE);
    }

    /** 自定义任务，按顺序执行步骤。全部完成或任一步失败时结束。 */
    public static Node of(NpcActivity activity, Node... steps) {
        Node root = steps.length == 1 ? steps[0] : Nodes.sequence(steps);
        return new com.gaodynasty.gdynworld.internal.npc.ai.Wrap(root) {
            @Override
            public NpcActivity activity() {
                return activity;
            }
        };
    }

    /** 与 {@link #of(NpcActivity, Node...)} 相同，活动类型显示为移动。 */
    public static Node of(Node... steps) {
        return of(NpcActivity.MOVING, steps);
    }

    /**
     * 用物品节点：背包里第一个满足 {@code which} 的物品，用在 {@code target} 上（见 {@link ItemUse}）。用成了成功，否则失败。
     * {@code allowProxy}：原版实体接口用不了时，可以借一次受控的 FakePlayer。占手。
     */
    public static Node useItem(java.util.function.Predicate<net.minecraft.world.item.ItemStack> which, ItemUse.Target target, boolean allowProxy) {
        return Nodes.uses(BodyParts.mask(BodyParts.HANDS), Nodes.action("using_item", npc -> {
            for (int i = 0; i < npc.backpack().getSlots(); i++) {
                if (which.test(npc.backpack().getStackInSlot(i))) {
                    return ItemUse.use(npc, i, target, allowProxy).consumesAction()
                            ? com.gaodynasty.gdynworld.internal.npc.ai.Node.Status.SUCCESS : com.gaodynasty.gdynworld.internal.npc.ai.Node.Status.FAILURE;
                }
            }
            npc.fail("fail.gdynworld.no_item");
            return com.gaodynasty.gdynworld.internal.npc.ai.Node.Status.FAILURE;
        }));
    }

    /** 治疗节点：复用原版 {@code heal}（触发原版的回血事件），一次回 {@code amount} 点。 */
    public static Node health(float amount) {
        return Nodes.run("healing", npc -> npc.heal(amount));
    }

    /** 执行一次 {@code once} 后完成的步骤。阶段语言键为 {@code phase.gdynworld.<phase>}。 */
    public static Node run(String phase, Consumer<GdynNpc> once) {
        return Nodes.run(phase, once);
    }

    /**
     * 深层改树：把这个 NPC 正在跑的分支里稳定 ID 是 {@code nodeId} 的节点（{@code Nodes.id} 包过的）换成 {@code with.apply(旧节点)}。
     * 经仲裁（修改点 {@code tree:lordera:tree/edit}，操作 SWAP），在那个节点下一次推进时换：旧的收尾、新的从头开始。返回改了几个分支。
     * <pre>{@code
     * Tasks.swap(npc, "lordera:move/path", old -> Nodes.sequence(Tasks.run("", n -> say(n)), old));   // 正在走的路前面加一步
     * }</pre>
     */
    public static int swap(GdynNpc npc, String nodeId, java.util.function.UnaryOperator<Node> with) {
        var exec = npc.exec();
        int n = 0;
        for (var list : java.util.List.of(exec.commands(), exec.residents())) {
            for (var b : java.util.List.copyOf(list)) {
                if (exec.swap(b, nodeId, old -> with.apply(Node.of(old)), Command.script(Command.Enqueue.REPLACE))) {
                    n++;
                }
            }
        }
        return n;
    }

    /**
     * 技能返回的子树里，这次施放的 {@link SkillTarget}（参与者、被选参数、执行者）：{@code Exec.board().get(Tasks.SKILL)}。
     * 和 {@code task(SkillTarget)} 收到的是同一个，子树里的节点不用再自己带着它。
     */
    public static final com.gaodynasty.gdynworld.internal.exec.Blackboard.Key<SkillTarget> SKILL =
            com.gaodynasty.gdynworld.internal.exec.Blackboard.Key.of("lordera:skill", SkillTarget.class);

    /** 询问节点写进分支黑板的答案（节点 ID → 选的值，读法和技能的 {@code SkillTarget.args()} 一样）。 */
    public static final com.gaodynasty.gdynworld.internal.exec.Blackboard.Key<SelectedArgs> ANSWER =
            com.gaodynasty.gdynworld.internal.exec.Blackboard.Key.of("lordera:answer", SelectedArgs.class);

    /**
     * 询问节点：请一个玩家按一棵选择树选，等回答。节点就是技能用的那些（{@code Select.units / point / building / mode().branch(...) /
     * option().from(...)}，数量、{@code where} 都一样）。服务端只管复核和收答案；怎么让玩家选由客户端决定（客户端脚本按
     * {@link Ask#kind} 登记渲染器，默认是控制模式里的瞄准，选项节点弹窗）。
     * 答上了：答案写进黑板 {@link #ANSWER}、调 {@link Ask#then}、成功；取消、超时、玩家不在、问话的 NPC 没了：失败。
     * 分支被撤、被打断时撤回请求。等的时候不占身体部位。
     * <pre>{@code
     * Nodes.sequence(
     *     Tasks.ask("mymod.ore", GdynNpc::ownerPlayer, SelectionSpec.root()
     *             .then(Select.mode("how").branch("dig", Select.block("at").within(32)).branch("buy", Select.building("shop"))))
     *         .timeout(600),
     *     Nodes.run("phase.mymod.go", npc -> {
     *         SelectedArgs a = Exec.board().get(Tasks.ANSWER);
     *         if (a.is("how", "dig")) { ... a.point("at") ... } else { ... a.building("shop") ... }
     *     }))
     * }</pre>
     * 语言键：标题 {@code ask.<id>}，节点提示 {@code ask.<id>.<节点>}，模式名 {@code ask.<id>.mode.<值>}。
     */
    public static Ask ask(String id, java.util.function.Function<GdynNpc, net.minecraft.server.level.ServerPlayer> who, SelectionSpec tree) {
        return new Ask(id, who, tree);
    }

    /** 同上，几个节点依次选。 */
    public static Ask ask(String id, java.util.function.Function<GdynNpc, net.minecraft.server.level.ServerPlayer> who, Select first, Select... more) {
        return new Ask(id, who, SelectionSpec.root().then(first, more));
    }

    /** 询问节点（{@link #ask}）。 */
    public static final class Ask implements Node {
        private final String id;
        private final java.util.function.Function<GdynNpc, net.minecraft.server.level.ServerPlayer> who;
        private final SelectionSpec tree;
        private String kind = Choices.NPC;
        private int timeoutTicks;
        private java.util.function.BiConsumer<GdynNpc, SelectedArgs> then = (n, a) -> {};

        private int request = -1;
        private int waited;
        private volatile SelectedArgs answer;
        private volatile boolean answered;
        private String failed;

        Ask(String id, java.util.function.Function<GdynNpc, net.minecraft.server.level.ServerPlayer> who, SelectionSpec tree) {
            this.id = id;
            this.who = who;
            this.tree = tree;
        }

        /** 客户端按这个种类找渲染器（默认 {@link Choices#NPC}：控制模式瞄准，标题前加问话的 NPC）。 */
        public Ask kind(String k) {
            this.kind = k;
            return this;
        }

        /** 多少刻没答就失败（0 = 不限，服务端最多留 5 分钟）。 */
        public Ask timeout(int ticks) {
            this.timeoutTicks = Math.max(0, ticks);
            return this;
        }

        /** 答上了以后（服务端，节点成功之前）。 */
        public Ask then(java.util.function.BiConsumer<GdynNpc, SelectedArgs> fn) {
            this.then = fn;
            return this;
        }

        @Override
        public void start(GdynNpc npc) {
            request = -1;
            waited = 0;
            answered = false;
            answer = null;
            failed = null;
            net.minecraft.server.level.ServerPlayer p = who.apply(npc);
            if (p == null) {
                failed = "fail.gdynworld.choice.nobody";
                return;
            }
            request = Choices.select(p, kind, id, npc, tree, timeoutTicks, a -> {
                answer = a;
                answered = true;
            });
        }

        @Override
        public Status tick(GdynNpc npc) {
            if (failed != null) {
                return Status.FAILURE;
            }
            if (answered) {
                request = -1;
                if (answer == null) {
                    failed = "fail.gdynworld.choice.cancelled";
                    return Status.FAILURE;
                }
                var board = com.gaodynasty.gdynworld.internal.exec.Exec.board();
                if (board != null) {
                    board.put(ANSWER, answer);
                }
                then.accept(npc, answer);
                return Status.SUCCESS;
            }
            if (timeoutTicks > 0 && ++waited > timeoutTicks) {
                failed = "fail.gdynworld.choice.timeout";
                return Status.FAILURE;
            }
            return Status.RUNNING;
        }

        @Override
        public void stop(GdynNpc npc) {
            if (request >= 0) {
                Choices.withdraw(request);   // 没回答就撤回，客户端关掉
                request = -1;
            }
        }

        @Override
        public long body() {
            return 0;
        }

        @Override
        public String phase() {
            return "phase.gdynworld.asking";
        }

        @Override
        public String failReason() {
            return failed;
        }
    }

    /** 等待 {@code ticks} 个游戏刻，每 20 个游戏刻约为 1 秒。 */
    public static Node waitTicks(String phase, int ticks) {
        return Nodes.waitTicks(phase, ticks, npc -> {});
    }

    /** 脚本下令：替换命令区里部位冲突的（像新命令）。返回仲裁接受没有。 */
    public static boolean order(GdynNpc npc, Node task) {
        return Orders.order(npc, task);
    }

    /** 脚本下令：插到还没开始的命令前面（像 F）。 */
    public static boolean front(GdynNpc npc, Node task) {
        return Orders.front(npc, task);
    }

    /** 脚本下令：排到队尾（像 Shift）；部位不冲突就马上同时做。 */
    public static boolean queue(GdynNpc npc, Node task) {
        return Orders.queue(npc, task);
    }

    /**
     * 装一个常驻分支（需求子树、反射这类平时等着的）：同一个 {@code key} 替换旧的。优先级是要动手时和命令区比的那一档。
     * 听令时暂停。
     */
    public static boolean resident(GdynNpc npc, String key, int priority, Node tree) {
        return Orders.resident(npc, key, priority, tree);
    }

    /** 拆掉一个常驻分支。 */
    public static void removeResident(GdynNpc npc, String key) {
        Orders.removeResident(npc, key);
    }

    /**
     * 进食节点：从背包里挑一个能吃的（饱食度最高的）用原版的吃法吃掉（{@link ItemUse}）。没有吃的就失败（{@code fail.gdynworld.no_food}）。占手。
     */
    public static Node eat() {
        return Nodes.uses(BodyParts.mask(BodyParts.HANDS), Nodes.action("eating", npc -> {
            int best = -1;
            int bestFood = 0;
            for (int i = 0; i < npc.backpack().getSlots(); i++) {
                var food = npc.backpack().getStackInSlot(i).get(net.minecraft.core.component.DataComponents.FOOD);
                if (food != null && food.nutrition() > bestFood) {
                    best = i;
                    bestFood = food.nutrition();
                }
            }
            if (best < 0) {
                return com.gaodynasty.gdynworld.internal.npc.ai.Node.Status.FAILURE;
            }
            return ItemUse.use(npc, best, ItemUse.Target.self(), false).consumesAction()
                    ? com.gaodynasty.gdynworld.internal.npc.ai.Node.Status.SUCCESS : com.gaodynasty.gdynworld.internal.npc.ai.Node.Status.FAILURE;
        }));
    }

    /**
     * 常驻的需求子树（装在常驻区，{@link #resident}）：没需要就等着；需要、自己能解决（{@code canSelf}）就做 {@code satisfy}；
     * 自己解决不了就发布一条公开上报（{@link com.gaodynasty.gdynworld.internal.exec.Reports#NEED}，数据是 {@code ask} 给的一条只有输入的转换），
     * 主调度器按转换图给它配食堂、补给。满足了、不需要了就撤回上报。一次需求只保留一条有效上报。
     * <pre>{@code
     * Tasks.resident(npc, "mymod:hunger", Urgency.HIGH.priority,
     *         Tasks.need(n -> hunger(n) < 6, Tasks::hasFood, Tasks.eat(),
     *                 n -> Process.of("eat").in(Res.SERVICE_FOOD, 1).urgency(Urgency.HIGH)));
     * }</pre>
     */
    public static Node need(Predicate<GdynNpc> wants, Predicate<GdynNpc> canSelf, Node satisfy,
                            java.util.function.Function<GdynNpc, Process> ask) {
        Node idle = Nodes.run("", n -> withdrawNeed(n));
        Node report = Nodes.run("waiting_supply", n -> {
            if (n.level() instanceof net.minecraft.server.level.ServerLevel level) {
                com.gaodynasty.gdynworld.internal.exec.Reports.get(level).publish(n.getUUID(),
                        com.gaodynasty.gdynworld.internal.exec.Reports.NEED, ask.apply(n), level.getGameTime());
            }
        });
        Node tree = Nodes.every(20, Nodes.select(
                Nodes.when(n -> !wants.test(n), idle),
                Nodes.when(canSelf, Nodes.sequence(Nodes.run("", Tasks::withdrawNeed), satisfy)),
                Nodes.otherwise(report)));
        return new com.gaodynasty.gdynworld.internal.npc.ai.Wrap(tree) {
            @Override
            public void stop(GdynNpc npc) {
                super.stop(npc);
                withdrawNeed(npc);   // 拆掉、NPC 没了：撤回上报
            }
        };
    }

    private static void withdrawNeed(GdynNpc npc) {
        if (npc.level() instanceof net.minecraft.server.level.ServerLevel level) {
            com.gaodynasty.gdynworld.internal.exec.Reports.get(level).withdraw(npc.getUUID(), com.gaodynasty.gdynworld.internal.exec.Reports.NEED);
        }
    }

    /** 背包里有没有吃的。 */
    public static boolean hasFood(GdynNpc npc) {
        for (int i = 0; i < npc.backpack().getSlots(); i++) {
            if (npc.backpack().getStackInSlot(i).has(net.minecraft.core.component.DataComponents.FOOD)) {
                return true;
            }
        }
        return false;
    }
}
