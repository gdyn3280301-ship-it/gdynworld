package com.gaodynasty.lordera.creation.tweaks;

import com.gaodynasty.gdynworld.api.script.ServerSettings;
import com.gaodynasty.lordera.creation.CreationExpansion;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

/** 注册创造附属一级服务端设置页：「原版调整」。 */
@EventBusSubscriber(modid = CreationExpansion.MOD_ID)
public final class VanillaTweaksSettingsPage {
    private static final String ID = "lordera_creation:vanilla_tweaks";
    private static final String KEY = ID + ".";

    private VanillaTweaksSettingsPage() {}

    @SubscribeEvent
    static void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(VanillaTweaksSettingsPage::register);
    }

    private static Component text(String name) {
        return Component.translatable("settings.lordera_creation.tweaks." + name);
    }

    static void register() {
        ServerSettings.registerPage(ID, text("title"), 15, page -> {
            var explosions = text("section.explosions");
            var transport = text("section.transport");
            var portals = text("section.portals");
            var lighting = text("section.lighting");
            var physics = text("section.physics");
            page.saveWith(VanillaTweaksConfig::save);

            page.boolField(KEY + "disableTntBlockDamage", explosions, text("tnt_no_blocks"), text("tnt_no_blocks.hint"),
                    false, s -> VanillaTweaksConfig.get().disableTntBlockDamage,
                    (s, v) -> VanillaTweaksConfig.get().disableTntBlockDamage = v);
            page.boolField(KEY + "disableCreeperGriefing", explosions, text("creeper_no_blocks"), text("creeper_no_blocks.hint"),
                    false, s -> VanillaTweaksConfig.get().disableCreeperGriefing,
                    (s, v) -> VanillaTweaksConfig.get().disableCreeperGriefing = v);
            page.doubleField(KEY + "tntDamageMultiplier", explosions, text("tnt_damage_mult"), text("tnt_damage_mult.hint"),
                    0.0, 4.0, 0.1, false, s -> VanillaTweaksConfig.get().tntDamageMultiplier,
                    (s, v) -> VanillaTweaksConfig.get().tntDamageMultiplier = v);

            page.boolField(KEY + "forbidLandBoating", transport, text("forbid_land_boat"), text("forbid_land_boat.hint"),
                    false, s -> VanillaTweaksConfig.get().forbidLandBoating,
                    (s, v) -> VanillaTweaksConfig.get().forbidLandBoating = v);
            page.boolField(KEY + "disableElytraBoost", transport, text("disable_elytra_boost"), text("disable_elytra_boost.hint"),
                    false, s -> VanillaTweaksConfig.get().disableElytraBoost,
                    (s, v) -> VanillaTweaksConfig.get().disableElytraBoost = v);

            page.intField(KEY + "maxNetherPortalsPerWorld", portals, text("max_nether_portals"), text("max_nether_portals.hint"),
                    0, 64, 1, false, s -> VanillaTweaksConfig.get().maxNetherPortalsPerWorld,
                    (s, v) -> VanillaTweaksConfig.get().maxNetherPortalsPerWorld = v);
            page.intField(KEY + "maxNetherPortalSize", portals, text("max_portal_size"), text("max_portal_size.hint"),
                    0, 23, 1, false, s -> VanillaTweaksConfig.get().maxNetherPortalSize,
                    (s, v) -> VanillaTweaksConfig.get().maxNetherPortalSize = v);

            page.boolField(KEY + "limitedTorches", lighting, text("limited_torches"), text("limited_torches.hint"),
                    false, s -> VanillaTweaksConfig.get().limitedTorches,
                    (s, v) -> VanillaTweaksConfig.get().limitedTorches = v);
            page.intField(KEY + "torchBurnMinutes", lighting, text("torch_burn_minutes"), text("torch_burn_minutes.hint"),
                    1, 180, 1, false, s -> VanillaTweaksConfig.get().torchBurnMinutes,
                    (s, v) -> VanillaTweaksConfig.get().torchBurnMinutes = v);
            page.boolField(KEY + "rainExtinguishesTorches", lighting, text("rain_extinguish_torches"), text("rain_extinguish_torches.hint"),
                    false, s -> VanillaTweaksConfig.get().rainExtinguishesTorches,
                    (s, v) -> VanillaTweaksConfig.get().rainExtinguishesTorches = v);

            page.boolField(KEY + "enableItemWeight", physics, text("enable_item_weight"), text("enable_item_weight.hint"),
                    false, s -> VanillaTweaksConfig.get().enableItemWeight,
                    (s, v) -> VanillaTweaksConfig.get().enableItemWeight = v);
            page.intField(KEY + "maxCarryKg", physics, text("max_carry_kg"), text("max_carry_kg.hint"),
                    50, 2000, 10, false, s -> VanillaTweaksConfig.get().maxCarryKg,
                    (s, v) -> VanillaTweaksConfig.get().maxCarryKg = v);
            page.intField(KEY + "elytraWeightLimitKg", physics, text("elytra_weight_limit"), text("elytra_weight_limit.hint"),
                    20, 500, 10, false, s -> VanillaTweaksConfig.get().elytraWeightLimitKg,
                    (s, v) -> VanillaTweaksConfig.get().elytraWeightLimitKg = v);
            page.doubleField(KEY + "worldGravityScale", physics, text("gravity_scale"), text("gravity_scale.hint"),
                    0.2, 3.0, 0.1, false, s -> VanillaTweaksConfig.get().worldGravityScale,
                    (s, v) -> VanillaTweaksConfig.get().worldGravityScale = v);
        });
    }
}
