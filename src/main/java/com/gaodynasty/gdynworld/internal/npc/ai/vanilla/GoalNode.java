package com.gaodynasty.gdynworld.internal.npc.ai.vanilla;

import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.Nodes;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;
import java.util.function.Function;

/**
 * 原版 AI 目标（{@link Goal}）的适配器：把原版的一个 Goal 当成行为树的一个节点跑，复用原版写好的行为（逃离、跟随、近战、远程……）。
 * <ul>
 *   <li>开始：{@code canUse()} 不成立就跳过（SKIPPED），成立就 {@code start()}；</li>
 *   <li>每刻：{@code canContinueToUse()} 不成立就成功结束，否则 {@code tick()}（原版每 2 刻 tick 一次的，这里照原版的
 *       {@code requiresUpdateEveryTick} 和 {@code adjustedTickDelay} 处理）；</li>
 *   <li>停下：{@code stop()}；</li>
 *   <li>身体部位按原版的 Goal 标志：MOVE、JUMP 占腿，其余不占（LOOK 是头，由执行器外的看向逻辑处理，TARGET 只是选目标）。</li>
 * </ul>
 * Goal 有状态，一个节点一个 Goal 实例：用 {@link #of(Function, String)} 按 NPC 现造。
 */
public final class GoalNode implements Node {
    private final Function<GdynNpc, Goal> factory;
    private final String phase;
    private Goal goal;
    private boolean running;
    private int clock;

    private GoalNode(Function<GdynNpc, Goal> factory, String phase) {
        this.factory = factory;
        this.phase = phase;
    }

    /** 用原版的 Goal 做一个节点：每次开始按这个 NPC 造一个 Goal（原版的 Goal 构造时就绑定了实体）。 */
    public static Node of(Function<GdynNpc, Goal> factory, String phase) {
        return new GoalNode(factory, phase);
    }

    @Override
    public void start(GdynNpc npc) {
        goal = factory.apply(npc);
        running = goal.canUse();
        clock = 0;
        if (running) {
            goal.start();
        }
    }

    @Override
    public Status tick(GdynNpc npc) {
        if (!running) {
            return Status.SKIPPED;
        }
        if (!goal.canContinueToUse()) {
            return Status.SUCCESS;
        }
        if (goal.requiresUpdateEveryTick() || (clock++ & 1) == 0) {
            goal.tick();
        }
        return Status.RUNNING;
    }

    @Override
    public void stop(GdynNpc npc) {
        if (running) {
            running = false;
            goal.stop();
        }
        goal = null;
    }

    @Override
    public String phase() {
        return Nodes.PREFIX + phase;
    }

    @Override
    public long body() {
        return goal != null ? mask(goal.getFlags()) : BodyParts.LEGS.bit();
    }

    @Override
    public long fullBody() {
        return body();
    }

    private static long mask(EnumSet<Goal.Flag> flags) {
        long m = 0;
        if (flags.contains(Goal.Flag.MOVE) || flags.contains(Goal.Flag.JUMP)) {
            m |= BodyParts.LEGS.bit();
        }
        return m;
    }
}
