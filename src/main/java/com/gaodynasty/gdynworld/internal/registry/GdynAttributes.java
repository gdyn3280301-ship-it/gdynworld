package com.gaodynasty.gdynworld.internal.registry;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Custom attributes. Being real vanilla attributes, they can be changed by any
 * {@code AttributeModifier}: items, effects, other mods, or {@code /attribute}.
 */
public final class GdynAttributes {
    public static final DeferredRegister<Attribute> REGISTER = DeferredRegister.create(Registries.ATTRIBUTE, GdynWorld.MOD_ID);

    /** Number of backpack slots an NPC has. The backpack grows/shrinks live when this changes. */
    public static final DeferredHolder<Attribute, Attribute> BACKPACK_SLOTS = REGISTER.register("backpack_slots",
            () -> new RangedAttribute("attribute.name." + GdynWorld.MOD_ID + ".backpack_slots", 9.0, 0.0, 54.0)
                    .setSyncable(true));

    private GdynAttributes() {}
}
