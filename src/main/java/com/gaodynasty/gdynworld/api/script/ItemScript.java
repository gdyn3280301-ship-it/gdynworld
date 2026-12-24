package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.content.ContentSlots;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** 独立物品定义。每次重载创建一个共享实例，已有注册对象仅挂接事件。 */
public abstract class ItemScript extends ScriptBase {
    public abstract String id();
    public void configure(ScriptItem def) {}

    public InteractionResult onUse(Level level, LivingEntity user, InteractionHand hand, ItemStack stack) {
        return InteractionResult.PASS;
    }
    public InteractionResult onUseOn(UseOnContext ctx) { return InteractionResult.PASS; }
    /** 同 {@link ScriptItem#useFirst}。 */
    public boolean useFirst() { return false; }
    public void onHit(ItemStack stack, LivingEntity target, LivingEntity attacker) {}
    public void onFinish(ItemStack stack, Level level, LivingEntity user) {}
    public void onTick(ItemStack stack, Level level, Entity holder, int slot, boolean selected) {}
    public void tooltip(ItemStack stack, List<Component> lines) {}

    public static @Nullable Item itemOf(String id) {
        if (id == null) return null;
        Item bound = ContentSlots.itemOf(id);
        if (bound != null) return bound;
        ResourceLocation key = ResourceLocation.tryParse(id);
        if (key == null) return null;
        Item found = BuiltInRegistries.ITEM.get(key);
        return found == Items.AIR ? null : found;
    }

    public static @Nullable Holder<Item> holderOf(String id) {
        Item value = itemOf(id);
        return value == null ? null : value.builtInRegistryHolder();
    }

    public static @Nullable ResourceLocation registryIdOf(String id) {
        Item value = itemOf(id);
        return value == null ? null : BuiltInRegistries.ITEM.getKey(value);
    }

    public final Item item() {
        Item value = itemOf(id());
        return value == null ? Items.AIR : value;
    }

    public final ItemStack stack(int count) {
        Item value = itemOf(id());
        return value == null || count <= 0 ? ItemStack.EMPTY : new ItemStack(value, count);
    }

    public final boolean is(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() == itemOf(id());
    }
}
