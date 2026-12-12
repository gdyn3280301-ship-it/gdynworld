package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.potion.PotionSlots;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import org.jetbrains.annotations.Nullable;

public abstract class PotionScript extends ScriptBase {
    public abstract String id();
    public void configure(ScriptPotion def) {}

    public static @Nullable Holder<Potion> holderOf(String id) {
        return ContentLookup.holder(id, AdditionalSlots.Kind.POTION, PotionSlots.POOL, BuiltInRegistries.POTION);
    }

    public static @Nullable Potion potionOf(String id) {
        var holder = holderOf(id);
        return holder == null ? null : holder.value();
    }

    public final ItemStack stack() {
        var holder = holderOf(id());
        return holder == null ? ItemStack.EMPTY : PotionContents.createItemStack(Items.POTION, holder);
    }
}
