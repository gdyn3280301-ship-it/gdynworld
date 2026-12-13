package com.gaodynasty.gdynworld.internal.slot.potion;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.Givables;
import com.gaodynasty.gdynworld.internal.slot.SlotPool;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.brewing.IBrewingRecipe;
import net.neoforged.neoforge.event.brewing.RegisterBrewingRecipesEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class PotionSlots {
    public static final DeferredRegister<Potion> REGISTER = DeferredRegister.create(Registries.POTION, GdynWorld.MOD_ID);
    public static final SlotPool<Potion> POOL = SlotPool.create(REGISTER, "potion", "potion_slot_", 64, SlotPotion::new);
    private static volatile Map<String, Map<String, Integer>> recipes = Map.of();

    static {
        Givables.register("potion", () -> AdditionalSlots.ids(AdditionalSlots.Kind.POTION), PotionSlots::stack);
    }

    private PotionSlots() {}

    public static boolean unbound(Potion value) {
        return value instanceof SlotPotion slot
                && !AdditionalSlots.data(AdditionalSlots.Kind.POTION, slot.index).contains("id");
    }

    public static ItemStack stack(String id) {
        int i = AdditionalSlots.index(AdditionalSlots.Kind.POTION, id);
        return i < 0 ? ItemStack.EMPTY : PotionContents.createItemStack(Items.POTION, POOL.holder(i));
    }

    public static void refresh() {
        var byIngredient = new HashMap<String, Map<String, Integer>>();
        for (int i = 0; i < POOL.size(); i++) {
            var row = AdditionalSlots.data(AdditionalSlots.Kind.POTION, i);
            if (row.contains("ingredient")) {
                byIngredient.computeIfAbsent(row.getString("ingredient"), k -> new HashMap<>())
                        .putIfAbsent(row.getString("from"), i);
            }
        }
        recipes = byIngredient;
    }

    @SubscribeEvent
    static void registerBrewing(RegisterBrewingRecipesEvent event) {
        // This one vanilla brewing adapter also sees bindings installed after the brewing table was built.
        event.getBuilder().addRecipe(new IBrewingRecipe() {
            @Override
            public boolean isInput(ItemStack input) {
                return input.get(DataComponents.POTION_CONTENTS) != null;
            }

            @Override
            public boolean isIngredient(ItemStack ingredient) {
                String id = BuiltInRegistries.ITEM.getKey(ingredient.getItem()).toString();
                return recipes.containsKey(id);
            }

            @Override
            public ItemStack getOutput(ItemStack input, ItemStack ingredient) {
                if (!(input.is(Items.POTION) || input.is(Items.SPLASH_POTION) || input.is(Items.LINGERING_POTION))) {
                    return ItemStack.EMPTY;
                }
                PotionContents contents = input.get(DataComponents.POTION_CONTENTS);
                if (contents == null || contents.potion().isEmpty()) {
                    return ItemStack.EMPTY;
                }
                String from = potionId(contents.potion().get());
                String reagent = BuiltInRegistries.ITEM.getKey(ingredient.getItem()).toString();
                var options = recipes.get(reagent);
                Integer slot = options == null ? null : options.get(from);
                return slot == null ? ItemStack.EMPTY : PotionContents.createItemStack(input.getItem(), POOL.holder(slot));
            }
        });
    }

    public static String potionId(Holder<Potion> potion) {
        return BuiltInRegistries.POTION.getKey(potion.value()).toString();
    }

    private static final class SlotPotion extends Potion {
        private final int index;

        SlotPotion(int index) {
            super("gdynworld_potion_slot_" + index);
            this.index = index;
        }

        @Override
        public List<MobEffectInstance> getEffects() {
            var rows = AdditionalSlots.data(AdditionalSlots.Kind.POTION, index).getList("effects", Tag.TAG_COMPOUND);
            List<MobEffectInstance> effects = new ArrayList<>(rows.size());
            for (int i = 0; i < rows.size(); i++) {
                var row = rows.getCompound(i);
                var id = ResourceLocation.tryParse(row.getString("effect"));
                if (id != null) {
                    BuiltInRegistries.MOB_EFFECT.getHolder(id).ifPresent(holder ->
                            effects.add(new MobEffectInstance(holder, row.getInt("duration"), row.getInt("amplifier"))));
                }
            }
            return effects;
        }
    }
}
