package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.internal.exec.Behavior;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * NPC 的行为树节点（{@code Behavior<GdynNpc>}）。同一个节点定义既能单独下令（放在执行器根下就是任务栏里的一项），
 * 也能当别的子树里的一步（攻击里的「接近」）。组合用 {@link Nodes}（NPC 专用的移动、战斗在 {@link Moves} / {@link Fight}），
 * 通用的组合在 {@link com.gaodynasty.gdynworld.internal.exec.Behaviors}。
 * <p>
 * 每个节点都可以说它正在做什么（{@link #phase()}，语言键）；组合报正在跑的子节点的阶段，界面显示「攻击 › 接近」。
 */
public interface Node extends Behavior<GdynNpc> {
    /** 通用节点当 NPC 节点用（已经是 NPC 节点就原样返回）。 */
    static Node of(Behavior<GdynNpc> b) {
        if (b instanceof Node n) {
            return n;
        }
        return new Node() {
            @Override
            public void start(GdynNpc npc) {
                b.start(npc);
            }

            @Override
            public Status tick(GdynNpc npc) {
                return b.tick(npc);
            }

            @Override
            public void stop(GdynNpc npc) {
                b.stop(npc);
            }

            @Override
            public String phase() {
                return b.phase();
            }

            @Override
            public long body() {
                return b.body();
            }

            @Override
            public long fullBody() {
                return b.fullBody();
            }

            @Override
            public void resumed(GdynNpc npc) {
                b.resumed(npc);
            }

            @Override
            @Nullable
            public BlockPos displayTarget() {
                return b.displayTarget();
            }

            @Override
            @Nullable
            public NpcActivity activity() {
                return b.activity();
            }

            @Override
            @Nullable
            public String failReason() {
                return b.failReason();
            }

            @Override
            public long plannedBody(GdynNpc npc) {
                return b.plannedBody(npc);
            }

            @Override
            public String label() {
                return b.label();
            }

            @Override
            public int color() {
                return b.color();
            }

            @Override
            public boolean endless() {
                return b.endless();
            }

            @Override
            public java.util.List<? extends com.gaodynasty.gdynworld.internal.exec.Behavior<GdynNpc>> children() {
                return b.children();
            }

            @Override
            public String kind() {
                return b.kind();
            }

            @Override
            @Nullable
            public String nodeId() {
                return b.nodeId();
            }

            @Override
            public boolean expanded() {
                return b.expanded();
            }

            @Override
            public java.util.Map<String, Object> params() {
                return b.params();
            }
        };
    }
}
