package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.internal.script.Hooks;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.SoundAction;
import net.neoforged.neoforge.fluids.FluidType;

/** Presentation hooks and the final vanilla callback layer inherited by GdynNpc. */
public abstract class NpcVanillaHooks extends NpcCombatHooks {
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
