package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 巡逻：沿着几个点一圈一圈地走，每一段都是攻击移动（路上碰到敌人就打，打完接着走），和星际 2 一样。永远不会自己结束。
 */
public class PatrolTask implements com.gaodynasty.gdynworld.internal.npc.ai.Node {
    public static final int COLOR = 0xFF64D2FF;

    private final List<Vec3> points;
    private int index;
    private AttackMoveTask leg;

    public PatrolTask(List<Vec3> points) {
        this.points = List.copyOf(points);
    }

    @Override
    public void start(GdynNpc npc) {
        // 从离自己最近的点的下一个开始走。
        double best = Double.MAX_VALUE;
        for (int i = 0; i < points.size(); i++) {
            double d = points.get(i).distanceToSqr(npc.position());
            if (d < best) {
                best = d;
                index = i;
            }
        }
        index = (index + 1) % points.size();
        startLeg(npc);
    }

    private void startLeg(GdynNpc npc) {
        leg = new AttackMoveTask(points.get(index));
        leg.start(npc);
    }

    @Override
    public Status tick(GdynNpc npc) {
        return step(npc) ? Status.SUCCESS : Status.RUNNING;
    }

    private boolean step(GdynNpc npc) {
        if (points.size() < 2) {
            return true;
        }
        if (leg.tick(npc) != Status.RUNNING) {
            leg.stop(npc);
            index = (index + 1) % points.size();
            startLeg(npc);
        }
        return false;
    }

    @Override
    public void stop(GdynNpc npc) {
        if (leg != null) {
            leg.stop(npc);
        }
    }

    @Override
    public NpcActivity activity() {
        return NpcActivity.MOVING;
    }

    @Override
    public String phase() {
        return leg != null && !leg.phase().isEmpty() ? leg.phase() : "phase.gdynworld.patrolling";
    }

    @Override
    public BlockPos displayTarget() {
        return BlockPos.containing(points.get(index));
    }

    @Override
    public boolean endless() {
        return true;
    }

    @Override
    public int color() {
        return COLOR;
    }
}
