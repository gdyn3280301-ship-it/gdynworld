package com.gaodynasty.lordera.creation;

import com.gaodynasty.lordera.creation.client.NpcInventoryScreen;
import com.gaodynasty.lordera.creation.inventory.NpcInventoryMenu;
import com.gaodynasty.lordera.creation.sync.OpSyncNetwork;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(CreationExpansion.MOD_ID)
public final class CreationExpansion {
    public static final String MOD_ID = "lordera_creation";

    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, MOD_ID);

    public static final DeferredItem<CreationSpyglass> SPYGLASS =
            ITEMS.registerItem("npc_spyglass", CreationSpyglass::new, new Item.Properties().stacksTo(1));

    public static final DeferredItem<Item> ENGINEERING_METER =
            ITEMS.registerItem("engineering_meter", Item::new, new Item.Properties().stacksTo(1));

    public static final DeferredItem<Item> BRASS_WRENCH =
            ITEMS.registerItem("brass_wrench", Item::new, new Item.Properties().stacksTo(1));

    public static final DeferredItem<Item> PHYSICS_ASSEMBLER =
            ITEMS.registerItem("physics_assembler", Item::new, new Item.Properties().stacksTo(1));

    public static final DeferredHolder<MenuType<?>, MenuType<NpcInventoryMenu>> NPC_INVENTORY_MENU =
            MENUS.register("npc_inventory", () -> IMenuTypeExtension.create(NpcInventoryMenu::fromNetwork));

    static {
        TABS.register("tools", () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.lordera_creation"))
                .icon(() -> new ItemStack(ENGINEERING_METER.get()))
                .displayItems((parameters, output) -> {
                    output.accept(SPYGLASS.get());
                    output.accept(ENGINEERING_METER.get());
                    output.accept(BRASS_WRENCH.get());
                    output.accept(PHYSICS_ASSEMBLER.get());
                })
                .build());
    }

    public CreationExpansion(IEventBus modBus) {
        // Mod construction precedes the core's common-setup script prewarm.
        OpSyncNetwork.recoverBeforePrewarm();
        ITEMS.register(modBus);
        TABS.register(modBus);
        MENUS.register(modBus);
        modBus.addListener(OpSyncNetwork::register);
        modBus.addListener(com.gaodynasty.lordera.creation.ai.AgentNetwork::register);
        modBus.addListener(com.gaodynasty.lordera.creation.vfx.VfxFiles::register);
        modBus.addListener(com.gaodynasty.lordera.creation.sound.SoundFiles::register);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(com.gaodynasty.lordera.creation.sound.SoundFiles::left);
    }

    @EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
    public static final class ClientSetup {
        @SubscribeEvent
        static void registerMenuScreens(RegisterMenuScreensEvent event) {
            event.register(NPC_INVENTORY_MENU.get(), NpcInventoryScreen::new);
        }

        @SubscribeEvent
        static void pages(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
            event.enqueueWork(com.gaodynasty.lordera.creation.client.CreationPages::register);
        }
    }
}
