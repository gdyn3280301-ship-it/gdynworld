package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.ai.Nodes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/**
 * 攻击一个目标，直到它死亡或逃脱：{@code until(target gone, fight(target))}. {@code automatic}标记与自己选择的 NPC战斗 (反射);指令立即取代这些。
 */
public class AttackTask extends com.gaodynasty.gdynworld.internal.npc.ai.Wrap {
    private static final double GIVE_UP_DISTANCE = 48.0;

    private final Fight.Target target;
    private final boolean automatic;
    private BlockPos shown;

    public AttackTask(LivingEntity target, boolean automatic) {
        this(slot(target), automatic, target.blockPosition());
    }

    private AttackTask(Fight.Target target, boolean automatic, BlockPos at) {
        super(Nodes.until(npc -> {
            LivingEntity t = target.get(npc);
            if (t == null || (t instanceof net.minecraft.world.entity.player.Player p && (p.isCreative() || p.isSpectator()))) {
                return true;
            }
            var rel = com.gaodynasty.gdynworld.api.script.Sides.relation(npc, t);
            if (rel == com.gaodynasty.gdynworld.api.script.Relation.SELF || rel == com.gaodynasty.gdynworld.api.script.Relation.ALLY) {
                return true;
            }
            if (automatic) {
                return !com.gaodynasty.gdynworld.api.script.Targeting.keep(npc, t);   // 自己找的：还追不追由寻敌策略定
            }
            double distanceSquared = t.distanceToSqr(npc);
            if (distanceSquared <= GIVE_UP_DISTANCE * GIVE_UP_DISTANCE) {
                return false;
            }
            double pursuitRange = Fight.noticeRange(npc) * 1.25;
            return distanceSquared > pursuitRange * pursuitRange;
        }, Fight.engage(target, true)));
        this.target = target;
        this.automatic = automatic;
        this.shown = at;
    }

    private static Fight.Target slot(LivingEntity entity) {
        Fight.Target t = new Fight.Target();
        t.set(entity);
        return t;
    }

    public boolean automatic() {
        return automatic;
    }

    @Override
    public Status tick(GdynNpc npc) {
        LivingEntity t = target.get(npc);
        if (t != null) {
            shown = t.blockPosition();
        }
        if (npc.level() instanceof net.minecraft.server.level.ServerLevel level) {
            if (TargetIndex.get(level).lock(npc, t) && t != null) {   // 实际锁定谁（没变不动）
                com.gaodynasty.gdynworld.api.script.Chunks.wake(npc);   // 锁定了新目标：叫醒所在区块的区块脚本
            }
        }
        return super.tick(npc);
    }

    @Override
    public void stop(GdynNpc npc) {
        if (npc.level() instanceof net.minecraft.server.level.ServerLevel level) {
            TargetIndex.get(level).unlock(npc);
        }
        super.stop(npc);
    }

    @Override
    public NpcActivity activity() {
        return NpcActivity.ATTACKING;
    }

    @Override
    @Nullable
    public BlockPos displayTarget() {
        return shown;
    }
}
