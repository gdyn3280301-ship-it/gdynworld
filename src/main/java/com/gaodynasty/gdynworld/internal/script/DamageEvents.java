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
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayDeque;

/**
 * 我们自己的受伤事件（{@link Damage}）：原版结算前最先跑（最高优先级），攻击者脚本 → 被打的脚本 → 规则 / 维度脚本的修改点；
 * 真的扣了血以后把这一下和扣了多少交给 {@code Damage.onDealt} 的监听者。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
final class DamageEvents {
    /** 还在原版里算的一下。{@code original} 是调 {@code hurt} 时的数，和来源一起认出它。 */
    private record Pending(Hit hit, float original) {}

    /** 正在算的（受伤是同步的，结算途中又打出的压在上面）。没走到扣血的（免伤帧、被别人取消）等这一刻结束清掉。 */
    private static final ArrayDeque<Pending> PENDING = new ArrayDeque<>();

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
            return;
        }
        event.setAmount(Math.max(0, hit.amount));
        ((ScriptCarrier) victim).lordera$setRapid(hit.has(com.gaodynasty.gdynworld.api.script.Parts.RAPID));
        PENDING.push(new Pending(hit, event.getOriginalAmount()));
    }

    @SubscribeEvent
    static void onDealt(LivingDamageEvent.Post event) {
        if (event.getEntity().level().isClientSide) {
            return;
        }
        for (var it = PENDING.iterator(); it.hasNext(); ) {
            Pending p = it.next();
            if (p.hit.victim == event.getEntity() && p.hit.source == event.getSource() && p.original == event.getOriginalDamage()) {
                it.remove();
                if (event.getNewDamage() > 0) {
                    Damage.fireDealt(p.hit, event.getNewDamage());
                }
                return;
            }
        }
    }

    @SubscribeEvent
    static void onTickEnd(ServerTickEvent.Post event) {
        PENDING.clear();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onDeath(net.neoforged.neoforge.event.entity.living.LivingDeathEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide || !Damage.KILLED.listened()) return;
        var from = event.getSource().getSourcePosition();
        var way = from == null ? net.minecraft.world.phys.Vec3.ZERO : victim.getBoundingBox().getCenter().subtract(from).normalize();
        Damage.KILLED.emit(new Damage.Killed(victim, event.getSource(), way));
    }
}
