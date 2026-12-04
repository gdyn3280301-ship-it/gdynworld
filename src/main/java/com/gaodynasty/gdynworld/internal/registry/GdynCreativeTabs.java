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
                        output.accept(GdynItems.NPC_SPYGLASS.get());
                        output.accept(GdynItems.BUILDING_WAND.get());
                        output.accept(GdynItems.SCRIPT_WAND.get());
                        output.accept(GdynItems.NPC_COPY_WAND.get());
                        output.accept(GdynItems.STORAGE_CRATE.get());
                    })
                    .build());

    private GdynCreativeTabs() {}
}
