package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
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
public class GdynNpc extends NpcVanillaHooks implements com.gaodynasty.gdynworld.internal.api.InventoryHolder, com.gaodynasty.gdynworld.internal.exec.Arbiter.Obeys {
    /** Lang 步骤的密钥，当前的任务正在展开。 */
    private static final EntityDataAccessor<String> DATA_PHASE = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.STRING);
    /** 在排队的订单引领 ({@code "p"}:包装方块位置),用于路径点链。 */
    // Only the initial value is shared. Its map rejects every mutation; copy() yields a mutable tag.
    private static final CompoundTag EMPTY_SYNC = new CompoundTag(java.util.Map.of()) {};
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
    /** 外观模型 ID（空 = 默认人形）。客户端按 ID 找模型适配器（见 {@code ClientModels}）。 */
    private static final EntityDataAccessor<String> DATA_MODEL = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.STRING);
    /** 碰撞箱宽、高（0 = 默认人形大小）。服务端和客户端同一份，原版按它算碰撞、寻路、选取。 */
    /** 皮肤贴图 ID（空 = 默认）：内置资源 ID 或外置 {@code local:skins/名字}。 */
    private static final EntityDataAccessor<String> DATA_SKIN = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.STRING);
    /** 披风贴图 ID（空 = 没有）。 */
    private static final EntityDataAccessor<String> DATA_CAPE = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.STRING);
    /** 多体节：{kind, params, base}（base = 预留的第一个部件网络 ID），空 = 没有。 */
    private static final EntityDataAccessor<CompoundTag> DATA_BODY = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.COMPOUND_TAG);
    /** 标签（逗号分隔），给客户端看（比如小弟图标）。权威在数据表。 */
    private static final EntityDataAccessor<String> DATA_TAGS = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Float> DATA_WIDTH = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_HEIGHT = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.FLOAT);

    /** 主人：生成它的玩家。null 表示无主（旧存档里的 NPC），谁都能指挥，不和任何人敌对。 */
    @Nullable
    private java.util.UUID owner;
    /** 单独指定的阵营（OP 改阵营）。factionOverrideSet=false 表示跟随主人的阵营；true 且 null 表示显式无阵营。 */
    private boolean factionOverrideSet;
    @Nullable
    private net.minecraft.world.item.DyeColor factionOverride;

    private final NpcBackpack backpack = new NpcBackpack(9, this::onBackpackChanged);
    /** 在世界中可能发生什么变化才能到达某个地方 (由当前任务设置。在每个任务变化上重新设置). */
    private com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy pathPolicy = com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.NONE;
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
    /** 战斗选招刚用过的招（招的键 → 用的游戏刻），效用选择器按它减分防连放。不存档。 */
    public final it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap<Object> recentPicks = new it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap<>(4);
    /** 钩子表（按 Hooks 的回调编号）。没有任何钩子时是 null，回调里只判一次空。服务端由脚本运行时设。 */
    @Nullable
    public Object[] hookChains;

    // Mob may initialize the observed equipment lists before subclass fields are initialized.
    private NpcDirty dirtyState;

    @Override
    protected BlockPos getOnPos(float offset) {
        // The vanilla fence/wall branch can only change Y. At identical Y both outcomes
        // are the supporting cell, including edge contacts where its X/Z differ from ours.
        if (getClass() == GdynNpc.class && mainSupportingBlockPos.isPresent()
                && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.reactiveOptimization()
                && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.fastGround(true, true)
                && level() instanceof net.minecraft.server.level.ServerLevel server && server.getServer().isSameThread()) {
            var support = mainSupportingBlockPos.get();
            if (offset > 1.0E-5F && support.getY() == Mth.floor(position().y - offset))
                return com.gaodynasty.gdynworld.internal.physics.space.FarZone.supportCell(this, offset, support);
        }
        return super.getOnPos(offset);
    }
    public final com.gaodynasty.gdynworld.internal.physics.movement.FlatGround.Proof airProof =
            new com.gaodynasty.gdynworld.internal.physics.movement.FlatGround.Proof();
    public final com.gaodynasty.gdynworld.internal.physics.movement.FlatGround.Proof floorProof =
            new com.gaodynasty.gdynworld.internal.physics.movement.FlatGround.Proof();
    public com.gaodynasty.gdynworld.internal.physics.movement.FlatGround.Proof sweepProof;
    public final NpcDirty dirtyState() {
        if (dirtyState == null) dirtyState = new NpcDirty();
        return dirtyState;
    }

    @Override
    public double getAttributeValue(net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> key) {
        int bit = key == Attributes.FOLLOW_RANGE ? 1 : key == Attributes.MOVEMENT_SPEED ? 2 : key == Attributes.MAX_HEALTH ? 4 : 0;
        if (bit != 0 && getClass() == GdynNpc.class && level() instanceof net.minecraft.server.level.ServerLevel server
                && server.getServer().isSameThread() && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.reactiveOptimization())
            return dirtyState().attribute(getAttributes(), key, bit);
        return super.getAttributeValue(key);
    }

    private static final EquipmentSlot[] EQUIPMENT_SLOTS = EquipmentSlot.values();

    public GdynNpc(EntityType<? extends GdynNpc> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        // NPC齿轮永远不会在死亡时丢失(原版暴徒只把它丢掉并损坏)。
        for (EquipmentSlot slot : EQUIPMENT_SLOTS) {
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
                .add(GdynAttributes.WEAR_MULTIPLIER)
                .add(Attributes.FLYING_SPEED, 0.4);   // 飞行移动方式用（原版 FlyingMoveControl 读它）
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_PHASE, "");
        builder.define(DATA_QUEUE, EMPTY_SYNC);
        builder.define(DATA_BACKPACK_USED, 0);
        builder.define(DATA_BACKPACK_SIZE, 9);
        builder.define(DATA_ACTIVITY, (byte) NpcActivity.IDLE.ordinal());
        builder.define(DATA_TARGET, Optional.empty());
        builder.define(DATA_FACTION, (byte) -1);
        builder.define(DATA_FAIL, "");
        builder.define(DATA_OBEYING, false);
        builder.define(DATA_TASK_COLOR, 0);
        builder.define(DATA_MODEL, "");
        builder.define(DATA_SKIN, "");
        builder.define(DATA_CAPE, "");
        builder.define(DATA_BODY, EMPTY_SYNC);
        builder.define(DATA_TAGS, "");
        builder.define(DATA_WIDTH, 0.0F);
        builder.define(DATA_HEIGHT, 0.0F);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new NpcBrainGoal(this));
        goalSelector.addGoal(1, new NpcBrainGoal.Busy(this));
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

    /** 换上脚本的回调表。 */
    public void hooks(Object[] chains) {
        hookChains = chains;
        if (chains != null && (chains[H_CAN_BE_COLLIDED_WITH] != null || chains[H_CAN_COLLIDE_WITH] != null)) com.gaodynasty.gdynworld.internal.entity.Hard.rigidNpcs();
    }

    @Override
    boolean hooked(int id) {
        // 脚本钩子只在主线程跑：后台线程（寻路等）上读 NPC 一律走原版
        return hookChains != null && hookChains[id] != null && !com.gaodynasty.gdynworld.internal.concurrent.Workers.onWorker();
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

    /** Same scripted jump strength as the actual ground jump, in blocks/tick. */
    public float plannedJumpPower() { return getJumpPower(); }

    @Override
    public void jumpFromGround() {
        if (!hooked(H_JUMP_FROM_GROUND)) {
            super.jumpFromGround();
            return;
        }
        Hooks.callVoid0(this, H_JUMP_FROM_GROUND, GdynNpc::originalJumpFromGround);
    }

    private void originalJumpFromGround() { super.jumpFromGround(); }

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
        return Hooks.callBool0(this, H_CAN_BE_COLLIDED_WITH, GdynNpc::originalCanBeCollidedWith);
    }

    private boolean originalCanBeCollidedWith() { return super.canBeCollidedWith(); }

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
        return Hooks.callBool0(this, H_CAN_BE_HIT_BY_PROJECTILE, GdynNpc::originalCanBeHitByProjectile);
    }

    private boolean originalCanBeHitByProjectile() { return super.canBeHitByProjectile(); }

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
        Hooks.callVoid0(this, H_STOP_USING_ITEM, GdynNpc::originalStopUsingItem);
    }

    private void originalStopUsingItem() { super.stopUsingItem(); }

    @Override
    protected void completeUsingItem() {
        if (!hooked(H_COMPLETE_USING_ITEM)) {
            super.completeUsingItem();
            return;
        }
        Hooks.callVoid0(this, H_COMPLETE_USING_ITEM, GdynNpc::originalCompleteUsingItem);
    }

    private void originalCompleteUsingItem() { super.completeUsingItem(); }

    @Override
    public void releaseUsingItem() {
        if (!hooked(H_RELEASE_USING_ITEM)) {
            super.releaseUsingItem();
            return;
        }
        Hooks.callVoid0(this, H_RELEASE_USING_ITEM, GdynNpc::originalReleaseUsingItem);
    }

    private void originalReleaseUsingItem() { super.releaseUsingItem(); }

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
        return Hooks.callDouble0(this, H_FOLLOW_LEASH_SPEED, GdynNpc::originalFollowLeashSpeed);
    }

    private double originalFollowLeashSpeed() { return super.followLeashSpeed(); }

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
        return Hooks.callBool0(this, H_IS_PANICKING, GdynNpc::originalIsPanicking);
    }

    private boolean originalIsPanicking() { return super.isPanicking(); }

    @Override
    public boolean isPathFinding() {
        if (!hooked(H_IS_PATH_FINDING)) {
            return super.isPathFinding();
        }
        return Hooks.callBool0(this, H_IS_PATH_FINDING, GdynNpc::originalIsPathFinding);
    }

    private boolean originalIsPathFinding() { return super.isPathFinding(); }

    @Override
    protected boolean shouldStayCloseToLeashHolder() {
        if (!hooked(H_SHOULD_STAY_CLOSE_TO_LEASH_HOLDER)) {
            return super.shouldStayCloseToLeashHolder();
        }
        return Hooks.callBool0(this, H_SHOULD_STAY_CLOSE_TO_LEASH_HOLDER, GdynNpc::originalShouldStayCloseToLeashHolder);
    }

    private boolean originalShouldStayCloseToLeashHolder() { return super.shouldStayCloseToLeashHolder(); }

    @Override
    public void aiStep() {
        if (!hooked(H_AI_STEP)) { aiStepCore(); return; }
        Hooks.callVoid0(this, H_AI_STEP, GdynNpc::aiStepCore);
    }

    @Override
    public void tick() {
        if (!level().isClientSide && NpcClock.paused()) {   // OP 暂停了 NPC 时间：整个实体刻都不走
            return;
        }
        if (!hooked(H_TICK)) {
            tickCore();
        } else {
            Hooks.callVoid0(this, H_TICK, GdynNpc::tickCore);
        }
        if (body != null && !isRemoved()) {
            body.tick(this);   // 两端各排一次节
        }
        if (!level().isClientSide && isAlive() && !isRemoved()) {
            tickEquippedScriptItems();
        }
    }

    /** 驱动 NPC 主手、副手及护甲槽中脚本物品的 {@code onTick} 回调。 */
    private void tickEquippedScriptItems() {
        if (dirtyState != null && dirtyState.skipScriptItems()) return;
        for (EquipmentSlot slot : EQUIPMENT_SLOTS) {
            ItemStack st = getItemBySlot(slot);
            if (!st.isEmpty() && st.getItem() instanceof com.gaodynasty.gdynworld.internal.slot.content.SlotItem) {
                st.inventoryTick(level(), this, slot.ordinal(), slot == EquipmentSlot.MAINHAND);
            }
        }
    }

    // ---- 多体节（NeoForge PartEntity，和末影龙一样）----

    @org.jetbrains.annotations.Nullable
    private com.gaodynasty.gdynworld.internal.npc.body.NpcBodyState body;

    @org.jetbrains.annotations.Nullable
    public com.gaodynasty.gdynworld.internal.npc.body.NpcBodyState body() {
        return body;
    }

    /** 设体节（服务端；空种类 = 去掉）：按节数从全局实体计数器预留一段连号 ID，同步给客户端。 */
    public void setBody(String kind, CompoundTag params) {
        if (level().isClientSide) {
            return;
        }
        if (kind.isEmpty()) {
            if (!entityData.get(DATA_BODY).isEmpty()) entityData.set(DATA_BODY, EMPTY_SYNC);
            return;
        }
        int n = Math.min(64, com.gaodynasty.gdynworld.api.script.NpcBody.create(kind, params).segments().size());
        CompoundTag t = n == 0 ? EMPTY_SYNC : new CompoundTag();
        if (n > 0) {
            t.putString("kind", kind);
            t.put("params", params);
            t.putInt("base", ENTITY_COUNTER.getAndAdd(n) + 1);
        }
        entityData.set(DATA_BODY, t);
    }

    private void rebuildBody() {
        if (body != null) {
            for (var p : body.parts()) {
                unregisterPart(p);
            }
            body = null;
        }
        CompoundTag t = entityData.get(DATA_BODY);
        if (t.isEmpty()) {
            return;
        }
        body = new com.gaodynasty.gdynworld.internal.npc.body.NpcBodyState(this,
                com.gaodynasty.gdynworld.api.script.NpcBody.create(t.getString("kind"), t.getCompound("params")), t.getInt("base"));
        if (isAddedToLevel()) {   // 还没进世界的，进世界时 NeoForge 按 getParts() 登记
            for (var p : body.parts()) {
                registerPart(p);
            }
        }
    }

    private void registerPart(com.gaodynasty.gdynworld.internal.npc.body.NpcPart p) {
        if (level() instanceof net.minecraft.server.level.ServerLevel sl) {
            sl.dragonParts.put(p.getId(), p);
        } else {
            com.gaodynasty.gdynworld.internal.client.npc.ClientBodyParts.put(p);
        }
    }

    private void unregisterPart(com.gaodynasty.gdynworld.internal.npc.body.NpcPart p) {
        if (level() instanceof net.minecraft.server.level.ServerLevel sl) {
            sl.dragonParts.remove(p.getId());
        } else {
            com.gaodynasty.gdynworld.internal.client.npc.ClientBodyParts.remove(p);
        }
    }

    @Override
    public boolean isMultipartEntity() {
        return body != null;
    }

    @Override
    public net.neoforged.neoforge.entity.PartEntity<?>[] getParts() {
        return body != null ? body.parts() : new net.neoforged.neoforge.entity.PartEntity<?>[0];
    }

    @Override
    public net.minecraft.world.phys.AABB getBoundingBoxForCulling() {
        return body != null ? body.bounds(super.getBoundingBoxForCulling()) : super.getBoundingBoxForCulling();
    }

    /** 某一节挨打（伤害已乘过这节的倍率）：先过修改点 {@code tree:lordera:body/hurt}，再按原版流程转给本体。 */
    public boolean hurtPart(com.gaodynasty.gdynworld.internal.npc.body.NpcPart part, DamageSource source, float amount) {
        if (level().isClientSide) {
            return false;
        }
        var hit = new com.gaodynasty.gdynworld.api.script.PartHit(this, part.name, part.index, source, amount);
        com.gaodynasty.gdynworld.internal.script.ScriptRuntime.bodyHurt(hit);
        return !hit.cancelled() && hit.amount() > 0 && hurt(source, hit.amount());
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
        if (!level().isClientSide && isDeadOrDying()) {
            if (com.gaodynasty.gdynworld.internal.script.ScriptRuntime.keepRecord(this, source)) {
                com.gaodynasty.gdynworld.api.script.Graves.get(getServer()).record(this);
            }
            com.gaodynasty.gdynworld.api.script.Properties.ownerDied(getServer(), getUUID());   // 房子留着，标遗产
        }
    }

    @Override
    public void heal(float amount) {
        if (!hooked(H_HEAL)) { super.heal(amount); return; }
        hook(H_HEAL, new Object[]{amount}, a -> { super.heal((Float) a[0]); return null; });
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (!hooked(H_INTERACT)) return mobInteractCore(player, hand);
        return hook(H_INTERACT, new Object[]{player, hand}, a -> mobInteractCore((Player) a[0], (InteractionHand) a[1]));
    }

    /** 空白命名牌：打开改名框（写了名字的照原版直接用）。其余照原版。 */
    private InteractionResult mobInteractCore(Player player, InteractionHand hand) {
        if (NpcRename.blankTag(player.getItemInHand(hand))) {
            if (player instanceof net.minecraft.server.level.ServerPlayer sp) {
                if (!NpcRename.allowed(sp, this)) {
                    return InteractionResult.PASS;
                }
                NpcRename.request(sp, this, hand);
            }
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        return super.mobInteract(player, hand);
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
    boolean customPushQuery() {
        return getClass() != GdynNpc.class || hooked(H_PUSHABLE) || super.customPushQuery();
    }

    @Override
    boolean pushHooked() {
        return super.pushHooked() || hooked(H_PUSH);
    }

    @Override
    public boolean isPushable() {
        if (!hooked(H_PUSHABLE)) return super.isPushable();
        return Hooks.callBool0(this, H_PUSHABLE, GdynNpc::originalIsPushable);
    }

    private boolean originalIsPushable() { return super.isPushable(); }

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
        if (level() instanceof net.minecraft.server.level.ServerLevel server && server.getServer().isSameThread()
                && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.reactiveOptimization()) {
            var chunks = (com.gaodynasty.gdynworld.internal.concurrent.NpcChunks)server.getChunkSource();
            chunks.gdynworld$scope(1);
            try { super.tick(); } finally { chunks.gdynworld$scope(-1); }
        } else super.tick();
        if (!level().isClientSide) {
            com.gaodynasty.gdynworld.internal.script.ScriptRuntime.tickNpc(this);
            NpcChunkLoader.update(this, (net.minecraft.server.level.ServerLevel) level());   // 有活干的时候区块一直加载
            com.gaodynasty.gdynworld.internal.npc.ai.TargetWatch.tick(this, (net.minecraft.server.level.ServerLevel) level());   // 闲着等敌人（通知式）
            int fv = com.gaodynasty.gdynworld.internal.faction.Factions.version();
            if (fv != seenFactions) {   // 阵营数据改过（主人换阵营、OP 改阵营）才重查，头顶标记马上跟着变
                seenFactions = fv;
                refreshFaction();
            }
            if (tickCount % 20 == 0) {
                serverSecond();
            }
        }
    }

    /** {@code NpcSpawn} 自己调原版初始化时设上，免得原版途径的修改点再跑一遍。 */
    public transient boolean spawningViaApi;
    /** 原版途径生成时修改点要写的标签、召唤关系：进世界有了数据行再写。 */
    @Nullable
    public transient java.util.function.IntConsumer pendingSpawn;

    @Override
    public net.minecraft.world.entity.SpawnGroupData finalizeSpawn(net.minecraft.world.level.ServerLevelAccessor accessor,
            net.minecraft.world.DifficultyInstance difficulty, MobSpawnType type, @Nullable net.minecraft.world.entity.SpawnGroupData data) {
        var out = super.finalizeSpawn(accessor, difficulty, type, data);
        if (!spawningViaApi && accessor.getLevel() instanceof net.minecraft.server.level.ServerLevel sl
                && !com.gaodynasty.gdynworld.api.script.NpcSpawn.vanillaSpawn(this, sl, type)) {
            discard();   // 修改点取消：加不进世界
        }
        return out;
    }

    /** 数据表调：同步标签给客户端。 */
    public void syncTags(String joined) {
        if (!entityData.get(DATA_TAGS).equals(joined)) {
            entityData.set(DATA_TAGS, joined);
        }
    }

    /** 客户端也能读：有没有这个标签。 */
    public boolean hasTagSynced(String tag) {
        String all = entityData.get(DATA_TAGS);
        if (all.isEmpty()) {
            return false;
        }
        for (String t : all.split(",")) {
            if (t.equals(tag)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void setCustomName(@Nullable net.minecraft.network.chat.Component name) {
        super.setCustomName(name);
        if (!level().isClientSide) {
            com.gaodynasty.gdynworld.internal.npc.data.NpcTable.nameChanged(this);
        }
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        if (!level().isClientSide) {
            com.gaodynasty.gdynworld.internal.npc.data.NpcTable.entityAdded(this, savedData);   // 数据表：建行或接回原来那行
            if (pendingSpawn != null) {
                pendingSpawn.accept(com.gaodynasty.gdynworld.internal.npc.data.NpcTable.row(this));
                pendingSpawn = null;
            }
            NpcPush.add((net.minecraft.server.level.ServerLevel) level(), this);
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
            clearTasks();
            NpcPush.remove((net.minecraft.server.level.ServerLevel) level(), this);
            NpcChunkLoader.release(this, (net.minecraft.server.level.ServerLevel) level());
            com.gaodynasty.gdynworld.internal.npc.ai.TargetWatch.unregister(this);
            com.gaodynasty.gdynworld.internal.script.ScriptRuntime.detachNpc(this);
            com.gaodynasty.gdynworld.internal.npc.data.NpcTable.entityRemoved(this,
                    getRemovalReason() != null ? getRemovalReason() : RemovalReason.DISCARDED);   // 死了删行，其他情况行留着
        }
    }

    // ---- 执行器：命令区（玩家命令、上层派单、自主的事）和常驻区（需求子树、反射） ----

    /** 这个 NPC 的执行器（服务端）。根下第一层分支就是任务栏里的「任务」。 */
    private final com.gaodynasty.gdynworld.internal.exec.Executor<GdynNpc> exec = new com.gaodynasty.gdynworld.internal.exec.Executor<>(new NpcHost());

    private final class NpcHost implements com.gaodynasty.gdynworld.internal.exec.Executor.Host<GdynNpc> {
        @Override
        public GdynNpc actor() {
            return GdynNpc.this;
        }

        @Override
        public long whole() {
            return com.gaodynasty.gdynworld.api.script.BodyParts.whole();
        }

        @Override
        public boolean obeying() {
            return GdynNpc.this.obeying();
        }

        @Override
        public com.gaodynasty.gdynworld.internal.exec.SharedResources shared() {
            return level() instanceof net.minecraft.server.level.ServerLevel sl ? com.gaodynasty.gdynworld.internal.exec.SharedResources.get(sl) : null;
        }

        @Override
        public void released(long mask) {
            if ((mask & com.gaodynasty.gdynworld.api.script.BodyParts.LEGS.bit()) != 0) {
                getNavigation().stop();   // 交出腿：停下导航（恢复时节点重算路径）
            }
        }

        @Override
        public void failed(com.gaodynasty.gdynworld.internal.exec.Branch<GdynNpc> branch, String reason) {
            fail(reason);
        }

        @Override
        public void changed() {
            syncQueue();
            refreshTaskTarget();
        }

        @Override
        public void starting(com.gaodynasty.gdynworld.internal.exec.Branch<GdynNpc> branch) {
            pathPolicy = com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.NONE;   // 走法由节点自己设
        }
    }

    public com.gaodynasty.gdynworld.internal.exec.Executor<GdynNpc> exec() {
        return exec;
    }

    /** 手上正在做的最高优先级（{@link com.gaodynasty.gdynworld.api.script.Autonomy}）：闲着 -1，玩家命令 {@code ORDER}。 */
    public int taskPriority() {
        return exec.busyPriority();
    }

    /** 能不能自己决定做点什么：不在听令，并且命令区里没有玩家的命令。 */
    public boolean freeToReact() {
        return !obeying() && !exec.hasOrders();
    }

    /** 临时不听令（混乱、魅惑这类临时修饰）：玩家下不了命令，队列保留。服务端。 */
    private boolean disobeying;

    public boolean disobeying() {
        return disobeying;
    }

    public void setDisobeying(boolean on) {
        this.disobeying = on;
    }

    /** 听令（按 H）：只做玩家的命令。自主的、上层派的分支撤掉，常驻区（需求、反射）暂停，关掉后接着跑。同步。 */
    @Override
    public boolean obeying() {
        return entityData.get(DATA_OBEYING);
    }

    public void setObeying(boolean on) {
        if (on == obeying()) {
            return;
        }
        entityData.set(DATA_OBEYING, on);
        exec.obeyChanged(on);
    }

    /**
     * 自主地做一件事（条件反射、自动技能、脚本提出的）：比手上部位冲突的都急才接（{@link com.gaodynasty.gdynworld.api.script.Autonomy#beats}），
     * 听令时不接；部位不冲突的和手上的同时做。十万火急的能顶到玩家命令前面（命令暂停，做完接着做）。返回接没接。
     */
    public boolean runAutonomous(com.gaodynasty.gdynworld.internal.npc.ai.Node next, int priority) {
        return runAutonomous(next, priority, null);
    }

    /** 同上，带任务类型（{@code api.script.Work}，任务结束事件按它发）。 */
    public boolean runAutonomous(com.gaodynasty.gdynworld.internal.npc.ai.Node next, int priority, @Nullable String work) {
        return exec.submit(com.gaodynasty.gdynworld.internal.exec.Branch.<GdynNpc>of(next)
                .origin(com.gaodynasty.gdynworld.api.script.Command.autonomy()).priority(priority).work(work));
    }

    /** 被击中是一种反射事件。 */
    private void actuallyHurtCore(DamageSource source, float amount) {
        super.actuallyHurt(source, amount);
        if (!level().isClientSide) {
            if (com.gaodynasty.gdynworld.internal.config.GdynServerConfig.reactiveOptimization())
                com.gaodynasty.gdynworld.internal.npc.ai.TargetWatch.wake(this);
            com.gaodynasty.gdynworld.api.script.Chunks.wake(this);   // 受伤：叫醒所在区块的区块脚本
        }
        if (!level().isClientSide && source.getEntity() instanceof net.minecraft.world.entity.LivingEntity attacker) {
            com.gaodynasty.gdynworld.internal.npc.ai.Reflexes.fire(this, com.gaodynasty.gdynworld.internal.npc.ai.Reflexes.Event.HURT, attacker);
        }
    }

    private void serverSecond() {
        if (exec.idle()) {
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
        if (level() instanceof net.minecraft.server.level.ServerLevel sl) {
            entityData.set(DATA_BACKPACK_USED, backpack.usedSlots());
            entityData.set(DATA_BACKPACK_SIZE, backpack.getSlots());
            for (var g : com.gaodynasty.gdynworld.internal.exec.Groups.get(sl).groupsOf(getUUID())) {
                if (g instanceof com.gaodynasty.gdynworld.internal.npc.task.BuildOrder) {
                    com.gaodynasty.gdynworld.internal.npc.task.WorkSites.get(sl).markDirty();   // 施工队背包变了：材料清单要更新
                    break;
                }
            }
        }
    }

    // ---- 任务（命令区的第一层分支） ----

    /** 正在做的分支（命令区第一个在跑的），没有就是 null。 */
    @Nullable
    public com.gaodynasty.gdynworld.internal.exec.Branch<GdynNpc> currentBranch() {
        return exec.current();
    }

    /** 正在做的分支的子树（判断「是不是在施工」这类用），没有就是 null。 */
    @Nullable
    public com.gaodynasty.gdynworld.internal.exec.Behavior<GdynNpc> currentNode() {
        var b = exec.current();
        return b != null ? b.node() : null;
    }

    /** 撤掉命令区（停止命令）。 */
    public void stopAll() {
        exec.stop(com.gaodynasty.gdynworld.api.script.Command.script(com.gaodynasty.gdynworld.api.script.Command.Enqueue.REPLACE));
    }

    /** 跳过当前这一步：手上的撤掉，排着的接着做。 */
    public void skipCurrent() {
        var b = exec.current();
        if (b != null) {
            exec.remove(b, com.gaodynasty.gdynworld.api.script.Command.script(com.gaodynasty.gdynworld.api.script.Command.Enqueue.REPLACE));
        }
    }

    /** 撤掉命令区最后一步。 */
    public void removeLastQueued() {
        var all = exec.commands();
        if (!all.isEmpty()) {
            exec.remove(all.get(all.size() - 1), com.gaodynasty.gdynworld.api.script.Command.script(com.gaodynasty.gdynworld.api.script.Command.Enqueue.REPLACE));
        }
    }

    /**
     * 进屋时把室外的事收起来：还没开始的玩家命令按顺序拿出来，其余（进屋这件事、自主的）撤掉。出屋后用 {@link #resumeOrders} 放回去。
     */
    public java.util.List<com.gaodynasty.gdynworld.internal.exec.Branch<GdynNpc>> stashOrders() {
        var out = exec.stash();
        exec.clear();
        return out;
    }

    /** 出屋后接着做收起来的事（按原来的顺序排上）。 */
    public void resumeOrders(java.util.List<com.gaodynasty.gdynworld.internal.exec.Branch<GdynNpc>> orders) {
        exec.unstash(orders);
    }

    /** 命令区里玩家这一档的分支，按顺序（巡逻把它们做成循环用、Shift 巡逻接在队尾那一站）。 */
    public java.util.List<com.gaodynasty.gdynworld.internal.exec.Branch<GdynNpc>> plannedTasks() {
        java.util.List<com.gaodynasty.gdynworld.internal.exec.Branch<GdynNpc>> out = new java.util.ArrayList<>();
        for (var b : exec.commands()) {
            if (b.isOrder()) {
                out.add(b);
            }
        }
        return out;
    }

    /** 每刻推进执行器（{@link NpcBrainGoal}）。 */
    void tickTasks() {
        exec.tick();
    }

    /** 实体没了（卸载、死了、进屋）：全部撤掉。 */
    void clearTasks() {
        exec.clear();
    }

    /** 没有位置的一步（原地的技能、进食）。 */
    private static final long NO_POS = Long.MIN_VALUE;

    /** 任务栏和路线：命令区第一层分支（当前的 + 后面排着的）。常驻区不显示。 */
    private void syncQueue() {
        var current = exec.current();
        var commands = exec.commands();
        if (current == null && commands.isEmpty()) {
            if (!entityData.get(DATA_QUEUE).isEmpty()) entityData.set(DATA_QUEUE, EMPTY_SYNC);
            if (entityData.get(DATA_TASK_COLOR) != 0) entityData.set(DATA_TASK_COLOR, 0);
            return;
        }
        java.util.List<com.gaodynasty.gdynworld.internal.exec.Branch<GdynNpc>> rest = new java.util.ArrayList<>();
        for (var b : commands) {
            if (b != current) {
                rest.add(b);
            }
        }
        net.minecraft.nbt.ListTag marks = new net.minecraft.nbt.ListTag();
        long[] packed = new long[rest.size()];
        int[] colors = new int[rest.size()];
        net.minecraft.nbt.ListTag labels = new net.minecraft.nbt.ListTag();
        int i = 0;
        for (var b : rest) {
            BlockPos p = b.where();
            packed[i] = p != null ? p.asLong() : NO_POS;
            colors[i] = b.color() != 0 ? b.color() : b.activity().ordinal();
            labels.add(net.minecraft.nbt.StringTag.valueOf(b.label()));
            marks.add(net.minecraft.nbt.StringTag.valueOf(String.join(",", b.marks())));
            i++;
        }
        CompoundTag tag = new CompoundTag();
        tag.putLongArray("p", packed);
        tag.putIntArray("c", colors);
        tag.put("l", labels);
        tag.putString("cl", current != null ? current.label() : "");
        tag.put("m", marks);
        tag.putString("cm", current != null ? String.join(",", current.marks()) : "");
        tag.putBoolean("busy", current != null);
        if (!tag.equals(entityData.get(DATA_QUEUE))) {
            entityData.set(DATA_QUEUE, tag);
        }
        entityData.set(DATA_TASK_COLOR, current != null ? current.color() : 0);
    }

    /** 排队的一步（客户端看的）：位置（原地的是 null）、颜色（ARGB，或活动序号）、名字的语言键。 */
    public record QueueStep(@Nullable BlockPos pos, int color, String label, java.util.Set<String> marks) {}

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

    // ---- 外观 ----

    /** 外观模型 ID（空 = 默认人形）。 */
    public String modelId() {
        return entityData.get(DATA_MODEL);
    }

    public void setModelId(String id) {
        String value = id == null ? "" : id;
        if (!value.equals(entityData.get(DATA_MODEL))) entityData.set(DATA_MODEL, value);
    }

    /** 皮肤贴图 ID（空 = 默认）。 */
    public String skinId() {
        return entityData.get(DATA_SKIN);
    }

    public void setSkinId(String id) {
        String value = id == null ? "" : id;
        if (!value.equals(entityData.get(DATA_SKIN))) entityData.set(DATA_SKIN, value);
    }

    /** 披风贴图 ID（空 = 没有）。 */
    public String capeId() {
        return entityData.get(DATA_CAPE);
    }

    public void setCapeId(String id) {
        String value = id == null ? "" : id;
        if (!value.equals(entityData.get(DATA_CAPE))) entityData.set(DATA_CAPE, value);
    }

    /** 自定义碰撞箱（宽、高）；{@code width <= 0} 恢复默认。原版的碰撞、寻路宽度、选取都按它。 */
    public void setSize(float width, float height) {
        entityData.set(DATA_WIDTH, Math.max(0, width));
        entityData.set(DATA_HEIGHT, Math.max(0, height));
        refreshDimensions();
    }

    @Override
    public net.minecraft.world.entity.EntityDimensions getDefaultDimensions(net.minecraft.world.entity.Pose pose) {
        float w = entityData.get(DATA_WIDTH), h = entityData.get(DATA_HEIGHT);
        return w > 0 && h > 0 ? net.minecraft.world.entity.EntityDimensions.scalable(w, h) : super.getDefaultDimensions(pose);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (DATA_WIDTH.equals(key) || DATA_HEIGHT.equals(key)) {
            refreshDimensions();
        }
        if (DATA_BODY.equals(key)) {
            rebuildBody();
        }
    }

    /** 移动方式（适配器）：移动子树怎么找路、怎么动起来。默认地面；飞行等见 {@link com.gaodynasty.gdynworld.api.script.MoveModes}。 */
    private com.gaodynasty.gdynworld.api.script.MoveMode moveMode = com.gaodynasty.gdynworld.api.script.MoveModes.ground();

    public com.gaodynasty.gdynworld.api.script.MoveMode moveMode() {
        return moveMode;
    }

    /** 换移动方式：旧的 exit、新的 enter，正在走的路清掉（移动子树下一刻重新找路）。 */
    public void setMoveMode(com.gaodynasty.gdynworld.api.script.MoveMode mode) {
        if (mode == moveMode) {
            return;
        }
        getNavigation().stop();
        moveMode.exit(this);
        moveMode = mode;
        mode.enter(this);
    }

    /** 移动方式装上自己的导航和移动控制（原版的 {@code navigation} / {@code moveControl}）。 */
    public void useMotion(net.minecraft.world.entity.ai.navigation.PathNavigation navigation, net.minecraft.world.entity.ai.control.MoveControl control) {
        com.gaodynasty.gdynworld.internal.npc.ai.path.NavigationIndex.changed(this);
        this.navigation = navigation;
        this.moveControl = control;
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
        var current = exec.current();
        Optional<BlockPos> target = Optional.ofNullable(current != null ? current.where() : null);
        if (!entityData.get(DATA_TARGET).equals(target)) {
            entityData.set(DATA_TARGET, target);
        }
        // 清路动作如挖掘、搭桥或跳跃，优先于当前任务步骤显示。
        var clearing = getNavigation() instanceof com.gaodynasty.gdynworld.internal.npc.ai.path.NpcNavigation nav ? nav.currentAction() : null;
        String phase = clearing != null ? clearing.phase : current != null ? current.node().phase() : "";
        if (!entityData.get(DATA_PHASE).equals(phase)) {
            entityData.set(DATA_PHASE, phase);
        }
        byte activity = (byte) (current != null ? current.activity() : NpcActivity.IDLE).ordinal();
        if (entityData.get(DATA_ACTIVITY) != activity) {
            entityData.set(DATA_ACTIVITY, activity);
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
                || Hooks.callBool0(this, H_CAN_PICK_UP_LOOT, npc -> true);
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
        if (keepLoaded) {
            tag.putBoolean("KeepLoaded", true);
        }
        tag.put("Backpack", backpack.serializeNBT(registryAccess()));
        if (!level().isClientSide && com.gaodynasty.gdynworld.internal.npc.data.NpcTable.exists(getUUID())) {
            // 数据表里的列（饱食度这类附属注册的）跟着实体存
            tag.put(com.gaodynasty.gdynworld.internal.npc.data.NpcTable.SAVE_KEY,
                    com.gaodynasty.gdynworld.internal.npc.data.NpcTable.saveColumns(com.gaodynasty.gdynworld.internal.npc.data.NpcTable.row(this)));
        }
        tag.put("Scripts", attachments.save());
        if (!modelId().isEmpty()) {
            tag.putString("Model", modelId());
        }
        if (!skinId().isEmpty()) {
            tag.putString("Skin", skinId());
        }
        if (!capeId().isEmpty()) {
            tag.putString("Cape", capeId());
        }
        CompoundTag bodyTag = entityData.get(DATA_BODY);
        if (!bodyTag.isEmpty()) {
            CompoundTag b = new CompoundTag();
            b.putString("kind", bodyTag.getString("kind"));
            b.put("params", bodyTag.getCompound("params"));
            tag.put("Body", b);   // 部件 ID 是运行时的，读档时重新预留
        }
        if (entityData.get(DATA_WIDTH) > 0) {
            tag.putFloat("Width", entityData.get(DATA_WIDTH));
            tag.putFloat("Height", entityData.get(DATA_HEIGHT));
        }
        if (moveMode != com.gaodynasty.gdynworld.api.script.MoveModes.ground()) {
            tag.putString("MoveMode", moveMode.id());
        }
        if (owner != null) {
            tag.putUUID("Owner", owner);
        }
        if (factionOverrideSet) {
            tag.putString("Faction", factionOverride != null ? factionOverride.getName() : "none");
        }
        tag.putBoolean("Obeying", obeying());
    }

    // ---- 阵营 ----

    /** 区块加载票（{@link NpcChunkLoader}），没拿着是 null。 */
    @Nullable
    NpcChunkLoader.Held chunkTickets;
    /** 脚本要求一直加载（闲着也不卸载），存档。 */
    private boolean keepLoaded;

    public boolean keepLoaded() {
        return keepLoaded;
    }

    public void setKeepLoaded(boolean on) {
        keepLoaded = on;
    }

    /** 现在拿着几块区块加载票。 */
    public int heldChunks() {
        return chunkTickets == null ? 0 : chunkTickets.chunks.length;
    }

    @Nullable
    public java.util.UUID owner() {
        return owner;
    }

    /** 在线的主人（服务端；不在线、无主是 null）。 */
    @Nullable
    public net.minecraft.server.level.ServerPlayer ownerPlayer() {
        return owner != null && level() instanceof net.minecraft.server.level.ServerLevel sl
                ? sl.getServer().getPlayerList().getPlayer(owner) : null;
    }

    // Local ownership changes do not change the world's Factions.version().
    private static final java.util.concurrent.atomic.AtomicLong SIDE_REVISION = new java.util.concurrent.atomic.AtomicLong();
    public static long sideRevision() { return SIDE_REVISION.get(); }

    public void setOwner(@Nullable java.util.UUID owner) {
        this.owner = owner;
        if (!level().isClientSide) SIDE_REVISION.incrementAndGet();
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
        if (!level().isClientSide) SIDE_REVISION.incrementAndGet();
        refreshFaction();
    }

    /** 是否单独指定了阵营（false 表示跟随主人；true 且 factionOverrideValue()==null 表示显式无阵营）。 */
    public boolean hasFactionOverride() {
        return factionOverrideSet;
    }

    /** 单独指定的阵营（没有就是 null）。 */
    @Nullable
    public net.minecraft.world.item.DyeColor factionOverrideValue() {
        return factionOverride;
    }

    /** 单独指定阵营；null 表示改回跟随主人。要显式设为无阵营请用 {@link #setFactionOverride(boolean, net.minecraft.world.item.DyeColor)}。 */
    public void setFactionOverride(@Nullable net.minecraft.world.item.DyeColor color) {
        setFactionOverride(color != null, color);
    }

    /** 单独指定阵营：{@code set=false} 改回跟随主人；{@code set=true, color=null} 显式设为无阵营。 */
    public void setFactionOverride(boolean set, @Nullable net.minecraft.world.item.DyeColor color) {
        this.factionOverrideSet = set;
        this.factionOverride = set ? color : null;
        if (!level().isClientSide) SIDE_REVISION.incrementAndGet();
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
            return temporaryFaction != null ? com.gaodynasty.gdynworld.internal.faction.Factions.sideOf(temporaryFaction) : "";
        }
        if (factionOverrideSet) {
            return factionOverride != null ? com.gaodynasty.gdynworld.internal.faction.Factions.sideOf(factionOverride) : (owner != null ? "p:" + owner : "");
        }
        if (owner == null || getServer() == null) {
            return "";
        }
        return com.gaodynasty.gdynworld.internal.faction.Factions.get(getServer()).ownerKey(owner);
    }

    /** 重新算一遍所属阵营并同步给客户端（主人换阵营后，跟随主人的 NPC 一秒内跟着变）。 */
    private int seenFactions = Integer.MIN_VALUE;

    private final com.gaodynasty.gdynworld.internal.npc.ai.TargetWatch.Watch targetWatch = new com.gaodynasty.gdynworld.internal.npc.ai.TargetWatch.Watch();

    public com.gaodynasty.gdynworld.internal.npc.ai.TargetWatch.Watch targetWatch() {
        return targetWatch;
    }

    public void refreshFaction() {
        if (getServer() == null) {
            return;
        }
        net.minecraft.world.item.DyeColor c = temporaryFactionSet ? temporaryFaction
                : factionOverrideSet ? factionOverride
                : com.gaodynasty.gdynworld.internal.faction.Factions.get(getServer()).of(owner);
        byte id = (byte) (c != null ? c.getId() : -1);
        if (entityData.get(DATA_FACTION) != id) {
            entityData.set(DATA_FACTION, id);
            if (level() instanceof net.minecraft.server.level.ServerLevel sl) {   // 换了阵营：叫醒自己和射程覆盖这里的 NPC 立即重算
                com.gaodynasty.gdynworld.internal.npc.ai.TargetWatch.wake(this);
                com.gaodynasty.gdynworld.internal.npc.ai.TargetWatch.entered(sl, this, net.minecraft.world.level.ChunkPos.asLong(getBlockX() >> 4, getBlockZ() >> 4));
            }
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
        if (dirtyState != null) {
            dirtyState.dirty();
            dirtyState.effectsChanged();
        }
        keepLoaded = tag.getBoolean("KeepLoaded");
        if (tag.contains("Backpack")) {
            backpack.deserializeNBT(registryAccess(), tag.getCompound("Backpack"));
        }
        savedData = tag.getCompound(com.gaodynasty.gdynworld.internal.npc.data.NpcTable.SAVE_KEY);   // 加入世界时交给数据表
        attachments.load(tag.getCompound("Scripts"));
        setModelId(tag.getString("Model"));
        setSkinId(tag.getString("Skin"));
        setCapeId(tag.getString("Cape"));
        if (tag.contains("Body")) {
            setBody(tag.getCompound("Body").getString("kind"), tag.getCompound("Body").getCompound("params"));
        }
        if (tag.contains("Width")) {
            setSize(tag.getFloat("Width"), tag.getFloat("Height"));
        }
        var mode = com.gaodynasty.gdynworld.api.script.MoveModes.get(tag.getString("MoveMode"));
        if (mode != null) {
            setMoveMode(mode);
        }
        owner = tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
        if (tag.contains("Faction")) {
            String fn = tag.getString("Faction");
            factionOverrideSet = true;
            factionOverride = "none".equals(fn) ? null : net.minecraft.world.item.DyeColor.byName(fn, null);
        } else {
            factionOverrideSet = false;
            factionOverride = null;
        }
        entityData.set(DATA_OBEYING, tag.getBoolean("Obeying"));
        if (!level().isClientSide) SIDE_REVISION.incrementAndGet();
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
