package com.gaodynasty.gdynworld.internal.registry;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.menu.ControlMenu;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class GdynMenus {
    public static final DeferredRegister<MenuType<?>> REGISTER = DeferredRegister.create(Registries.MENU, GdynWorld.MOD_ID);

    /** Control mode with unit views open: player inventory + any number of NPCs. */
    public static final DeferredHolder<MenuType<?>, MenuType<ControlMenu>> CONTROL = REGISTER.register("control",
            () -> IMenuTypeExtension.create(ControlMenu::new));

    private GdynMenus() {}
}
