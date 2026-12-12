package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Damage;
import com.gaodynasty.gdynworld.api.script.HookPoints;
import com.gaodynasty.gdynworld.api.script.Hit;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * 我们自己的受伤事件（{@link Damage}）：原版结算前最先跑（最高优先级），攻击者脚本 → 被打的脚本 → 规则 / 维度脚本的修改点；
 * 真的扣了血以后把这一下和扣了多少交给 {@code Damage.onDealt} 的监听者。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
final class DamageEvents {
    /** 这一下还在原版里算（受伤是同步的，扣血事件在同一次调用里）。 */
    private static final Map<LivingEntity, Hit> PENDING = new WeakHashMap<>();

    private DamageEvents() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onIncoming(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (!(victim.level() instanceof ServerLevel level)) {
            return;
        }
        Hit hit = Damage.newHit(victim, event.getSource(), event.getAmount());
        com.gaodynasty.gdynworld.internal.slot.data.DataSlots.hit(hit);   // 脚本附魔
        ScriptRuntime.damage(hit);
        hit = HookPoints.wrap(level, Damage.HOOK, hit);
        if (hit.cancelled) {
            event.setCanceled(true);
            PENDING.remove(victim);
            return;
        }
        event.setAmount(Math.max(0, hit.amount));
        PENDING.put(victim, hit);
    }

    @SubscribeEvent
    static void onDealt(LivingDamageEvent.Post event) {
        Hit hit = PENDING.remove(event.getEntity());
        if (hit != null && hit.source == event.getSource() && event.getNewDamage() > 0) {
            Damage.fireDealt(hit, event.getNewDamage());
        }
    }
}
