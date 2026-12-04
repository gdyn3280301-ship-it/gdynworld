package com.gaodynasty.gdynworld;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.registry.GdynAttributes;
import com.gaodynasty.gdynworld.internal.registry.GdynCreativeTabs;
import com.gaodynasty.gdynworld.internal.registry.GdynDataComponents;
import com.gaodynasty.gdynworld.internal.registry.GdynEntities;
import com.gaodynasty.gdynworld.internal.registry.GdynItems;
import com.gaodynasty.gdynworld.internal.registry.GdynMenus;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLEnvironment;

@Mod(GdynWorld.MOD_ID)
public final class GdynWorld {
    public static final String MOD_ID = "gdynworld";

    public GdynWorld(IEventBus modBus, ModContainer container) {
        GdynAttributes.REGISTER.register(modBus);
        com.gaodynasty.gdynworld.internal.registry.GdynBlocks.REGISTER.register(modBus);
        com.gaodynasty.gdynworld.internal.registry.GdynBlockEntities.REGISTER.register(modBus);
        GdynDataComponents.REGISTER.register(modBus);
        GdynEntities.REGISTER.register(modBus);
        GdynItems.REGISTER.register(modBus);
        GdynMenus.REGISTER.register(modBus);
        GdynCreativeTabs.REGISTER.register(modBus);
        container.registerConfig(ModConfig.Type.CLIENT, GdynClientConfig.SPEC);
        container.registerConfig(ModConfig.Type.SERVER, com.gaodynasty.gdynworld.internal.config.GdynServerConfig.SPEC);
        if (FMLEnvironment.dist.isClient()) {
            com.gaodynasty.gdynworld.internal.client.GdynClientEntry.register(container);
        }
        // 内置脚本在后台预编译，不卡启动：进世界时服务端只增量编改过的，客户端脚本编好了再在主线程 init
        modBus.addListener((net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent e) -> {
            com.gaodynasty.gdynworld.internal.script.ScriptRuntime.prewarm();
            if (FMLEnvironment.dist.isClient()) {
                com.gaodynasty.gdynworld.internal.client.script.ClientScripts.prewarm();
            }
        });
    }


}

