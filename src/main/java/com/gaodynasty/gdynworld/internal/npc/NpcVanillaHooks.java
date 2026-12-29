package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.internal.script.Hooks;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileDeflection;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.effects.EnchantmentLocationBasedEffect;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.EffectCure;
import net.neoforged.neoforge.common.SoundAction;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.fluids.FluidType;

/** 原版玩法回调的通用入口，由 GdynNpc 继承。 */
public abstract class NpcVanillaHooks extends PathfinderMob {

    private static final int HOOK_CAN_HAVE_A_LEASH_ATTACHED_TO_IT = Hooks.register("canHaveALeashAttachedToIt", boolean.class);
    private static final int HOOK_CAN_CHANGE_DIMENSIONS = Hooks.register("canChangeDimensions", boolean.class, Level.class, Level.class);
    private static final int HOOK_CAN_USE_PORTAL = Hooks.register("canUsePortal", boolean.class, boolean.class);
    private static final int HOOK_GET_TICKS_REQUIRED_TO_FREEZE = Hooks.register("getTicksRequiredToFreeze", int.class);

    // 移动与环境
    private static final int HOOK_ABS_MOVE_TO = Hooks.register("absMoveTo", void.class, double.class, double.class, double.class);
    private static final int HOOK_ABS_MOVE_TO_2 = Hooks.register("absMoveTo", void.class, double.class, double.class, double.class, float.class, float.class);
    private static final int HOOK_ABS_ROTATE_TO = Hooks.register("absRotateTo", void.class, float.class, float.class);
    private static final int HOOK_ADD_DELTA_MOVEMENT = Hooks.register("addDeltaMovement", void.class, Vec3.class);
    private static final int HOOK_APPLY_GRAVITY = Hooks.register("applyGravity", void.class);
    private static final int HOOK_CAN_SPRINT = Hooks.register("canSprint", boolean.class);
    private static final int HOOK_CHECK_INSIDE_BLOCKS = Hooks.register("checkInsideBlocks", void.class);
    private static final int HOOK_CHECK_SLOW_FALL_DISTANCE = Hooks.register("checkSlowFallDistance", void.class);
    private static final int HOOK_CHECK_SUPPORTING_BLOCK = Hooks.register("checkSupportingBlock", void.class, boolean.class, Vec3.class);
    private static final int HOOK_CLEAR_FIRE = Hooks.register("clearFire", void.class);
    private static final int HOOK_EXTINGUISH_FIRE = Hooks.register("extinguishFire", void.class);
    private static final int HOOK_FIRE_IMMUNE = Hooks.register("fireImmune", boolean.class);
    private static final int HOOK_GET_BLOCK_JUMP_FACTOR = Hooks.register("getBlockJumpFactor", float.class);
    private static final int HOOK_IS_FREEZING = Hooks.register("isFreezing", boolean.class);
    private static final int HOOK_IS_HORIZONTAL_COLLISION_MINOR = Hooks.register("isHorizontalCollisionMinor", boolean.class, Vec3.class);
    private static final int HOOK_IS_NO_GRAVITY = Hooks.register("isNoGravity", boolean.class);
    private static final int HOOK_IS_PUSHED_BY_FLUID = Hooks.register("isPushedByFluid", boolean.class);
    private static final int HOOK_IS_STEPPING_CAREFULLY = Hooks.register("isSteppingCarefully", boolean.class);
    private static final int HOOK_IS_SUPPRESSING_BOUNCE = Hooks.register("isSuppressingBounce", boolean.class);
    private static final int HOOK_LAVA_HURT = Hooks.register("lavaHurt", void.class);
    private static final int HOOK_LIMIT_PISTON_MOVEMENT = Hooks.register("limitPistonMovement", Vec3.class, Vec3.class);
    private static final int HOOK_MAKE_STUCK_IN_BLOCK = Hooks.register("makeStuckInBlock", void.class, BlockState.class, Vec3.class);
    private static final int HOOK_MAYBE_BACK_OFF_FROM_EDGE = Hooks.register("maybeBackOffFromEdge", Vec3.class, Vec3.class, MoverType.class);
    private static final int HOOK_MOVE_RELATIVE = Hooks.register("moveRelative", void.class, float.class, Vec3.class);
    private static final int HOOK_MOVE_TO = Hooks.register("moveTo", void.class, double.class, double.class, double.class);
    private static final int HOOK_MOVE_TO_2 = Hooks.register("moveTo", void.class, double.class, double.class, double.class, float.class, float.class);
    private static final int HOOK_MOVE_TO_3 = Hooks.register("moveTo", void.class, BlockPos.class, float.class, float.class);
    private static final int HOOK_MOVE_TO_4 = Hooks.register("moveTo", void.class, Vec3.class);
    private static final int HOOK_MOVE_TO_5 = Hooks.register("moveTo", void.class, Vec3.class, float.class, float.class);
    private static final int HOOK_MOVE_TOWARDS_CLOSEST_SPACE = Hooks.register("moveTowardsClosestSpace", void.class, double.class, double.class, double.class);
    private static final int HOOK_ON_ABOVE_BUBBLE_COL = Hooks.register("onAboveBubbleCol", void.class, boolean.class);
    private static final int HOOK_ON_INSIDE_BLOCK = Hooks.register("onInsideBlock", void.class, BlockState.class);
    private static final int HOOK_ON_INSIDE_BUBBLE_COLUMN = Hooks.register("onInsideBubbleColumn", void.class, boolean.class);
    private static final int HOOK_RESET_FALL_DISTANCE = Hooks.register("resetFallDistance", void.class);
    private static final int HOOK_SET_DELTA_MOVEMENT = Hooks.register("setDeltaMovement", void.class, double.class, double.class, double.class);
    private static final int HOOK_SET_DELTA_MOVEMENT_2 = Hooks.register("setDeltaMovement", void.class, Vec3.class);
    private static final int HOOK_SET_IS_IN_POWDER_SNOW = Hooks.register("setIsInPowderSnow", void.class, boolean.class);
    private static final int HOOK_SET_NO_GRAVITY = Hooks.register("setNoGravity", void.class, boolean.class);
    private static final int HOOK_SET_SWIMMING = Hooks.register("setSwimming", void.class, boolean.class);
    private static final int HOOK_TOUCHING_UNLOADED_CHUNK = Hooks.register("touchingUnloadedChunk", boolean.class);
    private static final int HOOK_UPDATE_FLUID_HEIGHT_AND_DO_FLUID_PUSHING = Hooks.register("updateFluidHeightAndDoFluidPushing", boolean.class, TagKey.class, double.class);
    private static final int HOOK_UPDATE_FLUID_HEIGHT_AND_DO_FLUID_PUSHING_2 = Hooks.register("updateFluidHeightAndDoFluidPushing", void.class);
    private static final int HOOK_UPDATE_IN_WATER_STATE_AND_DO_FLUID_PUSHING = Hooks.register("updateInWaterStateAndDoFluidPushing", boolean.class);
    private static final int HOOK_UPDATE_SWIMMING = Hooks.register("updateSwimming", void.class);
    private static final int HOOK_DO_PUSH = Hooks.register("doPush", void.class, Entity.class);
    private static final int HOOK_GET_BLOCK_SPEED_FACTOR = Hooks.register("getBlockSpeedFactor", float.class);
    private static final int HOOK_GET_DEFAULT_GRAVITY = Hooks.register("getDefaultGravity", double.class);
    private static final int HOOK_GET_FLUID_FALLING_ADJUSTED_MOVEMENT = Hooks.register("getFluidFallingAdjustedMovement", Vec3.class, double.class, boolean.class, Vec3.class);
    private static final int HOOK_GET_FLYING_SPEED = Hooks.register("getFlyingSpeed", float.class);
    private static final int HOOK_GET_JUMP_BOOST_POWER = Hooks.register("getJumpBoostPower", float.class);
    private static final int HOOK_GET_JUMP_POWER = Hooks.register("getJumpPower", float.class);
    private static final int HOOK_GET_JUMP_POWER_2 = Hooks.register("getJumpPower", float.class, float.class);
    private static final int HOOK_GET_WATER_SLOW_DOWN = Hooks.register("getWaterSlowDown", float.class);
    private static final int HOOK_GO_DOWN_IN_WATER = Hooks.register("goDownInWater", void.class);
    private static final int HOOK_HANDLE_RELATIVE_FRICTION_AND_CALCULATE_MOVEMENT = Hooks.register("handleRelativeFrictionAndCalculateMovement", Vec3.class, Vec3.class, float.class);
    private static final int HOOK_HAS_LANDED_IN_LIQUID = Hooks.register("hasLandedInLiquid", boolean.class);
    private static final int HOOK_IS_AFFECTED_BY_FLUIDS = Hooks.register("isAffectedByFluids", boolean.class);
    private static final int HOOK_IS_IMMOBILE = Hooks.register("isImmobile", boolean.class);
    private static final int HOOK_IS_IN_WALL = Hooks.register("isInWall", boolean.class);
    private static final int HOOK_IS_SENSITIVE_TO_WATER = Hooks.register("isSensitiveToWater", boolean.class);
    private static final int HOOK_IS_SUPPRESSING_SLIDING_DOWN_LADDER = Hooks.register("isSuppressingSlidingDownLadder", boolean.class);
    private static final int HOOK_MAX_UP_STEP = Hooks.register("maxUpStep", float.class);
    private static final int HOOK_ON_CHANGED_BLOCK = Hooks.register("onChangedBlock", void.class, ServerLevel.class, BlockPos.class);
    private static final int HOOK_ON_CLIMBABLE = Hooks.register("onClimbable", boolean.class);
    private static final int HOOK_PUSH_ENTITIES = Hooks.register("pushEntities", void.class);
    private static final int HOOK_REMOVE_FROST = Hooks.register("removeFrost", void.class);
    private static final int HOOK_SET_DISCARD_FRICTION = Hooks.register("setDiscardFriction", void.class, boolean.class);
    private static final int HOOK_SET_JUMPING = Hooks.register("setJumping", void.class, boolean.class);
    private static final int HOOK_SET_SPRINTING = Hooks.register("setSprinting", void.class, boolean.class);
    private static final int HOOK_SHOULD_DISCARD_FRICTION = Hooks.register("shouldDiscardFriction", boolean.class);
    private static final int HOOK_TRY_ADD_FROST = Hooks.register("tryAddFrost", void.class);
    private static final int HOOK_GET_MAX_FALL_DISTANCE = Hooks.register("getMaxFallDistance", int.class);
    private static final int HOOK_JUMP_IN_FLUID = Hooks.register("jumpInFluid", void.class, FluidType.class);
    private static final int HOOK_JUMP_IN_LIQUID = Hooks.register("jumpInLiquid", void.class, TagKey.class);
    private static final int HOOK_SET_SPEED = Hooks.register("setSpeed", void.class, float.class);
    private static final int HOOK_STOP_IN_PLACE = Hooks.register("stopInPlace", void.class);
    private static final int HOOK_CAN_FLUID_EXTINGUISH = Hooks.register("canFluidExtinguish", boolean.class, FluidType.class);
    private static final int HOOK_CAN_HYDRATE_IN_FLUID_TYPE = Hooks.register("canHydrateInFluidType", boolean.class, FluidType.class);
    private static final int HOOK_CAN_START_SWIMMING = Hooks.register("canStartSwimming", boolean.class);
    private static final int HOOK_GET_FLUID_FALL_DISTANCE_MODIFIER = Hooks.register("getFluidFallDistanceModifier", float.class, FluidType.class);
    private static final int HOOK_GET_FLUID_MOTION_SCALE = Hooks.register("getFluidMotionScale", double.class, FluidType.class);
    private static final int HOOK_IS_PUSHED_BY_FLUID_2 = Hooks.register("isPushedByFluid", boolean.class, FluidType.class);
    private static final int HOOK_CAN_DROWN_IN_FLUID_TYPE = Hooks.register("canDrownInFluidType", boolean.class, FluidType.class);
    private static final int HOOK_CAN_SWIM_IN_FLUID_TYPE = Hooks.register("canSwimInFluidType", boolean.class, FluidType.class);
    private static final int HOOK_MOVE_IN_FLUID = Hooks.register("moveInFluid", boolean.class, FluidState.class, Vec3.class, double.class);
    private static final int HOOK_SINK_IN_FLUID = Hooks.register("sinkInFluid", void.class, FluidType.class);

    // AI、生成与交互
    private static final int HOOK_ADJUST_SPAWN_LOCATION = Hooks.register("adjustSpawnLocation", BlockPos.class, ServerLevel.class, BlockPos.class);
    private static final int HOOK_CAN_ADD_PASSENGER = Hooks.register("canAddPassenger", boolean.class, Entity.class);
    private static final int HOOK_CAN_CONTROL_VEHICLE = Hooks.register("canControlVehicle", boolean.class);
    private static final int HOOK_CAN_RIDE = Hooks.register("canRide", boolean.class, Entity.class);
    private static final int HOOK_DISMOUNT_TO = Hooks.register("dismountTo", void.class, double.class, double.class, double.class);
    private static final int HOOK_DISMOUNTS_UNDERWATER = Hooks.register("dismountsUnderwater", boolean.class);
    private static final int HOOK_GET_DISMOUNT_LOCATION_FOR_PASSENGER = Hooks.register("getDismountLocationForPassenger", Vec3.class, LivingEntity.class);
    private static final int HOOK_INTERACT_AT = Hooks.register("interactAt", InteractionResult.class, Player.class, Vec3.class, InteractionHand.class);
    private static final int HOOK_MAY_INTERACT = Hooks.register("mayInteract", boolean.class, Level.class, BlockPos.class);
    private static final int HOOK_ON_PASSENGER_TURNED = Hooks.register("onPassengerTurned", void.class, Entity.class);
    private static final int HOOK_PLAYER_TOUCH = Hooks.register("playerTouch", void.class, Player.class);
    private static final int HOOK_START_RIDING = Hooks.register("startRiding", boolean.class, Entity.class);
    private static final int HOOK_ELASTIC_RANGE_LEASH_BEHAVIOUR = Hooks.register("elasticRangeLeashBehaviour", void.class, Entity.class, float.class);
    private static final int HOOK_MAY_BE_LEASHED = Hooks.register("mayBeLeashed", boolean.class);
    private static final int HOOK_CAN_DISABLE_SHIELD = Hooks.register("canDisableShield", boolean.class);
    private static final int HOOK_GET_MAX_HEAD_ROTATION_RELATIVE_TO_BODY = Hooks.register("getMaxHeadRotationRelativeToBody", float.class);
    private static final int HOOK_LOOK_AT = Hooks.register("lookAt", void.class, EntityAnchorArgument.Anchor.class, Vec3.class);
    private static final int HOOK_SHOULD_RIDER_FACE_FORWARD = Hooks.register("shouldRiderFaceForward", boolean.class, Player.class);
    private static final int HOOK_STOP_RIDING = Hooks.register("stopRiding", void.class);
    private static final int HOOK_TICK_RIDDEN = Hooks.register("tickRidden", void.class, Player.class, Vec3.class);
    private static final int HOOK_ATE = Hooks.register("ate", void.class);
    private static final int HOOK_CAN_BE_LEASHED = Hooks.register("canBeLeashed", boolean.class);
    private static final int HOOK_CAN_FIRE_PROJECTILE_WEAPON = Hooks.register("canFireProjectileWeapon", boolean.class, ProjectileWeaponItem.class);
    private static final int HOOK_CAN_HOLD_ITEM = Hooks.register("canHoldItem", boolean.class, ItemStack.class);
    private static final int HOOK_CAN_REPLACE_CURRENT_ITEM = Hooks.register("canReplaceCurrentItem", boolean.class, ItemStack.class, ItemStack.class);
    private static final int HOOK_CAN_REPLACE_EQUAL_ITEM = Hooks.register("canReplaceEqualItem", boolean.class, ItemStack.class, ItemStack.class);
    private static final int HOOK_CAN_TAKE_ITEM = Hooks.register("canTakeItem", boolean.class, ItemStack.class);
    private static final int HOOK_CHECK_DESPAWN = Hooks.register("checkDespawn", void.class);
    private static final int HOOK_CHECK_SPAWN_OBSTRUCTION = Hooks.register("checkSpawnObstruction", boolean.class, LevelReader.class);
    private static final int HOOK_CLEAR_RESTRICTION = Hooks.register("clearRestriction", void.class);
    private static final int HOOK_CUSTOM_SERVER_AI_STEP = Hooks.register("customServerAiStep", void.class);
    private static final int HOOK_FINALIZE_SPAWN = Hooks.register("finalizeSpawn", SpawnGroupData.class, ServerLevelAccessor.class, DifficultyInstance.class, MobSpawnType.class, SpawnGroupData.class);
    private static final int HOOK_GET_ATTACK_BOUNDING_BOX = Hooks.register("getAttackBoundingBox", AABB.class);
    private static final int HOOK_GET_CONTROLLING_PASSENGER = Hooks.register("getControllingPassenger", LivingEntity.class);
    private static final int HOOK_GET_HEAD_ROT_SPEED = Hooks.register("getHeadRotSpeed", int.class);
    private static final int HOOK_GET_MAX_HEAD_X_ROT = Hooks.register("getMaxHeadXRot", int.class);
    private static final int HOOK_GET_MAX_HEAD_Y_ROT = Hooks.register("getMaxHeadYRot", int.class);
    private static final int HOOK_GET_MAX_SPAWN_CLUSTER_SIZE = Hooks.register("getMaxSpawnClusterSize", int.class);
    private static final int HOOK_GET_PATHFINDING_MALUS = Hooks.register("getPathfindingMalus", float.class, PathType.class);
    private static final int HOOK_GET_PICKUP_REACH = Hooks.register("getPickupReach", Vec3i.class);
    private static final int HOOK_IS_AGGRESSIVE = Hooks.register("isAggressive", boolean.class);
    private static final int HOOK_IS_EFFECTIVE_AI = Hooks.register("isEffectiveAi", boolean.class);
    private static final int HOOK_IS_MAX_GROUP_SIZE_REACHED = Hooks.register("isMaxGroupSizeReached", boolean.class, int.class);
    private static final int HOOK_IS_SUN_BURN_TICK = Hooks.register("isSunBurnTick", boolean.class);
    private static final int HOOK_IS_WITHIN_MELEE_ATTACK_RANGE = Hooks.register("isWithinMeleeAttackRange", boolean.class, LivingEntity.class);
    private static final int HOOK_IS_WITHIN_RESTRICTION = Hooks.register("isWithinRestriction", boolean.class);
    private static final int HOOK_IS_WITHIN_RESTRICTION_2 = Hooks.register("isWithinRestriction", boolean.class, BlockPos.class);
    private static final int HOOK_LEASH_TOO_FAR_BEHAVIOUR = Hooks.register("leashTooFarBehaviour", void.class);
    private static final int HOOK_LOOK_AT_2 = Hooks.register("lookAt", void.class, Entity.class, float.class, float.class);
    private static final int HOOK_ON_OFFSPRING_SPAWNED_FROM_EGG = Hooks.register("onOffspringSpawnedFromEgg", void.class, Player.class, Mob.class);
    private static final int HOOK_ON_PATHFINDING_DONE = Hooks.register("onPathfindingDone", void.class);
    private static final int HOOK_ON_PATHFINDING_START = Hooks.register("onPathfindingStart", void.class);
    private static final int HOOK_POPULATE_DEFAULT_EQUIPMENT_ENCHANTMENTS = Hooks.register("populateDefaultEquipmentEnchantments", void.class, ServerLevelAccessor.class, RandomSource.class, DifficultyInstance.class);
    private static final int HOOK_POPULATE_DEFAULT_EQUIPMENT_SLOTS = Hooks.register("populateDefaultEquipmentSlots", void.class, RandomSource.class, DifficultyInstance.class);
    private static final int HOOK_REQUIRES_CUSTOM_PERSISTENCE = Hooks.register("requiresCustomPersistence", boolean.class);
    private static final int HOOK_RESTRICT_TO = Hooks.register("restrictTo", void.class, BlockPos.class, int.class);
    private static final int HOOK_SET_AGGRESSIVE = Hooks.register("setAggressive", void.class, boolean.class);
    private static final int HOOK_SET_BABY = Hooks.register("setBaby", void.class, boolean.class);
    private static final int HOOK_SET_NO_AI = Hooks.register("setNoAi", void.class, boolean.class);
    private static final int HOOK_SET_PATHFINDING_MALUS = Hooks.register("setPathfindingMalus", void.class, PathType.class, float.class);
    private static final int HOOK_SHOULD_DESPAWN_IN_PEACEFUL = Hooks.register("shouldDespawnInPeaceful", boolean.class);
    private static final int HOOK_SHOULD_PASSENGERS_INHERIT_MALUS = Hooks.register("shouldPassengersInheritMalus", boolean.class);
    private static final int HOOK_START_RIDING_2 = Hooks.register("startRiding", boolean.class, Entity.class, boolean.class);
    private static final int HOOK_TICK_HEAD_TURN = Hooks.register("tickHeadTurn", float.class, float.class, float.class);
    private static final int HOOK_UPDATE_CONTROL_FLAGS = Hooks.register("updateControlFlags", void.class);
    private static final int HOOK_CAN_BE_RIDDEN_UNDER_FLUID_TYPE = Hooks.register("canBeRiddenUnderFluidType", boolean.class, FluidType.class, Entity.class);
    private static final int HOOK_CAN_RIDER_INTERACT = Hooks.register("canRiderInteract", boolean.class);
    private static final int HOOK_SHOULD_RIDER_SIT = Hooks.register("shouldRiderSit", boolean.class);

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

    // 姿势、音效与表现
    private static final int HOOK_CAN_SPAWN_SPRINT_PARTICLE = Hooks.register("canSpawnSprintParticle", boolean.class);
    private static final int HOOK_DAMPENS_VIBRATIONS = Hooks.register("dampensVibrations", boolean.class);
    private static final int HOOK_DISPLAY_FIRE_ANIMATION = Hooks.register("displayFireAnimation", boolean.class);
    private static final int HOOK_DO_WATER_SPLASH_EFFECT = Hooks.register("doWaterSplashEffect", void.class);
    private static final int HOOK_GET_CUSTOM_NAME = Hooks.register("getCustomName", Component.class);
    private static final int HOOK_GET_HAND_HOLDING_ITEM_ANGLE = Hooks.register("getHandHoldingItemAngle", Vec3.class, Item.class);
    private static final int HOOK_GET_LEASH_OFFSET = Hooks.register("getLeashOffset", Vec3.class);
    private static final int HOOK_GET_LEASH_OFFSET_2 = Hooks.register("getLeashOffset", Vec3.class, float.class);
    private static final int HOOK_GET_MOVEMENT_EMISSION = Hooks.register("getMovementEmission", Entity.MovementEmission.class);
    private static final int HOOK_GET_PASSENGER_ATTACHMENT_POINT = Hooks.register("getPassengerAttachmentPoint", Vec3.class, Entity.class, EntityDimensions.class, float.class);
    private static final int HOOK_GET_ROPE_HOLD_POSITION = Hooks.register("getRopeHoldPosition", Vec3.class, float.class);
    private static final int HOOK_GET_SWIM_HIGH_SPEED_SPLASH_SOUND = Hooks.register("getSwimHighSpeedSplashSound", SoundEvent.class);
    private static final int HOOK_GET_SWIM_SOUND = Hooks.register("getSwimSound", SoundEvent.class);
    private static final int HOOK_GET_SWIM_SPLASH_SOUND = Hooks.register("getSwimSplashSound", SoundEvent.class);
    private static final int HOOK_GET_VEHICLE_ATTACHMENT_POINT = Hooks.register("getVehicleAttachmentPoint", Vec3.class, Entity.class);
    private static final int HOOK_IS_INVISIBLE_TO = Hooks.register("isInvisibleTo", boolean.class, Player.class);
    private static final int HOOK_ON_FLAP = Hooks.register("onFlap", void.class);
    private static final int HOOK_PLAY_COMBINATION_STEP_SOUNDS = Hooks.register("playCombinationStepSounds", void.class, BlockState.class, BlockState.class, BlockPos.class, BlockPos.class);
    private static final int HOOK_PLAY_ENTITY_ON_FIRE_EXTINGUISHED_SOUND = Hooks.register("playEntityOnFireExtinguishedSound", void.class);
    private static final int HOOK_PLAY_MUFFLED_STEP_SOUND = Hooks.register("playMuffledStepSound", void.class, BlockState.class, BlockPos.class);
    private static final int HOOK_PLAY_SOUND = Hooks.register("playSound", void.class, SoundEvent.class);
    private static final int HOOK_PLAY_SOUND_2 = Hooks.register("playSound", void.class, SoundEvent.class, float.class, float.class);
    private static final int HOOK_PLAY_STEP_SOUND = Hooks.register("playStepSound", void.class, BlockPos.class, BlockState.class);
    private static final int HOOK_PLAY_SWIM_SOUND = Hooks.register("playSwimSound", void.class, float.class);
    private static final int HOOK_PROCESS_FLAPPING_MOVEMENT = Hooks.register("processFlappingMovement", void.class);
    private static final int HOOK_SET_CUSTOM_NAME = Hooks.register("setCustomName", void.class, Component.class);
    private static final int HOOK_SET_CUSTOM_NAME_VISIBLE = Hooks.register("setCustomNameVisible", void.class, boolean.class);
    private static final int HOOK_SET_INVISIBLE = Hooks.register("setInvisible", void.class, boolean.class);
    private static final int HOOK_SET_POSE = Hooks.register("setPose", void.class, Pose.class);
    private static final int HOOK_SET_SILENT = Hooks.register("setSilent", void.class, boolean.class);
    private static final int HOOK_SHOULD_RENDER = Hooks.register("shouldRender", boolean.class, double.class, double.class, double.class);
    private static final int HOOK_SHOULD_RENDER_AT_SQR_DISTANCE = Hooks.register("shouldRenderAtSqrDistance", boolean.class, double.class);
    private static final int HOOK_SPAWN_SPRINT_PARTICLE = Hooks.register("spawnSprintParticle", void.class);
    private static final int HOOK_WATER_SWIM_SOUND = Hooks.register("waterSwimSound", void.class);
    private static final int HOOK_ANIMATE_HURT = Hooks.register("animateHurt", void.class, float.class);
    private static final int HOOK_CALCULATE_ENTITY_ANIMATION = Hooks.register("calculateEntityAnimation", void.class, boolean.class);
    private static final int HOOK_GET_AGE_SCALE = Hooks.register("getAgeScale", float.class);
    private static final int HOOK_GET_BOUNDING_BOX_FOR_CULLING = Hooks.register("getBoundingBoxForCulling", AABB.class);
    private static final int HOOK_GET_CURRENT_SWING_DURATION = Hooks.register("getCurrentSwingDuration", int.class);
    private static final int HOOK_GET_DEATH_SOUND = Hooks.register("getDeathSound", SoundEvent.class);
    private static final int HOOK_GET_DEFAULT_DIMENSIONS = Hooks.register("getDefaultDimensions", EntityDimensions.class, Pose.class);
    private static final int HOOK_GET_DRINKING_SOUND = Hooks.register("getDrinkingSound", SoundEvent.class, ItemStack.class);
    private static final int HOOK_GET_EATING_SOUND = Hooks.register("getEatingSound", SoundEvent.class, ItemStack.class);
    private static final int HOOK_GET_FALL_SOUNDS = Hooks.register("getFallSounds", LivingEntity.Fallsounds.class);
    private static final int HOOK_GET_HURT_SOUND = Hooks.register("getHurtSound", SoundEvent.class, DamageSource.class);
    private static final int HOOK_GET_LOCAL_BOUNDS_FOR_POSE = Hooks.register("getLocalBoundsForPose", AABB.class, Pose.class);
    private static final int HOOK_GET_SCALE = Hooks.register("getScale", float.class);
    private static final int HOOK_GET_SOUND_VOLUME = Hooks.register("getSoundVolume", float.class);
    private static final int HOOK_GET_VOICE_PITCH = Hooks.register("getVoicePitch", float.class);
    private static final int HOOK_IS_CURRENTLY_GLOWING = Hooks.register("isCurrentlyGlowing", boolean.class);
    private static final int HOOK_IS_VISUALLY_SWIMMING = Hooks.register("isVisuallySwimming", boolean.class);
    private static final int HOOK_MAKE_SOUND = Hooks.register("makeSound", void.class, SoundEvent.class);
    private static final int HOOK_PLAY_BLOCK_FALL_SOUND = Hooks.register("playBlockFallSound", void.class);
    private static final int HOOK_SHOULD_SHOW_NAME = Hooks.register("shouldShowName", boolean.class);
    private static final int HOOK_START_SLEEPING = Hooks.register("startSleeping", void.class, BlockPos.class);
    private static final int HOOK_STOP_SLEEPING = Hooks.register("stopSleeping", void.class);
    private static final int HOOK_UPDATE_EFFECT_VISIBILITY = Hooks.register("updateEffectVisibility", void.class);
    private static final int HOOK_UPDATE_INVISIBILITY_STATUS = Hooks.register("updateInvisibilityStatus", void.class);
    private static final int HOOK_UPDATE_SWING_TIME = Hooks.register("updateSwingTime", void.class);
    private static final int HOOK_UPDATE_WALK_ANIMATION = Hooks.register("updateWalkAnimation", void.class, float.class);
    private static final int HOOK_WOULD_NOT_SUFFOCATE_AT_TARGET_POSE = Hooks.register("wouldNotSuffocateAtTargetPose", boolean.class, Pose.class);
    private static final int HOOK_GET_AMBIENT_SOUND = Hooks.register("getAmbientSound", SoundEvent.class);
    private static final int HOOK_GET_AMBIENT_SOUND_INTERVAL = Hooks.register("getAmbientSoundInterval", int.class);
    private static final int HOOK_GET_MAIN_ARM = Hooks.register("getMainArm", HumanoidArm.class);
    private static final int HOOK_PLAY_AMBIENT_SOUND = Hooks.register("playAmbientSound", void.class);
    private static final int HOOK_PLAY_ATTACK_SOUND = Hooks.register("playAttackSound", void.class);
    private static final int HOOK_PLAY_HURT_SOUND = Hooks.register("playHurtSound", void.class, DamageSource.class);
    private static final int HOOK_SET_LEFT_HANDED = Hooks.register("setLeftHanded", void.class, boolean.class);
    private static final int HOOK_SPAWN_ANIM = Hooks.register("spawnAnim", void.class);
    private static final int HOOK_GET_SOUND_FROM_FLUID_TYPE = Hooks.register("getSoundFromFluidType", SoundEvent.class, FluidType.class, SoundAction.class);
    private static final int HOOK_HAS_CUSTOM_OUTLINE_RENDERING = Hooks.register("hasCustomOutlineRendering", boolean.class, Player.class);

    protected NpcVanillaHooks(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
    }

    abstract boolean hooked(int id);

    public final boolean customEquipmentCheck() { return hooked(HOOK_EQUIPMENT_HAS_CHANGED); }
    public final boolean customMeleeReach() {
        return hooked(HOOK_GET_ATTACK_BOUNDING_BOX) || hooked(HOOK_IS_WITHIN_MELEE_ATTACK_RANGE);
    }

    abstract <R> R hook(int id, Object[] args, java.util.function.Function<Object[], Object> orig);

    @Override
    public boolean canHaveALeashAttachedToIt() {
        if (!hooked(HOOK_CAN_HAVE_A_LEASH_ATTACHED_TO_IT)) {
            return super.canHaveALeashAttachedToIt();
        }
        return this.<Boolean>hook(HOOK_CAN_HAVE_A_LEASH_ATTACHED_TO_IT, new Object[0], values -> super.canHaveALeashAttachedToIt());
    }

    @Override
    public boolean canChangeDimensions(Level from, Level to) {
        if (!hooked(HOOK_CAN_CHANGE_DIMENSIONS)) {
            return super.canChangeDimensions(from, to);
        }
        return this.<Boolean>hook(HOOK_CAN_CHANGE_DIMENSIONS, new Object[]{from, to}, values -> super.canChangeDimensions((Level) values[0], (Level) values[1]));
    }

    @Override
    public boolean canUsePortal(boolean allowPassengers) {
        if (!hooked(HOOK_CAN_USE_PORTAL)) {
            return super.canUsePortal(allowPassengers);
        }
        return this.<Boolean>hook(HOOK_CAN_USE_PORTAL, new Object[]{allowPassengers}, values -> super.canUsePortal((Boolean) values[0]));
    }

    @Override
    public int getTicksRequiredToFreeze() {
        if (!hooked(HOOK_GET_TICKS_REQUIRED_TO_FREEZE)) {
            return super.getTicksRequiredToFreeze();
        }
        return this.<Integer>hook(HOOK_GET_TICKS_REQUIRED_TO_FREEZE, new Object[0], values -> super.getTicksRequiredToFreeze());
    }


    // 移动与环境

    @Override
    public void absMoveTo(double amount, double amount2, double amount3) {
        if (!hooked(HOOK_ABS_MOVE_TO)) {
            super.absMoveTo(amount, amount2, amount3);
            return;
        }
        hook(HOOK_ABS_MOVE_TO, new Object[]{amount, amount2, amount3}, args -> {
            super.absMoveTo((Double) args[0], (Double) args[1], (Double) args[2]);
            return null;
        });
    }

    @Override
    public void absMoveTo(double amount, double amount2, double amount3, float amount4, float amount5) {
        if (!hooked(HOOK_ABS_MOVE_TO_2)) {
            super.absMoveTo(amount, amount2, amount3, amount4, amount5);
            return;
        }
        hook(HOOK_ABS_MOVE_TO_2, new Object[]{amount, amount2, amount3, amount4, amount5}, args -> {
            super.absMoveTo((Double) args[0], (Double) args[1], (Double) args[2], (Float) args[3], (Float) args[4]);
            return null;
        });
    }

    @Override
    public void absRotateTo(float amount, float amount2) {
        if (!hooked(HOOK_ABS_ROTATE_TO)) {
            super.absRotateTo(amount, amount2);
            return;
        }
        hook(HOOK_ABS_ROTATE_TO, new Object[]{amount, amount2}, args -> {
            super.absRotateTo((Float) args[0], (Float) args[1]);
            return null;
        });
    }

    @Override
    public void addDeltaMovement(Vec3 vector) {
        if (!hooked(HOOK_ADD_DELTA_MOVEMENT)) {
            super.addDeltaMovement(vector);
            return;
        }
        hook(HOOK_ADD_DELTA_MOVEMENT, new Object[]{vector}, args -> {
            super.addDeltaMovement((Vec3) args[0]);
            return null;
        });
    }

    @Override
    protected void applyGravity() {
        if (!hooked(HOOK_APPLY_GRAVITY)) {
            super.applyGravity();
            return;
        }
        hook(HOOK_APPLY_GRAVITY, new Object[0], args -> {
            super.applyGravity();
            return null;
        });
    }

    @Override
    public boolean canSprint() {
        if (!hooked(HOOK_CAN_SPRINT)) {
            return super.canSprint();
        }
        return this.<Boolean>hook(HOOK_CAN_SPRINT, new Object[0], args -> super.canSprint());
    }

    @Override
    protected void checkInsideBlocks() {
        if (!hooked(HOOK_CHECK_INSIDE_BLOCKS)) {
            super.checkInsideBlocks();
            return;
        }
        hook(HOOK_CHECK_INSIDE_BLOCKS, new Object[0], args -> {
            super.checkInsideBlocks();
            return null;
        });
    }

    @Override
    public void checkSlowFallDistance() {
        if (!hooked(HOOK_CHECK_SLOW_FALL_DISTANCE)) {
            super.checkSlowFallDistance();
            return;
        }
        hook(HOOK_CHECK_SLOW_FALL_DISTANCE, new Object[0], args -> {
            super.checkSlowFallDistance();
            return null;
        });
    }

    @Override
    protected void checkSupportingBlock(boolean enabled, Vec3 vector) {
        if (!hooked(HOOK_CHECK_SUPPORTING_BLOCK)) {
            super.checkSupportingBlock(enabled, vector);
            return;
        }
        hook(HOOK_CHECK_SUPPORTING_BLOCK, new Object[]{enabled, vector}, args -> {
            super.checkSupportingBlock((Boolean) args[0], (Vec3) args[1]);
            return null;
        });
    }

    @Override
    public void clearFire() {
        if (!hooked(HOOK_CLEAR_FIRE)) {
            super.clearFire();
            return;
        }
        hook(HOOK_CLEAR_FIRE, new Object[0], args -> {
            super.clearFire();
            return null;
        });
    }

    @Override
    public void extinguishFire() {
        if (!hooked(HOOK_EXTINGUISH_FIRE)) {
            super.extinguishFire();
            return;
        }
        hook(HOOK_EXTINGUISH_FIRE, new Object[0], args -> {
            super.extinguishFire();
            return null;
        });
    }

    @Override
    public boolean fireImmune() {
        if (!hooked(HOOK_FIRE_IMMUNE)) {
            return super.fireImmune();
        }
        return this.<Boolean>hook(HOOK_FIRE_IMMUNE, new Object[0], args -> super.fireImmune());
    }

    @Override
    protected float getBlockJumpFactor() {
        if (!hooked(HOOK_GET_BLOCK_JUMP_FACTOR)) {
            return super.getBlockJumpFactor();
        }
        return this.<Float>hook(HOOK_GET_BLOCK_JUMP_FACTOR, new Object[0], args -> super.getBlockJumpFactor());
    }

    @Override
    public boolean isFreezing() {
        if (!hooked(HOOK_IS_FREEZING)) {
            return super.isFreezing();
        }
        return this.<Boolean>hook(HOOK_IS_FREEZING, new Object[0], args -> super.isFreezing());
    }

    @Override
    protected boolean isHorizontalCollisionMinor(Vec3 vector) {
        if (!hooked(HOOK_IS_HORIZONTAL_COLLISION_MINOR)) {
            return super.isHorizontalCollisionMinor(vector);
        }
        return this.<Boolean>hook(HOOK_IS_HORIZONTAL_COLLISION_MINOR, new Object[]{vector}, args -> super.isHorizontalCollisionMinor((Vec3) args[0]));
    }

    @Override
    public boolean isNoGravity() {
        if (!hooked(HOOK_IS_NO_GRAVITY)) {
            return super.isNoGravity();
        }
        return this.<Boolean>hook(HOOK_IS_NO_GRAVITY, new Object[0], args -> super.isNoGravity());
    }

    @Override
    public boolean isPushedByFluid() {
        if (!hooked(HOOK_IS_PUSHED_BY_FLUID)) {
            return super.isPushedByFluid();
        }
        return this.<Boolean>hook(HOOK_IS_PUSHED_BY_FLUID, new Object[0], args -> super.isPushedByFluid());
    }

    @Override
    public boolean isSteppingCarefully() {
        if (!hooked(HOOK_IS_STEPPING_CAREFULLY)) {
            return super.isSteppingCarefully();
        }
        return this.<Boolean>hook(HOOK_IS_STEPPING_CAREFULLY, new Object[0], args -> super.isSteppingCarefully());
    }

    @Override
    public boolean isSuppressingBounce() {
        if (!hooked(HOOK_IS_SUPPRESSING_BOUNCE)) {
            return super.isSuppressingBounce();
        }
        return this.<Boolean>hook(HOOK_IS_SUPPRESSING_BOUNCE, new Object[0], args -> super.isSuppressingBounce());
    }

    @Override
    public void lavaHurt() {
        if (!hooked(HOOK_LAVA_HURT)) {
            super.lavaHurt();
            return;
        }
        hook(HOOK_LAVA_HURT, new Object[0], args -> {
            super.lavaHurt();
            return null;
        });
    }

    @Override
    protected Vec3 limitPistonMovement(Vec3 vector) {
        if (!hooked(HOOK_LIMIT_PISTON_MOVEMENT)) {
            return super.limitPistonMovement(vector);
        }
        return this.<Vec3>hook(HOOK_LIMIT_PISTON_MOVEMENT, new Object[]{vector}, args -> super.limitPistonMovement((Vec3) args[0]));
    }

    @Override
    public void makeStuckInBlock(BlockState state, Vec3 vector) {
        if (!hooked(HOOK_MAKE_STUCK_IN_BLOCK)) {
            super.makeStuckInBlock(state, vector);
            return;
        }
        hook(HOOK_MAKE_STUCK_IN_BLOCK, new Object[]{state, vector}, args -> {
            super.makeStuckInBlock((BlockState) args[0], (Vec3) args[1]);
            return null;
        });
    }

    @Override
    protected Vec3 maybeBackOffFromEdge(Vec3 vector, MoverType moverType) {
        if (!hooked(HOOK_MAYBE_BACK_OFF_FROM_EDGE)) {
            return super.maybeBackOffFromEdge(vector, moverType);
        }
        return this.<Vec3>hook(HOOK_MAYBE_BACK_OFF_FROM_EDGE, new Object[]{vector, moverType}, args -> super.maybeBackOffFromEdge((Vec3) args[0], (MoverType) args[1]));
    }

    @Override
    public void moveRelative(float amount, Vec3 vector) {
        if (!hooked(HOOK_MOVE_RELATIVE)) {
            super.moveRelative(amount, vector);
            return;
        }
        hook(HOOK_MOVE_RELATIVE, new Object[]{amount, vector}, args -> {
            super.moveRelative((Float) args[0], (Vec3) args[1]);
            return null;
        });
    }

    @Override
    public void moveTo(double amount, double amount2, double amount3) {
        if (!hooked(HOOK_MOVE_TO)) {
            super.moveTo(amount, amount2, amount3);
            return;
        }
        hook(HOOK_MOVE_TO, new Object[]{amount, amount2, amount3}, args -> {
            super.moveTo((Double) args[0], (Double) args[1], (Double) args[2]);
            return null;
        });
    }

    @Override
    public void moveTo(double amount, double amount2, double amount3, float amount4, float amount5) {
        if (!hooked(HOOK_MOVE_TO_2)) {
            super.moveTo(amount, amount2, amount3, amount4, amount5);
            return;
        }
        hook(HOOK_MOVE_TO_2, new Object[]{amount, amount2, amount3, amount4, amount5}, args -> {
            super.moveTo((Double) args[0], (Double) args[1], (Double) args[2], (Float) args[3], (Float) args[4]);
            return null;
        });
    }

    @Override
    public void moveTo(BlockPos pos, float amount, float amount2) {
        if (!hooked(HOOK_MOVE_TO_3)) {
            super.moveTo(pos, amount, amount2);
            return;
        }
        hook(HOOK_MOVE_TO_3, new Object[]{pos, amount, amount2}, args -> {
            super.moveTo((BlockPos) args[0], (Float) args[1], (Float) args[2]);
            return null;
        });
    }

    @Override
    public void moveTo(Vec3 vector) {
        if (!hooked(HOOK_MOVE_TO_4)) {
            super.moveTo(vector);
            return;
        }
        hook(HOOK_MOVE_TO_4, new Object[]{vector}, args -> {
            super.moveTo((Vec3) args[0]);
            return null;
        });
    }

    @Override
    public void moveTo(Vec3 vector, float amount, float amount2) {
        if (!hooked(HOOK_MOVE_TO_5)) {
            super.moveTo(vector, amount, amount2);
            return;
        }
        hook(HOOK_MOVE_TO_5, new Object[]{vector, amount, amount2}, args -> {
            super.moveTo((Vec3) args[0], (Float) args[1], (Float) args[2]);
            return null;
        });
    }

    @Override
    protected void moveTowardsClosestSpace(double amount, double amount2, double amount3) {
        if (!hooked(HOOK_MOVE_TOWARDS_CLOSEST_SPACE)) {
            super.moveTowardsClosestSpace(amount, amount2, amount3);
            return;
        }
        hook(HOOK_MOVE_TOWARDS_CLOSEST_SPACE, new Object[]{amount, amount2, amount3}, args -> {
            super.moveTowardsClosestSpace((Double) args[0], (Double) args[1], (Double) args[2]);
            return null;
        });
    }

    @Override
    public void onAboveBubbleCol(boolean enabled) {
        if (!hooked(HOOK_ON_ABOVE_BUBBLE_COL)) {
            super.onAboveBubbleCol(enabled);
            return;
        }
        hook(HOOK_ON_ABOVE_BUBBLE_COL, new Object[]{enabled}, args -> {
            super.onAboveBubbleCol((Boolean) args[0]);
            return null;
        });
    }

    @Override
    protected void onInsideBlock(BlockState state) {
        if (!hooked(HOOK_ON_INSIDE_BLOCK)) {
            super.onInsideBlock(state);
            return;
        }
        hook(HOOK_ON_INSIDE_BLOCK, new Object[]{state}, args -> {
            super.onInsideBlock((BlockState) args[0]);
            return null;
        });
    }

    @Override
    public void onInsideBubbleColumn(boolean enabled) {
        if (!hooked(HOOK_ON_INSIDE_BUBBLE_COLUMN)) {
            super.onInsideBubbleColumn(enabled);
            return;
        }
        hook(HOOK_ON_INSIDE_BUBBLE_COLUMN, new Object[]{enabled}, args -> {
            super.onInsideBubbleColumn((Boolean) args[0]);
            return null;
        });
    }

    @Override
    public void resetFallDistance() {
        if (!hooked(HOOK_RESET_FALL_DISTANCE)) {
            super.resetFallDistance();
            return;
        }
        hook(HOOK_RESET_FALL_DISTANCE, new Object[0], args -> {
            super.resetFallDistance();
            return null;
        });
    }

    @Override
    public void setDeltaMovement(double amount, double amount2, double amount3) {
        if (!hooked(HOOK_SET_DELTA_MOVEMENT)) {
            super.setDeltaMovement(amount, amount2, amount3);
            return;
        }
        hook(HOOK_SET_DELTA_MOVEMENT, new Object[]{amount, amount2, amount3}, args -> {
            super.setDeltaMovement((Double) args[0], (Double) args[1], (Double) args[2]);
            return null;
        });
    }

    @Override
    public void setDeltaMovement(Vec3 vector) {
        if (!hooked(HOOK_SET_DELTA_MOVEMENT_2)) {
            super.setDeltaMovement(vector);
            return;
        }
        hook(HOOK_SET_DELTA_MOVEMENT_2, new Object[]{vector}, args -> {
            super.setDeltaMovement((Vec3) args[0]);
            return null;
        });
    }

    @Override
    public void setIsInPowderSnow(boolean enabled) {
        if (!hooked(HOOK_SET_IS_IN_POWDER_SNOW)) {
            super.setIsInPowderSnow(enabled);
            return;
        }
        hook(HOOK_SET_IS_IN_POWDER_SNOW, new Object[]{enabled}, args -> {
            super.setIsInPowderSnow((Boolean) args[0]);
            return null;
        });
    }

    @Override
    public void setNoGravity(boolean enabled) {
        if (!hooked(HOOK_SET_NO_GRAVITY)) {
            super.setNoGravity(enabled);
            return;
        }
        hook(HOOK_SET_NO_GRAVITY, new Object[]{enabled}, args -> {
            super.setNoGravity((Boolean) args[0]);
            return null;
        });
    }

    @Override
    public void setSwimming(boolean enabled) {
        if (!hooked(HOOK_SET_SWIMMING)) {
            super.setSwimming(enabled);
            return;
        }
        hook(HOOK_SET_SWIMMING, new Object[]{enabled}, args -> {
            super.setSwimming((Boolean) args[0]);
            return null;
        });
    }

    @Override
    public boolean touchingUnloadedChunk() {
        if (!hooked(HOOK_TOUCHING_UNLOADED_CHUNK)) {
            return super.touchingUnloadedChunk();
        }
        return this.<Boolean>hook(HOOK_TOUCHING_UNLOADED_CHUNK, new Object[0], args -> super.touchingUnloadedChunk());
    }

    @SuppressWarnings("unchecked")
    @Override
    public boolean updateFluidHeightAndDoFluidPushing(TagKey<Fluid> tagKey, double amount) {
        if (!hooked(HOOK_UPDATE_FLUID_HEIGHT_AND_DO_FLUID_PUSHING)) {
            return super.updateFluidHeightAndDoFluidPushing(tagKey, amount);
        }
        return this.<Boolean>hook(HOOK_UPDATE_FLUID_HEIGHT_AND_DO_FLUID_PUSHING, new Object[]{tagKey, amount}, args -> super.updateFluidHeightAndDoFluidPushing((TagKey<Fluid>) args[0], (Double) args[1]));
    }

    @Override
    public void updateFluidHeightAndDoFluidPushing() {
        if (!hooked(HOOK_UPDATE_FLUID_HEIGHT_AND_DO_FLUID_PUSHING_2)) {
            super.updateFluidHeightAndDoFluidPushing();
            return;
        }
        hook(HOOK_UPDATE_FLUID_HEIGHT_AND_DO_FLUID_PUSHING_2, new Object[0], args -> {
            super.updateFluidHeightAndDoFluidPushing();
            return null;
        });
    }

    @Override
    protected boolean updateInWaterStateAndDoFluidPushing() {
        if (!hooked(HOOK_UPDATE_IN_WATER_STATE_AND_DO_FLUID_PUSHING)) {
            return super.updateInWaterStateAndDoFluidPushing();
        }
        return this.<Boolean>hook(HOOK_UPDATE_IN_WATER_STATE_AND_DO_FLUID_PUSHING, new Object[0], args -> super.updateInWaterStateAndDoFluidPushing());
    }

    @Override
    public void updateSwimming() {
        if (!hooked(HOOK_UPDATE_SWIMMING)) {
            super.updateSwimming();
            return;
        }
        hook(HOOK_UPDATE_SWIMMING, new Object[0], args -> {
            super.updateSwimming();
            return null;
        });
    }

    @Override
    protected void doPush(Entity entity) {
        pushedThisRound++;
        if (!hooked(HOOK_DO_PUSH)) {
            super.doPush(entity);
            return;
        }
        hook(HOOK_DO_PUSH, new Object[]{entity}, args -> {
            super.doPush((Entity) args[0]);
            return null;
        });
    }

    @Override
    protected float getBlockSpeedFactor() {
        if (!hooked(HOOK_GET_BLOCK_SPEED_FACTOR)) {
            return super.getBlockSpeedFactor();
        }
        return this.<Float>hook(HOOK_GET_BLOCK_SPEED_FACTOR, new Object[0], args -> super.getBlockSpeedFactor());
    }

    @Override
    protected double getDefaultGravity() {
        if (!hooked(HOOK_GET_DEFAULT_GRAVITY)) {
            return super.getDefaultGravity();
        }
        return this.<Double>hook(HOOK_GET_DEFAULT_GRAVITY, new Object[0], args -> super.getDefaultGravity());
    }

    @Override
    public Vec3 getFluidFallingAdjustedMovement(double amount, boolean enabled, Vec3 vector) {
        if (!hooked(HOOK_GET_FLUID_FALLING_ADJUSTED_MOVEMENT)) {
            return super.getFluidFallingAdjustedMovement(amount, enabled, vector);
        }
        return this.<Vec3>hook(HOOK_GET_FLUID_FALLING_ADJUSTED_MOVEMENT, new Object[]{amount, enabled, vector}, args -> super.getFluidFallingAdjustedMovement((Double) args[0], (Boolean) args[1], (Vec3) args[2]));
    }

    @Override
    protected float getFlyingSpeed() {
        if (!hooked(HOOK_GET_FLYING_SPEED)) {
            return super.getFlyingSpeed();
        }
        return this.<Float>hook(HOOK_GET_FLYING_SPEED, new Object[0], args -> super.getFlyingSpeed());
    }

    @Override
    public float getJumpBoostPower() {
        if (!hooked(HOOK_GET_JUMP_BOOST_POWER)) {
            return super.getJumpBoostPower();
        }
        return this.<Float>hook(HOOK_GET_JUMP_BOOST_POWER, new Object[0], args -> super.getJumpBoostPower());
    }

    @Override
    protected float getJumpPower() {
        if (!hooked(HOOK_GET_JUMP_POWER)) {
            return super.getJumpPower();
        }
        return this.<Float>hook(HOOK_GET_JUMP_POWER, new Object[0], args -> super.getJumpPower());
    }

    @Override
    protected float getJumpPower(float amount) {
        if (!hooked(HOOK_GET_JUMP_POWER_2)) {
            return super.getJumpPower(amount);
        }
        return this.<Float>hook(HOOK_GET_JUMP_POWER_2, new Object[]{amount}, args -> super.getJumpPower((Float) args[0]));
    }

    @Override
    protected float getWaterSlowDown() {
        if (!hooked(HOOK_GET_WATER_SLOW_DOWN)) {
            return super.getWaterSlowDown();
        }
        return this.<Float>hook(HOOK_GET_WATER_SLOW_DOWN, new Object[0], args -> super.getWaterSlowDown());
    }

    @Override
    protected void goDownInWater() {
        if (!hooked(HOOK_GO_DOWN_IN_WATER)) {
            super.goDownInWater();
            return;
        }
        hook(HOOK_GO_DOWN_IN_WATER, new Object[0], args -> {
            super.goDownInWater();
            return null;
        });
    }

    @Override
    public Vec3 handleRelativeFrictionAndCalculateMovement(Vec3 vector, float amount) {
        if (!hooked(HOOK_HANDLE_RELATIVE_FRICTION_AND_CALCULATE_MOVEMENT)) {
            return super.handleRelativeFrictionAndCalculateMovement(vector, amount);
        }
        return this.<Vec3>hook(HOOK_HANDLE_RELATIVE_FRICTION_AND_CALCULATE_MOVEMENT, new Object[]{vector, amount}, args -> super.handleRelativeFrictionAndCalculateMovement((Vec3) args[0], (Float) args[1]));
    }

    @Override
    public boolean hasLandedInLiquid() {
        if (!hooked(HOOK_HAS_LANDED_IN_LIQUID)) {
            return super.hasLandedInLiquid();
        }
        return this.<Boolean>hook(HOOK_HAS_LANDED_IN_LIQUID, new Object[0], args -> super.hasLandedInLiquid());
    }

    @Override
    protected boolean isAffectedByFluids() {
        if (!hooked(HOOK_IS_AFFECTED_BY_FLUIDS)) {
            return super.isAffectedByFluids();
        }
        return this.<Boolean>hook(HOOK_IS_AFFECTED_BY_FLUIDS, new Object[0], args -> super.isAffectedByFluids());
    }

    @Override
    protected boolean isImmobile() {
        if (!hooked(HOOK_IS_IMMOBILE)) {
            return super.isImmobile();
        }
        return this.<Boolean>hook(HOOK_IS_IMMOBILE, new Object[0], args -> super.isImmobile());
    }

    @Override
    public boolean isInWall() {
        if (!hooked(HOOK_IS_IN_WALL)) {
            return super.isInWall();
        }
        return this.<Boolean>hook(HOOK_IS_IN_WALL, new Object[0], args -> super.isInWall());
    }

    @Override
    public boolean isSensitiveToWater() {
        if (!hooked(HOOK_IS_SENSITIVE_TO_WATER)) {
            return super.isSensitiveToWater();
        }
        return this.<Boolean>hook(HOOK_IS_SENSITIVE_TO_WATER, new Object[0], args -> super.isSensitiveToWater());
    }

    @Override
    public boolean isSuppressingSlidingDownLadder() {
        if (!hooked(HOOK_IS_SUPPRESSING_SLIDING_DOWN_LADDER)) {
            return super.isSuppressingSlidingDownLadder();
        }
        return this.<Boolean>hook(HOOK_IS_SUPPRESSING_SLIDING_DOWN_LADDER, new Object[0], args -> super.isSuppressingSlidingDownLadder());
    }

    @Override
    public float maxUpStep() {
        var job = com.gaodynasty.gdynworld.internal.npc.ai.path.PathJob.forThread((GdynNpc) (Object) this);
        if (job != null) {
            return job.maxUpStep();   // 后台寻路：用下单时拍的
        }
        if (!hooked(HOOK_MAX_UP_STEP)) {
            return super.maxUpStep();
        }
        return this.<Float>hook(HOOK_MAX_UP_STEP, new Object[0], args -> super.maxUpStep());
    }

    @Override
    protected void onChangedBlock(ServerLevel level, BlockPos pos) {
        if (!hooked(HOOK_ON_CHANGED_BLOCK)) {
            super.onChangedBlock(level, pos);
            return;
        }
        hook(HOOK_ON_CHANGED_BLOCK, new Object[]{level, pos}, args -> {
            super.onChangedBlock((ServerLevel) args[0], (BlockPos) args[1]);
            return null;
        });
    }

    @Override
    public boolean onClimbable() {
        if (!hooked(HOOK_ON_CLIMBABLE)) {
            if (this instanceof GdynNpc npc && getClass() == GdynNpc.class && !level().isClientSide
                    && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.reactiveOptimization()
                    && net.neoforged.neoforge.common.NeoForgeConfig.SERVER.fullBoundingBoxLadders.get()
                    && com.gaodynasty.gdynworld.internal.physics.movement.FlatGround.onlyAir(npc, getBoundingBox())
                    && !net.minecraft.world.level.block.Blocks.AIR.defaultBlockState().is(net.minecraft.tags.BlockTags.CLIMBABLE)
                    && !net.minecraft.world.level.block.Blocks.CAVE_AIR.defaultBlockState().is(net.minecraft.tags.BlockTags.CLIMBABLE)
                    && !net.minecraft.world.level.block.Blocks.VOID_AIR.defaultBlockState().is(net.minecraft.tags.BlockTags.CLIMBABLE)) return false;
            return super.onClimbable();
        }
        return this.<Boolean>hook(HOOK_ON_CLIMBABLE, new Object[0], args -> super.onClimbable());
    }

    @Override
    protected void pushEntities() {
        if (batchPush()) {
            return;   // NPC 之间的推挤在 NpcPush 里每刻批量算；和别的实体之间由对方的原版推挤处理
        }
        if (!pushDue()) {
            return;   // 这一刻不推（降频）；脚本钩子跟着原逻辑一起降频
        }
        if (!hooked(HOOK_PUSH_ENTITIES)) {
            pushRound();
            return;
        }
        hook(HOOK_PUSH_ENTITIES, new Object[0], args -> {
            pushRound();
            return null;
        });
    }

    // ---- 推挤降频（原版每刻按碰撞箱查一次周围实体再互相推，人一多、离玩家远时没必要每刻做） ----

    /** 上一轮碰着几个（判断挤不挤）。 */
    private int lastPushed, pushedThisRound;
    /** 离玩家多远的档位，每秒重算。 */
    private com.gaodynasty.gdynworld.api.script.Lod pushLod = com.gaodynasty.gdynworld.api.script.Lod.OFF;

    /** 在维度的 NPC 列表（{@link NpcPush}）里的位置。 */
    int pushSlot = -1;
    long pushSeen = Long.MIN_VALUE;
    net.minecraft.world.phys.AABB pushBox;
    boolean pushIsolated;

    /** 推挤相关的脚本钩子有没有挂（挂了就照原版每个实体自己推，让钩子按原来的方式生效）。 */
    boolean customPushQuery() {
        return hooked(HOOK_ON_CLIMBABLE);
    }

    boolean pushHooked() {
        return hooked(HOOK_PUSH_ENTITIES) || hooked(HOOK_DO_PUSH);
    }

    /** 进不进批量推挤（服务端）。 */
    public boolean batchPush() {
        return !level().isClientSide && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.pushBatch() && isAlive() && !noPhysics
                && !isPassenger() && !isVehicle() && getTeam() == null && !canBeCollidedWith() && !pushHooked();
    }

    /** 批量推挤算出来这一轮碰着几个。 */
    void pushedCount(int n) {
        lastPushed = n;
    }

    private void pushRound() {
        pushedThisRound = 0;
        super.pushEntities();
        lastPushed = pushedThisRound;
    }

    /**
     * 这一刻推不推：只在服务端降频，刚性的（别的实体会被它挡住、能站上去，走的是移动碰撞不是推挤）不降。
     * 近处每刻；中距离每 2 刻、远处每 4 刻；碰着的实体多（挤成一团）时再翻倍，最多每 8 刻。按实体 ID 错开，不会同一刻一起推。
     * 降频后每一轮推的力度不变，所以远处、人堆里散开得慢一点（看不见或者本来就挤），近处一个人走路照常。
     */
    boolean pushDue() {
        if (level().isClientSide || canBeCollidedWith() || !com.gaodynasty.gdynworld.internal.config.GdynServerConfig.pushLod()) {
            return true;
        }
        if ((tickCount + getId()) % 20 == 0 && level() instanceof net.minecraft.server.level.ServerLevel sl) {
            pushLod = com.gaodynasty.gdynworld.api.script.Lod.at(sl, position());
        }
        int every = switch (pushLod) {
            case OFF -> 1;
            case MEDIUM -> 2;
            case HIGH -> 4;
        };
        int crowd = com.gaodynasty.gdynworld.internal.config.GdynServerConfig.pushCrowd();
        if (lastPushed >= crowd * 2) {
            every *= 4;
        } else if (lastPushed >= crowd) {
            every *= 2;
        }
        return (tickCount + getId()) % Math.min(8, every) == 0;
    }

    @Override
    protected void removeFrost() {
        if (!hooked(HOOK_REMOVE_FROST)) {
            super.removeFrost();
            return;
        }
        hook(HOOK_REMOVE_FROST, new Object[0], args -> {
            super.removeFrost();
            return null;
        });
    }

    @Override
    public void setDiscardFriction(boolean enabled) {
        if (!hooked(HOOK_SET_DISCARD_FRICTION)) {
            super.setDiscardFriction(enabled);
            return;
        }
        hook(HOOK_SET_DISCARD_FRICTION, new Object[]{enabled}, args -> {
            super.setDiscardFriction((Boolean) args[0]);
            return null;
        });
    }

    @Override
    public void setJumping(boolean enabled) {
        if (!hooked(HOOK_SET_JUMPING)) {
            super.setJumping(enabled);
            return;
        }
        hook(HOOK_SET_JUMPING, new Object[]{enabled}, args -> {
            super.setJumping((Boolean) args[0]);
            return null;
        });
    }

    @Override
    public void setSprinting(boolean enabled) {
        if (!hooked(HOOK_SET_SPRINTING)) {
            super.setSprinting(enabled);
            return;
        }
        hook(HOOK_SET_SPRINTING, new Object[]{enabled}, args -> {
            super.setSprinting((Boolean) args[0]);
            return null;
        });
    }

    @Override
    public boolean shouldDiscardFriction() {
        if (!hooked(HOOK_SHOULD_DISCARD_FRICTION)) {
            return super.shouldDiscardFriction();
        }
        return this.<Boolean>hook(HOOK_SHOULD_DISCARD_FRICTION, new Object[0], args -> super.shouldDiscardFriction());
    }

    @Override
    protected void tryAddFrost() {
        if (!hooked(HOOK_TRY_ADD_FROST)) {
            super.tryAddFrost();
            return;
        }
        hook(HOOK_TRY_ADD_FROST, new Object[0], args -> {
            super.tryAddFrost();
            return null;
        });
    }

    @Override
    public int getMaxFallDistance() {
        var job = com.gaodynasty.gdynworld.internal.npc.ai.path.PathJob.forThread((GdynNpc) (Object) this);
        if (job != null) {
            return job.maxFall();
        }
        if (!hooked(HOOK_GET_MAX_FALL_DISTANCE)) {
            return super.getMaxFallDistance();
        }
        return this.<Integer>hook(HOOK_GET_MAX_FALL_DISTANCE, new Object[0], args -> super.getMaxFallDistance());
    }

    @Override
    public void jumpInFluid(FluidType fluidType) {
        if (!hooked(HOOK_JUMP_IN_FLUID)) {
            super.jumpInFluid(fluidType);
            return;
        }
        hook(HOOK_JUMP_IN_FLUID, new Object[]{fluidType}, args -> {
            super.jumpInFluid((FluidType) args[0]);
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    @Override
    protected void jumpInLiquid(TagKey<Fluid> tagKey) {
        if (!hooked(HOOK_JUMP_IN_LIQUID)) {
            super.jumpInLiquid(tagKey);
            return;
        }
        hook(HOOK_JUMP_IN_LIQUID, new Object[]{tagKey}, args -> {
            super.jumpInLiquid((TagKey<Fluid>) args[0]);
            return null;
        });
    }

    @Override
    public void setSpeed(float amount) {
        if (!hooked(HOOK_SET_SPEED)) {
            super.setSpeed(amount);
            return;
        }
        hook(HOOK_SET_SPEED, new Object[]{amount}, args -> {
            super.setSpeed((Float) args[0]);
            return null;
        });
    }

    @Override
    public void stopInPlace() {
        if (!hooked(HOOK_STOP_IN_PLACE)) {
            super.stopInPlace();
            return;
        }
        hook(HOOK_STOP_IN_PLACE, new Object[0], args -> {
            super.stopInPlace();
            return null;
        });
    }

    @Override
    public boolean canFluidExtinguish(FluidType fluidType) {
        if (!hooked(HOOK_CAN_FLUID_EXTINGUISH)) {
            return super.canFluidExtinguish(fluidType);
        }
        return this.<Boolean>hook(HOOK_CAN_FLUID_EXTINGUISH, new Object[]{fluidType}, args -> super.canFluidExtinguish((FluidType) args[0]));
    }

    @Override
    public boolean canHydrateInFluidType(FluidType fluidType) {
        if (!hooked(HOOK_CAN_HYDRATE_IN_FLUID_TYPE)) {
            return super.canHydrateInFluidType(fluidType);
        }
        return this.<Boolean>hook(HOOK_CAN_HYDRATE_IN_FLUID_TYPE, new Object[]{fluidType}, args -> super.canHydrateInFluidType((FluidType) args[0]));
    }

    @Override
    public boolean canStartSwimming() {
        if (!hooked(HOOK_CAN_START_SWIMMING)) {
            return super.canStartSwimming();
        }
        return this.<Boolean>hook(HOOK_CAN_START_SWIMMING, new Object[0], args -> super.canStartSwimming());
    }

    @Override
    public float getFluidFallDistanceModifier(FluidType fluidType) {
        if (!hooked(HOOK_GET_FLUID_FALL_DISTANCE_MODIFIER)) {
            return super.getFluidFallDistanceModifier(fluidType);
        }
        return this.<Float>hook(HOOK_GET_FLUID_FALL_DISTANCE_MODIFIER, new Object[]{fluidType}, args -> super.getFluidFallDistanceModifier((FluidType) args[0]));
    }

    @Override
    public double getFluidMotionScale(FluidType fluidType) {
        if (!hooked(HOOK_GET_FLUID_MOTION_SCALE)) {
            return super.getFluidMotionScale(fluidType);
        }
        return this.<Double>hook(HOOK_GET_FLUID_MOTION_SCALE, new Object[]{fluidType}, args -> super.getFluidMotionScale((FluidType) args[0]));
    }

    @Override
    public boolean isPushedByFluid(FluidType fluidType) {
        if (!hooked(HOOK_IS_PUSHED_BY_FLUID_2)) {
            return super.isPushedByFluid(fluidType);
        }
        return this.<Boolean>hook(HOOK_IS_PUSHED_BY_FLUID_2, new Object[]{fluidType}, args -> super.isPushedByFluid((FluidType) args[0]));
    }

    @Override
    public boolean canDrownInFluidType(FluidType fluidType) {
        if (!hooked(HOOK_CAN_DROWN_IN_FLUID_TYPE)) {
            return super.canDrownInFluidType(fluidType);
        }
        return this.<Boolean>hook(HOOK_CAN_DROWN_IN_FLUID_TYPE, new Object[]{fluidType}, args -> super.canDrownInFluidType((FluidType) args[0]));
    }

    @Override
    public boolean canSwimInFluidType(FluidType fluidType) {
        if (!hooked(HOOK_CAN_SWIM_IN_FLUID_TYPE)) {
            return super.canSwimInFluidType(fluidType);
        }
        return this.<Boolean>hook(HOOK_CAN_SWIM_IN_FLUID_TYPE, new Object[]{fluidType}, args -> super.canSwimInFluidType((FluidType) args[0]));
    }

    @Override
    public boolean moveInFluid(FluidState fluidState, Vec3 vector, double amount) {
        if (!hooked(HOOK_MOVE_IN_FLUID)) {
            return super.moveInFluid(fluidState, vector, amount);
        }
        return this.<Boolean>hook(HOOK_MOVE_IN_FLUID, new Object[]{fluidState, vector, amount}, args -> super.moveInFluid((FluidState) args[0], (Vec3) args[1], (Double) args[2]));
    }

    @Override
    public void sinkInFluid(FluidType fluidType) {
        if (!hooked(HOOK_SINK_IN_FLUID)) {
            super.sinkInFluid(fluidType);
            return;
        }
        hook(HOOK_SINK_IN_FLUID, new Object[]{fluidType}, args -> {
            super.sinkInFluid((FluidType) args[0]);
            return null;
        });
    }

    // AI、生成与交互

    @Override
    public BlockPos adjustSpawnLocation(ServerLevel level, BlockPos pos) {
        if (!hooked(HOOK_ADJUST_SPAWN_LOCATION)) {
            return super.adjustSpawnLocation(level, pos);
        }
        return this.<BlockPos>hook(HOOK_ADJUST_SPAWN_LOCATION, new Object[]{level, pos}, args -> super.adjustSpawnLocation((ServerLevel) args[0], (BlockPos) args[1]));
    }

    @Override
    protected boolean canAddPassenger(Entity entity) {
        if (!hooked(HOOK_CAN_ADD_PASSENGER)) {
            return super.canAddPassenger(entity);
        }
        return this.<Boolean>hook(HOOK_CAN_ADD_PASSENGER, new Object[]{entity}, args -> super.canAddPassenger((Entity) args[0]));
    }

    @Override
    public boolean canControlVehicle() {
        if (!hooked(HOOK_CAN_CONTROL_VEHICLE)) {
            return super.canControlVehicle();
        }
        return this.<Boolean>hook(HOOK_CAN_CONTROL_VEHICLE, new Object[0], args -> super.canControlVehicle());
    }

    @Override
    protected boolean canRide(Entity entity) {
        if (!hooked(HOOK_CAN_RIDE)) {
            return super.canRide(entity);
        }
        return this.<Boolean>hook(HOOK_CAN_RIDE, new Object[]{entity}, args -> super.canRide((Entity) args[0]));
    }

    @Override
    public void dismountTo(double amount, double amount2, double amount3) {
        if (!hooked(HOOK_DISMOUNT_TO)) {
            super.dismountTo(amount, amount2, amount3);
            return;
        }
        hook(HOOK_DISMOUNT_TO, new Object[]{amount, amount2, amount3}, args -> {
            super.dismountTo((Double) args[0], (Double) args[1], (Double) args[2]);
            return null;
        });
    }

    @Override
    public boolean dismountsUnderwater() {
        if (!hooked(HOOK_DISMOUNTS_UNDERWATER)) {
            return super.dismountsUnderwater();
        }
        return this.<Boolean>hook(HOOK_DISMOUNTS_UNDERWATER, new Object[0], args -> super.dismountsUnderwater());
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity target) {
        if (!hooked(HOOK_GET_DISMOUNT_LOCATION_FOR_PASSENGER)) {
            return super.getDismountLocationForPassenger(target);
        }
        return this.<Vec3>hook(HOOK_GET_DISMOUNT_LOCATION_FOR_PASSENGER, new Object[]{target}, args -> super.getDismountLocationForPassenger((LivingEntity) args[0]));
    }

    @Override
    public InteractionResult interactAt(Player player, Vec3 vector, InteractionHand hand) {
        if (!hooked(HOOK_INTERACT_AT)) {
            return super.interactAt(player, vector, hand);
        }
        return this.<InteractionResult>hook(HOOK_INTERACT_AT, new Object[]{player, vector, hand}, args -> super.interactAt((Player) args[0], (Vec3) args[1], (InteractionHand) args[2]));
    }

    @Override
    public boolean mayInteract(Level level, BlockPos pos) {
        if (!hooked(HOOK_MAY_INTERACT)) {
            return super.mayInteract(level, pos);
        }
        return this.<Boolean>hook(HOOK_MAY_INTERACT, new Object[]{level, pos}, args -> super.mayInteract((Level) args[0], (BlockPos) args[1]));
    }

    @Override
    public void onPassengerTurned(Entity entity) {
        if (!hooked(HOOK_ON_PASSENGER_TURNED)) {
            super.onPassengerTurned(entity);
            return;
        }
        hook(HOOK_ON_PASSENGER_TURNED, new Object[]{entity}, args -> {
            super.onPassengerTurned((Entity) args[0]);
            return null;
        });
    }

    @Override
    public void playerTouch(Player player) {
        if (!hooked(HOOK_PLAYER_TOUCH)) {
            super.playerTouch(player);
            return;
        }
        hook(HOOK_PLAYER_TOUCH, new Object[]{player}, args -> {
            super.playerTouch((Player) args[0]);
            return null;
        });
    }

    @Override
    public boolean startRiding(Entity entity) {
        if (!hooked(HOOK_START_RIDING)) {
            return super.startRiding(entity);
        }
        return this.<Boolean>hook(HOOK_START_RIDING, new Object[]{entity}, args -> super.startRiding((Entity) args[0]));
    }

    @Override
    public void elasticRangeLeashBehaviour(Entity entity, float amount) {
        if (!hooked(HOOK_ELASTIC_RANGE_LEASH_BEHAVIOUR)) {
            super.elasticRangeLeashBehaviour(entity, amount);
            return;
        }
        hook(HOOK_ELASTIC_RANGE_LEASH_BEHAVIOUR, new Object[]{entity, amount}, args -> {
            super.elasticRangeLeashBehaviour((Entity) args[0], (Float) args[1]);
            return null;
        });
    }

    @Override
    public boolean mayBeLeashed() {
        if (!hooked(HOOK_MAY_BE_LEASHED)) {
            return super.mayBeLeashed();
        }
        return this.<Boolean>hook(HOOK_MAY_BE_LEASHED, new Object[0], args -> super.mayBeLeashed());
    }

    @Override
    public boolean canDisableShield() {
        if (!hooked(HOOK_CAN_DISABLE_SHIELD)) {
            return super.canDisableShield();
        }
        return this.<Boolean>hook(HOOK_CAN_DISABLE_SHIELD, new Object[0], args -> super.canDisableShield());
    }

    @Override
    protected float getMaxHeadRotationRelativeToBody() {
        if (!hooked(HOOK_GET_MAX_HEAD_ROTATION_RELATIVE_TO_BODY)) {
            return super.getMaxHeadRotationRelativeToBody();
        }
        return this.<Float>hook(HOOK_GET_MAX_HEAD_ROTATION_RELATIVE_TO_BODY, new Object[0], args -> super.getMaxHeadRotationRelativeToBody());
    }

    @Override
    public void lookAt(EntityAnchorArgument.Anchor anchor, Vec3 vector) {
        if (!hooked(HOOK_LOOK_AT)) {
            super.lookAt(anchor, vector);
            return;
        }
        hook(HOOK_LOOK_AT, new Object[]{anchor, vector}, args -> {
            super.lookAt((EntityAnchorArgument.Anchor) args[0], (Vec3) args[1]);
            return null;
        });
    }

    @Override
    public boolean shouldRiderFaceForward(Player player) {
        if (!hooked(HOOK_SHOULD_RIDER_FACE_FORWARD)) {
            return super.shouldRiderFaceForward(player);
        }
        return this.<Boolean>hook(HOOK_SHOULD_RIDER_FACE_FORWARD, new Object[]{player}, args -> super.shouldRiderFaceForward((Player) args[0]));
    }

    @Override
    public void stopRiding() {
        if (!hooked(HOOK_STOP_RIDING)) {
            super.stopRiding();
            return;
        }
        hook(HOOK_STOP_RIDING, new Object[0], args -> {
            super.stopRiding();
            return null;
        });
    }

    @Override
    protected void tickRidden(Player player, Vec3 vector) {
        if (!hooked(HOOK_TICK_RIDDEN)) {
            super.tickRidden(player, vector);
            return;
        }
        hook(HOOK_TICK_RIDDEN, new Object[]{player, vector}, args -> {
            super.tickRidden((Player) args[0], (Vec3) args[1]);
            return null;
        });
    }

    @Override
    public void ate() {
        if (!hooked(HOOK_ATE)) {
            super.ate();
            return;
        }
        hook(HOOK_ATE, new Object[0], args -> {
            super.ate();
            return null;
        });
    }

    @Override
    public boolean canBeLeashed() {
        if (!hooked(HOOK_CAN_BE_LEASHED)) {
            return super.canBeLeashed();
        }
        return this.<Boolean>hook(HOOK_CAN_BE_LEASHED, new Object[0], args -> super.canBeLeashed());
    }

    @Override
    public boolean canFireProjectileWeapon(ProjectileWeaponItem projectileWeaponItem) {
        if (!hooked(HOOK_CAN_FIRE_PROJECTILE_WEAPON)) {
            return super.canFireProjectileWeapon(projectileWeaponItem);
        }
        return this.<Boolean>hook(HOOK_CAN_FIRE_PROJECTILE_WEAPON, new Object[]{projectileWeaponItem}, args -> super.canFireProjectileWeapon((ProjectileWeaponItem) args[0]));
    }

    @Override
    public boolean canHoldItem(ItemStack stack) {
        if (!hooked(HOOK_CAN_HOLD_ITEM)) {
            return super.canHoldItem(stack);
        }
        return this.<Boolean>hook(HOOK_CAN_HOLD_ITEM, new Object[]{stack}, args -> super.canHoldItem((ItemStack) args[0]));
    }

    @Override
    protected boolean canReplaceCurrentItem(ItemStack stack, ItemStack stack2) {
        if (!hooked(HOOK_CAN_REPLACE_CURRENT_ITEM)) {
            return super.canReplaceCurrentItem(stack, stack2);
        }
        return this.<Boolean>hook(HOOK_CAN_REPLACE_CURRENT_ITEM, new Object[]{stack, stack2}, args -> super.canReplaceCurrentItem((ItemStack) args[0], (ItemStack) args[1]));
    }

    @Override
    public boolean canReplaceEqualItem(ItemStack stack, ItemStack stack2) {
        if (!hooked(HOOK_CAN_REPLACE_EQUAL_ITEM)) {
            return super.canReplaceEqualItem(stack, stack2);
        }
        return this.<Boolean>hook(HOOK_CAN_REPLACE_EQUAL_ITEM, new Object[]{stack, stack2}, args -> super.canReplaceEqualItem((ItemStack) args[0], (ItemStack) args[1]));
    }

    @Override
    public boolean canTakeItem(ItemStack stack) {
        if (!hooked(HOOK_CAN_TAKE_ITEM)) {
            return super.canTakeItem(stack);
        }
        return this.<Boolean>hook(HOOK_CAN_TAKE_ITEM, new Object[]{stack}, args -> super.canTakeItem((ItemStack) args[0]));
    }

    @Override
    public void checkDespawn() {
        if (!hooked(HOOK_CHECK_DESPAWN)) {
            // Preserve peaceful removal, script overrides and late bus registrations.
            if (getClass() == GdynNpc.class && !level().isClientSide
                    && level().getDifficulty() != net.minecraft.world.Difficulty.PEACEFUL
                    && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.fastNpcDespawn()
                    && !com.gaodynasty.gdynworld.internal.concurrent.FastEvents.DESPAWN.hasListeners()
                    && isPersistenceRequired()) {
                noActionTime = 0;
                return;
            }
            super.checkDespawn();
            return;
        }
        hook(HOOK_CHECK_DESPAWN, new Object[0], args -> {
            super.checkDespawn();
            return null;
        });
    }

    @Override
    public boolean checkSpawnObstruction(LevelReader levelReader) {
        if (!hooked(HOOK_CHECK_SPAWN_OBSTRUCTION)) {
            return super.checkSpawnObstruction(levelReader);
        }
        return this.<Boolean>hook(HOOK_CHECK_SPAWN_OBSTRUCTION, new Object[]{levelReader}, args -> super.checkSpawnObstruction((LevelReader) args[0]));
    }

    @Override
    public void clearRestriction() {
        if (!hooked(HOOK_CLEAR_RESTRICTION)) {
            super.clearRestriction();
            return;
        }
        hook(HOOK_CLEAR_RESTRICTION, new Object[0], args -> {
            super.clearRestriction();
            return null;
        });
    }

    @Override
    protected void customServerAiStep() {
        if (!hooked(HOOK_CUSTOM_SERVER_AI_STEP)) {
            super.customServerAiStep();
            return;
        }
        hook(HOOK_CUSTOM_SERVER_AI_STEP, new Object[0], args -> {
            super.customServerAiStep();
            return null;
        });
    }

    @Override
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor serverLevelAccessor, DifficultyInstance difficultyInstance, MobSpawnType spawnType, SpawnGroupData spawnGroupData) {
        if (!hooked(HOOK_FINALIZE_SPAWN)) {
            return super.finalizeSpawn(serverLevelAccessor, difficultyInstance, spawnType, spawnGroupData);
        }
        return this.<SpawnGroupData>hook(HOOK_FINALIZE_SPAWN, new Object[]{serverLevelAccessor, difficultyInstance, spawnType, spawnGroupData}, args -> super.finalizeSpawn((ServerLevelAccessor) args[0], (DifficultyInstance) args[1], (MobSpawnType) args[2], (SpawnGroupData) args[3]));
    }

    @Override
    protected AABB getAttackBoundingBox() {
        if (!hooked(HOOK_GET_ATTACK_BOUNDING_BOX)) {
            return super.getAttackBoundingBox();
        }
        return this.<AABB>hook(HOOK_GET_ATTACK_BOUNDING_BOX, new Object[0], args -> super.getAttackBoundingBox());
    }

    @Override
    public LivingEntity getControllingPassenger() {
        if (!hooked(HOOK_GET_CONTROLLING_PASSENGER)) {
            return super.getControllingPassenger();
        }
        return this.<LivingEntity>hook(HOOK_GET_CONTROLLING_PASSENGER, new Object[0], args -> super.getControllingPassenger());
    }

    @Override
    public int getHeadRotSpeed() {
        if (!hooked(HOOK_GET_HEAD_ROT_SPEED)) {
            return super.getHeadRotSpeed();
        }
        return this.<Integer>hook(HOOK_GET_HEAD_ROT_SPEED, new Object[0], args -> super.getHeadRotSpeed());
    }

    @Override
    public int getMaxHeadXRot() {
        if (!hooked(HOOK_GET_MAX_HEAD_X_ROT)) {
            return super.getMaxHeadXRot();
        }
        return this.<Integer>hook(HOOK_GET_MAX_HEAD_X_ROT, new Object[0], args -> super.getMaxHeadXRot());
    }

    @Override
    public int getMaxHeadYRot() {
        if (!hooked(HOOK_GET_MAX_HEAD_Y_ROT)) {
            return super.getMaxHeadYRot();
        }
        return this.<Integer>hook(HOOK_GET_MAX_HEAD_Y_ROT, new Object[0], args -> super.getMaxHeadYRot());
    }

    @Override
    public int getMaxSpawnClusterSize() {
        if (!hooked(HOOK_GET_MAX_SPAWN_CLUSTER_SIZE)) {
            return super.getMaxSpawnClusterSize();
        }
        return this.<Integer>hook(HOOK_GET_MAX_SPAWN_CLUSTER_SIZE, new Object[0], args -> super.getMaxSpawnClusterSize());
    }

    @Override
    public float getPathfindingMalus(PathType pathType) {
        var job = com.gaodynasty.gdynworld.internal.npc.ai.path.PathJob.forThread((GdynNpc) (Object) this);
        if (job != null) {
            return job.malus(pathType);
        }
        if (!hooked(HOOK_GET_PATHFINDING_MALUS)) {
            return super.getPathfindingMalus(pathType);
        }
        return this.<Float>hook(HOOK_GET_PATHFINDING_MALUS, new Object[]{pathType}, args -> super.getPathfindingMalus((PathType) args[0]));
    }

    @Override
    protected Vec3i getPickupReach() {
        if (!hooked(HOOK_GET_PICKUP_REACH)) {
            return super.getPickupReach();
        }
        return this.<Vec3i>hook(HOOK_GET_PICKUP_REACH, new Object[0], args -> super.getPickupReach());
    }

    @Override
    public boolean isAggressive() {
        if (!hooked(HOOK_IS_AGGRESSIVE)) {
            return super.isAggressive();
        }
        return this.<Boolean>hook(HOOK_IS_AGGRESSIVE, new Object[0], args -> super.isAggressive());
    }

    @Override
    public boolean isEffectiveAi() {
        if (!hooked(HOOK_IS_EFFECTIVE_AI)) {
            return super.isEffectiveAi();
        }
        return this.<Boolean>hook(HOOK_IS_EFFECTIVE_AI, new Object[0], args -> super.isEffectiveAi());
    }

    @Override
    public boolean isMaxGroupSizeReached(int count) {
        if (!hooked(HOOK_IS_MAX_GROUP_SIZE_REACHED)) {
            return super.isMaxGroupSizeReached(count);
        }
        return this.<Boolean>hook(HOOK_IS_MAX_GROUP_SIZE_REACHED, new Object[]{count}, args -> super.isMaxGroupSizeReached((Integer) args[0]));
    }

    @Override
    protected boolean isSunBurnTick() {
        if (!hooked(HOOK_IS_SUN_BURN_TICK)) {
            return super.isSunBurnTick();
        }
        return this.<Boolean>hook(HOOK_IS_SUN_BURN_TICK, new Object[0], args -> super.isSunBurnTick());
    }

    @Override
    public boolean isWithinMeleeAttackRange(LivingEntity target) {
        if (!hooked(HOOK_IS_WITHIN_MELEE_ATTACK_RANGE)) {
            return super.isWithinMeleeAttackRange(target);
        }
        return this.<Boolean>hook(HOOK_IS_WITHIN_MELEE_ATTACK_RANGE, new Object[]{target}, args -> super.isWithinMeleeAttackRange((LivingEntity) args[0]));
    }

    @Override
    public boolean isWithinRestriction() {
        if (!hooked(HOOK_IS_WITHIN_RESTRICTION)) {
            return super.isWithinRestriction();
        }
        return this.<Boolean>hook(HOOK_IS_WITHIN_RESTRICTION, new Object[0], args -> super.isWithinRestriction());
    }

    @Override
    public boolean isWithinRestriction(BlockPos pos) {
        if (!hooked(HOOK_IS_WITHIN_RESTRICTION_2)) {
            return super.isWithinRestriction(pos);
        }
        return this.<Boolean>hook(HOOK_IS_WITHIN_RESTRICTION_2, new Object[]{pos}, args -> super.isWithinRestriction((BlockPos) args[0]));
    }

    @Override
    public void leashTooFarBehaviour() {
        if (!hooked(HOOK_LEASH_TOO_FAR_BEHAVIOUR)) {
            super.leashTooFarBehaviour();
            return;
        }
        hook(HOOK_LEASH_TOO_FAR_BEHAVIOUR, new Object[0], args -> {
            super.leashTooFarBehaviour();
            return null;
        });
    }

    @Override
    public void lookAt(Entity entity, float amount, float amount2) {
        if (!hooked(HOOK_LOOK_AT_2)) {
            super.lookAt(entity, amount, amount2);
            return;
        }
        hook(HOOK_LOOK_AT_2, new Object[]{entity, amount, amount2}, args -> {
            super.lookAt((Entity) args[0], (Float) args[1], (Float) args[2]);
            return null;
        });
    }

    @Override
    protected void onOffspringSpawnedFromEgg(Player player, Mob mob) {
        if (!hooked(HOOK_ON_OFFSPRING_SPAWNED_FROM_EGG)) {
            super.onOffspringSpawnedFromEgg(player, mob);
            return;
        }
        hook(HOOK_ON_OFFSPRING_SPAWNED_FROM_EGG, new Object[]{player, mob}, args -> {
            super.onOffspringSpawnedFromEgg((Player) args[0], (Mob) args[1]);
            return null;
        });
    }

    @Override
    public void onPathfindingDone() {
        if (!hooked(HOOK_ON_PATHFINDING_DONE)) {
            super.onPathfindingDone();
            return;
        }
        hook(HOOK_ON_PATHFINDING_DONE, new Object[0], args -> {
            super.onPathfindingDone();
            return null;
        });
    }

    @Override
    public void onPathfindingStart() {
        if (!hooked(HOOK_ON_PATHFINDING_START)) {
            super.onPathfindingStart();
            return;
        }
        hook(HOOK_ON_PATHFINDING_START, new Object[0], args -> {
            super.onPathfindingStart();
            return null;
        });
    }

    @Override
    protected void populateDefaultEquipmentEnchantments(ServerLevelAccessor serverLevelAccessor, RandomSource randomSource, DifficultyInstance difficultyInstance) {
        if (!hooked(HOOK_POPULATE_DEFAULT_EQUIPMENT_ENCHANTMENTS)) {
            super.populateDefaultEquipmentEnchantments(serverLevelAccessor, randomSource, difficultyInstance);
            return;
        }
        hook(HOOK_POPULATE_DEFAULT_EQUIPMENT_ENCHANTMENTS, new Object[]{serverLevelAccessor, randomSource, difficultyInstance}, args -> {
            super.populateDefaultEquipmentEnchantments((ServerLevelAccessor) args[0], (RandomSource) args[1], (DifficultyInstance) args[2]);
            return null;
        });
    }

    @Override
    protected void populateDefaultEquipmentSlots(RandomSource randomSource, DifficultyInstance difficultyInstance) {
        if (!hooked(HOOK_POPULATE_DEFAULT_EQUIPMENT_SLOTS)) {
            super.populateDefaultEquipmentSlots(randomSource, difficultyInstance);
            return;
        }
        hook(HOOK_POPULATE_DEFAULT_EQUIPMENT_SLOTS, new Object[]{randomSource, difficultyInstance}, args -> {
            super.populateDefaultEquipmentSlots((RandomSource) args[0], (DifficultyInstance) args[1]);
            return null;
        });
    }

    @Override
    public boolean requiresCustomPersistence() {
        if (!hooked(HOOK_REQUIRES_CUSTOM_PERSISTENCE)) {
            return super.requiresCustomPersistence();
        }
        return this.<Boolean>hook(HOOK_REQUIRES_CUSTOM_PERSISTENCE, new Object[0], args -> super.requiresCustomPersistence());
    }

    @Override
    public void restrictTo(BlockPos pos, int count) {
        if (!hooked(HOOK_RESTRICT_TO)) {
            super.restrictTo(pos, count);
            return;
        }
        hook(HOOK_RESTRICT_TO, new Object[]{pos, count}, args -> {
            super.restrictTo((BlockPos) args[0], (Integer) args[1]);
            return null;
        });
    }

    @Override
    public void setAggressive(boolean enabled) {
        if (!hooked(HOOK_SET_AGGRESSIVE)) {
            super.setAggressive(enabled);
            return;
        }
        hook(HOOK_SET_AGGRESSIVE, new Object[]{enabled}, args -> {
            super.setAggressive((Boolean) args[0]);
            return null;
        });
    }

    @Override
    public void setBaby(boolean enabled) {
        if (!hooked(HOOK_SET_BABY)) {
            super.setBaby(enabled);
            return;
        }
        hook(HOOK_SET_BABY, new Object[]{enabled}, args -> {
            super.setBaby((Boolean) args[0]);
            return null;
        });
    }

    @Override
    public void setNoAi(boolean enabled) {
        if (!hooked(HOOK_SET_NO_AI)) {
            super.setNoAi(enabled);
            return;
        }
        hook(HOOK_SET_NO_AI, new Object[]{enabled}, args -> {
            super.setNoAi((Boolean) args[0]);
            return null;
        });
    }

    @Override
    public void setPathfindingMalus(PathType pathType, float amount) {
        if (!hooked(HOOK_SET_PATHFINDING_MALUS)) {
            super.setPathfindingMalus(pathType, amount);
            return;
        }
        hook(HOOK_SET_PATHFINDING_MALUS, new Object[]{pathType, amount}, args -> {
            super.setPathfindingMalus((PathType) args[0], (Float) args[1]);
            return null;
        });
    }

    @Override
    protected boolean shouldDespawnInPeaceful() {
        if (!hooked(HOOK_SHOULD_DESPAWN_IN_PEACEFUL)) {
            return super.shouldDespawnInPeaceful();
        }
        return this.<Boolean>hook(HOOK_SHOULD_DESPAWN_IN_PEACEFUL, new Object[0], args -> super.shouldDespawnInPeaceful());
    }

    @Override
    protected boolean shouldPassengersInheritMalus() {
        if (!hooked(HOOK_SHOULD_PASSENGERS_INHERIT_MALUS)) {
            return super.shouldPassengersInheritMalus();
        }
        return this.<Boolean>hook(HOOK_SHOULD_PASSENGERS_INHERIT_MALUS, new Object[0], args -> super.shouldPassengersInheritMalus());
    }

    @Override
    public boolean startRiding(Entity entity, boolean enabled) {
        if (!hooked(HOOK_START_RIDING_2)) {
            return super.startRiding(entity, enabled);
        }
        return this.<Boolean>hook(HOOK_START_RIDING_2, new Object[]{entity, enabled}, args -> super.startRiding((Entity) args[0], (Boolean) args[1]));
    }

    @Override
    protected float tickHeadTurn(float amount, float amount2) {
        if (!hooked(HOOK_TICK_HEAD_TURN)) {
            return super.tickHeadTurn(amount, amount2);
        }
        return this.<Float>hook(HOOK_TICK_HEAD_TURN, new Object[]{amount, amount2}, args -> super.tickHeadTurn((Float) args[0], (Float) args[1]));
    }

    @Override
    protected void updateControlFlags() {
        if (!hooked(HOOK_UPDATE_CONTROL_FLAGS)) {
            super.updateControlFlags();
            return;
        }
        hook(HOOK_UPDATE_CONTROL_FLAGS, new Object[0], args -> {
            super.updateControlFlags();
            return null;
        });
    }

    @Override
    public boolean canBeRiddenUnderFluidType(FluidType fluidType, Entity entity) {
        if (!hooked(HOOK_CAN_BE_RIDDEN_UNDER_FLUID_TYPE)) {
            return super.canBeRiddenUnderFluidType(fluidType, entity);
        }
        return this.<Boolean>hook(HOOK_CAN_BE_RIDDEN_UNDER_FLUID_TYPE, new Object[]{fluidType, entity}, args -> super.canBeRiddenUnderFluidType((FluidType) args[0], (Entity) args[1]));
    }

    @Override
    public boolean canRiderInteract() {
        if (!hooked(HOOK_CAN_RIDER_INTERACT)) {
            return super.canRiderInteract();
        }
        return this.<Boolean>hook(HOOK_CAN_RIDER_INTERACT, new Object[0], args -> super.canRiderInteract());
    }

    @Override
    public boolean shouldRiderSit() {
        if (!hooked(HOOK_SHOULD_RIDER_SIT)) {
            return super.shouldRiderSit();
        }
        return this.<Boolean>hook(HOOK_SHOULD_RIDER_SIT, new Object[0], args -> super.shouldRiderSit());
    }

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

    // 姿势、音效与表现

    @Override
    public boolean canSpawnSprintParticle() {
        if (!hooked(HOOK_CAN_SPAWN_SPRINT_PARTICLE)) {
            return super.canSpawnSprintParticle();
        }
        return this.<Boolean>hook(HOOK_CAN_SPAWN_SPRINT_PARTICLE, new Object[0], args -> super.canSpawnSprintParticle());
    }

    @Override
    public boolean dampensVibrations() {
        if (!hooked(HOOK_DAMPENS_VIBRATIONS)) {
            return super.dampensVibrations();
        }
        return this.<Boolean>hook(HOOK_DAMPENS_VIBRATIONS, new Object[0], args -> super.dampensVibrations());
    }

    @Override
    public boolean displayFireAnimation() {
        if (!hooked(HOOK_DISPLAY_FIRE_ANIMATION)) {
            return super.displayFireAnimation();
        }
        return this.<Boolean>hook(HOOK_DISPLAY_FIRE_ANIMATION, new Object[0], args -> super.displayFireAnimation());
    }

    @Override
    protected void doWaterSplashEffect() {
        if (!hooked(HOOK_DO_WATER_SPLASH_EFFECT)) {
            super.doWaterSplashEffect();
            return;
        }
        hook(HOOK_DO_WATER_SPLASH_EFFECT, new Object[0], args -> {
            super.doWaterSplashEffect();
            return null;
        });
    }

    @Override
    public Component getCustomName() {
        if (!hooked(HOOK_GET_CUSTOM_NAME)) {
            return super.getCustomName();
        }
        return this.<Component>hook(HOOK_GET_CUSTOM_NAME, new Object[0], args -> super.getCustomName());
    }

    @Override
    public Vec3 getHandHoldingItemAngle(Item item) {
        if (!hooked(HOOK_GET_HAND_HOLDING_ITEM_ANGLE)) {
            return super.getHandHoldingItemAngle(item);
        }
        return this.<Vec3>hook(HOOK_GET_HAND_HOLDING_ITEM_ANGLE, new Object[]{item}, args -> super.getHandHoldingItemAngle((Item) args[0]));
    }

    @Override
    protected Vec3 getLeashOffset() {
        if (!hooked(HOOK_GET_LEASH_OFFSET)) {
            return super.getLeashOffset();
        }
        return this.<Vec3>hook(HOOK_GET_LEASH_OFFSET, new Object[0], args -> super.getLeashOffset());
    }

    @Override
    public Vec3 getLeashOffset(float amount) {
        if (!hooked(HOOK_GET_LEASH_OFFSET_2)) {
            return super.getLeashOffset(amount);
        }
        return this.<Vec3>hook(HOOK_GET_LEASH_OFFSET_2, new Object[]{amount}, args -> super.getLeashOffset((Float) args[0]));
    }

    @Override
    protected Entity.MovementEmission getMovementEmission() {
        if (!hooked(HOOK_GET_MOVEMENT_EMISSION)) {
            return super.getMovementEmission();
        }
        return this.<Entity.MovementEmission>hook(HOOK_GET_MOVEMENT_EMISSION, new Object[0], args -> super.getMovementEmission());
    }

    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity entity, EntityDimensions entityDimensions, float amount) {
        if (!hooked(HOOK_GET_PASSENGER_ATTACHMENT_POINT)) {
            return super.getPassengerAttachmentPoint(entity, entityDimensions, amount);
        }
        return this.<Vec3>hook(HOOK_GET_PASSENGER_ATTACHMENT_POINT, new Object[]{entity, entityDimensions, amount}, args -> super.getPassengerAttachmentPoint((Entity) args[0], (EntityDimensions) args[1], (Float) args[2]));
    }

    @Override
    public Vec3 getRopeHoldPosition(float amount) {
        if (!hooked(HOOK_GET_ROPE_HOLD_POSITION)) {
            return super.getRopeHoldPosition(amount);
        }
        return this.<Vec3>hook(HOOK_GET_ROPE_HOLD_POSITION, new Object[]{amount}, args -> super.getRopeHoldPosition((Float) args[0]));
    }

    @Override
    protected SoundEvent getSwimHighSpeedSplashSound() {
        if (!hooked(HOOK_GET_SWIM_HIGH_SPEED_SPLASH_SOUND)) {
            return super.getSwimHighSpeedSplashSound();
        }
        return this.<SoundEvent>hook(HOOK_GET_SWIM_HIGH_SPEED_SPLASH_SOUND, new Object[0], args -> super.getSwimHighSpeedSplashSound());
    }

    @Override
    protected SoundEvent getSwimSound() {
        if (!hooked(HOOK_GET_SWIM_SOUND)) {
            return super.getSwimSound();
        }
        return this.<SoundEvent>hook(HOOK_GET_SWIM_SOUND, new Object[0], args -> super.getSwimSound());
    }

    @Override
    protected SoundEvent getSwimSplashSound() {
        if (!hooked(HOOK_GET_SWIM_SPLASH_SOUND)) {
            return super.getSwimSplashSound();
        }
        return this.<SoundEvent>hook(HOOK_GET_SWIM_SPLASH_SOUND, new Object[0], args -> super.getSwimSplashSound());
    }

    @Override
    public Vec3 getVehicleAttachmentPoint(Entity entity) {
        if (!hooked(HOOK_GET_VEHICLE_ATTACHMENT_POINT)) {
            return super.getVehicleAttachmentPoint(entity);
        }
        return this.<Vec3>hook(HOOK_GET_VEHICLE_ATTACHMENT_POINT, new Object[]{entity}, args -> super.getVehicleAttachmentPoint((Entity) args[0]));
    }

    @Override
    public boolean isInvisibleTo(Player player) {
        if (!hooked(HOOK_IS_INVISIBLE_TO)) {
            return super.isInvisibleTo(player);
        }
        return this.<Boolean>hook(HOOK_IS_INVISIBLE_TO, new Object[]{player}, args -> super.isInvisibleTo((Player) args[0]));
    }

    @Override
    protected void onFlap() {
        if (!hooked(HOOK_ON_FLAP)) {
            super.onFlap();
            return;
        }
        hook(HOOK_ON_FLAP, new Object[0], args -> {
            super.onFlap();
            return null;
        });
    }

    @Override
    protected void playCombinationStepSounds(BlockState state, BlockState state2, BlockPos pos, BlockPos pos2) {
        if (!hooked(HOOK_PLAY_COMBINATION_STEP_SOUNDS)) {
            super.playCombinationStepSounds(state, state2, pos, pos2);
            return;
        }
        hook(HOOK_PLAY_COMBINATION_STEP_SOUNDS, new Object[]{state, state2, pos, pos2}, args -> {
            super.playCombinationStepSounds((BlockState) args[0], (BlockState) args[1], (BlockPos) args[2], (BlockPos) args[3]);
            return null;
        });
    }

    @Override
    protected void playEntityOnFireExtinguishedSound() {
        if (!hooked(HOOK_PLAY_ENTITY_ON_FIRE_EXTINGUISHED_SOUND)) {
            super.playEntityOnFireExtinguishedSound();
            return;
        }
        hook(HOOK_PLAY_ENTITY_ON_FIRE_EXTINGUISHED_SOUND, new Object[0], args -> {
            super.playEntityOnFireExtinguishedSound();
            return null;
        });
    }

    @Override
    protected void playMuffledStepSound(BlockState state, BlockPos pos) {
        if (!hooked(HOOK_PLAY_MUFFLED_STEP_SOUND)) {
            super.playMuffledStepSound(state, pos);
            return;
        }
        hook(HOOK_PLAY_MUFFLED_STEP_SOUND, new Object[]{state, pos}, args -> {
            super.playMuffledStepSound((BlockState) args[0], (BlockPos) args[1]);
            return null;
        });
    }

    @Override
    public void playSound(SoundEvent soundEvent) {
        if (!hooked(HOOK_PLAY_SOUND)) {
            super.playSound(soundEvent);
            return;
        }
        hook(HOOK_PLAY_SOUND, new Object[]{soundEvent}, args -> {
            super.playSound((SoundEvent) args[0]);
            return null;
        });
    }

    @Override
    public void playSound(SoundEvent soundEvent, float amount, float amount2) {
        if (!hooked(HOOK_PLAY_SOUND_2)) {
            super.playSound(soundEvent, amount, amount2);
            return;
        }
        hook(HOOK_PLAY_SOUND_2, new Object[]{soundEvent, amount, amount2}, args -> {
            super.playSound((SoundEvent) args[0], (Float) args[1], (Float) args[2]);
            return null;
        });
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        if (!hooked(HOOK_PLAY_STEP_SOUND)) {
            super.playStepSound(pos, state);
            return;
        }
        hook(HOOK_PLAY_STEP_SOUND, new Object[]{pos, state}, args -> {
            super.playStepSound((BlockPos) args[0], (BlockState) args[1]);
            return null;
        });
    }

    @Override
    protected void playSwimSound(float amount) {
        if (!hooked(HOOK_PLAY_SWIM_SOUND)) {
            super.playSwimSound(amount);
            return;
        }
        hook(HOOK_PLAY_SWIM_SOUND, new Object[]{amount}, args -> {
            super.playSwimSound((Float) args[0]);
            return null;
        });
    }

    @Override
    protected void processFlappingMovement() {
        if (!hooked(HOOK_PROCESS_FLAPPING_MOVEMENT)) {
            super.processFlappingMovement();
            return;
        }
        hook(HOOK_PROCESS_FLAPPING_MOVEMENT, new Object[0], args -> {
            super.processFlappingMovement();
            return null;
        });
    }

    @Override
    public void setCustomName(Component component) {
        if (!hooked(HOOK_SET_CUSTOM_NAME)) {
            super.setCustomName(component);
            return;
        }
        hook(HOOK_SET_CUSTOM_NAME, new Object[]{component}, args -> {
            super.setCustomName((Component) args[0]);
            return null;
        });
    }

    @Override
    public void setCustomNameVisible(boolean enabled) {
        if (!hooked(HOOK_SET_CUSTOM_NAME_VISIBLE)) {
            super.setCustomNameVisible(enabled);
            return;
        }
        hook(HOOK_SET_CUSTOM_NAME_VISIBLE, new Object[]{enabled}, args -> {
            super.setCustomNameVisible((Boolean) args[0]);
            return null;
        });
    }

    @Override
    public void setInvisible(boolean enabled) {
        if (!hooked(HOOK_SET_INVISIBLE)) {
            super.setInvisible(enabled);
            return;
        }
        hook(HOOK_SET_INVISIBLE, new Object[]{enabled}, args -> {
            super.setInvisible((Boolean) args[0]);
            return null;
        });
    }

    @Override
    public void setPose(Pose pose) {
        if (!hooked(HOOK_SET_POSE)) {
            super.setPose(pose);
            return;
        }
        hook(HOOK_SET_POSE, new Object[]{pose}, args -> {
            super.setPose((Pose) args[0]);
            return null;
        });
    }

    @Override
    public void setSilent(boolean enabled) {
        if (!hooked(HOOK_SET_SILENT)) {
            super.setSilent(enabled);
            return;
        }
        hook(HOOK_SET_SILENT, new Object[]{enabled}, args -> {
            super.setSilent((Boolean) args[0]);
            return null;
        });
    }

    @Override
    public boolean shouldRender(double amount, double amount2, double amount3) {
        if (!hooked(HOOK_SHOULD_RENDER)) {
            return super.shouldRender(amount, amount2, amount3);
        }
        return this.<Boolean>hook(HOOK_SHOULD_RENDER, new Object[]{amount, amount2, amount3}, args -> super.shouldRender((Double) args[0], (Double) args[1], (Double) args[2]));
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double amount) {
        if (!hooked(HOOK_SHOULD_RENDER_AT_SQR_DISTANCE)) {
            return super.shouldRenderAtSqrDistance(amount);
        }
        return this.<Boolean>hook(HOOK_SHOULD_RENDER_AT_SQR_DISTANCE, new Object[]{amount}, args -> super.shouldRenderAtSqrDistance((Double) args[0]));
    }

    @Override
    protected void spawnSprintParticle() {
        if (!hooked(HOOK_SPAWN_SPRINT_PARTICLE)) {
            super.spawnSprintParticle();
            return;
        }
        hook(HOOK_SPAWN_SPRINT_PARTICLE, new Object[0], args -> {
            super.spawnSprintParticle();
            return null;
        });
    }

    @Override
    protected void waterSwimSound() {
        if (!hooked(HOOK_WATER_SWIM_SOUND)) {
            super.waterSwimSound();
            return;
        }
        hook(HOOK_WATER_SWIM_SOUND, new Object[0], args -> {
            super.waterSwimSound();
            return null;
        });
    }

    @Override
    public void animateHurt(float amount) {
        if (!hooked(HOOK_ANIMATE_HURT)) {
            super.animateHurt(amount);
            return;
        }
        hook(HOOK_ANIMATE_HURT, new Object[]{amount}, args -> {
            super.animateHurt((Float) args[0]);
            return null;
        });
    }

    @Override
    public void calculateEntityAnimation(boolean enabled) {
        if (!hooked(HOOK_CALCULATE_ENTITY_ANIMATION)) {
            super.calculateEntityAnimation(enabled);
            return;
        }
        hook(HOOK_CALCULATE_ENTITY_ANIMATION, new Object[]{enabled}, args -> {
            super.calculateEntityAnimation((Boolean) args[0]);
            return null;
        });
    }

    @Override
    public float getAgeScale() {
        if (!hooked(HOOK_GET_AGE_SCALE)) {
            return super.getAgeScale();
        }
        return this.<Float>hook(HOOK_GET_AGE_SCALE, new Object[0], args -> super.getAgeScale());
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        if (!hooked(HOOK_GET_BOUNDING_BOX_FOR_CULLING)) {
            return super.getBoundingBoxForCulling();
        }
        return this.<AABB>hook(HOOK_GET_BOUNDING_BOX_FOR_CULLING, new Object[0], args -> super.getBoundingBoxForCulling());
    }

    @Override
    public int getCurrentSwingDuration() {
        if (!hooked(HOOK_GET_CURRENT_SWING_DURATION)) {
            return super.getCurrentSwingDuration();
        }
        return this.<Integer>hook(HOOK_GET_CURRENT_SWING_DURATION, new Object[0], args -> super.getCurrentSwingDuration());
    }

    @Override
    protected SoundEvent getDeathSound() {
        if (!hooked(HOOK_GET_DEATH_SOUND)) {
            return super.getDeathSound();
        }
        return this.<SoundEvent>hook(HOOK_GET_DEATH_SOUND, new Object[0], args -> super.getDeathSound());
    }

    @Override
    protected EntityDimensions getDefaultDimensions(Pose pose) {
        if (!hooked(HOOK_GET_DEFAULT_DIMENSIONS)) {
            return super.getDefaultDimensions(pose);
        }
        return this.<EntityDimensions>hook(HOOK_GET_DEFAULT_DIMENSIONS, new Object[]{pose}, args -> super.getDefaultDimensions((Pose) args[0]));
    }

    @Override
    protected SoundEvent getDrinkingSound(ItemStack stack) {
        if (!hooked(HOOK_GET_DRINKING_SOUND)) {
            return super.getDrinkingSound(stack);
        }
        return this.<SoundEvent>hook(HOOK_GET_DRINKING_SOUND, new Object[]{stack}, args -> super.getDrinkingSound((ItemStack) args[0]));
    }

    @Override
    public SoundEvent getEatingSound(ItemStack stack) {
        if (!hooked(HOOK_GET_EATING_SOUND)) {
            return super.getEatingSound(stack);
        }
        return this.<SoundEvent>hook(HOOK_GET_EATING_SOUND, new Object[]{stack}, args -> super.getEatingSound((ItemStack) args[0]));
    }

    @Override
    public LivingEntity.Fallsounds getFallSounds() {
        if (!hooked(HOOK_GET_FALL_SOUNDS)) {
            return super.getFallSounds();
        }
        return this.<LivingEntity.Fallsounds>hook(HOOK_GET_FALL_SOUNDS, new Object[0], args -> super.getFallSounds());
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        if (!hooked(HOOK_GET_HURT_SOUND)) {
            return super.getHurtSound(source);
        }
        return this.<SoundEvent>hook(HOOK_GET_HURT_SOUND, new Object[]{source}, args -> super.getHurtSound((DamageSource) args[0]));
    }

    @Override
    public AABB getLocalBoundsForPose(Pose pose) {
        if (!hooked(HOOK_GET_LOCAL_BOUNDS_FOR_POSE)) {
            return super.getLocalBoundsForPose(pose);
        }
        return this.<AABB>hook(HOOK_GET_LOCAL_BOUNDS_FOR_POSE, new Object[]{pose}, args -> super.getLocalBoundsForPose((Pose) args[0]));
    }

    @Override
    public float getScale() {
        if (!hooked(HOOK_GET_SCALE)) {
            return super.getScale();
        }
        return this.<Float>hook(HOOK_GET_SCALE, new Object[0], args -> super.getScale());
    }

    @Override
    protected float getSoundVolume() {
        if (!hooked(HOOK_GET_SOUND_VOLUME)) {
            return super.getSoundVolume();
        }
        return this.<Float>hook(HOOK_GET_SOUND_VOLUME, new Object[0], args -> super.getSoundVolume());
    }

    @Override
    public float getVoicePitch() {
        if (!hooked(HOOK_GET_VOICE_PITCH)) {
            return super.getVoicePitch();
        }
        return this.<Float>hook(HOOK_GET_VOICE_PITCH, new Object[0], args -> super.getVoicePitch());
    }

    @Override
    public boolean isCurrentlyGlowing() {
        if (!hooked(HOOK_IS_CURRENTLY_GLOWING)) {
            return super.isCurrentlyGlowing();
        }
        return this.<Boolean>hook(HOOK_IS_CURRENTLY_GLOWING, new Object[0], args -> super.isCurrentlyGlowing());
    }

    @Override
    public boolean isVisuallySwimming() {
        if (!hooked(HOOK_IS_VISUALLY_SWIMMING)) {
            return super.isVisuallySwimming();
        }
        return this.<Boolean>hook(HOOK_IS_VISUALLY_SWIMMING, new Object[0], args -> super.isVisuallySwimming());
    }

    @Override
    public void makeSound(SoundEvent soundEvent) {
        if (!hooked(HOOK_MAKE_SOUND)) {
            super.makeSound(soundEvent);
            return;
        }
        hook(HOOK_MAKE_SOUND, new Object[]{soundEvent}, args -> {
            super.makeSound((SoundEvent) args[0]);
            return null;
        });
    }

    @Override
    protected void playBlockFallSound() {
        if (!hooked(HOOK_PLAY_BLOCK_FALL_SOUND)) {
            super.playBlockFallSound();
            return;
        }
        hook(HOOK_PLAY_BLOCK_FALL_SOUND, new Object[0], args -> {
            super.playBlockFallSound();
            return null;
        });
    }

    @Override
    public boolean shouldShowName() {
        if (!hooked(HOOK_SHOULD_SHOW_NAME)) {
            return super.shouldShowName();
        }
        return this.<Boolean>hook(HOOK_SHOULD_SHOW_NAME, new Object[0], args -> super.shouldShowName());
    }

    @Override
    public void startSleeping(BlockPos pos) {
        if (!hooked(HOOK_START_SLEEPING)) {
            super.startSleeping(pos);
            return;
        }
        hook(HOOK_START_SLEEPING, new Object[]{pos}, args -> {
            super.startSleeping((BlockPos) args[0]);
            return null;
        });
    }

    @Override
    public void stopSleeping() {
        if (!hooked(HOOK_STOP_SLEEPING)) {
            super.stopSleeping();
            return;
        }
        hook(HOOK_STOP_SLEEPING, new Object[0], args -> {
            super.stopSleeping();
            return null;
        });
    }

    @Override
    protected void updateEffectVisibility() {
        if (!hooked(HOOK_UPDATE_EFFECT_VISIBILITY)) {
            super.updateEffectVisibility();
            return;
        }
        hook(HOOK_UPDATE_EFFECT_VISIBILITY, new Object[0], args -> {
            super.updateEffectVisibility();
            return null;
        });
    }

    @Override
    protected void updateInvisibilityStatus() {
        if (!hooked(HOOK_UPDATE_INVISIBILITY_STATUS)) {
            super.updateInvisibilityStatus();
            return;
        }
        hook(HOOK_UPDATE_INVISIBILITY_STATUS, new Object[0], args -> {
            super.updateInvisibilityStatus();
            return null;
        });
    }

    @Override
    protected void updateSwingTime() {
        if (!hooked(HOOK_UPDATE_SWING_TIME)) {
            super.updateSwingTime();
            return;
        }
        hook(HOOK_UPDATE_SWING_TIME, new Object[0], args -> {
            super.updateSwingTime();
            return null;
        });
    }

    @Override
    protected void updateWalkAnimation(float amount) {
        if (!hooked(HOOK_UPDATE_WALK_ANIMATION)) {
            super.updateWalkAnimation(amount);
            return;
        }
        hook(HOOK_UPDATE_WALK_ANIMATION, new Object[]{amount}, args -> {
            super.updateWalkAnimation((Float) args[0]);
            return null;
        });
    }

    @Override
    protected boolean wouldNotSuffocateAtTargetPose(Pose pose) {
        if (!hooked(HOOK_WOULD_NOT_SUFFOCATE_AT_TARGET_POSE)) {
            return super.wouldNotSuffocateAtTargetPose(pose);
        }
        return this.<Boolean>hook(HOOK_WOULD_NOT_SUFFOCATE_AT_TARGET_POSE, new Object[]{pose}, args -> super.wouldNotSuffocateAtTargetPose((Pose) args[0]));
    }

    @Override
    protected SoundEvent getAmbientSound() {
        if (!hooked(HOOK_GET_AMBIENT_SOUND)) {
            return super.getAmbientSound();
        }
        return this.<SoundEvent>hook(HOOK_GET_AMBIENT_SOUND, new Object[0], args -> super.getAmbientSound());
    }

    @Override
    public int getAmbientSoundInterval() {
        if (!hooked(HOOK_GET_AMBIENT_SOUND_INTERVAL)) {
            return super.getAmbientSoundInterval();
        }
        return this.<Integer>hook(HOOK_GET_AMBIENT_SOUND_INTERVAL, new Object[0], args -> super.getAmbientSoundInterval());
    }

    @Override
    public HumanoidArm getMainArm() {
        if (!hooked(HOOK_GET_MAIN_ARM)) {
            return super.getMainArm();
        }
        return this.<HumanoidArm>hook(HOOK_GET_MAIN_ARM, new Object[0], args -> super.getMainArm());
    }

    @Override
    public void playAmbientSound() {
        if (!hooked(HOOK_PLAY_AMBIENT_SOUND)) {
            super.playAmbientSound();
            return;
        }
        hook(HOOK_PLAY_AMBIENT_SOUND, new Object[0], args -> {
            super.playAmbientSound();
            return null;
        });
    }

    @Override
    protected void playAttackSound() {
        if (!hooked(HOOK_PLAY_ATTACK_SOUND)) {
            super.playAttackSound();
            return;
        }
        hook(HOOK_PLAY_ATTACK_SOUND, new Object[0], args -> {
            super.playAttackSound();
            return null;
        });
    }

    @Override
    protected void playHurtSound(DamageSource source) {
        if (!hooked(HOOK_PLAY_HURT_SOUND)) {
            super.playHurtSound(source);
            return;
        }
        hook(HOOK_PLAY_HURT_SOUND, new Object[]{source}, args -> {
            super.playHurtSound((DamageSource) args[0]);
            return null;
        });
    }

    @Override
    public void setLeftHanded(boolean enabled) {
        if (!hooked(HOOK_SET_LEFT_HANDED)) {
            super.setLeftHanded(enabled);
            return;
        }
        hook(HOOK_SET_LEFT_HANDED, new Object[]{enabled}, args -> {
            super.setLeftHanded((Boolean) args[0]);
            return null;
        });
    }

    @Override
    public void spawnAnim() {
        if (!hooked(HOOK_SPAWN_ANIM)) {
            super.spawnAnim();
            return;
        }
        hook(HOOK_SPAWN_ANIM, new Object[0], args -> {
            super.spawnAnim();
            return null;
        });
    }

    @Override
    public SoundEvent getSoundFromFluidType(FluidType fluidType, SoundAction soundAction) {
        if (!hooked(HOOK_GET_SOUND_FROM_FLUID_TYPE)) {
            return super.getSoundFromFluidType(fluidType, soundAction);
        }
        return this.<SoundEvent>hook(HOOK_GET_SOUND_FROM_FLUID_TYPE, new Object[]{fluidType, soundAction}, args -> super.getSoundFromFluidType((FluidType) args[0], (SoundAction) args[1]));
    }

    @Override
    public boolean hasCustomOutlineRendering(Player player) {
        if (!hooked(HOOK_HAS_CUSTOM_OUTLINE_RENDERING)) {
            return super.hasCustomOutlineRendering(player);
        }
        return this.<Boolean>hook(HOOK_HAS_CUSTOM_OUTLINE_RENDERING, new Object[]{player}, args -> super.hasCustomOutlineRendering((Player) args[0]));
    }
}
