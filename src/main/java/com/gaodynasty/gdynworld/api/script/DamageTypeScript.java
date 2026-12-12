package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.data.DataSlots;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageType;
import org.jetbrains.annotations.Nullable;

public abstract class DamageTypeScript extends ScriptBase {
    public abstract String id();
    public void configure(ScriptDamage def) {}

    public static @Nullable ResourceKey<DamageType> keyOf(String id) {
        return ContentLookup.key(id, DataSlots.damageHolder(id), Registries.DAMAGE_TYPE);
    }
}
