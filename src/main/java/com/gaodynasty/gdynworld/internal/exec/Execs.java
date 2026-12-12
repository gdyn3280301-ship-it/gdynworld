package com.gaodynasty.gdynworld.internal.exec;

import com.gaodynasty.gdynworld.internal.mob.MobExec;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.player.PlayerExec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.Nullable;

/** 任何实体的执行器：NPC 用它自己的，玩家、原版和模组的 Mob 各有一份（第一次要时才建）。别的活体（盔甲架……）没有。 */
public final class Execs {
    private Execs() {}

    @Nullable
    @SuppressWarnings("unchecked")
    public static <A extends LivingEntity> Executor<A> of(A e) {
        Object exec = e instanceof GdynNpc npc ? npc.exec() : e instanceof ServerPlayer p ? PlayerExec.of(p)
                : e instanceof Mob m ? MobExec.of(m) : null;
        return (Executor<A>) exec;
    }

    /** 有执行器才返回（不新建）。 */
    @Nullable
    @SuppressWarnings("unchecked")
    public static <A extends LivingEntity> Executor<A> ifAny(A e) {
        Object exec = e instanceof GdynNpc npc ? npc.exec() : e instanceof ServerPlayer p ? PlayerExec.ifAny(p)
                : e instanceof Mob m ? MobExec.ifAny(m) : null;
        return (Executor<A>) exec;
    }

    /** 被行为树占着的部位。 */
    public static long held(LivingEntity e) {
        Executor<LivingEntity> ex = ifAny(e);
        if (ex == null) {
            return 0;
        }
        long m = 0;
        for (Branch<LivingEntity> b : ex.commands()) {
            m |= b.held();
        }
        for (Branch<LivingEntity> b : ex.residents()) {
            m |= b.held();
        }
        return m;
    }
}
