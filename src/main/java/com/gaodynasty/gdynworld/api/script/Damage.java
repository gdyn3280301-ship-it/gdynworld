package com.gaodynasty.gdynworld.api.script;

import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;

/**
 * 伤害语义：每一次伤害（原版的、别的模组的、脚本的）在原版结算前先过我们自己的受伤事件，带上一组语义标签。
 * <ol>
 *   <li>从原版伤害类型翻译：投射物 → {@code projectile} + {@code ranged}；直接动手 → {@code melee}；火 → {@code fire}；
 *       爆炸 → {@code explosion} + {@code area}；魔法 → {@code magic}。原版和别的模组不用知道我们。</li>
 *   <li>脚本自己打的带上：{@link #hurt}；技能执行中打出的伤害自动带上这个技能的标签。</li>
 *   <li>攻击者身上的脚本 {@code LivingScript.onDeal}、被打的 {@code onDamaged}、规则 / 维度脚本的修改点 {@code lordera:combat/damage}
 *       依次拿到 {@link Hit}：改伤害、加减标签、取消。</li>
 * </ol>
 * 原版算完护甲、抗性、吸收、真的扣了血以后，{@link #DEALT} 的订阅者拿到这一下和实际扣了多少（吸血就是这样做的，见内置 {@code core:BasicLifesteal}）。
 * <pre>{@code
 * Damage.hurt(target, npc.damageSources().mobAttack(npc), 6, PartSet.of(Parts.MAGIC, Parts.LIFESTEAL));
 *
 * @Override public void onDeal(LivingEntity self, Hit hit) {          // 效果脚本「嗜血」：近战都吸血
 *     if (hit.has(Parts.MELEE)) hit.tag(Parts.LIFESTEAL);
 * }
 * Damage.DEALT.on(d -> { ... d.hit() ... d.dealt() ... });             // 实际扣血以后
 * }</pre>
 */
public final class Damage {
    public static final String HOOK = "lordera:combat/damage";

    static {
        HookPoints.declare(HOOK, "hook.gdynworld.combat_damage");
    }

    private Damage() {}

    /** 脚本给这一次伤害带的标签（按伤害来源对象记，用完就没）。 */
    private static final Map<DamageSource, PartSet> EXTRA = new WeakHashMap<>();
    /** 正在执行的技能的标签（技能树每次推进时压栈）。 */
    private static final Deque<PartSet> CONTEXT = new ArrayDeque<>();

    /** 打一下并带上语义标签。返回原版 {@code hurt} 的结果。 */
    public static boolean hurt(LivingEntity victim, DamageSource source, float amount, PartSet tags) {
        if (tags.isEmpty()) return victim.hurt(source, amount);
        // 原版的 generic()、magic() 这些全世界共用一个对象，打完要还原，不然以后每一下都带着
        PartSet before = EXTRA.get(source);
        EXTRA.put(source, before == null ? tags : before.with(tags));
        try {
            return victim.hurt(source, amount);
        } finally {
            if (before == null) EXTRA.remove(source);
            else EXTRA.put(source, before);
        }
    }

    /** 这个来源上脚本带的标签（引擎用）。 */
    public static PartSet extra(DamageSource source) {
        PartSet t = EXTRA.get(source);
        return t != null ? t : PartSet.EMPTY;
    }

    /** 原版伤害类型翻译过来的标签，加上脚本带的、正在执行的技能的。 */
    public static PartSet tagsOf(DamageSource source) {
        java.util.List<String> out = new java.util.ArrayList<>(4);
        boolean projectile = source.is(DamageTypeTags.IS_PROJECTILE);
        if (projectile) {
            out.add(Parts.PROJECTILE);
            out.add(Parts.RANGED);
        } else if (source.getEntity() instanceof LivingEntity && source.getDirectEntity() == source.getEntity()) {
            out.add(Parts.MELEE);
        }
        if (source.is(DamageTypeTags.IS_FIRE)) {
            out.add(Parts.FIRE);
        }
        if (source.is(DamageTypeTags.IS_EXPLOSION)) {
            out.add(Parts.EXPLOSION);
            out.add(Parts.AREA);
        }
        if (source.is(DamageTypes.MAGIC) || source.is(DamageTypes.INDIRECT_MAGIC)) {
            out.add(Parts.MAGIC);
        }
        PartSet t = PartSet.of(out.toArray(String[]::new)).with(extra(source))
                .with(com.gaodynasty.gdynworld.internal.slot.data.DataSlots.semantic(source));   // 脚本伤害类型自带的
        PartSet ctx = CONTEXT.peek();
        return ctx != null ? t.with(ctx) : t;
    }

    /** 引擎用：技能树推进期间打出的伤害带这些标签。 */
    public static void pushContext(PartSet tags) {
        CONTEXT.push(tags);
    }

    public static void popContext() {
        CONTEXT.poll();
    }

    // ---- 实际扣血以后 ----

    /** 原版真的扣了血以后的这一下（{@code dealt} 是扣掉的生命值，吸收的不算）。 */
    public record Dealt(Hit hit, float dealt) {}

    /** 原版真的扣了血以后。 */
    public static final Signal<Dealt> DEALT = new Signal<>("lordera:damage_dealt");

    /** @param way 被打飞的方向（从打它的东西指向它），长 1；说不清从哪来的是零向量 */
    public record Killed(LivingEntity victim, DamageSource source, net.minecraft.world.phys.Vec3 way) {}

    /** 任何活的东西（NPC、玩家、生物）确定死了，在原版处理掉落和尸体之前。被图腾救回来、被别的模组拦下的不发。 */
    public static final Signal<Killed> KILLED = new Signal<>("lordera:killed");

    /** 引擎用。 */
    public static void fireDealt(Hit hit, float dealt) {
        if (DEALT.listened()) DEALT.emit(new Dealt(hit, dealt));
    }

    /** 引擎用：建一个 {@link Hit}。 */
    public static Hit newHit(LivingEntity victim, DamageSource source, float amount) {
        return new Hit(victim, source, amount, tagsOf(source));
    }
}
