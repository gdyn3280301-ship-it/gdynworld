package com.gaodynasty.gdynworld.api.script;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/**
 * 一次伤害（{@link Damage}）：原版结算前先交给我们的受伤事件，脚本改伤害、加减语义标签、取消，然后原版照常算护甲、抗性、吸收。
 * 标签和技能标签是同一套（{@link SkillTags}，认上级：{@code melee} 也算 {@code attack}）。
 */
public final class Hit {
    public final LivingEntity victim;
    public final DamageSource source;
    /** 该算在谁头上（射箭的人、扔药水的人）；环境伤害是 null。 */
    @Nullable public final LivingEntity attacker;
    /** 直接碰到的东西（箭、火球；近战时就是攻击者）。 */
    @Nullable public final Entity direct;
    /** 伤害量（原版护甲之前），可以改。 */
    public float amount;
    public boolean cancelled;
    TagSet tags;

    Hit(LivingEntity victim, DamageSource source, float amount, TagSet tags) {
        this.victim = victim;
        this.source = source;
        this.attacker = source.getEntity() instanceof LivingEntity l ? l : null;
        this.direct = source.getDirectEntity();
        this.amount = amount;
        this.tags = tags;
    }

    public TagSet tags() {
        return tags;
    }

    /** 有这个语义（认上级）。 */
    public boolean has(String tag) {
        return tags.has(tag);
    }

    public Hit tag(String... more) {
        tags = tags.with(more);
        return this;
    }

    public Hit untag(String... drop) {
        tags = tags.without(drop);
        return this;
    }
}
