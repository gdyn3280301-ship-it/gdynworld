package com.gaodynasty.gdynworld.api.script;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/**
 * 统一的吸血：各脚本吸血都调这里，装备、Buff、Boss 机制在一个地方改（吸血翻倍、重伤减疗、过量转护盾……）。
 * <p>
 * 结算前过维度范围的修改点 {@code lordera:combat/lifesteal}（规则脚本、维度脚本 {@code @Around("tree:lordera:combat/lifesteal")}，
 * 拿到 {@link Heal}、改完返回）。回血走原版 {@code heal}，NeoForge 的回血事件照常触发（别的模组的减疗也生效）。
 * <pre>{@code
 * float back = Lifesteal.of(boss, victim, dealt * 0.5F);           // 按实际伤害的一半吸
 * Lifesteal.of(npc, victim, 3, TagSet.of(SkillTags.MELEE));        // 带来源标签，改写方用 h.tags.has(...) 区分
 *
 * @Around("tree:lordera:combat/lifesteal")                          // 规则脚本：重伤的人吸血减半
 * Lifesteal.Heal halve(ServerLevel level, Orig<Lifesteal.Heal> orig) {
 *     Lifesteal.Heal h = orig.call();
 *     if (h.attacker.hasEffect(MyEffects.WOUND)) h.multiplier *= 0.5F;
 *     if (h.tags.has(SkillTags.MELEE) && h.attacker.hasEffect(MyEffects.BLOODLUST)) h.multiplier *= 2;
 *     return h;
 * }
 * }</pre>
 */
public final class Lifesteal {
    public static final String HOOK = "lordera:combat/lifesteal";

    private Lifesteal() {}

    /** 一次吸血：改写方可以改倍率、取消、让溢出的部分转成吸收（金心）。 */
    public static final class Heal {
        public final LivingEntity attacker;
        @Nullable
        public final LivingEntity victim;
        /** 这次吸血从哪来（技能标签：{@code melee}、{@code magic}、附属自己的…），改写方按它区分「近战吸血翻倍、法术不变」。 */
        public final TagSet tags;
        /** 基础回血量（调用方给的）。 */
        public float amount;
        /** 倍率（乘在 {@link #amount} 上）。 */
        public float multiplier = 1.0F;
        /** 回满以后多出来的转成吸收，最多到 {@link #absorptionCap}。 */
        public boolean overflowToAbsorption;
        public float absorptionCap = 20.0F;
        public boolean cancelled;

        Heal(LivingEntity attacker, @Nullable LivingEntity victim, float amount, TagSet tags) {
            this.attacker = attacker;
            this.victim = victim;
            this.tags = tags;
            this.amount = amount;
        }
    }

    /** 给 {@code attacker} 回 {@code amount}（经修改点调整）。返回实际回了多少（含转成吸收的）。只在服务端生效。 */
    public static float of(LivingEntity attacker, @Nullable LivingEntity victim, float amount) {
        return of(attacker, victim, amount, TagSet.EMPTY);
    }

    /** 带来源标签（比如技能的 {@code spec().tagSet()}、{@code TagSet.of(SkillTags.MELEE)}）。返回实际回了多少（含转成的吸收）。 */
    public static float of(LivingEntity attacker, @Nullable LivingEntity victim, float amount, TagSet tags) {
        if (!(attacker.level() instanceof ServerLevel level) || !attacker.isAlive() || amount <= 0) {
            return 0;
        }
        Heal h = HookPoints.wrap(level, HOOK, new Heal(attacker, victim, amount, tags));
        float want = h.cancelled ? 0 : Math.max(0, h.amount * h.multiplier);
        if (want <= 0) {
            return 0;
        }
        float before = attacker.getHealth();
        attacker.heal(want);   // 原版回血（触发 LivingHealEvent）
        float healed = attacker.getHealth() - before;
        float extra = want - healed;
        if (h.overflowToAbsorption && extra > 0 && attacker.getHealth() >= attacker.getMaxHealth()) {
            float abs = attacker.getAbsorptionAmount();
            float next = Math.min(h.absorptionCap, abs + extra);
            if (next > abs) {
                attacker.setAbsorptionAmount(next);
                healed += next - abs;
            }
        }
        return healed;
    }
}
