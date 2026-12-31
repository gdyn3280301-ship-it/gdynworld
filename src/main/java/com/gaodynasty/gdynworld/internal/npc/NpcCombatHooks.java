package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.internal.script.Hooks;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileDeflection;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.effects.EnchantmentLocationBasedEffect;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.EffectCure;
import net.neoforged.neoforge.common.damagesource.DamageContainer;

/** Combat, effect and equipment hooks. */
public abstract class NpcCombatHooks extends NpcAiHooks {
    // 战斗、药效与物品
    private static final int HOOK_AWARD_KILL_SCORE = Hooks.register("awardKillScore", void.class, Entity.class, int.class, DamageSource.class);
    private static final int HOOK_DEFLECTION = Hooks.register("deflection", ProjectileDeflection.class, Projectile.class);
    private static final int HOOK_GET_BLOCK_EXPLOSION_RESISTANCE = Hooks.register("getBlockExplosionResistance", float.class, Explosion.class, BlockGetter.class, BlockPos.class, BlockState.class, FluidState.class, float.class);
    private static final int HOOK_GET_FIRE_IMMUNE_TICKS = Hooks.register("getFireImmuneTicks", int.class);
    private static final int HOOK_GET_FLUID_JUMP_THRESHOLD = Hooks.register("getFluidJumpThreshold", double.class);
    private static final int HOOK_GET_MAX_AIR_SUPPLY = Hooks.register("getMaxAirSupply", int.class);
    private static final int HOOK_GET_PISTON_PUSH_REACTION = Hooks.register("getPistonPushReaction", PushReaction.class);
    private static final int HOOK_IGNORE_EXPLOSION = Hooks.register("ignoreExplosion", boolean.class, Explosion.class);
    private static final int HOOK_IS_ATTACKABLE = Hooks.register("isAttackable", boolean.class);
    private static final int HOOK_ON_EXPLOSION_HIT = Hooks.register("onExplosionHit", void.class, Entity.class);
    private static final int HOOK_SET_AIR_SUPPLY = Hooks.register("setAirSupply", void.class, int.class);
    private static final int HOOK_SET_REMAINING_FIRE_TICKS = Hooks.register("setRemainingFireTicks", void.class, int.class);
    private static final int HOOK_SET_TICKS_FROZEN = Hooks.register("setTicksFrozen", void.class, int.class);
    private static final int HOOK_SHOULD_BLOCK_EXPLODE = Hooks.register("shouldBlockExplode", boolean.class, Explosion.class, BlockGetter.class, BlockPos.class, BlockState.class, float.class);
    private static final int HOOK_SPAWN_AT_LOCATION = Hooks.register("spawnAtLocation", ItemEntity.class, ItemStack.class);
    private static final int HOOK_SPAWN_AT_LOCATION_2 = Hooks.register("spawnAtLocation", ItemEntity.class, ItemStack.class, float.class);
    private static final int HOOK_SPAWN_AT_LOCATION_3 = Hooks.register("spawnAtLocation", ItemEntity.class, ItemLike.class);
    private static final int HOOK_SPAWN_AT_LOCATION_4 = Hooks.register("spawnAtLocation", ItemEntity.class, ItemLike.class, int.class);
    private static final int HOOK_THUNDER_HIT = Hooks.register("thunderHit", void.class, ServerLevel.class, LightningBolt.class);
    private static final int HOOK_ACTIVE_LOCATION_DEPENDENT_ENCHANTMENTS = Hooks.register("activeLocationDependentEnchantments", Map.class);
    private static final int HOOK_ADD_EFFECT = Hooks.register("addEffect", boolean.class, MobEffectInstance.class, Entity.class);
    private static final int HOOK_ATTACKABLE = Hooks.register("attackable", boolean.class);
    private static final int HOOK_BLOCK_USING_SHIELD = Hooks.register("blockUsingShield", void.class, LivingEntity.class);
    private static final int HOOK_BLOCKED_BY_SHIELD = Hooks.register("blockedByShield", void.class, LivingEntity.class);
    private static final int HOOK_CALCULATE_FALL_DAMAGE = Hooks.register("calculateFallDamage", int.class, float.class, float.class);
    private static final int HOOK_CAN_ATTACK = Hooks.register("canAttack", boolean.class, LivingEntity.class, TargetingConditions.class);
    private static final int HOOK_CAN_BE_AFFECTED = Hooks.register("canBeAffected", boolean.class, MobEffectInstance.class);
    private static final int HOOK_CAN_BE_SEEN_AS_ENEMY = Hooks.register("canBeSeenAsEnemy", boolean.class);
    private static final int HOOK_CAN_BE_SEEN_BY_ANYONE = Hooks.register("canBeSeenByAnyone", boolean.class);
    private static final int HOOK_CAN_FREEZE = Hooks.register("canFreeze", boolean.class);
    private static final int HOOK_CHECK_AUTO_SPIN_ATTACK = Hooks.register("checkAutoSpinAttack", void.class, AABB.class, AABB.class);
    private static final int HOOK_CHECK_FALL_DAMAGE = Hooks.register("checkFallDamage", void.class, double.class, boolean.class, BlockState.class, BlockPos.class);
    private static final int HOOK_CREATE_WITHER_ROSE = Hooks.register("createWitherRose", void.class, LivingEntity.class);
    private static final int HOOK_DECREASE_AIR_SUPPLY = Hooks.register("decreaseAirSupply", int.class, int.class);
    private static final int HOOK_DO_AUTO_ATTACK_ON_TOUCH = Hooks.register("doAutoAttackOnTouch", void.class, LivingEntity.class);
    private static final int HOOK_DO_HURT_EQUIPMENT = Hooks.register("doHurtEquipment", void.class, DamageSource.class, float.class, EquipmentSlot[].class);
    private static final int HOOK_DOES_EMIT_EQUIP_EVENT = Hooks.register("doesEmitEquipEvent", boolean.class, EquipmentSlot.class);
    private static final int HOOK_DROP_ALL_DEATH_LOOT = Hooks.register("dropAllDeathLoot", void.class, ServerLevel.class, DamageSource.class);
    private static final int HOOK_DROP_EQUIPMENT = Hooks.register("dropEquipment", void.class);
    private static final int HOOK_DROP_EXPERIENCE = Hooks.register("dropExperience", void.class, Entity.class);
    private static final int HOOK_EAT = Hooks.register("eat", ItemStack.class, Level.class, ItemStack.class, FoodProperties.class);
    private static final int HOOK_EQUIPMENT_HAS_CHANGED = Hooks.register("equipmentHasChanged", boolean.class, ItemStack.class, ItemStack.class);
    private static final int HOOK_FORCE_ADD_EFFECT = Hooks.register("forceAddEffect", void.class, MobEffectInstance.class, Entity.class);
    private static final int HOOK_GET_ARMOR_COVER_PERCENTAGE = Hooks.register("getArmorCoverPercentage", float.class);
    private static final int HOOK_GET_ARMOR_VALUE = Hooks.register("getArmorValue", int.class);
    private static final int HOOK_GET_DAMAGE_AFTER_ARMOR_ABSORB = Hooks.register("getDamageAfterArmorAbsorb", float.class, DamageSource.class, float.class);
    private static final int HOOK_GET_DAMAGE_AFTER_MAGIC_ABSORB = Hooks.register("getDamageAfterMagicAbsorb", float.class, DamageSource.class, float.class);
    private static final int HOOK_GET_EQUIPMENT_SLOT_FOR_ITEM = Hooks.register("getEquipmentSlotForItem", EquipmentSlot.class, ItemStack.class);
    private static final int HOOK_GET_PROJECTILE = Hooks.register("getProjectile", ItemStack.class, ItemStack.class);
    private static final int HOOK_GET_VISIBILITY_PERCENT = Hooks.register("getVisibilityPercent", double.class, Entity.class);
    private static final int HOOK_GET_WEAPON_ITEM = Hooks.register("getWeaponItem", ItemStack.class);
    private static final int HOOK_HANDLE_DAMAGE_EVENT = Hooks.register("handleDamageEvent", void.class, DamageSource.class);
    private static final int HOOK_HAS_INFINITE_MATERIALS = Hooks.register("hasInfiniteMaterials", boolean.class);
    private static final int HOOK_HURT_ARMOR = Hooks.register("hurtArmor", void.class, DamageSource.class, float.class);
    private static final int HOOK_HURT_CURRENTLY_USED_SHIELD = Hooks.register("hurtCurrentlyUsedShield", void.class, float.class);
    private static final int HOOK_HURT_HELMET = Hooks.register("hurtHelmet", void.class, DamageSource.class, float.class);
    private static final int HOOK_IGNITE_FOR_TICKS = Hooks.register("igniteForTicks", void.class, int.class);
    private static final int HOOK_INCREASE_AIR_SUPPLY = Hooks.register("increaseAirSupply", int.class, int.class);
    private static final int HOOK_INDICATE_DAMAGE = Hooks.register("indicateDamage", void.class, double.class, double.class);
    private static final int HOOK_INTERNAL_SET_ABSORPTION_AMOUNT = Hooks.register("internalSetAbsorptionAmount", void.class, float.class);
    private static final int HOOK_IS_AFFECTED_BY_POTIONS = Hooks.register("isAffectedByPotions", boolean.class);
    private static final int HOOK_IS_ALWAYS_EXPERIENCE_DROPPER = Hooks.register("isAlwaysExperienceDropper", boolean.class);
    private static final int HOOK_IS_BLOCKING = Hooks.register("isBlocking", boolean.class);
    private static final int HOOK_IS_DAMAGE_SOURCE_BLOCKED = Hooks.register("isDamageSourceBlocked", boolean.class, DamageSource.class);
    private static final int HOOK_IS_INVERTED_HEAL_AND_HARM = Hooks.register("isInvertedHealAndHarm", boolean.class);
    private static final int HOOK_IS_INVULNERABLE_TO = Hooks.register("isInvulnerableTo", boolean.class, DamageSource.class);
    private static final int HOOK_IS_PICKABLE = Hooks.register("isPickable", boolean.class);
    private static final int HOOK_ON_EFFECT_ADDED = Hooks.register("onEffectAdded", void.class, MobEffectInstance.class, Entity.class);
    private static final int HOOK_ON_EFFECT_REMOVED = Hooks.register("onEffectRemoved", void.class, MobEffectInstance.class);
    private static final int HOOK_ON_EFFECT_UPDATED = Hooks.register("onEffectUpdated", void.class, MobEffectInstance.class, boolean.class, Entity.class);
    private static final int HOOK_ON_ENTER_COMBAT = Hooks.register("onEnterCombat", void.class);
    private static final int HOOK_ON_EQUIP_ITEM = Hooks.register("onEquipItem", void.class, EquipmentSlot.class, ItemStack.class, ItemStack.class);
    private static final int HOOK_ON_EQUIPPED_ITEM_BROKEN = Hooks.register("onEquippedItemBroken", void.class, Item.class, EquipmentSlot.class);
    private static final int HOOK_ON_ITEM_PICKUP = Hooks.register("onItemPickup", void.class, ItemEntity.class);
    private static final int HOOK_ON_LEAVE_COMBAT = Hooks.register("onLeaveCombat", void.class);
    private static final int HOOK_REMOVE_ALL_EFFECTS = Hooks.register("removeAllEffects", boolean.class);
    private static final int HOOK_REMOVE_EFFECT = Hooks.register("removeEffect", boolean.class, Holder.class);
    private static final int HOOK_REMOVE_EFFECTS_CURED_BY = Hooks.register("removeEffectsCuredBy", boolean.class, EffectCure.class);
    private static final int HOOK_SET_HEALTH = Hooks.register("setHealth", void.class, float.class);
    private static final int HOOK_SET_ITEM_IN_HAND = Hooks.register("setItemInHand", void.class, InteractionHand.class, ItemStack.class);
    private static final int HOOK_SET_LAST_HURT_BY_MOB = Hooks.register("setLastHurtByMob", void.class, LivingEntity.class);
    private static final int HOOK_SET_LAST_HURT_BY_PLAYER = Hooks.register("setLastHurtByPlayer", void.class, Player.class);
    private static final int HOOK_SET_LAST_HURT_MOB = Hooks.register("setLastHurtMob", void.class, Entity.class);
    private static final int HOOK_SHOULD_DROP_EXPERIENCE = Hooks.register("shouldDropExperience", boolean.class);
    private static final int HOOK_SHOULD_DROP_LOOT = Hooks.register("shouldDropLoot", boolean.class);
    private static final int HOOK_SKIP_DROP_EXPERIENCE = Hooks.register("skipDropExperience", void.class);
    private static final int HOOK_SWING = Hooks.register("swing", void.class, InteractionHand.class);
    private static final int HOOK_SWING_2 = Hooks.register("swing", void.class, InteractionHand.class, boolean.class);
    private static final int HOOK_TAKE = Hooks.register("take", void.class, Entity.class, int.class);
    private static final int HOOK_TICK_DEATH = Hooks.register("tickDeath", void.class);
    private static final int HOOK_TICK_EFFECTS = Hooks.register("tickEffects", void.class);
    private static final int HOOK_TRIGGER_ITEM_USE_EFFECTS = Hooks.register("triggerItemUseEffects", void.class, ItemStack.class, int.class);
    private static final int HOOK_TRIGGER_ON_DEATH_MOB_EFFECTS = Hooks.register("triggerOnDeathMobEffects", void.class, Entity.RemovalReason.class);
    private static final int HOOK_UPDATE_USING_ITEM = Hooks.register("updateUsingItem", void.class, ItemStack.class);
    private static final int HOOK_VERIFY_EQUIPPED_ITEM = Hooks.register("verifyEquippedItem", void.class, ItemStack.class);
    private static final int HOOK_DROP_FROM_LOOT_TABLE = Hooks.register("dropFromLootTable", void.class, DamageSource.class, boolean.class);
    private static final int HOOK_DROP_LEASH = Hooks.register("dropLeash", void.class, boolean.class, boolean.class);
    private static final int HOOK_DROP_PRESERVED_EQUIPMENT = Hooks.register("dropPreservedEquipment", Set.class, Predicate.class);
    private static final int HOOK_DROP_PRESERVED_EQUIPMENT_2 = Hooks.register("dropPreservedEquipment", void.class);
    private static final int HOOK_EQUIP_ITEM_IF_POSSIBLE = Hooks.register("equipItemIfPossible", ItemStack.class, ItemStack.class);
    private static final int HOOK_GET_BASE_EXPERIENCE_REWARD = Hooks.register("getBaseExperienceReward", int.class);
    private static final int HOOK_GET_DEFAULT_LOOT_TABLE = Hooks.register("getDefaultLootTable", ResourceKey.class);
    private static final int HOOK_GET_EQUIPMENT_DROP_CHANCE = Hooks.register("getEquipmentDropChance", float.class, EquipmentSlot.class);
    private static final int HOOK_SET_ITEM_SLOT = Hooks.register("setItemSlot", void.class, EquipmentSlot.class, ItemStack.class);
    private static final int HOOK_SET_ITEM_SLOT_AND_DROP_WHEN_KILLED = Hooks.register("setItemSlotAndDropWhenKilled", void.class, EquipmentSlot.class, ItemStack.class);
    private static final int HOOK_ON_DAMAGE_TAKEN = Hooks.register("onDamageTaken", void.class, DamageContainer.class);

    protected NpcCombatHooks(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
    }

    public final boolean customEquipmentCheck() { return hooked(HOOK_EQUIPMENT_HAS_CHANGED); }

    // 战斗、药效与物品

    @Override
    public void awardKillScore(Entity entity, int count, DamageSource source) {
        if (!hooked(HOOK_AWARD_KILL_SCORE)) {
            super.awardKillScore(entity, count, source);
            return;
        }
        hook(HOOK_AWARD_KILL_SCORE, new Object[]{entity, count, source}, args -> {
            super.awardKillScore((Entity) args[0], (Integer) args[1], (DamageSource) args[2]);
            return null;
        });
    }

    @Override
    public ProjectileDeflection deflection(Projectile projectile) {
        if (!hooked(HOOK_DEFLECTION)) {
            return super.deflection(projectile);
        }
        return this.<ProjectileDeflection>hook(HOOK_DEFLECTION, new Object[]{projectile}, args -> super.deflection((Projectile) args[0]));
    }

    @Override
    public float getBlockExplosionResistance(Explosion explosion, BlockGetter blockGetter, BlockPos pos, BlockState state, FluidState fluidState, float amount) {
        if (!hooked(HOOK_GET_BLOCK_EXPLOSION_RESISTANCE)) {
            return super.getBlockExplosionResistance(explosion, blockGetter, pos, state, fluidState, amount);
        }
        return this.<Float>hook(HOOK_GET_BLOCK_EXPLOSION_RESISTANCE, new Object[]{explosion, blockGetter, pos, state, fluidState, amount}, args -> super.getBlockExplosionResistance((Explosion) args[0], (BlockGetter) args[1], (BlockPos) args[2], (BlockState) args[3], (FluidState) args[4], (Float) args[5]));
    }

    @Override
    protected int getFireImmuneTicks() {
        if (!hooked(HOOK_GET_FIRE_IMMUNE_TICKS)) {
            return super.getFireImmuneTicks();
        }
        return this.<Integer>hook(HOOK_GET_FIRE_IMMUNE_TICKS, new Object[0], args -> super.getFireImmuneTicks());
    }

    @Override
    public double getFluidJumpThreshold() {
        if (!hooked(HOOK_GET_FLUID_JUMP_THRESHOLD)) {
            return super.getFluidJumpThreshold();
        }
        return this.<Double>hook(HOOK_GET_FLUID_JUMP_THRESHOLD, new Object[0], args -> super.getFluidJumpThreshold());
    }

    @Override
    public int getMaxAirSupply() {
        if (!hooked(HOOK_GET_MAX_AIR_SUPPLY)) {
            return super.getMaxAirSupply();
        }
        return this.<Integer>hook(HOOK_GET_MAX_AIR_SUPPLY, new Object[0], args -> super.getMaxAirSupply());
    }

    @Override
    public PushReaction getPistonPushReaction() {
        if (!hooked(HOOK_GET_PISTON_PUSH_REACTION)) {
            return super.getPistonPushReaction();
        }
        return this.<PushReaction>hook(HOOK_GET_PISTON_PUSH_REACTION, new Object[0], args -> super.getPistonPushReaction());
    }

    @Override
    public boolean ignoreExplosion(Explosion explosion) {
        if (!hooked(HOOK_IGNORE_EXPLOSION)) {
            return super.ignoreExplosion(explosion);
        }
        return this.<Boolean>hook(HOOK_IGNORE_EXPLOSION, new Object[]{explosion}, args -> super.ignoreExplosion((Explosion) args[0]));
    }

    @Override
    public boolean isAttackable() {
        if (!hooked(HOOK_IS_ATTACKABLE)) {
            return super.isAttackable();
        }
        return this.<Boolean>hook(HOOK_IS_ATTACKABLE, new Object[0], args -> super.isAttackable());
    }

    @Override
    public void onExplosionHit(Entity entity) {
        if (!hooked(HOOK_ON_EXPLOSION_HIT)) {
            super.onExplosionHit(entity);
            return;
        }
        hook(HOOK_ON_EXPLOSION_HIT, new Object[]{entity}, args -> {
            super.onExplosionHit((Entity) args[0]);
            return null;
        });
    }

    @Override
    public void setAirSupply(int count) {
        if (!hooked(HOOK_SET_AIR_SUPPLY)) {
            super.setAirSupply(count);
            return;
        }
        hook(HOOK_SET_AIR_SUPPLY, new Object[]{count}, args -> {
            super.setAirSupply((Integer) args[0]);
            return null;
        });
    }

    @Override
    public void setRemainingFireTicks(int count) {
        if (!hooked(HOOK_SET_REMAINING_FIRE_TICKS)) {
            super.setRemainingFireTicks(count);
            return;
        }
        hook(HOOK_SET_REMAINING_FIRE_TICKS, new Object[]{count}, args -> {
            super.setRemainingFireTicks((Integer) args[0]);
            return null;
        });
    }

    @Override
    public void setTicksFrozen(int count) {
        if (!hooked(HOOK_SET_TICKS_FROZEN)) {
            super.setTicksFrozen(count);
            return;
        }
        hook(HOOK_SET_TICKS_FROZEN, new Object[]{count}, args -> {
            super.setTicksFrozen((Integer) args[0]);
            return null;
        });
    }

    @Override
    public boolean shouldBlockExplode(Explosion explosion, BlockGetter blockGetter, BlockPos pos, BlockState state, float amount) {
        if (!hooked(HOOK_SHOULD_BLOCK_EXPLODE)) {
            return super.shouldBlockExplode(explosion, blockGetter, pos, state, amount);
        }
        return this.<Boolean>hook(HOOK_SHOULD_BLOCK_EXPLODE, new Object[]{explosion, blockGetter, pos, state, amount}, args -> super.shouldBlockExplode((Explosion) args[0], (BlockGetter) args[1], (BlockPos) args[2], (BlockState) args[3], (Float) args[4]));
    }

    @Override
    public ItemEntity spawnAtLocation(ItemStack stack) {
        if (!hooked(HOOK_SPAWN_AT_LOCATION)) {
            return super.spawnAtLocation(stack);
        }
        return this.<ItemEntity>hook(HOOK_SPAWN_AT_LOCATION, new Object[]{stack}, args -> super.spawnAtLocation((ItemStack) args[0]));
    }

    @Override
    public ItemEntity spawnAtLocation(ItemStack stack, float amount) {
        if (!hooked(HOOK_SPAWN_AT_LOCATION_2)) {
            return super.spawnAtLocation(stack, amount);
        }
        return this.<ItemEntity>hook(HOOK_SPAWN_AT_LOCATION_2, new Object[]{stack, amount}, args -> super.spawnAtLocation((ItemStack) args[0], (Float) args[1]));
    }

    @Override
    public ItemEntity spawnAtLocation(ItemLike itemLike) {
        if (!hooked(HOOK_SPAWN_AT_LOCATION_3)) {
            return super.spawnAtLocation(itemLike);
        }
        return this.<ItemEntity>hook(HOOK_SPAWN_AT_LOCATION_3, new Object[]{itemLike}, args -> super.spawnAtLocation((ItemLike) args[0]));
    }

    @Override
    public ItemEntity spawnAtLocation(ItemLike itemLike, int count) {
        if (!hooked(HOOK_SPAWN_AT_LOCATION_4)) {
            return super.spawnAtLocation(itemLike, count);
        }
        return this.<ItemEntity>hook(HOOK_SPAWN_AT_LOCATION_4, new Object[]{itemLike, count}, args -> super.spawnAtLocation((ItemLike) args[0], (Integer) args[1]));
    }

    @Override
    public void thunderHit(ServerLevel level, LightningBolt lightningBolt) {
        if (!hooked(HOOK_THUNDER_HIT)) {
            super.thunderHit(level, lightningBolt);
            return;
        }
        hook(HOOK_THUNDER_HIT, new Object[]{level, lightningBolt}, args -> {
            super.thunderHit((ServerLevel) args[0], (LightningBolt) args[1]);
            return null;
        });
    }

    @Override
    public Map<Enchantment, Set<EnchantmentLocationBasedEffect>> activeLocationDependentEnchantments() {
        if (!hooked(HOOK_ACTIVE_LOCATION_DEPENDENT_ENCHANTMENTS)) {
            return super.activeLocationDependentEnchantments();
        }
        return this.<Map<Enchantment, Set<EnchantmentLocationBasedEffect>>>hook(HOOK_ACTIVE_LOCATION_DEPENDENT_ENCHANTMENTS, new Object[0], args -> super.activeLocationDependentEnchantments());
    }

    @Override
    public boolean addEffect(MobEffectInstance effect, Entity entity) {
        if (!hooked(HOOK_ADD_EFFECT)) {
            return super.addEffect(effect, entity);
        }
        return this.<Boolean>hook(HOOK_ADD_EFFECT, new Object[]{effect, entity}, args -> super.addEffect((MobEffectInstance) args[0], (Entity) args[1]));
    }

    @Override
    public boolean attackable() {
        if (!hooked(HOOK_ATTACKABLE)) {
            return super.attackable();
        }
        return this.<Boolean>hook(HOOK_ATTACKABLE, new Object[0], args -> super.attackable());
    }

    @Override
    protected void blockUsingShield(LivingEntity target) {
        if (!hooked(HOOK_BLOCK_USING_SHIELD)) {
            super.blockUsingShield(target);
            return;
        }
        hook(HOOK_BLOCK_USING_SHIELD, new Object[]{target}, args -> {
            super.blockUsingShield((LivingEntity) args[0]);
            return null;
        });
    }

    @Override
    protected void blockedByShield(LivingEntity target) {
        if (!hooked(HOOK_BLOCKED_BY_SHIELD)) {
            super.blockedByShield(target);
            return;
        }
        hook(HOOK_BLOCKED_BY_SHIELD, new Object[]{target}, args -> {
            super.blockedByShield((LivingEntity) args[0]);
            return null;
        });
    }

    @Override
    protected int calculateFallDamage(float amount, float amount2) {
        if (!hooked(HOOK_CALCULATE_FALL_DAMAGE)) {
            return super.calculateFallDamage(amount, amount2);
        }
        return this.<Integer>hook(HOOK_CALCULATE_FALL_DAMAGE, new Object[]{amount, amount2}, args -> super.calculateFallDamage((Float) args[0], (Float) args[1]));
    }

    @Override
    public boolean canAttack(LivingEntity target, TargetingConditions targetingConditions) {
        if (!hooked(HOOK_CAN_ATTACK)) {
            return super.canAttack(target, targetingConditions);
        }
        return this.<Boolean>hook(HOOK_CAN_ATTACK, new Object[]{target, targetingConditions}, args -> super.canAttack((LivingEntity) args[0], (TargetingConditions) args[1]));
    }

    @Override
    public boolean canBeAffected(MobEffectInstance effect) {
        if (!hooked(HOOK_CAN_BE_AFFECTED)) {
            return super.canBeAffected(effect);
        }
        return this.<Boolean>hook(HOOK_CAN_BE_AFFECTED, new Object[]{effect}, args -> super.canBeAffected((MobEffectInstance) args[0]));
    }

    @Override
    public boolean canBeSeenAsEnemy() {
        if (!hooked(HOOK_CAN_BE_SEEN_AS_ENEMY)) {
            return super.canBeSeenAsEnemy();
        }
        return this.<Boolean>hook(HOOK_CAN_BE_SEEN_AS_ENEMY, new Object[0], args -> super.canBeSeenAsEnemy());
    }

    @Override
    public boolean canBeSeenByAnyone() {
        if (!hooked(HOOK_CAN_BE_SEEN_BY_ANYONE)) {
            return super.canBeSeenByAnyone();
        }
        return this.<Boolean>hook(HOOK_CAN_BE_SEEN_BY_ANYONE, new Object[0], args -> super.canBeSeenByAnyone());
    }

    @Override
    public boolean canFreeze() {
        if (!hooked(HOOK_CAN_FREEZE)) {
            return super.canFreeze();
        }
        return this.<Boolean>hook(HOOK_CAN_FREEZE, new Object[0], args -> super.canFreeze());
    }

    @Override
    protected void checkAutoSpinAttack(AABB aABB, AABB aABB2) {
        if (!hooked(HOOK_CHECK_AUTO_SPIN_ATTACK)) {
            super.checkAutoSpinAttack(aABB, aABB2);
            return;
        }
        hook(HOOK_CHECK_AUTO_SPIN_ATTACK, new Object[]{aABB, aABB2}, args -> {
            super.checkAutoSpinAttack((AABB) args[0], (AABB) args[1]);
            return null;
        });
    }

    @Override
    protected void checkFallDamage(double amount, boolean enabled, BlockState state, BlockPos pos) {
        if (!hooked(HOOK_CHECK_FALL_DAMAGE)) {
            super.checkFallDamage(amount, enabled, state, pos);
            return;
        }
        hook(HOOK_CHECK_FALL_DAMAGE, new Object[]{amount, enabled, state, pos}, args -> {
            super.checkFallDamage((Double) args[0], (Boolean) args[1], (BlockState) args[2], (BlockPos) args[3]);
            return null;
        });
    }

    @Override
    protected void createWitherRose(LivingEntity target) {
        if (!hooked(HOOK_CREATE_WITHER_ROSE)) {
            super.createWitherRose(target);
            return;
        }
        hook(HOOK_CREATE_WITHER_ROSE, new Object[]{target}, args -> {
            super.createWitherRose((LivingEntity) args[0]);
            return null;
        });
    }

    @Override
    protected int decreaseAirSupply(int count) {
        if (!hooked(HOOK_DECREASE_AIR_SUPPLY)) {
            return super.decreaseAirSupply(count);
        }
        return this.<Integer>hook(HOOK_DECREASE_AIR_SUPPLY, new Object[]{count}, args -> super.decreaseAirSupply((Integer) args[0]));
    }

    @Override
    protected void doAutoAttackOnTouch(LivingEntity target) {
        if (!hooked(HOOK_DO_AUTO_ATTACK_ON_TOUCH)) {
            super.doAutoAttackOnTouch(target);
            return;
        }
        hook(HOOK_DO_AUTO_ATTACK_ON_TOUCH, new Object[]{target}, args -> {
            super.doAutoAttackOnTouch((LivingEntity) args[0]);
            return null;
        });
    }

    @Override
    protected void doHurtEquipment(DamageSource source, float amount, EquipmentSlot... slot) {
        if (!hooked(HOOK_DO_HURT_EQUIPMENT)) {
            super.doHurtEquipment(source, amount, slot);
            return;
        }
        hook(HOOK_DO_HURT_EQUIPMENT, new Object[]{source, amount, slot}, args -> {
            super.doHurtEquipment((DamageSource) args[0], (Float) args[1], (EquipmentSlot[]) args[2]);
            return null;
        });
    }

    @Override
    protected boolean doesEmitEquipEvent(EquipmentSlot slot) {
        if (!hooked(HOOK_DOES_EMIT_EQUIP_EVENT)) {
            return super.doesEmitEquipEvent(slot);
        }
        return this.<Boolean>hook(HOOK_DOES_EMIT_EQUIP_EVENT, new Object[]{slot}, args -> super.doesEmitEquipEvent((EquipmentSlot) args[0]));
    }

    @Override
    protected void dropAllDeathLoot(ServerLevel level, DamageSource source) {
        if (!hooked(HOOK_DROP_ALL_DEATH_LOOT)) {
            super.dropAllDeathLoot(level, source);
            return;
        }
        hook(HOOK_DROP_ALL_DEATH_LOOT, new Object[]{level, source}, args -> {
            super.dropAllDeathLoot((ServerLevel) args[0], (DamageSource) args[1]);
            return null;
        });
    }

    @Override
    protected void dropEquipment() {
        if (!hooked(HOOK_DROP_EQUIPMENT)) {
            super.dropEquipment();
            return;
        }
        hook(HOOK_DROP_EQUIPMENT, new Object[0], args -> {
            super.dropEquipment();
            return null;
        });
    }

    @Override
    protected void dropExperience(Entity entity) {
        if (!hooked(HOOK_DROP_EXPERIENCE)) {
            super.dropExperience(entity);
            return;
        }
        hook(HOOK_DROP_EXPERIENCE, new Object[]{entity}, args -> {
            super.dropExperience((Entity) args[0]);
            return null;
        });
    }

    @Override
    public ItemStack eat(Level level, ItemStack stack, FoodProperties foodProperties) {
        if (!hooked(HOOK_EAT)) {
            return super.eat(level, stack, foodProperties);
        }
        return this.<ItemStack>hook(HOOK_EAT, new Object[]{level, stack, foodProperties}, args -> super.eat((Level) args[0], (ItemStack) args[1], (FoodProperties) args[2]));
    }

    @Override
    public boolean equipmentHasChanged(ItemStack stack, ItemStack stack2) {
        if (!hooked(HOOK_EQUIPMENT_HAS_CHANGED)) {
            return super.equipmentHasChanged(stack, stack2);
        }
        return this.<Boolean>hook(HOOK_EQUIPMENT_HAS_CHANGED, new Object[]{stack, stack2}, args -> super.equipmentHasChanged((ItemStack) args[0], (ItemStack) args[1]));
    }

    @Override
    public void forceAddEffect(MobEffectInstance effect, Entity entity) {
        if (!hooked(HOOK_FORCE_ADD_EFFECT)) {
            super.forceAddEffect(effect, entity);
            return;
        }
        hook(HOOK_FORCE_ADD_EFFECT, new Object[]{effect, entity}, args -> {
            super.forceAddEffect((MobEffectInstance) args[0], (Entity) args[1]);
            return null;
        });
    }

    @Override
    public float getArmorCoverPercentage() {
        if (!hooked(HOOK_GET_ARMOR_COVER_PERCENTAGE)) {
            return super.getArmorCoverPercentage();
        }
        return this.<Float>hook(HOOK_GET_ARMOR_COVER_PERCENTAGE, new Object[0], args -> super.getArmorCoverPercentage());
    }

    @Override
    public int getArmorValue() {
        if (!hooked(HOOK_GET_ARMOR_VALUE)) {
            return super.getArmorValue();
        }
        return this.<Integer>hook(HOOK_GET_ARMOR_VALUE, new Object[0], args -> super.getArmorValue());
    }

    @Override
    protected float getDamageAfterArmorAbsorb(DamageSource source, float amount) {
        if (!hooked(HOOK_GET_DAMAGE_AFTER_ARMOR_ABSORB)) {
            return super.getDamageAfterArmorAbsorb(source, amount);
        }
        return this.<Float>hook(HOOK_GET_DAMAGE_AFTER_ARMOR_ABSORB, new Object[]{source, amount}, args -> super.getDamageAfterArmorAbsorb((DamageSource) args[0], (Float) args[1]));
    }

    @Override
    protected float getDamageAfterMagicAbsorb(DamageSource source, float amount) {
        if (!hooked(HOOK_GET_DAMAGE_AFTER_MAGIC_ABSORB)) {
            return super.getDamageAfterMagicAbsorb(source, amount);
        }
        return this.<Float>hook(HOOK_GET_DAMAGE_AFTER_MAGIC_ABSORB, new Object[]{source, amount}, args -> super.getDamageAfterMagicAbsorb((DamageSource) args[0], (Float) args[1]));
    }

    @Override
    public EquipmentSlot getEquipmentSlotForItem(ItemStack stack) {
        if (!hooked(HOOK_GET_EQUIPMENT_SLOT_FOR_ITEM)) {
            return super.getEquipmentSlotForItem(stack);
        }
        return this.<EquipmentSlot>hook(HOOK_GET_EQUIPMENT_SLOT_FOR_ITEM, new Object[]{stack}, args -> super.getEquipmentSlotForItem((ItemStack) args[0]));
    }

    @Override
    public ItemStack getProjectile(ItemStack stack) {
        if (!hooked(HOOK_GET_PROJECTILE)) {
            return super.getProjectile(stack);
        }
        return this.<ItemStack>hook(HOOK_GET_PROJECTILE, new Object[]{stack}, args -> super.getProjectile((ItemStack) args[0]));
    }

    @Override
    public double getVisibilityPercent(Entity entity) {
        if (!hooked(HOOK_GET_VISIBILITY_PERCENT)) {
            return super.getVisibilityPercent(entity);
        }
        return this.<Double>hook(HOOK_GET_VISIBILITY_PERCENT, new Object[]{entity}, args -> super.getVisibilityPercent((Entity) args[0]));
    }

    @Override
    public ItemStack getWeaponItem() {
        if (!hooked(HOOK_GET_WEAPON_ITEM)) {
            return super.getWeaponItem();
        }
        return this.<ItemStack>hook(HOOK_GET_WEAPON_ITEM, new Object[0], args -> super.getWeaponItem());
    }

    @Override
    public void handleDamageEvent(DamageSource source) {
        if (!hooked(HOOK_HANDLE_DAMAGE_EVENT)) {
            super.handleDamageEvent(source);
            return;
        }
        hook(HOOK_HANDLE_DAMAGE_EVENT, new Object[]{source}, args -> {
            super.handleDamageEvent((DamageSource) args[0]);
            return null;
        });
    }

    @Override
    public boolean hasInfiniteMaterials() {
        if (!hooked(HOOK_HAS_INFINITE_MATERIALS)) {
            return super.hasInfiniteMaterials();
        }
        return this.<Boolean>hook(HOOK_HAS_INFINITE_MATERIALS, new Object[0], args -> super.hasInfiniteMaterials());
    }

    // ---- 装备磨损（原版 Mob 不磨盔甲和盾牌：按原版玩家的规则补上，乘磨损倍率） ----

    /** 磨损倍率（属性 gdynworld:wear_multiplier，天赋、物品、药效可以改）。 */
    public double wearMultiplier() {
        var attr = getAttribute(com.gaodynasty.gdynworld.internal.registry.GdynAttributes.WEAR_MULTIPLIER);
        return attr != null ? attr.getValue() : 1.0;
    }

    /** 按倍率换算磨损：整数部分照扣，小数部分按概率多扣一次。 */
    public int scaledWear(int base) {
        double v = base * wearMultiplier();
        int whole = (int) Math.floor(v);
        return whole + (getRandom().nextDouble() < v - whole ? 1 : 0);
    }

    /** 盔甲磨损：和原版玩家一样走 doHurtEquipment（每件扣多少、碎掉的动画和声音都在原版里）。 */
    protected void wearArmor(DamageSource source, float amount) {
        float scaled = (float) (amount * wearMultiplier());
        if (scaled > 0) {
            doHurtEquipment(source, scaled, EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);
        }
    }

    /** 盾牌磨损：原版玩家的规则（挡下 3 点以上才磨，磨 1 + 伤害取整）。 */
    protected void wearShield(float amount) {
        var shield = getUseItem();
        if (amount < 3.0F || !shield.canPerformAction(net.neoforged.neoforge.common.ItemAbilities.SHIELD_BLOCK)) {
            return;
        }
        int wear = scaledWear(1 + net.minecraft.util.Mth.floor(amount));
        if (wear > 0) {
            var slot = getUsedItemHand() == net.minecraft.world.InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND;
            shield.hurtAndBreak(wear, this, slot);
            if (shield.isEmpty()) {
                stopUsingItem();
            }
        }
    }

    @Override
    protected void hurtArmor(DamageSource source, float amount) {
        if (!hooked(HOOK_HURT_ARMOR)) {
            wearArmor(source, amount);
            return;
        }
        hook(HOOK_HURT_ARMOR, new Object[]{source, amount}, args -> {
            wearArmor((DamageSource) args[0], (Float) args[1]);
            return null;
        });
    }

    @Override
    protected void hurtCurrentlyUsedShield(float amount) {
        if (!hooked(HOOK_HURT_CURRENTLY_USED_SHIELD)) {
            wearShield(amount);
            return;
        }
        hook(HOOK_HURT_CURRENTLY_USED_SHIELD, new Object[]{amount}, args -> {
            wearShield((Float) args[0]);
            return null;
        });
    }

    @Override
    protected void hurtHelmet(DamageSource source, float amount) {
        if (!hooked(HOOK_HURT_HELMET)) {
            super.hurtHelmet(source, amount);
            return;
        }
        hook(HOOK_HURT_HELMET, new Object[]{source, amount}, args -> {
            super.hurtHelmet((DamageSource) args[0], (Float) args[1]);
            return null;
        });
    }

    @Override
    public void igniteForTicks(int count) {
        if (!hooked(HOOK_IGNITE_FOR_TICKS)) {
            super.igniteForTicks(count);
            return;
        }
        hook(HOOK_IGNITE_FOR_TICKS, new Object[]{count}, args -> {
            super.igniteForTicks((Integer) args[0]);
            return null;
        });
    }

    @Override
    protected int increaseAirSupply(int count) {
        if (!hooked(HOOK_INCREASE_AIR_SUPPLY)) {
            return super.increaseAirSupply(count);
        }
        return this.<Integer>hook(HOOK_INCREASE_AIR_SUPPLY, new Object[]{count}, args -> super.increaseAirSupply((Integer) args[0]));
    }

    @Override
    public void indicateDamage(double amount, double amount2) {
        if (!hooked(HOOK_INDICATE_DAMAGE)) {
            super.indicateDamage(amount, amount2);
            return;
        }
        hook(HOOK_INDICATE_DAMAGE, new Object[]{amount, amount2}, args -> {
            super.indicateDamage((Double) args[0], (Double) args[1]);
            return null;
        });
    }

    @Override
    protected void internalSetAbsorptionAmount(float amount) {
        if (!hooked(HOOK_INTERNAL_SET_ABSORPTION_AMOUNT)) {
            super.internalSetAbsorptionAmount(amount);
            return;
        }
        hook(HOOK_INTERNAL_SET_ABSORPTION_AMOUNT, new Object[]{amount}, args -> {
            super.internalSetAbsorptionAmount((Float) args[0]);
            return null;
        });
    }

    @Override
    public boolean isAffectedByPotions() {
        if (!hooked(HOOK_IS_AFFECTED_BY_POTIONS)) {
            return super.isAffectedByPotions();
        }
        return this.<Boolean>hook(HOOK_IS_AFFECTED_BY_POTIONS, new Object[0], args -> super.isAffectedByPotions());
    }

    @Override
    protected boolean isAlwaysExperienceDropper() {
        if (!hooked(HOOK_IS_ALWAYS_EXPERIENCE_DROPPER)) {
            return super.isAlwaysExperienceDropper();
        }
        return this.<Boolean>hook(HOOK_IS_ALWAYS_EXPERIENCE_DROPPER, new Object[0], args -> super.isAlwaysExperienceDropper());
    }

    @Override
    public boolean isBlocking() {
        if (!hooked(HOOK_IS_BLOCKING)) {
            return super.isBlocking();
        }
        return this.<Boolean>hook(HOOK_IS_BLOCKING, new Object[0], args -> super.isBlocking());
    }

    @Override
    public boolean isDamageSourceBlocked(DamageSource source) {
        if (!hooked(HOOK_IS_DAMAGE_SOURCE_BLOCKED)) {
            return super.isDamageSourceBlocked(source);
        }
        return this.<Boolean>hook(HOOK_IS_DAMAGE_SOURCE_BLOCKED, new Object[]{source}, args -> super.isDamageSourceBlocked((DamageSource) args[0]));
    }

    @Override
    public boolean isInvertedHealAndHarm() {
        if (!hooked(HOOK_IS_INVERTED_HEAL_AND_HARM)) {
            return super.isInvertedHealAndHarm();
        }
        return this.<Boolean>hook(HOOK_IS_INVERTED_HEAL_AND_HARM, new Object[0], args -> super.isInvertedHealAndHarm());
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        if (!hooked(HOOK_IS_INVULNERABLE_TO)) {
            return super.isInvulnerableTo(source);
        }
        return this.<Boolean>hook(HOOK_IS_INVULNERABLE_TO, new Object[]{source}, args -> super.isInvulnerableTo((DamageSource) args[0]));
    }

    @Override
    public boolean isPickable() {
        if (!hooked(HOOK_IS_PICKABLE)) {
            return super.isPickable();
        }
        return this.<Boolean>hook(HOOK_IS_PICKABLE, new Object[0], args -> super.isPickable());
    }

    @Override
    protected void onEffectAdded(MobEffectInstance effect, Entity entity) {
        if (!hooked(HOOK_ON_EFFECT_ADDED)) {
            super.onEffectAdded(effect, entity);
            return;
        }
        hook(HOOK_ON_EFFECT_ADDED, new Object[]{effect, entity}, args -> {
            super.onEffectAdded((MobEffectInstance) args[0], (Entity) args[1]);
            return null;
        });
    }

    @Override
    protected void onEffectRemoved(MobEffectInstance effect) {
        if (!hooked(HOOK_ON_EFFECT_REMOVED)) {
            super.onEffectRemoved(effect);
            return;
        }
        hook(HOOK_ON_EFFECT_REMOVED, new Object[]{effect}, args -> {
            super.onEffectRemoved((MobEffectInstance) args[0]);
            return null;
        });
    }

    @Override
    protected void onEffectUpdated(MobEffectInstance effect, boolean enabled, Entity entity) {
        if (!hooked(HOOK_ON_EFFECT_UPDATED)) {
            super.onEffectUpdated(effect, enabled, entity);
            return;
        }
        hook(HOOK_ON_EFFECT_UPDATED, new Object[]{effect, enabled, entity}, args -> {
            super.onEffectUpdated((MobEffectInstance) args[0], (Boolean) args[1], (Entity) args[2]);
            return null;
        });
    }

    @Override
    public void onEnterCombat() {
        if (!hooked(HOOK_ON_ENTER_COMBAT)) {
            super.onEnterCombat();
            return;
        }
        hook(HOOK_ON_ENTER_COMBAT, new Object[0], args -> {
            super.onEnterCombat();
            return null;
        });
    }

    @Override
    public void onEquipItem(EquipmentSlot slot, ItemStack stack, ItemStack stack2) {
        if (this instanceof GdynNpc npc && !level().isClientSide) npc.dirtyState().dirty();
        if (!hooked(HOOK_ON_EQUIP_ITEM)) {
            super.onEquipItem(slot, stack, stack2);
            return;
        }
        hook(HOOK_ON_EQUIP_ITEM, new Object[]{slot, stack, stack2}, args -> {
            super.onEquipItem((EquipmentSlot) args[0], (ItemStack) args[1], (ItemStack) args[2]);
            return null;
        });
    }

    @Override
    public void onEquippedItemBroken(Item item, EquipmentSlot slot) {
        if (!hooked(HOOK_ON_EQUIPPED_ITEM_BROKEN)) {
            super.onEquippedItemBroken(item, slot);
            return;
        }
        hook(HOOK_ON_EQUIPPED_ITEM_BROKEN, new Object[]{item, slot}, args -> {
            super.onEquippedItemBroken((Item) args[0], (EquipmentSlot) args[1]);
            return null;
        });
    }

    @Override
    public void onItemPickup(ItemEntity itemEntity) {
        if (!hooked(HOOK_ON_ITEM_PICKUP)) {
            super.onItemPickup(itemEntity);
            return;
        }
        hook(HOOK_ON_ITEM_PICKUP, new Object[]{itemEntity}, args -> {
            super.onItemPickup((ItemEntity) args[0]);
            return null;
        });
    }

    @Override
    public void onLeaveCombat() {
        if (!hooked(HOOK_ON_LEAVE_COMBAT)) {
            super.onLeaveCombat();
            return;
        }
        hook(HOOK_ON_LEAVE_COMBAT, new Object[0], args -> {
            super.onLeaveCombat();
            return null;
        });
    }

    @Override
    public boolean removeAllEffects() {
        if (!hooked(HOOK_REMOVE_ALL_EFFECTS)) {
            return super.removeAllEffects();
        }
        return this.<Boolean>hook(HOOK_REMOVE_ALL_EFFECTS, new Object[0], args -> super.removeAllEffects());
    }

    @SuppressWarnings("unchecked")
    @Override
    public boolean removeEffect(Holder<MobEffect> holder) {
        if (!hooked(HOOK_REMOVE_EFFECT)) {
            return super.removeEffect(holder);
        }
        return this.<Boolean>hook(HOOK_REMOVE_EFFECT, new Object[]{holder}, args -> super.removeEffect((Holder<MobEffect>) args[0]));
    }

    @Override
    public boolean removeEffectsCuredBy(EffectCure effectCure) {
        if (!hooked(HOOK_REMOVE_EFFECTS_CURED_BY)) {
            return super.removeEffectsCuredBy(effectCure);
        }
        return this.<Boolean>hook(HOOK_REMOVE_EFFECTS_CURED_BY, new Object[]{effectCure}, args -> super.removeEffectsCuredBy((EffectCure) args[0]));
    }

    @Override
    public void setHealth(float amount) {
        if (!hooked(HOOK_SET_HEALTH)) {
            super.setHealth(amount);
            return;
        }
        hook(HOOK_SET_HEALTH, new Object[]{amount}, args -> {
            super.setHealth((Float) args[0]);
            return null;
        });
    }

    @Override
    public void setItemInHand(InteractionHand hand, ItemStack stack) {
        if (!hooked(HOOK_SET_ITEM_IN_HAND)) {
            super.setItemInHand(hand, stack);
            return;
        }
        hook(HOOK_SET_ITEM_IN_HAND, new Object[]{hand, stack}, args -> {
            super.setItemInHand((InteractionHand) args[0], (ItemStack) args[1]);
            return null;
        });
    }

    @Override
    public void setLastHurtByMob(LivingEntity target) {
        if (!hooked(HOOK_SET_LAST_HURT_BY_MOB)) {
            super.setLastHurtByMob(target);
            return;
        }
        hook(HOOK_SET_LAST_HURT_BY_MOB, new Object[]{target}, args -> {
            super.setLastHurtByMob((LivingEntity) args[0]);
            return null;
        });
    }

    @Override
    public void setLastHurtByPlayer(Player player) {
        if (!hooked(HOOK_SET_LAST_HURT_BY_PLAYER)) {
            super.setLastHurtByPlayer(player);
            return;
        }
        hook(HOOK_SET_LAST_HURT_BY_PLAYER, new Object[]{player}, args -> {
            super.setLastHurtByPlayer((Player) args[0]);
            return null;
        });
    }

    @Override
    public void setLastHurtMob(Entity entity) {
        if (!hooked(HOOK_SET_LAST_HURT_MOB)) {
            super.setLastHurtMob(entity);
            return;
        }
        hook(HOOK_SET_LAST_HURT_MOB, new Object[]{entity}, args -> {
            super.setLastHurtMob((Entity) args[0]);
            return null;
        });
    }

    @Override
    public boolean shouldDropExperience() {
        if (!hooked(HOOK_SHOULD_DROP_EXPERIENCE)) {
            return super.shouldDropExperience();
        }
        return this.<Boolean>hook(HOOK_SHOULD_DROP_EXPERIENCE, new Object[0], args -> super.shouldDropExperience());
    }

    @Override
    protected boolean shouldDropLoot() {
        if (!hooked(HOOK_SHOULD_DROP_LOOT)) {
            return super.shouldDropLoot();
        }
        return this.<Boolean>hook(HOOK_SHOULD_DROP_LOOT, new Object[0], args -> super.shouldDropLoot());
    }

    @Override
    public void skipDropExperience() {
        if (!hooked(HOOK_SKIP_DROP_EXPERIENCE)) {
            super.skipDropExperience();
            return;
        }
        hook(HOOK_SKIP_DROP_EXPERIENCE, new Object[0], args -> {
            super.skipDropExperience();
            return null;
        });
    }

    @Override
    public void swing(InteractionHand hand) {
        if (!hooked(HOOK_SWING)) {
            super.swing(hand);
            return;
        }
        hook(HOOK_SWING, new Object[]{hand}, args -> {
            super.swing((InteractionHand) args[0]);
            return null;
        });
    }

    @Override
    public void swing(InteractionHand hand, boolean enabled) {
        if (!hooked(HOOK_SWING_2)) {
            super.swing(hand, enabled);
            return;
        }
        hook(HOOK_SWING_2, new Object[]{hand, enabled}, args -> {
            super.swing((InteractionHand) args[0], (Boolean) args[1]);
            return null;
        });
    }

    @Override
    public void take(Entity entity, int count) {
        if (!hooked(HOOK_TAKE)) {
            super.take(entity, count);
            return;
        }
        hook(HOOK_TAKE, new Object[]{entity, count}, args -> {
            super.take((Entity) args[0], (Integer) args[1]);
            return null;
        });
    }

    @Override
    protected void tickDeath() {
        if (!hooked(HOOK_TICK_DEATH)) {
            super.tickDeath();
            return;
        }
        hook(HOOK_TICK_DEATH, new Object[0], args -> {
            super.tickDeath();
            return null;
        });
    }

    @Override
    protected void tickEffects() {
        if (!hooked(HOOK_TICK_EFFECTS)) {
            super.tickEffects();
            return;
        }
        hook(HOOK_TICK_EFFECTS, new Object[0], args -> {
            super.tickEffects();
            return null;
        });
    }

    @Override
    protected void triggerItemUseEffects(ItemStack stack, int count) {
        if (!hooked(HOOK_TRIGGER_ITEM_USE_EFFECTS)) {
            super.triggerItemUseEffects(stack, count);
            return;
        }
        hook(HOOK_TRIGGER_ITEM_USE_EFFECTS, new Object[]{stack, count}, args -> {
            super.triggerItemUseEffects((ItemStack) args[0], (Integer) args[1]);
            return null;
        });
    }

    @Override
    protected void triggerOnDeathMobEffects(Entity.RemovalReason removalReason) {
        if (!hooked(HOOK_TRIGGER_ON_DEATH_MOB_EFFECTS)) {
            super.triggerOnDeathMobEffects(removalReason);
            return;
        }
        hook(HOOK_TRIGGER_ON_DEATH_MOB_EFFECTS, new Object[]{removalReason}, args -> {
            super.triggerOnDeathMobEffects((Entity.RemovalReason) args[0]);
            return null;
        });
    }

    @Override
    protected void updateUsingItem(ItemStack stack) {
        if (!hooked(HOOK_UPDATE_USING_ITEM)) {
            super.updateUsingItem(stack);
            return;
        }
        hook(HOOK_UPDATE_USING_ITEM, new Object[]{stack}, args -> {
            super.updateUsingItem((ItemStack) args[0]);
            return null;
        });
    }

    @Override
    protected void verifyEquippedItem(ItemStack stack) {
        if (!hooked(HOOK_VERIFY_EQUIPPED_ITEM)) {
            super.verifyEquippedItem(stack);
            return;
        }
        hook(HOOK_VERIFY_EQUIPPED_ITEM, new Object[]{stack}, args -> {
            super.verifyEquippedItem((ItemStack) args[0]);
            return null;
        });
    }

    @Override
    protected void dropFromLootTable(DamageSource source, boolean enabled) {
        if (!hooked(HOOK_DROP_FROM_LOOT_TABLE)) {
            super.dropFromLootTable(source, enabled);
            return;
        }
        hook(HOOK_DROP_FROM_LOOT_TABLE, new Object[]{source, enabled}, args -> {
            super.dropFromLootTable((DamageSource) args[0], (Boolean) args[1]);
            return null;
        });
    }

    @Override
    public void dropLeash(boolean enabled, boolean enabled2) {
        if (!hooked(HOOK_DROP_LEASH)) {
            super.dropLeash(enabled, enabled2);
            return;
        }
        hook(HOOK_DROP_LEASH, new Object[]{enabled, enabled2}, args -> {
            super.dropLeash((Boolean) args[0], (Boolean) args[1]);
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    @Override
    public Set<EquipmentSlot> dropPreservedEquipment(Predicate<ItemStack> predicate) {
        if (!hooked(HOOK_DROP_PRESERVED_EQUIPMENT)) {
            return super.dropPreservedEquipment(predicate);
        }
        return this.<Set<EquipmentSlot>>hook(HOOK_DROP_PRESERVED_EQUIPMENT, new Object[]{predicate}, args -> super.dropPreservedEquipment((Predicate<ItemStack>) args[0]));
    }

    @Override
    public void dropPreservedEquipment() {
        if (!hooked(HOOK_DROP_PRESERVED_EQUIPMENT_2)) {
            super.dropPreservedEquipment();
            return;
        }
        hook(HOOK_DROP_PRESERVED_EQUIPMENT_2, new Object[0], args -> {
            super.dropPreservedEquipment();
            return null;
        });
    }

    @Override
    public ItemStack equipItemIfPossible(ItemStack stack) {
        if (!hooked(HOOK_EQUIP_ITEM_IF_POSSIBLE)) {
            return super.equipItemIfPossible(stack);
        }
        return this.<ItemStack>hook(HOOK_EQUIP_ITEM_IF_POSSIBLE, new Object[]{stack}, args -> super.equipItemIfPossible((ItemStack) args[0]));
    }

    @Override
    protected int getBaseExperienceReward() {
        if (!hooked(HOOK_GET_BASE_EXPERIENCE_REWARD)) {
            return super.getBaseExperienceReward();
        }
        return this.<Integer>hook(HOOK_GET_BASE_EXPERIENCE_REWARD, new Object[0], args -> super.getBaseExperienceReward());
    }

    @Override
    protected ResourceKey<LootTable> getDefaultLootTable() {
        if (!hooked(HOOK_GET_DEFAULT_LOOT_TABLE)) {
            return super.getDefaultLootTable();
        }
        return this.<ResourceKey<LootTable>>hook(HOOK_GET_DEFAULT_LOOT_TABLE, new Object[0], args -> super.getDefaultLootTable());
    }

    @Override
    protected float getEquipmentDropChance(EquipmentSlot slot) {
        if (!hooked(HOOK_GET_EQUIPMENT_DROP_CHANCE)) {
            return super.getEquipmentDropChance(slot);
        }
        return this.<Float>hook(HOOK_GET_EQUIPMENT_DROP_CHANCE, new Object[]{slot}, args -> super.getEquipmentDropChance((EquipmentSlot) args[0]));
    }

    @Override
    public void setItemSlot(EquipmentSlot slot, ItemStack stack) {
        if (this instanceof GdynNpc npc && !level().isClientSide) npc.dirtyState().dirty();
        if (!hooked(HOOK_SET_ITEM_SLOT)) {
            super.setItemSlot(slot, stack);
            return;
        }
        hook(HOOK_SET_ITEM_SLOT, new Object[]{slot, stack}, args -> {
            super.setItemSlot((EquipmentSlot) args[0], (ItemStack) args[1]);
            return null;
        });
    }

    @Override
    protected void setItemSlotAndDropWhenKilled(EquipmentSlot slot, ItemStack stack) {
        if (!hooked(HOOK_SET_ITEM_SLOT_AND_DROP_WHEN_KILLED)) {
            super.setItemSlotAndDropWhenKilled(slot, stack);
            return;
        }
        hook(HOOK_SET_ITEM_SLOT_AND_DROP_WHEN_KILLED, new Object[]{slot, stack}, args -> {
            super.setItemSlotAndDropWhenKilled((EquipmentSlot) args[0], (ItemStack) args[1]);
            return null;
        });
    }

    @Override
    public void onDamageTaken(DamageContainer damageContainer) {
        if (!hooked(HOOK_ON_DAMAGE_TAKEN)) {
            super.onDamageTaken(damageContainer);
            return;
        }
        hook(HOOK_ON_DAMAGE_TAKEN, new Object[]{damageContainer}, args -> {
            super.onDamageTaken((DamageContainer) args[0]);
            return null;
        });
    }
}
