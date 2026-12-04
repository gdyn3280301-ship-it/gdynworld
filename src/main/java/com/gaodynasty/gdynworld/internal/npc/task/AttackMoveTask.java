package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.ai.Moves;
import com.gaodynasty.gdynworld.internal.npc.ai.Nodes;
import com.gaodynasty.gdynworld.internal.npc.ai.TreeTask;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * 攻击动作 (StarCraft的A点击): {@code select(enemy around → fight it, otherwise → walk on)}. 当它到达时完成。
 */
public class AttackMoveTask extends TreeTask {
    private static final int SCAN_INTERVAL = 10;

    private final Vec3 destination;
    private final Fight.Target target;

    public AttackMoveTask(Vec3 destination) {
        this(destination, java.util.Set.of());
    }

    /** {@code modifiers}：移动分支带的命令修饰（交战完恢复移动时继续用，清路、游泳照样生效）。 */
    public AttackMoveTask(Vec3 destination, java.util.Set<String> modifiers) {
        this(destination, new Fight.Target(), modifiers);
    }

    private AttackMoveTask(Vec3 destination, Fight.Target target, java.util.Set<String> modifiers) {
        super(Nodes.select(
                Nodes.when(npc -> scan(npc, target), Fight.engage(target, true)),
                Nodes.otherwise(Moves.goTo(destination, modifiers))));
        this.destination = destination;
        this.target = target;
    }

    /** 锁定的敌人按寻敌策略（{@code Targeting}）的 keep 决定还追不追；没有就每半秒按策略找一个新的（扫描频率由这个任务定）。 */
    private static boolean scan(GdynNpc npc, Fight.Target target) {
        var policy = com.gaodynasty.gdynworld.api.script.Targeting.policy();
        var t = target.get(npc);
        if (t != null && policy.keep(npc, t)) {
            return true;
        }
        if (npc.tickCount % SCAN_INTERVAL == 0) {
            target.set(com.gaodynasty.gdynworld.api.script.Targeting.find(npc, policy));
        } else {
            target.set(null);
        }
        return target.present(npc);
    }

    @Override
    public boolean tick(GdynNpc npc) {
        boolean done = super.tick(npc);
        if (npc.level() instanceof net.minecraft.server.level.ServerLevel level) {
            if (TargetIndex.get(level).lock(npc.getUUID(), target.get(npc)) && target.get(npc) != null) {   // 交战时锁定敌人，走路时撤掉
                com.gaodynasty.gdynworld.api.script.Chunks.wake(npc);
            }
        }
        return done;
    }

    @Override
    public void stop(GdynNpc npc) {
        if (npc.level() instanceof net.minecraft.server.level.ServerLevel level) {
            TargetIndex.get(level).unlock(npc.getUUID());
        }
        super.stop(npc);
    }

    @Override
    public NpcActivity activity() {
        return NpcActivity.ATTACKING;
    }

    @Override
    public BlockPos displayTarget() {
        return BlockPos.containing(destination);
    }
}
