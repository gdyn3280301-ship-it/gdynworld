package com.gaodynasty.gdynworld.internal.slot.stat;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.slot.SlotPool;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class StatSlots {
    public static final DeferredRegister<ResourceLocation> REGISTER = DeferredRegister.create(Registries.CUSTOM_STAT, GdynWorld.MOD_ID);
    public static final SlotPool<ResourceLocation> POOL = SlotPool.create(REGISTER, "custom_stat", "stat_slot_", 32,
            i -> ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "stat_slot_" + i));

    private StatSlots() {}
}
