package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import com.gaodynasty.gdynworld.internal.registry.GdynAttributes;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.PathfinderMob;
import com.gaodynasty.gdynworld.internal.script.Hooks;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/**
 * NPC 实体继承原版 {@link PathfinderMob}，沿用原版的寻路、属性、装备、伤害、死亡及护甲和手持物品渲染。
 * <p>
 * NPC 自身状态包括饥饿、士气、等级和按 {@link GdynAttributes#BACKPACK_SLOTS} 属性调整大小的背包。
 * 状态界面用原版 {@link SynchedEntityData} 同步数值，仅在数值变化时发送。
 * <p>
 * 行为通过一个执行当前任务的定制目标 ({@link NpcBrainGoal}).
 */
public class GdynNpc extends NpcVanillaHooks implements com.gaodynasty.gdynworld.internal.api.InventoryHolder {
    /** Lang 步骤的密钥，当前的任务正在展开。 */
    private static final EntityDataAccessor<String> DATA_PHASE = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.STRING);
    /** 在排队的订单引领 ({@code "p"}:包装方块位置),用于路径点链。 */
    private static final EntityDataAccessor<CompoundTag> DATA_QUEUE = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<Integer> DATA_BACKPACK_USED = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_BACKPACK_SIZE = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Byte> DATA_ACTIVITY = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Optional<BlockPos>> DATA_TARGET = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.OPTIONAL_BLOCK_POS);
    /** 实际所属阵营（染料颜色序号），-1 表示没有阵营。 */
    private static final EntityDataAccessor<Byte> DATA_FACTION = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.BYTE);
    /** 最近一次失败的原因（语言键|参数...）。 */
    private static final EntityDataAccessor<String> DATA_FAIL = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> DATA_OBEYING = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_TASK_COLOR = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.INT);

    /** 主人：生成它的玩家。null 表示无主（旧存档里的 NPC），谁都能指挥，不和任何人敌对。 */
    @Nullable
    private java.util.UUID owner;
    /** 单独指定的阵营（OP 改阵营）。null 表示跟随主人的阵营。 */
    @Nullable
    private net.minecraft.world.item.DyeColor factionOverride;

    private final NpcBackpack backpack = new NpcBackpack(9, this::onBackpackChanged);
    /** 目前任务 (仅服务器),指令和任务都在这里结束。 */
    @Nullable
    private NpcTask task;
    /** 在世界中可能发生什么变化才能到达某个地方 (由当前任务设置。在每个任务变化上重新设置). */
    private com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy pathPolicy = com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.NONE;
    /** 订单等待轮到 (转班排队，如 RTS). */
    private final java.util.ArrayDeque<NpcTask> queue = new java.util.ArrayDeque<>();
    /** 附在本 NPC的脚本名称 (保存。相同名称可能会出现多次). */
    /** 挂在这个 NPC 上的脚本（带持久 ID、参数、状态）。 */
    private final com.gaodynasty.gdynworld.internal.script.AttachmentList attachments = new com.gaodynasty.gdynworld.internal.script.AttachmentList();
    /** 运行脚本 (仅是服务器。由脚本运行时间拥有). */
    @Nullable
    public Object scriptHost;
    /** 正在放的动作动画（服务端是权威，客户端由 AnimPayload 同步）。 */
    public volatile java.util.List<com.gaodynasty.gdynworld.api.script.NpcAnimation.Playing> playingAnimations = java.util.List.of();
    /** 客户端：这一帧的渲染 LOD 档（0 全细节，1 简化，2 太远）。 */
    public int renderLod;
    /** 客户端：动画状态是不是在走路（带滞回，见 NpcModel）。 */
    public boolean animWalking;
    /** 钩子表（按 Hooks 的回调编号）。没有任何钩子时是 null，回调里只判一次空。服务端由脚本运行时设。 */
    @Nullable
    public Object[] hookChains;

    public GdynNpc(EntityType<? extends GdynNpc> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        // NPC齿轮永远不会在死亡时丢失(原版暴徒只把它丢掉并损坏)。
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            setDropChance(slot, 2.0F);
        }
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.ATTACK_DAMAGE, 1.0)
                .add(Attributes.FOLLOW_RANGE, 32.0)
                // 交互范围使用与玩家相同的原版属性，装备、效果和其他模组可以调整它。
                .add(Attributes.BLOCK_INTERACTION_RANGE)
                .add(Attributes.ENTITY_INTERACTION_RANGE)
                // 原版挖掘属性，所以效率，速度等影响 NPC挖掘像一个玩家。
                .add(Attributes.MINING_EFFICIENCY)
                .add(Attributes.BLOCK_BREAK_SPEED)
                .add(Attributes.SUBMERGED_MINING_SPEED)
                .add(GdynAttributes.BACKPACK_SLOTS)
                .add(GdynAttributes.WEAR_MULTIPLIER);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_PHASE, "");
        builder.define(DATA_QUEUE, new CompoundTag());
        builder.define(DATA_BACKPACK_USED, 0);
        builder.define(DATA_BACKPACK_SIZE, 9);
        builder.define(DATA_ACTIVITY, (byte) NpcActivity.IDLE.ordinal());
        builder.define(DATA_TARGET, Optional.empty());
        builder.define(DATA_FACTION, (byte) -1);
        builder.define(DATA_FAIL, "");
        builder.define(DATA_OBEYING, false);
        builder.define(DATA_TASK_COLOR, 0);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new NpcBrainGoal(this));
        goalSelector.addGoal(2, new com.gaodynasty.gdynworld.internal.npc.ai.NpcOpenDoorGoal(this));   // 沿路开门（有权用的建筑的门）
        goalSelector.addGoal(8, new LookAtPlayerGoal(this, Player.class, 8.0F));
        goalSelector.addGoal(9, new RandomLookAroundGoal(this));
    }

    // ==== 能挂钩子的原版回调 ====
    // 模板：H_X = Hooks.register(名字, 返回类型, 参数类型...)；覆盖这个方法：没有钩子直接走原来的实现（核心逻辑放在 xxxCore 里），
    // 有就走 hook(...)。新的回调照着加，脚本里就能 @Before("名字") / @After / @Around / @Replace。

    private static final int H_TICK = Hooks.register("tick", void.class);
    private static final int H_AI_STEP = Hooks.register("aiStep", void.class);
    private static final int H_HURT = Hooks.register("hurt", boolean.class, DamageSource.class, float.class);
    private static final int H_ACTUALLY_HURT = Hooks.register("actuallyHurt", void.class, DamageSource.class, float.class);
    private static final int H_DIE = Hooks.register("die", void.class, DamageSource.class);
    private static final int H_HEAL = Hooks.register("heal", void.class, float.class);
    private static final int H_INTERACT = Hooks.register("mobInteract", InteractionResult.class, Player.class, InteractionHand.class);
    private static final int H_PICK_UP = Hooks.register("pickUpItem", void.class, ItemEntity.class);
    private static final int H_DO_HURT_TARGET = Hooks.register("doHurtTarget", boolean.class, Entity.class);
    private static final int H_KILLED = Hooks.register("killedEntity", boolean.class, ServerLevel.class, LivingEntity.class);
    private static final int H_CAN_ATTACK = Hooks.register("canAttack", boolean.class, LivingEntity.class);
    private static final int H_SET_TARGET = Hooks.register("setTarget", void.class, LivingEntity.class);
    private static final int H_PUSH = Hooks.register("push", void.class, Entity.class);
    private static final int H_PUSHABLE = Hooks.register("isPushable", boolean.class);
    private static final int H_REMOVE = Hooks.register("remove", void.class, RemovalReason.class);
    private static final int H_CAN_PICK_UP_LOOT = Hooks.register("canPickUpLoot", boolean.class);
    private static final int H_WANTS_TO_PICK_UP = Hooks.register("wantsToPickUp", boolean.class, ItemStack.class);
    private static final int H_CAN_USE_SLOT = Hooks.register("canUseSlot", boolean.class, EquipmentSlot.class);
    private static final int H_REMOVE_WHEN_FAR_AWAY = Hooks.register("removeWhenFarAway", boolean.class, double.class);
    private static final int H_DROP_CUSTOM_DEATH_LOOT = Hooks.register("dropCustomDeathLoot", void.class, ServerLevel.class, DamageSource.class, boolean.class);
    private static final int H_TRAVEL = Hooks.register("travel", void.class, Vec3.class);
    private static final int H_MOVE = Hooks.register("move", void.class, MoverType.class, Vec3.class);
    private static final int H_JUMP_FROM_GROUND = Hooks.register("jumpFromGround", void.class);
    private static final int H_HAS_LINE_OF_SIGHT = Hooks.register("hasLineOfSight", boolean.class, Entity.class);
    private static final int H_CAN_ATTACK_TYPE = Hooks.register("canAttackType", boolean.class, EntityType.class);
    private static final int H_CAN_BE_COLLIDED_WITH = Hooks.register("canBeCollidedWith", boolean.class);
    private static final int H_CAN_COLLIDE_WITH = Hooks.register("canCollideWith", boolean.class, Entity.class);
    private static final int H_CAN_BE_HIT_BY_PROJECTILE = Hooks.register("canBeHitByProjectile", boolean.class);
    private static final int H_CAN_TRAMPLE = Hooks.register("canTrample", boolean.class, BlockState.class, BlockPos.class, float.class);
    private static final int H_CAUSE_FALL_DAMAGE = Hooks.register("causeFallDamage", boolean.class, float.class, float.class, DamageSource.class);
    private static final int H_KNOCKBACK = Hooks.register("knockback", void.class, double.class, double.class, double.class);
    private static final int H_START_USING_ITEM = Hooks.register("startUsingItem", void.class, InteractionHand.class);
    private static final int H_STOP_USING_ITEM = Hooks.register("stopUsingItem", void.class);
    private static final int H_COMPLETE_USING_ITEM = Hooks.register("completeUsingItem", void.class);
    private static final int H_RELEASE_USING_ITEM = Hooks.register("releaseUsingItem", void.class);
    private static final int H_CAN_STAND_ON_FLUID = Hooks.register("canStandOnFluid", boolean.class, FluidState.class);
    private static final int H_CHECK_SPAWN_RULES = Hooks.register("checkSpawnRules", boolean.class, LevelAccessor.class, MobSpawnType.class);
    private static final int H_CLOSE_RANGE_LEASH_BEHAVIOUR = Hooks.register("closeRangeLeashBehaviour", void.class, Entity.class);
    private static final int H_FOLLOW_LEASH_SPEED = Hooks.register("followLeashSpeed", double.class);
    private static final int H_WALK_TARGET_VALUE = Hooks.register("getWalkTargetValue", float.class, BlockPos.class);
    private static final int H_WALK_TARGET_VALUE_IN_LEVEL = Hooks.register("getWalkTargetValue", float.class, BlockPos.class, LevelReader.class);
    private static final int H_HANDLE_LEASH_AT_DISTANCE = Hooks.register("handleLeashAtDistance", boolean.class, Entity.class, float.class);
    private static final int H_IS_PANICKING = Hooks.register("isPanicking", boolean.class);
    private static final int H_IS_PATH_FINDING = Hooks.register("isPathFinding", boolean.class);
    private static final int H_SHOULD_STAY_CLOSE_TO_LEASH_HOLDER = Hooks.register("shouldStayCloseToLeashHolder", boolean.class);

    @Override
    boolean hooked(int id) {
        return hookChains != null && hookChains[id] != null;
    }

    @Override
    <R> R hook(int id, Object[] args, java.util.function.Function<Object[], Object> orig) {
        return Hooks.call(this, id, args, orig);
    }

    @Override
    public void travel(Vec3 input) {
        if (!hooked(H_TRAVEL)) {
            super.travel(input);
            return;
        }
        hook(H_TRAVEL, new Object[]{input}, a -> {
            super.travel((Vec3) a[0]);
            return null;
        });
    }

    @Override
    public void move(MoverType type, Vec3 movement) {
        if (!hooked(H_MOVE)) {
            super.move(type, movement);
            return;
        }
        hook(H_MOVE, new Object[]{type, movement}, a -> {
            super.move((MoverType) a[0], (Vec3) a[1]);
            return null;
        });
    }

    @Override
    public void jumpFromGround() {
        if (!hooked(H_JUMP_FROM_GROUND)) {
            super.jumpFromGround();
            return;
        }
        hook(H_JUMP_FROM_GROUND, new Object[0], a -> {
            super.jumpFromGround();
            return null;
        });
    }

    @Override
    public boolean hasLineOfSight(Entity target) {
        if (!hooked(H_HAS_LINE_OF_SIGHT)) {
            return super.hasLineOfSight(target);
        }
        return this.<Boolean>hook(H_HAS_LINE_OF_SIGHT, new Object[]{target}, a -> super.hasLineOfSight((Entity) a[0]));
    }

    @Override
    public boolean canAttackType(EntityType<?> type) {
        if (!hooked(H_CAN_ATTACK_TYPE)) {
            return super.canAttackType(type);
        }
        return this.<Boolean>hook(H_CAN_ATTACK_TYPE, new Object[]{type}, a -> super.canAttackType((EntityType<?>) a[0]));
    }

    @Override
    public boolean canBeCollidedWith() {
        if (!hooked(H_CAN_BE_COLLIDED_WITH)) {
            return super.canBeCollidedWith();
        }
        return this.<Boolean>hook(H_CAN_BE_COLLIDED_WITH, new Object[0], a -> super.canBeCollidedWith());
    }

    @Override
    public boolean canCollideWith(Entity other) {
        if (!hooked(H_CAN_COLLIDE_WITH)) {
            return super.canCollideWith(other);
        }
        return this.<Boolean>hook(H_CAN_COLLIDE_WITH, new Object[]{other}, a -> super.canCollideWith((Entity) a[0]));
    }

    @Override
    public boolean canBeHitByProjectile() {
        if (!hooked(H_CAN_BE_HIT_BY_PROJECTILE)) {
            return super.canBeHitByProjectile();
        }
        return this.<Boolean>hook(H_CAN_BE_HIT_BY_PROJECTILE, new Object[0], a -> super.canBeHitByProjectile());
    }

    @Override
    public boolean canTrample(BlockState state, BlockPos pos, float fallDistance) {
        if (!hooked(H_CAN_TRAMPLE)) {
            return super.canTrample(state, pos, fallDistance);
        }
        return this.<Boolean>hook(H_CAN_TRAMPLE, new Object[]{state, pos, fallDistance}, a -> super.canTrample((BlockState) a[0], (BlockPos) a[1], (Float) a[2]));
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        if (!hooked(H_CAUSE_FALL_DAMAGE)) {
            return super.causeFallDamage(distance, multiplier, source);
        }
        return this.<Boolean>hook(H_CAUSE_FALL_DAMAGE, new Object[]{distance, multiplier, source}, a -> super.causeFallDamage((Float) a[0], (Float) a[1], (DamageSource) a[2]));
    }

    @Override
    public void knockback(double strength, double x, double z) {
        if (!hooked(H_KNOCKBACK)) {
            super.knockback(strength, x, z);
            return;
        }
        hook(H_KNOCKBACK, new Object[]{strength, x, z}, a -> {
            super.knockback((Double) a[0], (Double) a[1], (Double) a[2]);
            return null;
        });
    }

    @Override
    public void startUsingItem(InteractionHand hand) {
        if (!hooked(H_START_USING_ITEM)) {
            super.startUsingItem(hand);
            return;
        }
        hook(H_START_USING_ITEM, new Object[]{hand}, a -> {
            super.startUsingItem((InteractionHand) a[0]);
            return null;
        });
    }

    @Override
    public void stopUsingItem() {
        if (!hooked(H_STOP_USING_ITEM)) {
            super.stopUsingItem();
            return;
        }
        hook(H_STOP_USING_ITEM, new Object[0], a -> {
            super.stopUsingItem();
            return null;
        });
    }

    @Override
    protected void completeUsingItem() {
        if (!hooked(H_COMPLETE_USING_ITEM)) {
            super.completeUsingItem();
            return;
        }
        hook(H_COMPLETE_USING_ITEM, new Object[0], a -> {
            super.completeUsingItem();
            return null;
        });
    }

    @Override
    public void releaseUsingItem() {
        if (!hooked(H_RELEASE_USING_ITEM)) {
            super.releaseUsingItem();
            return;
        }
        hook(H_RELEASE_USING_ITEM, new Object[0], a -> {
            super.releaseUsingItem();
            return null;
        });
    }

    @Override
    public boolean canStandOnFluid(FluidState state) {
        if (!hooked(H_CAN_STAND_ON_FLUID)) {
            return super.canStandOnFluid(state);
        }
        return this.<Boolean>hook(H_CAN_STAND_ON_FLUID, new Object[]{state}, a -> super.canStandOnFluid((FluidState) a[0]));
    }

    @Override
    public boolean checkSpawnRules(LevelAccessor level, MobSpawnType spawnType) {
        if (!hooked(H_CHECK_SPAWN_RULES)) {
            return super.checkSpawnRules(level, spawnType);
        }
        return this.<Boolean>hook(H_CHECK_SPAWN_RULES, new Object[]{level, spawnType}, a -> super.checkSpawnRules((LevelAccessor) a[0], (MobSpawnType) a[1]));
    }

    @Override
    public void closeRangeLeashBehaviour(Entity holder) {
        if (!hooked(H_CLOSE_RANGE_LEASH_BEHAVIOUR)) {
            super.closeRangeLeashBehaviour(holder);
            return;
        }
        hook(H_CLOSE_RANGE_LEASH_BEHAVIOUR, new Object[]{holder}, a -> {
            super.closeRangeLeashBehaviour((Entity) a[0]);
            return null;
        });
    }

    @Override
    protected double followLeashSpeed() {
        if (!hooked(H_FOLLOW_LEASH_SPEED)) {
            return super.followLeashSpeed();
        }
        return this.<Double>hook(H_FOLLOW_LEASH_SPEED, new Object[0], a -> super.followLeashSpeed());
    }

    @Override
    public float getWalkTargetValue(BlockPos pos) {
        if (!hooked(H_WALK_TARGET_VALUE)) {
            return super.getWalkTargetValue(pos);
        }
        return this.<Float>hook(H_WALK_TARGET_VALUE, new Object[]{pos}, a -> super.getWalkTargetValue((BlockPos) a[0]));
    }

    @Override
    public float getWalkTargetValue(BlockPos pos, LevelReader level) {
        if (!hooked(H_WALK_TARGET_VALUE_IN_LEVEL)) {
            return super.getWalkTargetValue(pos, level);
        }
        return this.<Float>hook(H_WALK_TARGET_VALUE_IN_LEVEL, new Object[]{pos, level}, a -> super.getWalkTargetValue((BlockPos) a[0], (LevelReader) a[1]));
    }

    @Override
    public boolean handleLeashAtDistance(Entity holder, float distance) {
        if (!hooked(H_HANDLE_LEASH_AT_DISTANCE)) {
            return super.handleLeashAtDistance(holder, distance);
        }
        return this.<Boolean>hook(H_HANDLE_LEASH_AT_DISTANCE, new Object[]{holder, distance}, a -> super.handleLeashAtDistance((Entity) a[0], (Float) a[1]));
    }

    @Override
    public boolean isPanicking() {
        if (!hooked(H_IS_PANICKING)) {
            return super.isPanicking();
        }
        return this.<Boolean>hook(H_IS_PANICKING, new Object[0], a -> super.isPanicking());
    }

    @Override
    public boolean isPathFinding() {
        if (!hooked(H_IS_PATH_FINDING)) {
            return super.isPathFinding();
        }
        return this.<Boolean>hook(H_IS_PATH_FINDING, new Object[0], a -> super.isPathFinding());
    }

    @Override
    protected boolean shouldStayCloseToLeashHolder() {
        if (!hooked(H_SHOULD_STAY_CLOSE_TO_LEASH_HOLDER)) {
            return super.shouldStayCloseToLeashHolder();
        }
        return this.<Boolean>hook(H_SHOULD_STAY_CLOSE_TO_LEASH_HOLDER, new Object[0], a -> super.shouldStayCloseToLeashHolder());
    }

    @Override
    public void aiStep() {
        if (!hooked(H_AI_STEP)) { aiStepCore(); return; }
        hook(H_AI_STEP, new Object[0], a -> { aiStepCore(); return null; });
    }

    @Override
    public void tick() {
        if (!level().isClientSide && NpcClock.paused()) {   // OP 暂停了 NPC 时间：整个实体刻都不走
            return;
        }
        if (!hooked(H_TICK)) { tickCore(); return; }
        hook(H_TICK, new Object[0], a -> { tickCore(); return null; });
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!hooked(H_HURT)) return super.hurt(source, amount);
        return this.<Boolean>hook(H_HURT, new Object[]{source, amount}, a -> super.hurt((DamageSource) a[0], (Float) a[1]));
    }

    @Override
    protected void actuallyHurt(DamageSource source, float amount) {
        if (!hooked(H_ACTUALLY_HURT)) { actuallyHurtCore(source, amount); return; }
        hook(H_ACTUALLY_HURT, new Object[]{source, amount}, a -> { actuallyHurtCore((DamageSource) a[0], (Float) a[1]); return null; });
    }

    @Override
    public void die(DamageSource source) {
        if (!hooked(H_DIE)) { dieCore(source); return; }
        hook(H_DIE, new Object[]{source}, a -> { dieCore((DamageSource) a[0]); return null; });
    }

    /** 原版死亡；确认死了以后问规则脚本要不要留死亡记录（以后能用同一个 UUID 复活）。 */
    private void dieCore(DamageSource source) {
        super.die(source);
        if (!level().isClientSide && isDeadOrDying()
                && com.gaodynasty.gdynworld.internal.script.ScriptRuntime.keepRecord(this, source)) {
            com.gaodynasty.gdynworld.api.script.Graves.get(getServer()).record(this);
        }
    }

    @Override
    public void heal(float amount) {
        if (!hooked(H_HEAL)) { super.heal(amount); return; }
        hook(H_HEAL, new Object[]{amount}, a -> { super.heal((Float) a[0]); return null; });
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (!hooked(H_INTERACT)) return super.mobInteract(player, hand);
        return hook(H_INTERACT, new Object[]{player, hand}, a -> super.mobInteract((Player) a[0], (InteractionHand) a[1]));
    }

    @Override
    protected void pickUpItem(ItemEntity entity) {
        if (!hooked(H_PICK_UP)) { pickUpItemCore(entity); return; }
        hook(H_PICK_UP, new Object[]{entity}, a -> { pickUpItemCore((ItemEntity) a[0]); return null; });
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        if (!hooked(H_DO_HURT_TARGET)) return meleeHit(target);
        return this.<Boolean>hook(H_DO_HURT_TARGET, new Object[]{target}, a -> meleeHit((Entity) a[0]));
    }

    /** 原版近战，打中以后按物品自己的回调磨武器（原版 Mob 不磨，玩家才磨），乘磨损倍率。 */
    private boolean meleeHit(Entity target) {
        swing(net.minecraft.world.InteractionHand.MAIN_HAND);   // 原版挥手（同步给客户端，动画脚本据此画挥砍）
        boolean hit = super.doHurtTarget(target);
        var weapon = getMainHandItem();
        if (hit && target instanceof net.minecraft.world.entity.LivingEntity victim && weapon.isDamageableItem()
                && weapon.getItem().hurtEnemy(weapon, victim, this)) {
            for (int i = scaledWear(1); i > 0 && !weapon.isEmpty(); i--) {
                weapon.getItem().postHurtEnemy(weapon, victim, this);
            }
        }
        return hit;
    }

    @Override
    public boolean killedEntity(ServerLevel level, LivingEntity victim) {
        com.gaodynasty.gdynworld.internal.script.ScriptRuntime.onKill(this, victim);   // 这一轮冷却里的击杀数（自定义冷却用）
        if (!hooked(H_KILLED)) return super.killedEntity(level, victim);
        return this.<Boolean>hook(H_KILLED, new Object[]{level, victim}, a -> super.killedEntity((ServerLevel) a[0], (LivingEntity) a[1]));
    }

    @Override
    public boolean canAttack(LivingEntity target) {
        if (!hooked(H_CAN_ATTACK)) return super.canAttack(target);
        return this.<Boolean>hook(H_CAN_ATTACK, new Object[]{target}, a -> super.canAttack((LivingEntity) a[0]));
    }

    @Override
    public void setTarget(@Nullable LivingEntity target) {
        if (!hooked(H_SET_TARGET)) { super.setTarget(target); return; }
        hook(H_SET_TARGET, new Object[]{target}, a -> { super.setTarget((LivingEntity) a[0]); return null; });
    }

    @Override
    public void push(Entity other) {
        if (!hooked(H_PUSH)) { super.push(other); return; }
        hook(H_PUSH, new Object[]{other}, a -> { super.push((Entity) a[0]); return null; });
    }

    @Override
    public boolean isPushable() {
        if (!hooked(H_PUSHABLE)) return super.isPushable();
        return this.<Boolean>hook(H_PUSHABLE, new Object[0], a -> super.isPushable());
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!hooked(H_REMOVE)) { super.remove(reason); return; }
        hook(H_REMOVE, new Object[]{reason}, a -> { super.remove((RemovalReason) a[0]); return null; });
    }

    /** 原版只为怪物和玩家更新挥臂动画。NPC 沿用玩家的挥臂方式。 */
    private void aiStepCore() {
        updateSwingTime();
        super.aiStep();
    }

    private void tickCore() {
        super.tick();
        if (!level().isClientSide) {
            com.gaodynasty.gdynworld.internal.script.ScriptRuntime.tickNpc(this);
            refreshFaction(); // 每刻都对一下：主人换阵营、OP 改阵营，头顶标记马上跟着变
            if (tickCount % 20 == 0) {
                serverSecond();
            }
        }
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        if (!level().isClientSide) {
            com.gaodynasty.gdynworld.internal.npc.data.NpcTable.entityAdded(this, savedData);   // 数据表：建行或接回原来那行
            savedData = null;
        }
    }

    /** 读档时的数据表列，加入世界时交给数据表。 */
    @Nullable
    private CompoundTag savedData;

    @Override
    public void onRemovedFromLevel() {
        super.onRemovedFromLevel();
        if (!level().isClientSide) {
            clearConcurrent();
            com.gaodynasty.gdynworld.internal.script.ScriptRuntime.detachNpc(this);
            com.gaodynasty.gdynworld.internal.npc.data.NpcTable.entityRemoved(this,
                    getRemovalReason() != null ? getRemovalReason() : RemovalReason.DISCARDED);   // 死了删行，其他情况行留着
        }
    }

    // ---- 自主决策（AI 自己要做的事）和「听令」 ----

    /** 当前任务的优先级（{@link com.gaodynasty.gdynworld.api.script.Autonomy}）：闲着 -1，玩家命令 {@code ORDER}，自主的是它自己的。 */
    private int taskPriority = -1;

    public int taskPriority() {
        return task == null ? -1 : taskPriority;
    }

    /** 手上是空的或者只是自主的事（不是玩家的命令）。和听令无关：玩家排队的命令看这个。 */
    private boolean onlyAutonomous() {
        return task == null || taskPriority < com.gaodynasty.gdynworld.api.script.Autonomy.ORDER;
    }

    /** 能不能自己决定做点什么：不在听令，并且手上没有玩家的命令。 */
    public boolean freeToReact() {
        return !obeying() && onlyAutonomous();
    }

    /** 听令（按 H）：只做玩家的命令，不领调度的活、不自动打人、被动技能不自动放（再生这种天赋除外）。同步。 */
    /** 临时不听令（混乱、魅惑这类临时修饰）：玩家下不了命令，队列保留。服务端。 */
    private boolean disobeying;

    public boolean disobeying() {
        return disobeying;
    }

    public void setDisobeying(boolean on) {
        this.disobeying = on;
    }

    public boolean obeying() {
        return entityData.get(DATA_OBEYING);
    }

    public void setObeying(boolean on) {
        if (on == obeying()) {
            return;
        }
        entityData.set(DATA_OBEYING, on);
        if (on && task != null && taskPriority < com.gaodynasty.gdynworld.api.script.Autonomy.ORDER) {
            switchTo(queue.poll(), com.gaodynasty.gdynworld.api.script.Autonomy.ORDER); // 自己在干的事停下
        }
    }

    /**
     * 自主地做一件事（调度的活、条件反射、自动技能、脚本提出的）。按 {@link com.gaodynasty.gdynworld.api.script.Autonomy#beats} 判断
     * 能不能换掉手上的：听令时什么都不做；只有十万火急的能打断玩家命令，被打断的命令放回队首，做完接着做。返回做没做。
     */
    public boolean runAutonomous(NpcTask next, int priority) {
        if (obeying() || !com.gaodynasty.gdynworld.api.script.Autonomy.beats(priority, taskPriority())) {
            return false;
        }
        if (task != null && taskPriority >= com.gaodynasty.gdynworld.api.script.Autonomy.ORDER) {
            NpcTask interrupted = task;
            Slot was = main;
            task = null; // 先摘下来：停下、交出导航，放回队首
            main = null;
            endSlot(was, interrupted);
            queue.addFirst(interrupted); // 玩家的命令：做完这件急事接着做
        }
        switchTo(next, priority);
        return true;
    }

    /** 提交自主任务，按调用方选择的方式进入主任务或并发队列。 */
    public boolean runAutonomous(NpcTask next, int priority, com.gaodynasty.gdynworld.api.script.Autonomy.Dispatch dispatch) {
        return switch (dispatch) {
            case CONCURRENT -> runConcurrent(next, priority);
            case PRIMARY -> runAutonomous(next, priority);
            case AUTO -> {
                long body = next.plannedBody(this);
                yield body == 0 || task != null && (body & task.body()) == 0
                        ? runConcurrent(next, priority)
                        : runAutonomous(next, priority);
            }
        };
    }

    /** 被击中是一种反射事件(e.g。 */
    private void actuallyHurtCore(DamageSource source, float amount) {
        super.actuallyHurt(source, amount);
        if (!level().isClientSide) {
            com.gaodynasty.gdynworld.api.script.Chunks.wake(this);   // 受伤：叫醒所在区块的区块脚本
        }
        if (!level().isClientSide && source.getEntity() instanceof net.minecraft.world.entity.LivingEntity attacker) {
            com.gaodynasty.gdynworld.internal.npc.ai.Reflexes.fire(this, com.gaodynasty.gdynworld.internal.npc.ai.Reflexes.Event.HURT, attacker);
        }
    }

    private void serverSecond() {
        if (task == null) {
            com.gaodynasty.gdynworld.internal.npc.ai.Reflexes.fire(this, com.gaodynasty.gdynworld.internal.npc.ai.Reflexes.Event.IDLE_SECOND, null);
        }
        syncBackpackSize();
    }

    /** 使用背包槽位属性，不再适合的物品被丢弃。 */
    private void syncBackpackSize() {
        int wanted = (int) getAttributeValue(GdynAttributes.BACKPACK_SLOTS);
        if (wanted != backpack.getSlots()) {
            for (ItemStack stack : backpack.resize(wanted)) {
                spawnAtLocation(stack);
            }
        }
    }

    private void onBackpackChanged() {
        if (!level().isClientSide) {
            entityData.set(DATA_BACKPACK_USED, backpack.usedSlots());
            entityData.set(DATA_BACKPACK_SIZE, backpack.getSlots());
        }
    }

    // ---- 任务 ----

    @Nullable
    public NpcTask currentTask() {
        return task;
    }

    /** 取代当前任务并将排队的任务 (一个新的顺序。null = 变得无效). 服务端。 */
    public void setTask(@Nullable NpcTask next) {
        queue.forEach(t -> t.dropped(this));   // 排着没轮到的：撤掉待加入
        queue.clear();
        switchTo(next);
    }

    /** 换任务：玩家的命令是 ORDER 优先级；自己标了 automatic 的老式自主任务算最低。 */
    private void switchTo(@Nullable NpcTask next) {
        switchTo(next, next != null && next.automatic() ? 0 : com.gaodynasty.gdynworld.api.script.Autonomy.ORDER);
    }

    /**
     * Shift-queue:在已经下达的指令之后进行(如果闲置，或者只做它自己选择的事情)。
     */
    public void queueTask(NpcTask next) {
        queueTask(next, null);
    }

    /**
     * 排队。{@code where} 是这一步在地图上画在哪（下命令的地方，比如挖掘框的第一块）：队列自己记，任务不用为排队做任何事；
     * 不给就用任务自己的 {@link NpcTask#displayTarget}。
     */
    public void queueTask(NpcTask next, @Nullable BlockPos where) {
        // 排在末尾的如果是永远不结束的任务（待命、巡逻），新命令顶替它，否则会永远轮不到。
        while (!queue.isEmpty() && queue.peekLast().endless()) {
            NpcTask gone = queue.pollLast();
            gone.dropped(this);
            queueWhere.remove(gone);
        }
        if (onlyAutonomous() || (queue.isEmpty() && task != null && task.endless())) {
            switchTo(next);
        } else {
            queue.add(next);
            if (where != null) {
                queueWhere.put(next, where);
            }
            syncQueue();
        }
    }

    /**
     * Shift 排队：按身体部位排。新命令要的部位和正在做的、排在前面的都不冲突（比如走路时吃东西：腿和手），就作为并发项马上开始；
     * 冲突或者不知道要什么（掩码是 INHERIT）就照常排到队尾。
     */
    public void queueByBody(NpcTask next, @Nullable BlockPos where) {
        long want = next.plannedBody(this);
        if (want != com.gaodynasty.gdynworld.internal.npc.ai.Node.INHERIT && (task != null || !queue.isEmpty())) {
            long busy = task != null ? task.body() : 0;   // 待命这种不结束的也算占着（冲突时照常由排队顶替它）
            for (NpcTask q : queue) {
                long b = q.plannedBody(this);
                busy |= b == com.gaodynasty.gdynworld.internal.npc.ai.Node.INHERIT ? com.gaodynasty.gdynworld.api.script.BodyParts.whole() : b;
            }
            if ((want & busy) == 0 && runConcurrent(next, com.gaodynasty.gdynworld.api.script.Autonomy.ORDER)) {
                return;
            }
        }
        queueTask(next, where);
    }

    /** 排队的每一步画在哪（队列自己记的，按任务对象）。 */
    private final java.util.Map<NpcTask, BlockPos> queueWhere = new java.util.IdentityHashMap<>();

    /** 插到队首：当前的做完（或当前是永远不结束的）马上做它。 */
    public void queueFront(NpcTask next) {
        if (onlyAutonomous() || task != null && task.endless()) {
            NpcTask current = task;
            switchTo(next);
            if (current != null && !current.automatic() && !current.endless()) {
                queue.addFirst(current); // 理论上不会走到这里，保险
            }
        } else {
            queue.addFirst(next);
            syncQueue();
        }
    }

    /** 跳过当前这一步：手上的停下，接着做队列里的下一步（没有下一步就闲着）。 */
    public void skipCurrent() {
        switchTo(queue.poll());
    }

    /** 删掉队列最后一步（没有排队的就停下当前的）。 */
    public void removeLastQueued() {
        if (!queue.isEmpty()) {
            queue.pollLast().dropped(this);
            syncQueue();
        } else {
            setTask(null);
        }
    }

    /** 当前任务加上排队的，按顺序（巡逻把它们做成循环用）。 */
    /**
     * 进屋时把室外的事收起来：排着的队列按顺序拿出来（手上那个就是进屋这件事，做完了不留），NPC 手上清空。
     * 出屋后用 {@link #resumeOrders} 放回去。
     */
    public java.util.List<NpcTask> stashOrders() {
        java.util.List<NpcTask> out = new java.util.ArrayList<>(queue);
        queue.clear();   // 收起来的不算被丢掉：不撤待加入
        switchTo(null);
        return out;
    }

    /** 出屋后接着做收起来的事（按原来的顺序排上）。 */
    public void resumeOrders(java.util.List<NpcTask> orders) {
        for (NpcTask t : orders) {
            queueTask(t);
        }
    }

    public java.util.List<NpcTask> plannedTasks() {
        java.util.List<NpcTask> out = new java.util.ArrayList<>();
        if (task != null && taskPriority >= com.gaodynasty.gdynworld.api.script.Autonomy.ORDER) {
            out.add(task);
        }
        out.addAll(queue);
        return out;
    }

    private void switchTo(@Nullable NpcTask next, int priority) {
        NpcTask old = task;
        Slot oldSlot = main;
        task = null;
        main = null;
        if (old != null) {
            endSlot(oldSlot, old);   // 开始过的停下、交出导航；没开始的撤掉待加入
        }
        taskPriority = next != null ? priority : -1;
        pathPolicy = com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.NONE;
        task = next;
        main = next != null ? new Slot(next, priority, ++slotSeq) : null;
        if (next != null && !arbitrating) {
            grant(main);   // 身体部位空着（或者能抢到）就马上开始；拿不到就等仲裁，拿到才 start
        }
        entityData.set(DATA_ACTIVITY, (byte) (next != null ? next.activity() : NpcActivity.IDLE).ordinal());
        entityData.set(DATA_TARGET, Optional.ofNullable(next != null ? next.displayTarget() : null));
        entityData.set(DATA_PHASE, next != null ? next.phase() : "");
        entityData.set(DATA_TASK_COLOR, next != null ? next.color() : 0);
        syncQueue();
    }

    // ---- 并发执行项和身体资源 ----
    //
    // 主任务和并发项都是一个「执行项」（Slot）：一次拿全要的身体部位才 start / 继续，拿不到就一个都不占、挂在这里等。
    // 每刻的仲裁：① 先记下所有运行中的占用（阶段变了的先放掉旧的）；② 再按优先级（等久了慢慢加，防饿死）、先来后到处理等着的，
    // 能抢的（比占着的人急，或者同是玩家命令、更新的）把占着的暂停；③ 推进拿到部位的并发项。
    // 回调里提交 / 取消的并发项在安全点（仲裁前后）接收。结束、失败、取消、出错、卸载都走同一个清理入口。

    private static final org.slf4j.Logger TASK_LOG = com.mojang.logging.LogUtils.getLogger();
    /** 等这么多刻，排序优先级 +1（最多 +{@value #AGING_CAP}，自主的永远到不了玩家命令那一档）。 */
    private static final int AGING_TICKS = 100;
    private static final int AGING_CAP = 4;

    /** 一个执行项：主任务或并发项。 */
    private static final class Slot {
        final NpcTask task;
        final int priority;
        final long seq;
        boolean started;
        boolean holding;
        long granted;
        /** 被更急的抢走了部位（拿回来时告诉任务恢复）。 */
        boolean preempted;
        boolean cancelled;
        int waited;
        /** 换阶段前占的（重新申请失败时用来交出导航）。 */
        long lastGranted;

        Slot(NpcTask task, int priority, long seq) {
            this.task = task;
            this.priority = priority;
            this.seq = seq;
        }

        int effective() {
            int bonus = Math.min(waited / AGING_TICKS, AGING_CAP);
            int p = priority + bonus;
            int order = com.gaodynasty.gdynworld.api.script.Autonomy.ORDER;
            return priority < order ? Math.min(p, order - 1) : p;
        }
    }

    @Nullable
    private Slot main;
    private final java.util.List<Slot> concurrent = new java.util.ArrayList<>();
    /** 仲裁途中（回调里）提交的并发项：安全点再收。 */
    private final java.util.List<Slot> incoming = new java.util.ArrayList<>();
    private long slotSeq;
    private boolean arbitrating;

    /**
     * 并发地做一件事，不打断主任务（主任务结束才推进队列，这不影响队列）。要的身体部位被占着时：比占着的急（或同是玩家命令、更新的）
     * 就把占着的暂停，否则等它让出。听令时只接受玩家命令的（{@code ORDER} 及以上）。
     */
    public boolean runConcurrent(NpcTask t, int priority) {
        if (obeying() && priority < com.gaodynasty.gdynworld.api.script.Autonomy.ORDER) {
            return false;
        }
        Slot s = new Slot(t, priority, ++slotSeq);
        if (arbitrating) {
            incoming.add(s);
        } else {
            concurrent.add(s);
            grant(s);
        }
        return true;
    }

    /** 取消一个并发项（回调里调也安全：安全点再清）。 */
    public void cancelConcurrent(NpcTask t) {
        for (Slot s : concurrent) {
            if (s.task == t) {
                s.cancelled = true;
            }
        }
        incoming.removeIf(s -> {
            if (s.task == t) {
                s.task.dropped(this);
                return true;
            }
            return false;
        });
        if (!arbitrating) {
            safePoint();
        }
    }

    public boolean hasConcurrent() {
        return !concurrent.isEmpty() || !incoming.isEmpty();
    }

    /** 大脑每刻调：仲裁、推进并发项，再推进主任务（主任务出错也在这里统一清理）。 */
    void tickTasks() {
        boolean mainMayRun = tickConcurrent();
        NpcTask t = task;
        if (t == null || !mainMayRun) {
            return;
        }
        boolean done;
        try {
            done = t.tick(this);
        } catch (RuntimeException e) {
            TASK_LOG.error("NPC task {} failed while running", t.getClass().getName(), e);
            mainFailed(t);
            return;
        }
        if (done) {
            finishTask(t);
        }
    }

    /** 仲裁并推进并发项。返回主任务这一刻能不能推进（拿到了它要的部位）。 */
    boolean tickConcurrent() {
        arbitrating = true;
        try {
            safePoint();
            // ① 运行中的占用：要的没变就继续占；阶段变了先放掉旧的，下面统一重新申请
            java.util.List<Slot> phaseChanged = new java.util.ArrayList<>();
            for (Slot s : slots()) {
                if (s.holding && s.task.plannedBody(this) != s.granted) {
                    phaseChanged.add(s);
                    s.lastGranted = s.granted;
                    s.holding = false;   // 先放掉旧阶段的（导航先不停：多半马上又拿到）
                    s.granted = 0;
                }
            }
            // ② 等着的：优先级（含等待加成）高的先，同级先来后到
            java.util.List<Slot> waiting = new java.util.ArrayList<>();
            for (Slot s : slots()) {
                if (!s.holding) {
                    waiting.add(s);
                }
            }
            waiting.sort(java.util.Comparator.comparingInt(Slot::effective).reversed().thenComparingLong(s -> s.seq));
            for (Slot s : waiting) {
                if (!s.cancelled && (s == main || concurrent.contains(s)) && !grant(s)) {
                    s.waited++;
                }
            }
            for (Slot s : phaseChanged) {
                if (!s.holding) {   // 新阶段的部位没拿到：这才真的暂停，占过腿的交出导航
                    if ((s.lastGranted & com.gaodynasty.gdynworld.api.script.BodyParts.LEGS.bit()) != 0) {
                        getNavigation().stop();
                    }
                    s.preempted = true;
                }
            }
            // ③ 推进拿到部位的并发项
            for (Slot s : java.util.List.copyOf(concurrent)) {
                if (!s.holding || s.cancelled) {
                    continue;
                }
                boolean done;
                try {
                    done = s.task.tick(this);
                } catch (RuntimeException e) {
                    TASK_LOG.error("NPC concurrent task {} failed while running", s.task.getClass().getName(), e);
                    s.cancelled = true;
                    fail("fail.gdynworld.task_error");
                    continue;
                }
                if (done) {
                    if (!s.task.succeeded() && s.task.failReason() != null) {
                        fail(s.task.failReason());
                    }
                    s.cancelled = true;   // 安全点统一停下、放掉部位
                }
            }
            safePoint();
        } finally {
            arbitrating = false;
        }
        if (main != null && !main.holding) {
            grant(main);   // 回调里换了主任务：安全点之后马上试一次
        }
        return main != null && main.holding;
    }

    private java.util.List<Slot> slots() {
        java.util.List<Slot> all = new java.util.ArrayList<>(concurrent.size() + 1);
        if (main != null) {
            all.add(main);
        }
        all.addAll(concurrent);
        return all;
    }

    /** 安全点：收下回调里提交的，清掉结束 / 取消的。 */
    private void safePoint() {
        if (!incoming.isEmpty()) {
            concurrent.addAll(incoming);
            incoming.clear();
        }
        for (var it = concurrent.iterator(); it.hasNext(); ) {
            Slot s = it.next();
            if (s.cancelled) {
                it.remove();
                endSlot(s, s.task);
            }
        }
    }

    /** {@code w} 比占着的 {@code h} 急吗：优先级（含等待加成）赢，或者同是玩家命令、更新的。 */
    private static boolean wins(Slot w, Slot h) {
        if (com.gaodynasty.gdynworld.api.script.Autonomy.beats(w.effective(), h.priority)) {
            return true;
        }
        return w.priority >= com.gaodynasty.gdynworld.api.script.Autonomy.ORDER && w.priority >= h.priority && w.seq > h.seq;
    }

    /**
     * 一次拿全 {@code w} 要的部位：被占着的部位全都能抢才抢（把占着的暂停、交出导航），否则一个都不拿。拿到了第一次就 start（出错统一清理），
     * 被抢过的告诉它恢复。返回拿没拿到。
     */
    private boolean grant(@Nullable Slot w) {
        if (w == null || w.holding) {
            return w != null;
        }
        long need = w.task.plannedBody(this);   // 还没开始的（加入任务前）按预计的部位申请，不默认全身
        java.util.List<Slot> conflicting = new java.util.ArrayList<>();
        for (Slot h : slots()) {
            if (h != w && h.holding && (h.granted & need) != 0) {
                conflicting.add(h);
            }
        }
        for (Slot h : conflicting) {
            if (!wins(w, h)) {
                return false;
            }
        }
        for (Slot h : conflicting) {
            release(h);
            h.preempted = true;
        }
        w.holding = true;
        w.granted = need;
        w.waited = 0;
        if (!w.started) {
            w.started = true;
            try {
                w.task.start(this);
            } catch (RuntimeException e) {
                TASK_LOG.error("NPC task {} failed to start", w.task.getClass().getName(), e);
                if (w == main) {
                    mainFailed(w.task);
                } else {
                    w.cancelled = true;
                    fail("fail.gdynworld.task_error");
                    if (!arbitrating) {
                        safePoint();
                    }
                }
                return false;
            }
        } else if (w.preempted) {
            w.preempted = false;
            try {
                w.task.resumed(this);   // 恢复原动作或重算路径
            } catch (RuntimeException e) {
                TASK_LOG.error("NPC task {} failed to resume", w.task.getClass().getName(), e);
            }
        }
        return true;
    }

    /** 放掉一个执行项占的部位（占着腿的交出导航）。 */
    private void release(Slot s) {
        if (s.holding && (s.granted & com.gaodynasty.gdynworld.api.script.BodyParts.LEGS.bit()) != 0) {
            getNavigation().stop();
        }
        s.holding = false;
        s.granted = 0;
    }

    /** 统一的结束清理：开始过的 stop（出错也不影响清理），没开始的撤掉待加入；放掉部位。 */
    private void endSlot(@Nullable Slot s, NpcTask t) {
        if (s != null) {
            release(s);
        }
        if (s == null || s.started) {
            try {
                t.stop(this);
            } catch (RuntimeException e) {
                TASK_LOG.error("NPC task {} failed to stop", t.getClass().getName(), e);
            }
        } else {
            t.dropped(this);
        }
    }

    /** 主任务出错：清理，告诉玩家，接着做队列里的下一步。 */
    private void mainFailed(NpcTask t) {
        if (task != t) {
            return;
        }
        fail("fail.gdynworld.task_error");
        switchTo(queue.poll());
    }

    /** 清掉并发项（实体卸载、死亡时）。 */
    void clearConcurrent() {
        incoming.forEach(s -> s.task.dropped(this));
        incoming.clear();
        java.util.List<Slot> all = java.util.List.copyOf(concurrent);
        concurrent.clear();
        for (Slot s : all) {
            endSlot(s, s.task);
        }
    }

    /** 在完成任务时，大脑调用：下一个排队开始。 */
    void finishTask(NpcTask finished) {
        if (task == finished) {
            if (!finished.succeeded() && finished.failReason() != null) {
                fail(finished.failReason());
            }
            switchTo(queue.poll());
        }
    }

    /** 排队的一步画在哪：下命令时记下的位置，没有就问任务自己。 */
    @Nullable
    private BlockPos queuedPos(NpcTask t) {
        BlockPos at = t.displayTarget();
        return at != null ? at : queueWhere.get(t);
    }

    /** 没有位置的一步（原地的技能、进食）。 */
    private static final long NO_POS = Long.MIN_VALUE;

    private void syncQueue() {
        queueWhere.keySet().removeIf(t -> queue.stream().noneMatch(q -> q == t)); // 不在队列里的不记了
        taskMarks.keySet().removeIf(t -> t != task && queue.stream().noneMatch(q -> q == t));
        net.minecraft.nbt.ListTag marks = new net.minecraft.nbt.ListTag();
        // 每一步都发（原地的也发，位置记成 NO_POS），客户端画编号时把原地的几步叠在上一站。
        long[] packed = new long[queue.size()];
        int[] colors = new int[queue.size()];
        net.minecraft.nbt.ListTag labels = new net.minecraft.nbt.ListTag();
        int i = 0;
        for (NpcTask t : queue) {
            BlockPos p = queuedPos(t);
            packed[i] = p != null ? p.asLong() : NO_POS;
            colors[i] = t.color() != 0 ? t.color() : t.activity().ordinal(); // 自定义颜色（ARGB），或活动类型的序号（小于 256）
            labels.add(net.minecraft.nbt.StringTag.valueOf(t.label()));
            marks.add(net.minecraft.nbt.StringTag.valueOf(taskMarks.getOrDefault(t, "")));
            i++;
        }
        CompoundTag tag = new CompoundTag();
        tag.putLongArray("p", packed);
        tag.putIntArray("c", colors);
        tag.put("l", labels);
        tag.putString("cl", task != null ? task.label() : "");
        tag.put("m", marks);
        tag.putString("cm", task != null ? taskMarks.getOrDefault(task, "") : "");
        tag.putBoolean("busy", task != null);
        if (!tag.equals(entityData.get(DATA_QUEUE))) {
            entityData.set(DATA_QUEUE, tag);
        }
    }

    /** 排队的一步（客户端看的）：位置（原地的是 null）、颜色（ARGB，或活动序号）、名字的语言键。 */
    public record QueueStep(@Nullable BlockPos pos, int color, String label, java.util.Set<String> marks) {}

    /** 下命令时带的修饰（只给客户端画目标点样式用；任务出了队列就忘掉）。 */
    private final java.util.Map<NpcTask, String> taskMarks = new java.util.IdentityHashMap<>();

    /** 引擎用：记下这个命令带的修饰。 */
    public void markTask(NpcTask t, java.util.Set<String> modifiers) {
        if (modifiers.isEmpty()) {
            taskMarks.remove(t);
        } else {
            taskMarks.put(t, String.join(",", modifiers));
        }
    }

    private static java.util.Set<String> splitMarks(String s) {
        return s.isEmpty() ? java.util.Set.of() : java.util.Set.of(s.split(","));
    }

    /** 当前这一步带的修饰（同步）。 */
    public java.util.Set<String> taskMarks() {
        return splitMarks(entityData.get(DATA_QUEUE).getString("cm"));
    }

    /** 排队的每一步，按顺序（同步）。 */
    public java.util.List<QueueStep> queueSteps() {
        CompoundTag tag = entityData.get(DATA_QUEUE);
        long[] packed = tag.getLongArray("p");
        int[] colors = tag.getIntArray("c");
        net.minecraft.nbt.ListTag labels = tag.getList("l", net.minecraft.nbt.Tag.TAG_STRING);
        net.minecraft.nbt.ListTag marks = tag.getList("m", net.minecraft.nbt.Tag.TAG_STRING);
        java.util.List<QueueStep> out = new java.util.ArrayList<>(packed.length);
        for (int i = 0; i < packed.length; i++) {
            out.add(new QueueStep(packed[i] != NO_POS ? BlockPos.of(packed[i]) : null, i < colors.length ? colors[i] : 0,
                    i < labels.size() ? labels.getString(i) : "", i < marks.size() ? splitMarks(marks.getString(i)) : java.util.Set.of()));
        }
        return out;
    }

    /** 当前这一步的名字（语言键，同步）。 */
    public String taskLabel() {
        return entityData.get(DATA_QUEUE).getString("cl");
    }

    /** 手上有没有事（同步）。 */
    public boolean busy() {
        return entityData.get(DATA_QUEUE).getBoolean("busy");
    }

    @Override
    protected net.minecraft.world.entity.ai.navigation.PathNavigation createNavigation(Level level) {
        return new com.gaodynasty.gdynworld.internal.npc.ai.path.NpcNavigation(this, level);
    }

    public com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy pathPolicy() {
        return pathPolicy;
    }

    /** 任务设定在 {@code start}: NPC可以挖掘/放置在路上 (见 PathPolicy). */
    public void setPathPolicy(com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy policy) {
        this.pathPolicy = policy;
    }

    /** 步骤目前的任务正在进行 (语言键。同步). */
    public String phase() {
        return entityData.get(DATA_PHASE);
    }

    /** 当前任务的颜色（ARGB，0 = 按活动类型），同步。 */
    public int taskColor() {
        return entityData.get(DATA_TASK_COLOR);
    }

    /** 保持同步的路径点与任务相匹配 (e.g.挖掘从一个方块到一个方块). */
    void refreshTaskTarget() {
        Optional<BlockPos> target = Optional.ofNullable(task != null ? task.displayTarget() : null);
        if (!entityData.get(DATA_TARGET).equals(target)) {
            entityData.set(DATA_TARGET, target);
        }
        // 清路动作如挖掘、搭桥或跳跃，优先于当前任务步骤显示。
        var clearing = getNavigation() instanceof com.gaodynasty.gdynworld.internal.npc.ai.path.NpcNavigation nav ? nav.currentAction() : null;
        String phase = clearing != null ? clearing.phase : task != null ? task.phase() : "";
        if (!entityData.get(DATA_PHASE).equals(phase)) {
            entityData.set(DATA_PHASE, phase);
        }
        byte activity = (byte) (task != null ? task.activity() : NpcActivity.IDLE).ordinal();
        if (entityData.get(DATA_ACTIVITY) != activity) {
            entityData.set(DATA_ACTIVITY, activity); // 任务可以在行走和工作之间切换e.g
        }
    }

    public NpcActivity activity() {
        return NpcActivity.byId(entityData.get(DATA_ACTIVITY));
    }

    /** 目前任务的目的地 (同步，为 路径点行),或 null. */
    @Nullable
    public BlockPos taskTarget() {
        return entityData.get(DATA_TARGET).orElse(null);
    }

    // ---- 掠夺 ----

    /** 把物品放进背包里，返回不合适的东西。 */
    public ItemStack storeLoot(ItemStack stack) {
        return backpack.insert(stack);
    }

    /**
     * 国家计生委取货如原版暴徒(Mob#aiStep:走过他们，拾货延迟，mobGriefing规则),但用手而不是手放在背包里。
     */
    @Override
    public boolean canPickUpLoot() {
        return !hooked(H_CAN_PICK_UP_LOOT)
                || this.<Boolean>hook(H_CAN_PICK_UP_LOOT, new Object[0], args -> true);
    }

    @Override
    public boolean wantsToPickUp(ItemStack stack) {
        if (!hooked(H_WANTS_TO_PICK_UP)) {
            return wantsToPickUpCore(stack);
        }
        return this.<Boolean>hook(H_WANTS_TO_PICK_UP, new Object[]{stack}, args -> wantsToPickUpCore((ItemStack) args[0]));
    }

    private boolean wantsToPickUpCore(ItemStack stack) {
        return net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(backpack, stack, true).getCount() < stack.getCount();
    }

    private void pickUpItemCore(ItemEntity entity) {
        ItemStack stack = entity.getItem();
        ItemStack rest = backpack.insert(stack.copy());
        int taken = stack.getCount() - rest.getCount();
        if (taken <= 0) {
            return;
        }
        onItemPickup(entity); // 原版：前进触发器，猪林式回调
        take(entity, taken); // 播放原版拾取动画和音效。
        if (rest.isEmpty()) {
            entity.discard();
        } else {
            entity.setItem(rest);
        }
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean recentlyHit) {
        if (!hooked(H_DROP_CUSTOM_DEATH_LOOT)) {
            dropCustomDeathLootCore(level, source, recentlyHit);
            return;
        }
        hook(H_DROP_CUSTOM_DEATH_LOOT, new Object[]{level, source, recentlyHit}, args -> {
            dropCustomDeathLootCore((ServerLevel) args[0], (DamageSource) args[1], (Boolean) args[2]);
            return null;
        });
    }

    private void dropCustomDeathLootCore(ServerLevel level, DamageSource source, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, source, recentlyHit);
        // 穿过原版滴，所以LivingDropsEvent(和我们的"Lot to killer's package")适用。
        for (ItemStack stack : backpack.takeAll()) {
            spawnAtLocation(stack);
        }
    }

    /** 原版暴徒默认拒绝 BODY槽位。NPC可以穿上机身盔甲 (狼盔甲等). */
    @Override
    public boolean canUseSlot(EquipmentSlot slot) {
        return !hooked(H_CAN_USE_SLOT)
                || this.<Boolean>hook(H_CAN_USE_SLOT, new Object[]{slot}, args -> true);
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return hooked(H_REMOVE_WHEN_FAR_AWAY)
                && this.<Boolean>hook(H_REMOVE_WHEN_FAR_AWAY, new Object[]{distanceToClosestPlayer}, args -> false);
    }

    // ---- 保存 ----

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.put("Backpack", backpack.serializeNBT(registryAccess()));
        if (!level().isClientSide && com.gaodynasty.gdynworld.internal.npc.data.NpcTable.exists(getUUID())) {
            // 数据表里的列（饱食度这类附属注册的）跟着实体存
            tag.put(com.gaodynasty.gdynworld.internal.npc.data.NpcTable.SAVE_KEY,
                    com.gaodynasty.gdynworld.internal.npc.data.NpcTable.saveColumns(com.gaodynasty.gdynworld.internal.npc.data.NpcTable.row(this)));
        }
        tag.put("Scripts", attachments.save());
        if (owner != null) {
            tag.putUUID("Owner", owner);
        }
        if (factionOverride != null) {
            tag.putString("Faction", factionOverride.getName());
        }
        tag.putBoolean("Obeying", obeying());
    }

    // ---- 阵营 ----

    @Nullable
    public java.util.UUID owner() {
        return owner;
    }

    public void setOwner(@Nullable java.util.UUID owner) {
        this.owner = owner;
        refreshFaction();
    }

    /** 只给「住户显示」的假 NPC 用：0 站，1 坐，2 躺（模型据此摆姿势）。 */
    public byte displayPose;

    /** 临时阵营（{@code Modifiers} 结算出的有效值，不存档）：有临时阵营时敌友、阵营标记都按它；null 值表示临时无阵营。 */
    private boolean temporaryFactionSet;
    @Nullable
    private net.minecraft.world.item.DyeColor temporaryFaction;

    /** 引擎用（{@code Modifiers}）：设置 / 清掉临时阵营的有效值。基础阵营（存档的）不变。 */
    public void setTemporaryFaction(boolean set, @Nullable net.minecraft.world.item.DyeColor color) {
        this.temporaryFactionSet = set;
        this.temporaryFaction = set ? color : null;
        refreshFaction();
    }

    /** 单独指定的阵营（没有就是 null，跟随主人）。 */
    @Nullable
    public net.minecraft.world.item.DyeColor factionOverrideValue() {
        return factionOverride;
    }

    /** 单独指定阵营；null 表示改回跟随主人。 */
    public void setFactionOverride(@Nullable net.minecraft.world.item.DyeColor color) {
        this.factionOverride = color;
        refreshFaction();
    }

    /** 所属阵营（两端都可用）；null 表示没有阵营。 */
    @Nullable
    public net.minecraft.world.item.DyeColor faction() {
        int id = entityData.get(DATA_FACTION);
        return id >= 0 ? net.minecraft.world.item.DyeColor.byId(id) : null;
    }

    /**
     * 归属键（仅服务端），和建筑、领地用的是同一套：有阵营是 "f:颜色"，没阵营但有主人是 "p:主人UUID"，无主是空字符串。
     */
    public String ownerKey() {
        if (temporaryFactionSet) {   // 临时阵营：敌友按它（主人不变）
            return temporaryFaction != null ? "f:" + temporaryFaction.getName() : "";
        }
        if (factionOverride != null) {
            return "f:" + factionOverride.getName();
        }
        if (owner == null || getServer() == null) {
            return "";
        }
        return com.gaodynasty.gdynworld.internal.faction.Factions.get(getServer()).ownerKey(owner);
    }

    /** 重新算一遍所属阵营并同步给客户端（主人换阵营后，跟随主人的 NPC 一秒内跟着变）。 */
    public void refreshFaction() {
        if (getServer() == null) {
            return;
        }
        net.minecraft.world.item.DyeColor c = temporaryFactionSet ? temporaryFaction : factionOverride != null ? factionOverride
                : com.gaodynasty.gdynworld.internal.faction.Factions.get(getServer()).of(owner);
        byte id = (byte) (c != null ? c.getId() : -1);
        if (entityData.get(DATA_FACTION) != id) {
            entityData.set(DATA_FACTION, id);
        }
    }

    // ---- 失败原因 ----

    /**
     * 这个 NPC 做某件事失败了：记下原因（悬停信息里显示），头顶冒一句，并告诉它的主人（控制界面光标旁弹红字）。
     * {@code key} 是语言键，{@code args} 是填进去的参数。
     */
    public void fail(String key, Object... args) {
        if (level().isClientSide) {
            return;
        }
        String[] texts = new String[args.length];
        for (int i = 0; i < args.length; i++) {
            texts[i] = String.valueOf(args[i]);
        }
        entityData.set(DATA_FAIL, key + (texts.length > 0 ? "|" + String.join("|", texts) : ""));
        lastFailAt = level().getGameTime();
        com.gaodynasty.gdynworld.internal.network.FailPayload.toOwner(this, key, texts);
    }

    /** 最近一次失败的原因（语言键和参数用 | 隔开），没有就是空字符串。两端都可用。 */
    public String lastFailure() {
        return entityData.get(DATA_FAIL);
    }

    private long lastFailAt = -1;

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Backpack")) {
            backpack.deserializeNBT(registryAccess(), tag.getCompound("Backpack"));
        }
        savedData = tag.getCompound(com.gaodynasty.gdynworld.internal.npc.data.NpcTable.SAVE_KEY);   // 加入世界时交给数据表
        attachments.load(tag.getCompound("Scripts"));
        owner = tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
        factionOverride = tag.contains("Faction") ? net.minecraft.world.item.DyeColor.byName(tag.getString("Faction"), null) : null;
        entityData.set(DATA_OBEYING, tag.getBoolean("Obeying"));
    }

    // ---- 配件 (两侧有效) ----

    @Override
    public net.neoforged.neoforge.items.IItemHandlerModifiable inventory() {
        return backpack();
    }

    /** 它到达方块的距离：原版 block_interaction_range属性 (4.5默认，像一个播放器). */
    public double blockReach() {
        return getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.BLOCK_INTERACTION_RANGE);
    }

    public NpcBackpack backpack() {
        return backpack;
    }

    /** 附加脚本名称 (服务器). */
    public com.gaodynasty.gdynworld.internal.script.AttachmentList attachments() {
        return attachments;
    }


    public int backpackUsed() {
        return entityData.get(DATA_BACKPACK_USED);
    }

    public int backpackSize() {
        return entityData.get(DATA_BACKPACK_SIZE);
    }
}
