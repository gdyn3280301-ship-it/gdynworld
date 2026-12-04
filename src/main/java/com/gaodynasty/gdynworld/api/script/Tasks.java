package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.Interactions;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Moves;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.Nodes;
import com.gaodynasty.gdynworld.internal.npc.ai.TreeTask;
import com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy;
import com.gaodynasty.gdynworld.internal.npc.task.MoveTask;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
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
    public static NpcTask attack(net.minecraft.world.entity.LivingEntity target) {
        return new com.gaodynasty.gdynworld.internal.npc.task.AttackTask(target, true);
    }

    /**
     * 走到建筑入口，随后对建筑仓储执行 {@code action}。仓储由蓝图中的容器合并而成，建筑运作时才能执行操作。{@code phase} 是显示给玩家的 NPC 活动阶段，
     * 语言键为 {@code phase.gdynworld.<phase>}。
     */
    public static NpcTask visit(BuildingInstance building, String phase, Interactions.StorageAction action) {
        return Interactions.visit(building, phase, action);
    }

    /** 将 NPC 背包中除食物外的物品存入仓储，存入量受可用空间限制。 */
    public static void deposit(GdynNpc npc, IItemHandler storage) {
        Interactions.deposit(npc, storage);
    }

    /** 从仓储取出满足条件的物品，数量受背包空间和 {@code limit} 限制。返回实际取出的数量。 */
    public static int withdraw(GdynNpc npc, IItemHandler storage, Predicate<ItemStack> wanted, int limit) {
        return Interactions.withdraw(npc, storage, wanted, limit);
    }

    /** 移动到指定位置，可像普通移动指令一样垫方块过沟。 */
    public static NpcTask moveTo(Vec3 target) {
        return new MoveTask(target);
    }

    /** 纯步行任务，只占腿。按现有地形寻路。 */
    public static NpcTask walkTo(Vec3 target) {
        return new MoveTask(target, PathPolicy.NONE);
    }

    /** 自定义任务，按顺序执行步骤。全部完成或任一步失败时结束。 */
    public static NpcTask of(NpcActivity activity, Node... steps) {
        Node root = steps.length == 1 ? steps[0] : Nodes.sequence(steps);
        return new TreeTask(root) {
            @Override
            public NpcActivity activity() {
                return activity;
            }
        };
    }

    /** 与 {@link #of(NpcActivity, Node...)} 相同，活动类型显示为移动。 */
    public static NpcTask of(Node... steps) {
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

    /** 等待 {@code ticks} 个游戏刻，每 20 个游戏刻约为 1 秒。 */
    public static Node waitTicks(String phase, int ticks) {
        return Nodes.waitTicks(phase, ticks, npc -> {});
    }

    /** 取代 NPC现在所做的 (如新指令). */
    public static void order(GdynNpc npc, NpcTask task) {
        npc.setTask(task);
    }

    /** 在当前任务和其排队之后 (如Shift指令) 进行。 */
    public static void queue(GdynNpc npc, NpcTask task) {
        npc.queueTask(task);
    }
}
