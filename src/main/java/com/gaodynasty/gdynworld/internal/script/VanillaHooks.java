package com.gaodynasty.gdynworld.internal.script;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * 原版 / 模组生物、玩家也有入口的回调（{@code LivingEntity} / {@code Mob} 上的 mixin）。和 NPC 的同名回调共用编号，
 * 所以同一个脚本的 {@code @Before("hurt")} 挂在 NPC 和僵尸上是同一个钩子。NPC 自己的回调由 GdynNpc 的重写派发，这些入口对 NPC 不生效。
 * <p>
 * 原版子类重写了这个方法又没调 {@code super} 的，这一层的入口就碰不到（比如某个怪自己写了 {@code doHurtTarget}）；
 * 调了 {@code super} 的，钩子包住的是基类那一段。
 */
public final class VanillaHooks {
    private VanillaHooks() {}

    // 所有 LivingEntity
    public static final int TICK = Hooks.registerVanilla(false, "tick", void.class);
    public static final int AI_STEP = Hooks.registerVanilla(false, "aiStep", void.class);
    public static final int HURT = Hooks.registerVanilla(false, "hurt", boolean.class, DamageSource.class, float.class);
    public static final int ACTUALLY_HURT = Hooks.registerVanilla(false, "actuallyHurt", void.class, DamageSource.class, float.class);
    public static final int DIE = Hooks.registerVanilla(false, "die", void.class, DamageSource.class);
    public static final int HEAL = Hooks.registerVanilla(false, "heal", void.class, float.class);
    public static final int SET_HEALTH = Hooks.registerVanilla(false, "setHealth", void.class, float.class);
    public static final int KNOCKBACK = Hooks.registerVanilla(false, "knockback", void.class, double.class, double.class, double.class);
    public static final int ADD_EFFECT = Hooks.registerVanilla(false, "addEffect", boolean.class, MobEffectInstance.class, Entity.class);
    public static final int CAN_BE_AFFECTED = Hooks.registerVanilla(false, "canBeAffected", boolean.class, MobEffectInstance.class);
    public static final int INVULNERABLE_TO = Hooks.registerVanilla(false, "isInvulnerableTo", boolean.class, DamageSource.class);
    public static final int SWING = Hooks.registerVanilla(false, "swing", void.class, InteractionHand.class, boolean.class);
    public static final int JUMP = Hooks.registerVanilla(false, "jumpFromGround", void.class);
    public static final int TRAVEL = Hooks.registerVanilla(false, "travel", void.class, Vec3.class);
    public static final int CAN_ATTACK = Hooks.registerVanilla(false, "canAttack", boolean.class, LivingEntity.class);
    public static final int KILLED = Hooks.registerVanilla(false, "killedEntity", boolean.class, ServerLevel.class, LivingEntity.class);

    // 所有 Mob
    public static final int DO_HURT_TARGET = Hooks.registerVanilla(true, "doHurtTarget", boolean.class, Entity.class);
    public static final int SET_TARGET = Hooks.registerVanilla(true, "setTarget", void.class, LivingEntity.class);

    /** 模组初始化时调一次（让编号在任何实体建钩子表之前登记好）。 */
    public static void init() {}
}
