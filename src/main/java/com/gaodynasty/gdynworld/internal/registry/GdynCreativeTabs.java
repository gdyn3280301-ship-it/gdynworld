package com.gaodynasty.gdynworld.internal.registry;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class GdynCreativeTabs {
    public static final DeferredRegister<CreativeModeTab> REGISTER = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, GdynWorld.MOD_ID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> MAIN = REGISTER.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup." + GdynWorld.MOD_ID))
                    .icon(() -> new ItemStack(GdynItems.NPC_WAND.get()))
                    .displayItems((params, output) -> {
                        output.accept(GdynItems.NPC_WAND.get());
                        output.accept(GdynItems.BUILDING_WAND.get());
                        output.accept(GdynItems.SCRIPT_WAND.get());
                        output.accept(GdynItems.NPC_COPY_WAND.get());
                    })
                    .build());

    /** 脚本物品和方块（始终排在核心、创造与工业标签页之后的最后一位）。 */
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> SCRIPT_CONTENT = REGISTER.register("script_content",
            () -> CreativeModeTab.builder()
                    .withTabsBefore(
                            net.minecraft.resources.ResourceLocation.parse("gdynworld:main"),
                            net.minecraft.resources.ResourceLocation.parse("lordera_creation:tools"),
                            net.minecraft.resources.ResourceLocation.parse("lordera_creation:materials"),
                            net.minecraft.resources.ResourceLocation.parse("lordera_creation:industry"),
                            net.minecraft.resources.ResourceLocation.parse("lordera_creation:aviation"),
                            net.minecraft.resources.ResourceLocation.parse("gdynworld:tab_slot_0"),
                            net.minecraft.resources.ResourceLocation.parse("gdynworld:tab_slot_1"),
                            net.minecraft.resources.ResourceLocation.parse("gdynworld:tab_slot_2"),
                            net.minecraft.resources.ResourceLocation.parse("gdynworld:tab_slot_3"),
                            net.minecraft.resources.ResourceLocation.parse("gdynworld:tab_slot_4"),
                            net.minecraft.resources.ResourceLocation.parse("gdynworld:tab_slot_5"),
                            net.minecraft.resources.ResourceLocation.parse("gdynworld:tab_slot_6"),
                            net.minecraft.resources.ResourceLocation.parse("gdynworld:tab_slot_7")
                    )
                    .title(Component.translatable("itemGroup.gdynworld.script_content"))
                    .icon(() -> new ItemStack(net.minecraft.world.item.Items.COMMAND_BLOCK))
                    .displayItems((params, output) -> {
                        for (String id : com.gaodynasty.gdynworld.internal.slot.content.ContentSlots.boundIds()) {
                            var item = com.gaodynasty.gdynworld.internal.slot.content.ContentSlots.itemOf(id);
                            if (item != null) {
                                output.accept(item);
                            }
                        }
                    })
                    .build());

    private GdynCreativeTabs() {}
}
