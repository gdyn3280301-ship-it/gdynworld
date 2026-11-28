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
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/**
 * The NPC entity. Built on vanilla {@link PathfinderMob}: pathfinding, attributes, equipment,
 * damage, death and rendering of armor/held items are all vanilla.
 * <p>
 * Own state: hunger, morale, level, and a resizable backpack whose size follows the
 * {@link GdynAttributes#BACKPACK_SLOTS} attribute. Values shown in the status UI are synced
 * with vanilla {@link SynchedEntityData} (only sent when they change).
 * <p>
 * Behaviour runs through one custom goal ({@link NpcBrainGoal}) that executes the current task.
 */
public class GdynNpc extends PathfinderMob implements com.gaodynasty.gdynworld.internal.api.InventoryHolder {
    public static final float MAX_HUNGER = 20.0F;
    public static final float MAX_MORALE = 100.0F;
    /** Mana pool for skills. TODO: an attribute once levels/gear raise it. */
    public static final float MAX_MANA = 100.0F;
    private static final float MANA_PER_SECOND = 1.0F;
    /** Below this it says it is hungry. */
    private static final float HUNGRY = 6.0F;
    /** Full to empty in 20 minutes. */
    private static final float HUNGER_PER_SECOND = MAX_HUNGER / (20.0F * 60.0F);

    private static final EntityDataAccessor<Float> DATA_HUNGER = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_MORALE = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_MANA = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.FLOAT);
    /** Lang key of the step the current task is on. */
    private static final EntityDataAccessor<String> DATA_PHASE = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.STRING);
    /** Where the queued orders lead ({@code "p"}: packed block positions), for the waypoint chain. */
    private static final EntityDataAccessor<CompoundTag> DATA_QUEUE = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<Integer> DATA_LEVEL = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_BACKPACK_USED = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_BACKPACK_SIZE = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Byte> DATA_ACTIVITY = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Optional<BlockPos>> DATA_TARGET = SynchedEntityData.defineId(GdynNpc.class, EntityDataSerializers.OPTIONAL_BLOCK_POS);

    private final NpcBackpack backpack = new NpcBackpack(9, this::onBackpackChanged);
    /** Current task (server only). Commands and jobs both end up here. */
    @Nullable
    private NpcTask task;
    /** What it may change in the world to get somewhere (set by the current task; reset on every task change). */
    private com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy pathPolicy = com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.NONE;
    /** Orders waiting their turn (Shift-queued, like an RTS). */
    private final java.util.ArrayDeque<NpcTask> queue = new java.util.ArrayDeque<>();
    /** Names of the scripts attached to this NPC (saved; the same name may appear several times). */
    private final java.util.List<String> scripts = new java.util.ArrayList<>();
    /** The running scripts (server only; owned by the script runtime). Null when it has none. */
    @Nullable
    public Object scriptHost;

    public GdynNpc(EntityType<? extends GdynNpc> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        // NPC gear is never lost on death (vanilla mobs drop it only rarely and damaged).
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            setDropChance(slot, 2.0F);
        }
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.ATTACK_DAMAGE, 1.0)
                .add(Attributes.FOLLOW_RANGE, 64.0)
                // Reach like a player's (vanilla attributes, so gear, effects and other mods can change it).
                .add(Attributes.BLOCK_INTERACTION_RANGE)
                .add(Attributes.ENTITY_INTERACTION_RANGE)
                // Vanilla mining attributes, so Efficiency, Haste etc. affect NPC digging like a player's.
                .add(Attributes.MINING_EFFICIENCY)
                .add(Attributes.BLOCK_BREAK_SPEED)
                .add(Attributes.SUBMERGED_MINING_SPEED)
                .add(GdynAttributes.BACKPACK_SLOTS);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_HUNGER, MAX_HUNGER);
        builder.define(DATA_MORALE, 80.0F);
        builder.define(DATA_MANA, MAX_MANA);
        builder.define(DATA_PHASE, "");
        builder.define(DATA_QUEUE, new CompoundTag());
        builder.define(DATA_LEVEL, 1);
        builder.define(DATA_BACKPACK_USED, 0);
        builder.define(DATA_BACKPACK_SIZE, 9);
        builder.define(DATA_ACTIVITY, (byte) NpcActivity.IDLE.ordinal());
        builder.define(DATA_TARGET, Optional.empty());
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new NpcBrainGoal(this));
        goalSelector.addGoal(8, new LookAtPlayerGoal(this, Player.class, 8.0F));
        goalSelector.addGoal(9, new RandomLookAroundGoal(this));
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide) {
            com.gaodynasty.gdynworld.internal.script.ScriptRuntime.tickNpc(this);
            if (tickCount % 20 == 0) {
                serverSecond();
            }
        }
    }

    @Override
    public void onRemovedFromLevel() {
        super.onRemovedFromLevel();
        if (!level().isClientSide) {
            com.gaodynasty.gdynworld.internal.script.ScriptRuntime.detachNpc(this);
        }
    }

    /** Whether reflexes may act: idle, or doing something it chose itself (never during an order). */
    public boolean freeToReact() {
        return task == null || task.automatic();
    }

    /** Being hit is an event for the reflexes (e.g. fight back). */
    @Override
    protected void actuallyHurt(net.minecraft.world.damagesource.DamageSource source, float amount) {
        super.actuallyHurt(source, amount);
        if (!level().isClientSide) {
            com.gaodynasty.gdynworld.internal.network.BarkPayload.send(this, "hurt");
        }
        if (!level().isClientSide && source.getEntity() instanceof net.minecraft.world.entity.LivingEntity attacker) {
            com.gaodynasty.gdynworld.internal.npc.ai.Reflexes.fire(this, com.gaodynasty.gdynworld.internal.npc.ai.Reflexes.Event.HURT, attacker);
        }
    }

    private void serverSecond() {
        float before = hunger();
        setHunger(hunger() - HUNGER_PER_SECOND);
        if (before >= HUNGRY && hunger() < HUNGRY) {
            com.gaodynasty.gdynworld.internal.network.BarkPayload.send(this, "hungry");
        }
        if (task == null) {
            com.gaodynasty.gdynworld.internal.npc.ai.Reflexes.fire(this, com.gaodynasty.gdynworld.internal.npc.ai.Reflexes.Event.IDLE_SECOND, null);
        }
        if (mana() < MAX_MANA) {
            setMana(mana() + MANA_PER_SECOND);
        }
        syncBackpackSize();
    }

    /** Applies the backpack-slots attribute. Items that no longer fit are dropped. */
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

    // ---- tasks ----

    @Nullable
    public NpcTask currentTask() {
        return task;
    }

    /** Replaces the current task and drops queued ones (a new order; null = become idle). Server side. */
    public void setTask(@Nullable NpcTask next) {
        queue.clear();
        switchTo(next);
    }

    /**
     * Shift-queue: does it after the orders already given (at once if idle or only doing something
     * it chose itself).
     */
    public void queueTask(NpcTask next) {
        if (freeToReact()) {
            setTask(next);
        } else {
            queue.add(next);
            syncQueue();
        }
    }

    private void switchTo(@Nullable NpcTask next) {
        if (task != null) {
            task.stop(this);
        }
        pathPolicy = com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.NONE;
        task = next;
        if (next != null) {
            next.start(this);
        }
        entityData.set(DATA_ACTIVITY, (byte) (next != null ? next.activity() : NpcActivity.IDLE).ordinal());
        entityData.set(DATA_TARGET, Optional.ofNullable(next != null ? next.displayTarget() : null));
        entityData.set(DATA_PHASE, next != null ? next.phase() : "");
        syncQueue();
    }

    /** Called by the brain when a task reports it is done: the next queued order starts. */
    void finishTask(NpcTask finished) {
        if (task == finished) {
            switchTo(queue.poll());
        }
    }

    private void syncQueue() {
        long[] packed = queue.stream().map(NpcTask::displayTarget).filter(java.util.Objects::nonNull)
                .mapToLong(BlockPos::asLong).toArray();
        CompoundTag tag = new CompoundTag();
        tag.putLongArray("p", packed);
        if (!tag.equals(entityData.get(DATA_QUEUE))) {
            entityData.set(DATA_QUEUE, tag);
        }
    }

    @Override
    protected net.minecraft.world.entity.ai.navigation.PathNavigation createNavigation(Level level) {
        return new com.gaodynasty.gdynworld.internal.npc.ai.path.NpcNavigation(this, level);
    }

    public com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy pathPolicy() {
        return pathPolicy;
    }

    /** Tasks set this in {@code start}: what the NPC may dig / place on its way (see PathPolicy). */
    public void setPathPolicy(com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy policy) {
        this.pathPolicy = policy;
    }

    /** Step the current task is on (lang key; synced). */
    public String phase() {
        return entityData.get(DATA_PHASE);
    }

    /** Where queued orders lead, in order (synced). */
    public java.util.List<BlockPos> queuedTargets() {
        long[] packed = entityData.get(DATA_QUEUE).getLongArray("p");
        java.util.List<BlockPos> out = new java.util.ArrayList<>(packed.length);
        for (long p : packed) {
            out.add(BlockPos.of(p));
        }
        return out;
    }

    /** Keeps the synced waypoint in step with the task (e.g. digging moves from block to block). */
    void refreshTaskTarget() {
        Optional<BlockPos> target = Optional.ofNullable(task != null ? task.displayTarget() : null);
        if (!entityData.get(DATA_TARGET).equals(target)) {
            entityData.set(DATA_TARGET, target);
        }
        // Clearing the way (digging through, bridging, jumping up) shows over the task's own step.
        var clearing = getNavigation() instanceof com.gaodynasty.gdynworld.internal.npc.ai.path.NpcNavigation nav ? nav.currentAction() : null;
        String phase = clearing != null ? clearing.phase : task != null ? task.phase() : "";
        if (!entityData.get(DATA_PHASE).equals(phase)) {
            entityData.set(DATA_PHASE, phase);
        }
        byte activity = (byte) (task != null ? task.activity() : NpcActivity.IDLE).ordinal();
        if (entityData.get(DATA_ACTIVITY) != activity) {
            entityData.set(DATA_ACTIVITY, activity); // tasks may switch e.g. between walking and working
        }
    }

    public NpcActivity activity() {
        return NpcActivity.byId(entityData.get(DATA_ACTIVITY));
    }

    /** Destination of the current task (synced, for waypoint lines), or null. */
    @Nullable
    public BlockPos taskTarget() {
        return entityData.get(DATA_TARGET).orElse(null);
    }

    // ---- loot ----

    /** Puts loot into the backpack. Returns what didn't fit. */
    public ItemStack storeLoot(ItemStack stack) {
        return backpack.insert(stack);
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, source, recentlyHit);
        // Goes through vanilla drops, so LivingDropsEvent (and our "loot to killer's backpack") applies.
        for (ItemStack stack : backpack.takeAll()) {
            spawnAtLocation(stack);
        }
    }

    /** Vanilla mobs refuse the BODY slot by default; NPCs can wear body armor (wolf armor etc.). */
    @Override
    public boolean canUseSlot(EquipmentSlot slot) {
        return true;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    // ---- save ----

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.put("Backpack", backpack.serializeNBT(registryAccess()));
        tag.putFloat("Hunger", hunger());
        tag.putFloat("Morale", morale());
        tag.putInt("NpcLevel", npcLevel());
        tag.putFloat("Mana", mana());
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        scripts.forEach(s -> list.add(net.minecraft.nbt.StringTag.valueOf(s)));
        tag.put("Scripts", list);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Backpack")) {
            backpack.deserializeNBT(registryAccess(), tag.getCompound("Backpack"));
        }
        if (tag.contains("Hunger")) {
            setHunger(tag.getFloat("Hunger"));
        }
        if (tag.contains("Morale")) {
            setMorale(tag.getFloat("Morale"));
        }
        if (tag.contains("NpcLevel")) {
            entityData.set(DATA_LEVEL, Math.max(1, tag.getInt("NpcLevel")));
        }
        if (tag.contains("Mana")) {
            setMana(tag.getFloat("Mana"));
        }
        scripts.clear();
        tag.getList("Scripts", net.minecraft.nbt.Tag.TAG_STRING).forEach(t -> scripts.add(t.getAsString()));
    }

    // ---- accessors (valid on both sides) ----

    @Override
    public net.neoforged.neoforge.items.IItemHandlerModifiable inventory() {
        return backpack();
    }

    /** How far it reaches blocks: the vanilla block_interaction_range attribute (4.5 by default, like a player). */
    public double blockReach() {
        return getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.BLOCK_INTERACTION_RANGE);
    }

    public NpcBackpack backpack() {
        return backpack;
    }

    public float hunger() {
        return entityData.get(DATA_HUNGER);
    }

    public void setHunger(float value) {
        entityData.set(DATA_HUNGER, Mth.clamp(value, 0.0F, MAX_HUNGER));
    }

    public float mana() {
        return entityData.get(DATA_MANA);
    }

    public void setMana(float value) {
        entityData.set(DATA_MANA, Mth.clamp(value, 0.0F, MAX_MANA));
    }

    public void useMana(float amount) {
        setMana(mana() - amount);
    }

    /** Attached script names (server). */
    public java.util.List<String> scripts() {
        return java.util.Collections.unmodifiableList(scripts);
    }

    public void setScripts(java.util.List<String> names) {
        scripts.clear();
        scripts.addAll(names);
    }

    public float morale() {
        return entityData.get(DATA_MORALE);
    }

    public void setMorale(float value) {
        entityData.set(DATA_MORALE, Mth.clamp(value, 0.0F, MAX_MORALE));
    }

    public int npcLevel() {
        return entityData.get(DATA_LEVEL);
    }

    public int backpackUsed() {
        return entityData.get(DATA_BACKPACK_USED);
    }

    public int backpackSize() {
        return entityData.get(DATA_BACKPACK_SIZE);
    }
}
