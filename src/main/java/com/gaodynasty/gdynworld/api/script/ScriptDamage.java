package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.data.DataSlots;
import net.minecraft.core.Holder;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 脚本伤害类型：占一个伤害类型空位，给一种伤害原版身份（死亡信息、原版伤害标签），同时自带语义标签（{@link Damage}）。
 * <pre>{@code
 * static final ScriptDamage DRAIN = ScriptDamage.define("mypack:drain")
 *         .tags(SkillTags.MAGIC, SkillTags.LIFESTEAL)          // 我们的语义：用这种伤害打的一律带上
 *         .vanilla("minecraft:bypasses_armor");                 // 原版伤害标签：无视护甲
 * target.hurt(DRAIN.source(level, caster), 6);
 * }</pre>
 * 死亡信息在脚本语言表 {@code death.attack.命名空间.名字}（被杀者 %1$s、凶手 %2$s），
 * 被玩家或生物打死时用 {@code death.attack.命名空间.名字.player}。
 */
public final class ScriptDamage {
    final String id;
    TagSet tags = TagSet.EMPTY;
    final List<String> vanilla = new ArrayList<>();

    private ScriptDamage(String id) {
        this.id = id;
    }

    public static ScriptDamage define(String id) {
        if (id.indexOf(':') < 0) {
            throw new IllegalArgumentException("Script damage type id needs a namespace: " + id);
        }
        return new ScriptDamage(id);
    }

    public String id() {
        return id;
    }

    /** 用这种伤害打的一律带这些语义标签。 */
    public ScriptDamage tags(String... semantic) {
        tags = tags.with(semantic);
        return this;
    }

    /** 原版伤害类型标签（{@code minecraft:bypasses_armor}、{@code minecraft:is_fire}、{@code minecraft:no_knockback}…）。 */
    public ScriptDamage vanilla(String... damageTypeTags) {
        vanilla.addAll(List.of(damageTypeTags));
        return this;
    }

    /** 原版伤害类型（还没占到空位时是 null）。 */
    @Nullable
    public Holder<DamageType> holder() {
        return DataSlots.damageHolder(id);
    }

    /** 一次伤害的来源：{@code attacker} 算凶手（可以是 null）。没占到空位时退回原版通用的魔法伤害。 */
    public DamageSource source(Level level, @Nullable Entity attacker) {
        return source(level, attacker, attacker);
    }

    /** {@code direct} 是直接碰到的东西（弹幕），{@code attacker} 是该算在谁头上的。 */
    public DamageSource source(Level level, @Nullable Entity direct, @Nullable Entity attacker) {
        Holder<DamageType> h = holder();
        return h != null ? new DamageSource(h, direct, attacker) : level.damageSources().indirectMagic(direct, attacker);
    }

    /** 引擎用。 */
    public TagSet semantic() {
        return tags;
    }

    public List<String> vanillaTags() {
        return vanilla;
    }
}
