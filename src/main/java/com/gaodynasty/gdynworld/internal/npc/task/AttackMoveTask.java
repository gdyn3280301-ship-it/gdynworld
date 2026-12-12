package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.api.script.Chunks;
import com.gaodynasty.gdynworld.api.script.Targeting;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.ai.Moves;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.Nodes;
import com.gaodynasty.gdynworld.internal.npc.ai.Wrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * 攻击移动（A 点地）：把任意一棵「走过去」的子树包成 {@code select(附近有敌人 → 打, 否则 → 接着走)}。走到了就结束。
 * 小键盘 0 就是规则脚本在移动子树（{@code tree:lordera:move/path}）上套这一层（见内置 {@code core:BasicMoveRules}）；巡逻的每一段也是它。
 */
public class AttackMoveTask extends Wrap {
    private static final int SCAN_INTERVAL = 10;

    private final Fight.Target target;

    /** 走到 {@code destination}（带命令修饰），路上见敌就打。 */
    public AttackMoveTask(Vec3 destination, java.util.Set<String> modifiers) {
        this(Moves.goTo(destination, modifiers), new Fight.Target());
    }

    public AttackMoveTask(Vec3 destination) {
        this(destination, java.util.Set.of());
    }

    /** 包一棵现成的走路子树。 */
    public static Node wrap(Node walk) {
        return new AttackMoveTask(walk, new Fight.Target());
    }

    private AttackMoveTask(Node walk, Fight.Target target) {
        this(walk, target, new Scan());
    }

    private AttackMoveTask(Node walk, Fight.Target target, Scan scan) {
        super(Nodes.select(
                Nodes.when(npc -> scan.scan(npc, target), Fight.engage(target, true)),
                Nodes.otherwise(walk)));
        this.target = target;
    }

    /** 锁定的敌人按寻敌策略（{@link Targeting}）的 keep 决定还追不追；没有就每半秒按策略找一个新的（视线在后台查，下一刻回来）。 */
    private static final class Scan {
        /** 后台寻敌回来的结果，下一次 scan 取走。 */
        @org.jetbrains.annotations.Nullable
        private net.minecraft.world.entity.LivingEntity arrived;

        boolean scan(GdynNpc npc, Fight.Target target) {
            var policy = Targeting.policy();
            var t = target.get(npc);
            if (t != null && policy.keep(npc, t)) {
                return true;
            }
            target.set(arrived != null && arrived.isAlive() ? arrived : null);
            arrived = null;
            if (npc.tickCount % SCAN_INTERVAL == 0) {
                Targeting.findAsync(npc, policy, e -> arrived = e);
            }
            return target.present(npc);
        }
    }

    @Override
    public Status tick(GdynNpc npc) {
        Status done = super.tick(npc);
        if (npc.level() instanceof ServerLevel level) {
            if (TargetIndex.get(level).lock(npc, target.get(npc)) && target.get(npc) != null) {   // 交战时锁定敌人，走路时撤掉
                Chunks.wake(npc);
            }
        }
        return done;
    }

    @Override
    public void stop(GdynNpc npc) {
        if (npc.level() instanceof ServerLevel level) {
            TargetIndex.get(level).unlock(npc);
        }
        super.stop(npc);
    }

    @Override
    public NpcActivity activity() {
        return NpcActivity.ATTACKING;
    }
}
