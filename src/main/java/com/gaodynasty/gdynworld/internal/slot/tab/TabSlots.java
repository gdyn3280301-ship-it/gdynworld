package com.gaodynasty.gdynworld.internal.slot.tab;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.SlotPool;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class TabSlots {
    public static final DeferredRegister<CreativeModeTab> REGISTER = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, GdynWorld.MOD_ID);
    public static final SlotPool<CreativeModeTab> POOL = SlotPool.create(REGISTER, "creative_tab", "tab_slot_", 8, SlotTab::new);

    private TabSlots() {}

    private static final class SlotTab extends CreativeModeTab {
        private final int index;

        SlotTab(int index) {
            super(CreativeModeTab.builder()
                    .withTabsBefore(
                            ResourceLocation.parse("gdynworld:main"),
                            ResourceLocation.parse("lordera_creation:tools"),
                            ResourceLocation.parse("lordera_creation:materials"),
                            ResourceLocation.parse("lordera_creation:industry"),
                            ResourceLocation.parse("lordera_creation:aviation")
                    )
                    .title(Component.empty()).icon(() -> new ItemStack(Items.PAPER))
                    .displayItems((parameters, output) -> {
                        var rows = AdditionalSlots.data(AdditionalSlots.Kind.TAB, index).getList("items", Tag.TAG_COMPOUND);
                        for (var row : rows) {
                            ItemStack stack = ItemStack.parseOptional(parameters.holders(), (net.minecraft.nbt.CompoundTag) row);
                            if (!stack.isEmpty() && stack.getItem().isEnabled(parameters.enabledFeatures())) {
                                output.accept(stack, TabVisibility.PARENT_TAB_ONLY);
                            }
                        }
                    }));
            this.index = index;
        }

        @Override
        public Component getDisplayName() {
            var data = AdditionalSlots.data(AdditionalSlots.Kind.TAB, index);
            return Component.translatableWithFallback("itemGroup.gdynworld.tab_slot_" + index, data.getString("id"));
        }

        @Override
        public ItemStack getIconItem() {
            var id = ResourceLocation.tryParse(AdditionalSlots.data(AdditionalSlots.Kind.TAB, index).getString("icon"));
            return new ItemStack(id == null ? Items.PAPER : BuiltInRegistries.ITEM.getOptional(id).orElse(Items.PAPER));
        }
    }
}
