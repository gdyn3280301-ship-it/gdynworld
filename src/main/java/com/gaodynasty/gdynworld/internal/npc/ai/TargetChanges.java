package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Targeting;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import org.jetbrains.annotations.Nullable;

/**
 * 锁定目标变了的通知（{@link Targeting#TARGET_CHANGED}），两个来源：原版 {@code Mob.setTarget}（NPC 也是它）里 NeoForge 发的
 * {@link LivingChangeTargetEvent}，和 NPC 的实际锁定（{@code TargetIndex.lock}：攻击任务、{@code Targets.lock}，不一定调 setTarget）。
 * 只在服务端、真的换了目标、有人订阅时才发。不轮询。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class TargetChanges {
    private TargetChanges() {}

    /**
     * 实际锁定变了（{@code Targets.lock}、攻击任务，见 {@code TargetIndex}）：没人听、或者原版目标已经是它（原版事件已经发过）就不发。
     */
    public static void locked(Mob mob, @Nullable java.util.UUID from, @Nullable net.minecraft.world.entity.Entity to) {
        if (!Targeting.TARGET_CHANGED.listened() || !(mob.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return;
        }
        LivingEntity next = to instanceof LivingEntity l ? l : null;
        if (mob.getTarget() == next) {
            return;
        }
        LivingEntity prev = from != null && level.getEntity(from) instanceof LivingEntity l ? l : null;
        Targeting.TARGET_CHANGED.emit(new Targeting.TargetChanged(mob, prev, next));
    }

    @SubscribeEvent
    static void onChange(LivingChangeTargetEvent event) {
        if (!Targeting.TARGET_CHANGED.listened() || event.getEntity().level().isClientSide() || !(event.getEntity() instanceof Mob mob)
                || event.getTargetType() != LivingChangeTargetEvent.LivingTargetType.MOB_TARGET) {
            return;
        }
        LivingEntity from = mob.getTarget(), to = event.getNewAboutToBeSetTarget();
        if (from != to) {
            Targeting.TARGET_CHANGED.emit(new Targeting.TargetChanged(mob, from, to));
        }
    }
}
