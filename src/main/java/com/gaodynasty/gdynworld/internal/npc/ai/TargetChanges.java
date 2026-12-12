package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 锁定目标变了的通知，两个来源：原版 {@code Mob.setTarget}（NPC 也是它）里 NeoForge 发的 {@link LivingChangeTargetEvent}，
 * 和 NPC 的实际锁定（{@code TargetIndex.lock}：攻击任务、{@code Targets.lock}，不一定调 setTarget）。
 * 只在服务端、真的换了目标、有人订阅时才转给脚本。不轮询。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class TargetChanges {
    public interface Listener {
        void changed(Mob mob, @Nullable LivingEntity from, @Nullable LivingEntity to);
    }

    private static final Map<String, Listener> LISTENERS = new LinkedHashMap<>();
    private static volatile Listener[] snapshot = new Listener[0];

    private TargetChanges() {}

    public static synchronized void add(String id, Listener l) {
        LISTENERS.put(id, l);
        snapshot = LISTENERS.values().toArray(new Listener[0]);
    }

    public static synchronized void remove(String id) {
        if (LISTENERS.remove(id) != null) {
            snapshot = LISTENERS.values().toArray(new Listener[0]);
        }
    }

    /**
     * 实际锁定变了（{@code Targets.lock}、攻击任务，见 {@code TargetIndex}）：没人听、或者原版目标已经是它（原版事件已经发过）就不发。
     */
    public static void locked(Mob mob, @Nullable java.util.UUID from, @Nullable net.minecraft.world.entity.Entity to) {
        Listener[] ls = snapshot;
        if (ls.length == 0 || !(mob.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return;
        }
        LivingEntity next = to instanceof LivingEntity l ? l : null;
        if (mob.getTarget() == next) {
            return;
        }
        LivingEntity prev = from != null && level.getEntity(from) instanceof LivingEntity l ? l : null;
        fire(ls, mob, prev, next);
    }

    private static void fire(Listener[] ls, Mob mob, @Nullable LivingEntity from, @Nullable LivingEntity to) {
        for (Listener l : ls) {
            try {
                l.changed(mob, from, to);
            } catch (Throwable t) {
                com.mojang.logging.LogUtils.getLogger().error("Target change listener failed", t);
            }
        }
    }

    @SubscribeEvent
    static void onChange(LivingChangeTargetEvent event) {
        Listener[] ls = snapshot;
        if (ls.length == 0 || event.getEntity().level().isClientSide() || !(event.getEntity() instanceof Mob mob)
                || event.getTargetType() != LivingChangeTargetEvent.LivingTargetType.MOB_TARGET) {
            return;
        }
        LivingEntity from = mob.getTarget(), to = event.getNewAboutToBeSetTarget();
        if (from != to) {
            fire(ls, mob, from, to);
        }
    }
}
