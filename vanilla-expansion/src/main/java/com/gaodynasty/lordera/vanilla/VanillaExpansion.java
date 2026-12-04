package com.gaodynasty.lordera.vanilla;

import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(VanillaExpansion.MOD_ID)
public final class VanillaExpansion {
    public static final String MOD_ID = "lordera_vanilla";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);

    private static final DeferredItem<Item> SLIME_CAKE = ITEMS.registerSimpleItem("slime_cake",
            new Item.Properties().food(new FoodProperties.Builder()
                    .nutrition(10)
                    .saturationModifier(0.45F)
                    .effect(() -> new MobEffectInstance(MobEffects.JUMP, 600), 1.0F)
                    .build()));

    private static final DeferredItem<FeatherPendant> FEATHER_PENDANT =
            ITEMS.registerItem("feather_pendant", FeatherPendant::new, new Item.Properties().stacksTo(1));

    public VanillaExpansion(IEventBus modBus) {
        ITEMS.register(modBus);
        modBus.addListener(VanillaExpansion::fillCreativeTabs);
    }

    private static void fillCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (CreativeModeTabs.FOOD_AND_DRINKS.equals(event.getTabKey())) {
            event.accept(SLIME_CAKE);
        }
        if (CreativeModeTabs.TOOLS_AND_UTILITIES.equals(event.getTabKey())) {
            event.accept(FEATHER_PENDANT);
        }
    }
}
