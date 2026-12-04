package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;

/**
 * 一项任务的行为是个树的 {@link Node}s:任务结束时树成功或失败。子类只构建树，并说它是什么活动。向玩家展示的阶段来自任何步骤。
 */
public abstract class TreeTask implements NpcTask {
    private final Node root;

    protected TreeTask(Node root) {
        this.root = root;
    }

    @Override
    public void start(GdynNpc npc) {
        root.start(npc);
    }

    private Node.Status last = Node.Status.RUNNING;

    @Override
    public boolean tick(GdynNpc npc) {
        last = root.tick(npc);
        return last != Node.Status.RUNNING;
    }

    /** 行为树最后是成功结束的（失败、被打断都不算）。 */
    @Override
    public boolean succeeded() {
        return last == Node.Status.SUCCESS;
    }

    @Override
    public void stop(GdynNpc npc) {
        root.stop(npc);
    }

    @Override
    public String phase() {
        return root.phase();
    }

    /** 行为树当前节点声明的身体部位；树没声明就用任务的默认（全身）。 */
    @Override
    public long body() {
        long b = root.body();
        return b != Node.INHERIT ? b : NpcTask.super.body();
    }
}
