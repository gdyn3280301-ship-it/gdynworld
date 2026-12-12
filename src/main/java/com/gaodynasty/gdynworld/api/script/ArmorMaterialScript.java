package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.content.ArmorSlots;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ArmorMaterial;
import org.jetbrains.annotations.Nullable;

public abstract class ArmorMaterialScript extends ScriptBase {
    public abstract String id();
    public void configure(ScriptArmor def) {}

    public static @Nullable Holder<ArmorMaterial> holderOf(String id) {
        return ContentLookup.holder(id, AdditionalSlots.Kind.ARMOR, ArmorSlots.POOL, BuiltInRegistries.ARMOR_MATERIAL);
    }

    public static @Nullable ArmorMaterial materialOf(String id) {
        var holder = holderOf(id);
        return holder == null ? null : holder.value();
    }
}
