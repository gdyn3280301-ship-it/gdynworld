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

    /** 控制模式，开放的单元视图：玩家物品栏+任何数量的NPC. */
    public static final DeferredHolder<MenuType<?>, MenuType<ControlMenu>> CONTROL = REGISTER.register("control",
            () -> IMenuTypeExtension.create(ControlMenu::new));

    private GdynMenus() {}
}
