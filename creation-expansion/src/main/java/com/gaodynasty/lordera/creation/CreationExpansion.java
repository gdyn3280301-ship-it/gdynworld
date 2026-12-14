package com.gaodynasty.lordera.creation;

import com.gaodynasty.lordera.creation.sync.OpSyncNetwork;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(CreationExpansion.MOD_ID)
public final class CreationExpansion {
    public static final String MOD_ID = "lordera_creation";

    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID);

    public static final DeferredItem<CreationSpyglass> SPYGLASS =
            ITEMS.registerItem("npc_spyglass", CreationSpyglass::new, new Item.Properties().stacksTo(1));

    static {
        TABS.register("tools", () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.lordera_creation"))
                .icon(() -> new ItemStack(SPYGLASS.get()))
                .displayItems((parameters, output) -> output.accept(SPYGLASS.get()))
                .build());
    }

    public CreationExpansion(IEventBus modBus) {
        // Mod construction precedes the core's common-setup script prewarm.
        OpSyncNetwork.recoverBeforePrewarm();
        ITEMS.register(modBus);
        TABS.register(modBus);
        modBus.addListener(OpSyncNetwork::register);
        modBus.addListener(com.gaodynasty.lordera.creation.ai.AgentNetwork::register);
    }
}
