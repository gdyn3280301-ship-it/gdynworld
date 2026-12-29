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
        com.gaodynasty.gdynworld.internal.script.VanillaHooks.init();   // 原版生物、玩家的回调编号先登记
        com.gaodynasty.gdynworld.api.script.Professions.init();         // 职业列在读档前登记
        GdynAttributes.REGISTER.register(modBus);
        modBus.addListener(GdynAttributes::addToEntities);
        com.gaodynasty.gdynworld.internal.slot.effect.EffectSlots.REGISTER.register(modBus);
        com.gaodynasty.gdynworld.internal.slot.AdditionalSlots.register(modBus);
        com.gaodynasty.gdynworld.internal.script.DataEdits.LOOT_MODIFIERS.register(modBus);
        com.gaodynasty.gdynworld.internal.slot.content.ContentSlots.BLOCKS.register(modBus);
        com.gaodynasty.gdynworld.internal.physics.space.PartBlock.init();
        com.gaodynasty.gdynworld.internal.physics.space.HullBlock.BLOCKS.register(modBus);
        com.gaodynasty.gdynworld.internal.slot.content.ContentSlots.registerSpecialItems();
        com.gaodynasty.gdynworld.internal.slot.content.ContentSlots.ITEMS.register(modBus);
        com.gaodynasty.gdynworld.internal.slot.content.ContentSlots.BLOCK_ENTITIES.register(modBus);
        GdynDataComponents.REGISTER.register(modBus);
        GdynEntities.REGISTER.register(modBus);
        com.gaodynasty.gdynworld.internal.registry.GdynParticles.REGISTER.register(modBus);
        GdynItems.REGISTER.register(modBus);
        GdynMenus.REGISTER.register(modBus);
        GdynCreativeTabs.REGISTER.register(modBus);
        container.registerConfig(ModConfig.Type.CLIENT, GdynClientConfig.SPEC);
        com.gaodynasty.gdynworld.internal.config.GdynServerConfig.bindPerformance(modBus);
        container.registerConfig(ModConfig.Type.SERVER, com.gaodynasty.gdynworld.internal.config.GdynServerConfig.SPEC);
        if (FMLEnvironment.dist.isClient()) {
            com.gaodynasty.gdynworld.internal.client.GdynClientEntry.register(container);
            modBus.addListener(com.gaodynasty.gdynworld.internal.client.slot.CreativeSlotFilter::filter);
        }
        // 内置脚本在后台预编译，不卡启动：进世界时服务端只增量编改过的，客户端脚本编好了再在主线程 init
        modBus.addListener((net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent e) -> {
            com.gaodynasty.gdynworld.internal.state.StateGrid.done();
            com.gaodynasty.gdynworld.internal.script.ScriptRuntime.prewarm();
            if (FMLEnvironment.dist.isClient()) {
                com.gaodynasty.gdynworld.internal.client.script.ClientScripts.prewarm();
            }
        });
    }


}

