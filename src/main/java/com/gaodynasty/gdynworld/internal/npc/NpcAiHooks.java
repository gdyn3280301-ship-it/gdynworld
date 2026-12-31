package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.internal.script.Hooks;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidType;

/** AI, spawning and interaction hooks. */
public abstract class NpcAiHooks extends NpcMovementHooks {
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

    protected NpcAiHooks(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
    }

    public final boolean customMeleeReach() {
        return hooked(HOOK_GET_ATTACK_BOUNDING_BOX) || hooked(HOOK_IS_WITHIN_MELEE_ATTACK_RANGE);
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
}
