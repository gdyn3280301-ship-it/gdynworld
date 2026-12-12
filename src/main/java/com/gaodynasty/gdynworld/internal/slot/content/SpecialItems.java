package com.gaodynasty.gdynworld.internal.slot.content;

import com.gaodynasty.gdynworld.api.script.ScriptItem;
import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.SlotPool;
import com.mojang.logging.LogUtils;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Native item subclasses selected once by the saved slot. Their script data is rebound on reload. */
public final class SpecialItems {
    public enum Kind {
        HEAD("armor_head_", 32, () -> new Armor(ArmorItem.Type.HELMET)),
        CHEST("armor_chest_", 32, () -> new Armor(ArmorItem.Type.CHESTPLATE)),
        LEGS("armor_legs_", 32, () -> new Armor(ArmorItem.Type.LEGGINGS)),
        FEET("armor_feet_", 32, () -> new Armor(ArmorItem.Type.BOOTS)),
        BOW("bow_", 16, Bow::new),
        CROSSBOW("crossbow_", 16, Crossbow::new),
        SHIELD("shield_", 16, Shield::new),
        SPAWN_EGG("spawn_egg_", 32, Egg::new);

        public final SlotPool<Item> pool;

        Kind(String prefix, int count, java.util.function.Supplier<Item> creator) {
            pool = SlotPool.create(ContentSlots.ITEMS, prefix.substring(0, prefix.length() - 1), prefix, count, i -> creator.get());
        }

        public static Kind armor(ArmorItem.Type part) {
            return switch (part) {
                case HELMET -> HEAD;
                case CHESTPLATE -> CHEST;
                case LEGGINGS -> LEGS;
                case BOOTS -> FEET;
                default -> throw new IllegalArgumentException("Unsupported armor slot " + part);
            };
        }

        int wire() { return -2 - ordinal(); }

        static Kind fromWire(int wire) {
            int i = -2 - wire;
            return i >= 0 && i < values().length ? values()[i] : null;
        }
    }

    public record Binding(Kind kind, int index, @Nullable String id, @Nullable ContentSpec spec, CompoundTag data) {
        public String registryPath() { return kind.pool.prefix + index; }
    }

    private static final Map<Item, Binding> BINDINGS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final CompoundTag EMPTY = new CompoundTag();

    private SpecialItems() {}

    public static List<Binding> bindings() {
        List<Binding> rows = new ArrayList<>();
        for (Kind kind : Kind.values()) {
            for (int i = 0; i < kind.pool.size(); i++) {
                rows.add(BINDINGS.getOrDefault(kind.pool.get(i), new Binding(kind, i, null, null, EMPTY)));
            }
        }
        return rows;
    }

    static Item bind(Kind kind, int index, @Nullable String id, @Nullable ContentSpec spec, CompoundTag data) {
        Item item = kind.pool.get(index);
        if (id == null) {
            BINDINGS.remove(item);
        } else {
            BINDINGS.put(item, new Binding(kind, index, id, spec, data));
        }
        ((NativeItem) item).update(spec == null ? DataComponentPatch.EMPTY : spec.components());
        return item;
    }

    @Nullable
    public static Binding binding(Item item) { return BINDINGS.get(item); }

    private static CompoundTag data(Item item) {
        var b = binding(item);
        return b != null ? b.data : EMPTY;
    }

    private static Component name(Item item) {
        var b = binding(item);
        return SlotItem.name(b != null ? b.id : null, "item");
    }

    private static float speed(Item item) {
        float v = data(item).getFloat("speed");
        return v > 0 ? v : 1;
    }

    public static int charge(Item item, int base) {
        int ticks = data(item).getInt("charge");
        return ticks > 0 ? ticks : base;
    }

    private static void shot(Item item, Projectile projectile) {
        Binding b = binding(item);
        ScriptItem script = b == null ? null : ContentSlots.itemHandle(b.id);
        if (script != null && script.onShoot != null && !projectile.level().isClientSide()) {
            try {
                script.onShoot.accept(projectile);
            } catch (RuntimeException e) {
                LogUtils.getLogger().error("Script item {} failed in onShoot", b.id, e);
            }
        }
    }

    private interface NativeItem {
        void update(DataComponentPatch patch);
    }

    private static final class Bow extends BowItem implements NativeItem {
        private final DataComponentMap base = super.components();
        private final LiveComponents live = new LiveComponents();

        Bow() { super(new Item.Properties().durability(384)); update(DataComponentPatch.EMPTY); }
        @Override public DataComponentMap components() { return live == null ? super.components() : live; }
        @Override public void update(DataComponentPatch patch) { live.set(base, patch); }
        @Override public Component getName(ItemStack stack) { return name(this); }

        @Override
        public void releaseUsing(ItemStack stack, Level level, LivingEntity user, int remaining) {
            int duration = getUseDuration(stack, user);
            int elapsed = duration - remaining;
            super.releaseUsing(stack, level, user, duration - Math.round(elapsed * (20.0F / charge(this, 20))));
        }

        @Override
        protected void shootProjectile(LivingEntity shooter, Projectile projectile, int index, float velocity,
                                       float inaccuracy, float angle, @Nullable LivingEntity target) {
            super.shootProjectile(shooter, projectile, index, velocity * speed(this), inaccuracy, angle, target);
            shot(this, projectile);
        }
    }

    private static final class Crossbow extends CrossbowItem implements NativeItem {
        private final DataComponentMap base = super.components();
        private final LiveComponents live = new LiveComponents();

        Crossbow() { super(new Item.Properties().durability(465)); update(DataComponentPatch.EMPTY); }
        @Override public DataComponentMap components() { return live == null ? super.components() : live; }
        @Override public void update(DataComponentPatch patch) { live.set(base, patch); }
        @Override public Component getName(ItemStack stack) { return name(this); }

        private int ticks(ItemStack stack, LivingEntity user) {
            return Math.max(1, Math.round(CrossbowItem.getChargeDuration(stack, user) * (charge(this, 25) / 25.0F)));
        }

        @Override public int getUseDuration(ItemStack stack, LivingEntity user) { return ticks(stack, user) + 3; }

        private int vanillaRemaining(ItemStack stack, LivingEntity user, int remaining) {
            int elapsed = getUseDuration(stack, user) - remaining;
            int scaled = Math.round(elapsed * (CrossbowItem.getChargeDuration(stack, user) / (float) ticks(stack, user)));
            return getUseDuration(stack, user) - scaled;
        }

        @Override public void releaseUsing(ItemStack stack, Level level, LivingEntity user, int remaining) {
            super.releaseUsing(stack, level, user, vanillaRemaining(stack, user, remaining));
        }

        @Override public void onUseTick(Level level, LivingEntity user, ItemStack stack, int remaining) {
            super.onUseTick(level, user, stack, vanillaRemaining(stack, user, remaining));
        }

        @Override
        protected void shootProjectile(LivingEntity shooter, Projectile projectile, int index, float velocity,
                                       float inaccuracy, float angle, @Nullable LivingEntity target) {
            super.shootProjectile(shooter, projectile, index, velocity * speed(this), inaccuracy, angle, target);
            shot(this, projectile);
        }
    }

    private static final class Shield extends ShieldItem implements NativeItem {
        private final DataComponentMap base = super.components();
        private final LiveComponents live = new LiveComponents();

        Shield() { super(new Item.Properties().durability(336)); update(DataComponentPatch.EMPTY); }
        @Override public DataComponentMap components() { return live == null ? super.components() : live; }
        @Override public void update(DataComponentPatch patch) { live.set(base, patch); }
        @Override public Component getName(ItemStack stack) { return name(this); }
    }

    private static final class Armor extends ArmorItem implements NativeItem {
        private final DataComponentMap base = super.components();
        private final LiveComponents live = new LiveComponents();

        Armor(Type part) {
            super(ArmorMaterials.IRON, part, new Item.Properties().durability(part.getDurability(15)));
            update(DataComponentPatch.EMPTY);
        }

        @Override public DataComponentMap components() { return live == null ? super.components() : live; }
        @Override public void update(DataComponentPatch patch) { live.set(base, patch); }
        @Override public Component getName(ItemStack stack) { return name(this); }

        @Override
        public Holder<ArmorMaterial> getMaterial() {
            int slot = AdditionalSlots.index(AdditionalSlots.Kind.ARMOR, data(this).getString("material"));
            return slot < 0 ? super.getMaterial() : ArmorSlots.POOL.holder(slot);
        }

        @Override
        public ItemAttributeModifiers getDefaultAttributeModifiers() {
            var material = ArmorSlots.resolved(data(this).getString("material"));
            if (material == null) {
                return super.getDefaultAttributeModifiers();
            }
            var key = ResourceLocation.withDefaultNamespace("armor." + getType().getName());
            var group = EquipmentSlotGroup.bySlot(getType().getSlot());
            return ItemAttributeModifiers.builder()
                    .add(Attributes.ARMOR, new AttributeModifier(key, material.getDefense(getType()), AttributeModifier.Operation.ADD_VALUE), group)
                    .add(Attributes.ARMOR_TOUGHNESS, new AttributeModifier(key, material.toughness(), AttributeModifier.Operation.ADD_VALUE), group)
                    .add(Attributes.KNOCKBACK_RESISTANCE, new AttributeModifier(key, material.knockbackResistance(), AttributeModifier.Operation.ADD_VALUE), group)
                    .build();
        }
    }

    private static final class Egg extends SpawnEggItem implements NativeItem {
        private final DataComponentMap base = super.components();
        private final LiveComponents live = new LiveComponents();

        Egg() { super(null, 0, 0, new Item.Properties()); update(DataComponentPatch.EMPTY); }
        @Override public DataComponentMap components() { return live == null ? super.components() : live; }
        @Override public void update(DataComponentPatch patch) { live.set(base, patch); }
        @Override public Component getName(ItemStack stack) { return name(this); }

        @Override
        protected EntityType<?> getDefaultType() {
            ResourceLocation id = ResourceLocation.tryParse(data(this).getString("entity"));
            return id == null ? EntityType.PIG : BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(EntityType.PIG);
        }

        @Override
        public boolean spawnsEntity(ItemStack stack, EntityType<?> type) {
            return !data(this).contains("record") && super.spawnsEntity(stack, type);
        }

        private boolean active() {
            var id = ResourceLocation.tryParse(data(this).getString("entity"));
            return id != null && BuiltInRegistries.ENTITY_TYPE.containsKey(id);
        }

        @Override
        public InteractionResult useOn(UseOnContext ctx) {
            if (!active()) {
                return InteractionResult.FAIL;
            }
            CompoundTag d = data(this);
            if (!d.contains("record")) {
                return super.useOn(ctx);
            }
            if (ctx.getLevel().isClientSide()) {
                return InteractionResult.SUCCESS;
            }
            if (!(ctx.getPlayer() instanceof ServerPlayer player) || !(ctx.getLevel() instanceof ServerLevel level)) {
                return InteractionResult.FAIL;
            }
            var block = ctx.getClickedPos();
            var pos = level.getBlockState(block).getCollisionShape(level, block).isEmpty() ? block : block.relative(ctx.getClickedFace());
            if (!level.mayInteract(player, pos) || !player.mayUseItemAt(pos, ctx.getClickedFace(), ctx.getItemInHand())) {
                return InteractionResult.FAIL;
            }
            var npc = com.gaodynasty.gdynworld.internal.npc.library.NpcLibrary.spawnFromRecord(player,
                    d.getString("category"), d.getString("record"), Vec3.atBottomCenterOf(pos));
            if (npc == null) {
                player.displayClientMessage(Component.translatable("message.gdynworld.script_egg_record_missing"), true);
                return InteractionResult.FAIL;
            }
            ctx.getItemInHand().consume(1, player);
            return InteractionResult.CONSUME;
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            return active() && !data(this).contains("record") ? super.use(level, player, hand)
                    : InteractionResultHolder.pass(player.getItemInHand(hand));
        }
    }
}
