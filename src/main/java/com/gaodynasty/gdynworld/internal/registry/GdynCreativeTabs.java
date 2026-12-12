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

    /** 脚本物品和方块（绑定了的；客户端收到绑定后重建这一页）。 */
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> SCRIPT_CONTENT = REGISTER.register("script_content",
            () -> CreativeModeTab.builder()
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
