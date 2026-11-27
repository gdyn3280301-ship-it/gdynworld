package com.gaodynasty.gdynworld;

import com.gaodynasty.gdynworld.internal.registry.GdynAttributes;
import com.gaodynasty.gdynworld.internal.registry.GdynCreativeTabs;
import com.gaodynasty.gdynworld.internal.registry.GdynDataComponents;
import com.gaodynasty.gdynworld.internal.registry.GdynEntities;
import com.gaodynasty.gdynworld.internal.registry.GdynItems;
import com.gaodynasty.gdynworld.internal.registry.GdynMenus;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

@Mod(GdynWorld.MOD_ID)
public final class GdynWorld {
    public static final String MOD_ID = "gdynworld";

    public GdynWorld(IEventBus modBus) {
        GdynAttributes.REGISTER.register(modBus);
        GdynDataComponents.REGISTER.register(modBus);
        GdynEntities.REGISTER.register(modBus);
        GdynItems.REGISTER.register(modBus);
        GdynMenus.REGISTER.register(modBus);
        GdynCreativeTabs.REGISTER.register(modBus);
    }
}
