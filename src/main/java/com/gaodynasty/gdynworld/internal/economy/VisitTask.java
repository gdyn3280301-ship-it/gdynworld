package com.gaodynasty.gdynworld.internal.economy;

import com.gaodynasty.gdynworld.api.script.Process;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.Housing;
import com.gaodynasty.gdynworld.internal.npc.ai.Moves;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.Nodes;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * 调度派的上门活：NPC 自己走到供给方（比如食堂）的入口，享受它的服务（吃饭补饱食度）。自主的活，玩家命令随时顶替。
 */
final class VisitTask extends com.gaodynasty.gdynworld.internal.npc.ai.Wrap {
    private final ServerLevel level;


    VisitTask(ServerLevel level, BuildingInstance at, Process.Service service, long amount) {
        super(Nodes.sequence(
                Moves.goTo(Vec3.atBottomCenterOf(Housing.exitSpot(level, at))),
                Nodes.action("visiting", npc -> {
                    if (!at.functional() || at.demolishing()) {
                        npc.fail("message.gdynworld.housing_not_working");
                        return Node.Status.FAILURE;
                    }
                    long got;
                    try {
                        got = service.serve(npc, amount);
                    } catch (Throwable t) {
                        got = 0;
                    }
                    if (got <= 0) {
                        npc.fail("fail.gdynworld.service_failed");
                        return Node.Status.FAILURE;
                    }
                    return Node.Status.SUCCESS;
                })));
        this.level = level;
    }

    @Override
    public void start(GdynNpc npc) {
        npc.setPathPolicy(com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.BRIDGE);
        super.start(npc);
    }

    private Status last = Status.RUNNING;

    @Override
    public Status tick(GdynNpc npc) {
        return last = super.tick(npc);
    }

    @Override
    public void stop(GdynNpc npc) {
        super.stop(npc);
        if (last != Status.SUCCESS) {
            Logistics.visitFailed(npc);   // 失败：退避一会儿再配
        }
    }

    @Override
    public NpcActivity activity() {
        return NpcActivity.MOVING;
    }

}
