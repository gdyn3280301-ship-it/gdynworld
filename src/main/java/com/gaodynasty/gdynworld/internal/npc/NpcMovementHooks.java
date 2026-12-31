package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.internal.script.Hooks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidType;

/** Movement, environment and push hooks. Registration order follows superclass initialization. */
public abstract class NpcMovementHooks extends PathfinderMob {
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

    protected NpcMovementHooks(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
    }

    abstract boolean hooked(int id);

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
}
