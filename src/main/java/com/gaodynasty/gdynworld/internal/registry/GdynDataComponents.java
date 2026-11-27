package com.gaodynasty.gdynworld.internal.registry;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.WandState;
import net.minecraft.core.component.DataComponentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class GdynDataComponents {
    public static final DeferredRegister.DataComponents REGISTER = DeferredRegister.createDataComponents(net.minecraft.core.registries.Registries.DATA_COMPONENT_TYPE, GdynWorld.MOD_ID);

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<WandState>> WAND =
            REGISTER.registerComponentType("wand", b -> b.persistent(WandState.CODEC).networkSynchronized(WandState.STREAM_CODEC));

    private GdynDataComponents() {}
}
