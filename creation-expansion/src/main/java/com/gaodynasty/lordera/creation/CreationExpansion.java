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

    public static final DeferredItem<PortalWand> PORTAL_WAND =
            ITEMS.registerItem("portal_wand", PortalWand::new, new Item.Properties().stacksTo(1));

    public static final DeferredItem<Item> ENGINEERING_METER =
            ITEMS.registerItem("engineering_meter", Item::new, new Item.Properties().stacksTo(1));

    public static final DeferredItem<Item> BRASS_WRENCH =
            ITEMS.registerItem("brass_wrench", Item::new, new Item.Properties().stacksTo(1));

    public static final DeferredItem<Item> PHYSICS_ASSEMBLER =
            ITEMS.registerItem("physics_assembler", Item::new, new Item.Properties().stacksTo(1));

    public static final DeferredItem<Item> PLANE_SPAWNER =
            ITEMS.registerItem("plane_spawner", Item::new, new Item.Properties().stacksTo(1));

    public static final DeferredHolder<MenuType<?>, MenuType<NpcInventoryMenu>> NPC_INVENTORY_MENU =
            MENUS.register("npc_inventory", () -> IMenuTypeExtension.create(NpcInventoryMenu::fromNetwork));

    static {
        TABS.register("tools", () -> CreativeModeTab.builder()
                .withTabsBefore(net.minecraft.resources.ResourceLocation.parse("gdynworld:main"))
                .title(Component.translatable("itemGroup.lordera_creation"))
                .icon(() -> new ItemStack(ENGINEERING_METER.get()))
                .displayItems((parameters, output) -> {
                    output.accept(SPYGLASS.get());
                    output.accept(ENGINEERING_METER.get());
                    output.accept(BRASS_WRENCH.get());
                    output.accept(PHYSICS_ASSEMBLER.get());
                    output.accept(PORTAL_WAND.get());
                })
                .build());
        TABS.register("materials", () -> CreativeModeTab.builder()
                .withTabsBefore(net.minecraft.resources.ResourceLocation.parse("lordera_creation:tools"))
                .title(Component.translatable("itemGroup.lordera_creation.materials"))
                .icon(() -> new ItemStack(com.gaodynasty.lordera.creation.material.IndustrialMaterials.BRASS.ingot().get()))
                .displayItems((parameters, output) -> {
                    for (var item : com.gaodynasty.lordera.creation.material.IndustrialMaterials.tabItems()) {
                        output.accept(item.get());
                    }
                })
                .build());
        TABS.register("industry", () -> CreativeModeTab.builder()
                .withTabsBefore(net.minecraft.resources.ResourceLocation.parse("lordera_creation:materials"))
                .title(Component.translatable("itemGroup.lordera_creation.industry"))
                .icon(() -> new ItemStack(com.gaodynasty.lordera.creation.block.IndustrialMachines.ALLOY_KILN_ITEM.get()))
                .displayItems((parameters, output) -> {
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.CREATIVE_POWER_SOURCE_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.IndustrialMachines.CREATIVE_MOTOR_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.IndustrialMachines.ALLOY_KILN_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.IndustrialMachines.WATER_WHEEL_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.IndustrialMachines.WIND_ROTOR_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.IndustrialMachines.MECHANICAL_PRESS_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.IndustrialMachines.STEAM_BOILER_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.IndustrialMachines.STEAM_ENGINE_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.IndustrialMachines.KINETIC_SHAFT_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.IndustrialMachines.COGWHEEL_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.IndustrialMachines.LARGE_COGWHEEL_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.IndustrialMachines.GEARBOX_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.IndustrialMachines.GEARSHIFT_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.IndustrialMachines.ENCASED_CHAIN_DRIVE_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.IndustrialMachines.KINETIC_CLUTCH_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.IndustrialMachines.HAND_CRANK_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.IndustrialMachines.MILLSTONE_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.DYNAMO_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.ELECTRIC_MOTOR_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.INSULATED_CABLE_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.ELECTRIC_METER_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.IRON_WIRE_SPOOL.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.COPPER_WIRE_SPOOL.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.GOLD_WIRE_SPOOL.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.INSULATION_SLEEVE.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.RESISTOR_BOX_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.CAPACITOR_BOX_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.INDUCTOR_COIL_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.HEATING_COIL_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.ELECTRIC_BUZZER_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.INDUCTION_COOKER_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.COLD_STORAGE_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.ELECTRIC_STROBE_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.ELECTRIC_RELAY_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.ELECTRIC_DIODE_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.ELECTRIC_POTENTIOMETER_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.CIRCUIT_BREAKER_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.THERMISTOR_SENSOR_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.PHOTOCELL_SENSOR_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.TEG_GENERATOR_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.SOLAR_PANEL_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.ELECTROMAGNET_BLOCK_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.REDSTONE_BRIDGE_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.BATTERY_BOX_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.KNIFE_SWITCH_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.FUSE_BOX_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.TRANSFORMER_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.INDUSTRIAL_LAMP_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.ElectricMachines.ELECTRIC_FURNACE_ITEM.get());
                })
                .build());
        TABS.register("aviation", () -> CreativeModeTab.builder()
                .withTabsBefore(net.minecraft.resources.ResourceLocation.parse("lordera_creation:industry"))
                .title(Component.translatable("itemGroup.lordera_creation.aviation"))
                .icon(() -> new ItemStack(com.gaodynasty.lordera.creation.block.AviationBlocks.ROTOR_HUB_ITEM.get()))
                .displayItems((parameters, output) -> {
                    output.accept(PLANE_SPAWNER.get());
                    output.accept(com.gaodynasty.lordera.creation.block.AviationBlocks.AVIATION_SEAT_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.AviationBlocks.ROTOR_HUB_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.AviationBlocks.AERO_BLADE_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.AviationBlocks.VECTOR_THRUSTER_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.AviationBlocks.GYRO_STABILIZER_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.AviationBlocks.TURBINE_CORE_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.AviationBlocks.PHYSICS_BEARING_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.AviationBlocks.TORSION_BEARING_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.AviationBlocks.PHYSICS_PISTON_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.AviationBlocks.WHEEL_MOUNT_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.AviationBlocks.DOCKING_ANCHOR_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.AviationBlocks.AIRFOIL_WING_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.AviationBlocks.BALLOON_FABRIC_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.AviationBlocks.HOT_AIR_BURNER_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.AviationBlocks.BALLAST_TANK_ITEM.get());
                    output.accept(com.gaodynasty.lordera.creation.block.AviationBlocks.DECOUPLER_BOLT_ITEM.get());
                })
                .build());
    }

    public CreationExpansion(IEventBus modBus) {
        // Mod construction precedes the core's common-setup script prewarm.
        OpSyncNetwork.recoverBeforePrewarm();
        ITEMS.register(modBus);
        com.gaodynasty.lordera.creation.material.IndustrialMaterials.register(modBus);
        com.gaodynasty.lordera.creation.block.IndustrialMachines.register(modBus);
        com.gaodynasty.lordera.creation.block.ElectricMachines.register(modBus);
        com.gaodynasty.lordera.creation.block.AviationBlocks.register(modBus);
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
