package com.gaodynasty.gdynworld.internal.client;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.ui.TextButton;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/**
 * 客户端入口：mod列表中的设置屏幕，以及暂停(Esc)菜单左下角的"GdynWorld"按钮。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class GdynClientEntry {
    private GdynClientEntry() {}

    public static void register(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, (c, parent) -> com.gaodynasty.gdynworld.api.script.client.ClientUi.screen("settings", parent, () -> new GdynSettingsScreen(parent)));
    }

    @SubscribeEvent
    static void onScreenInit(ScreenEvent.Init.Post event) {
        if (event.getScreen() instanceof PauseScreen pause && pause.showsPauseMenu()) {
            event.addListener(new TextButton(4, pause.height - 20, 84, 16,
                    Component.translatable("gui." + GdynWorld.MOD_ID + ".settings.button"),
                    () -> pause.getMinecraft().setScreen(com.gaodynasty.gdynworld.api.script.client.ClientUi.screen("settings", pause, () -> new GdynSettingsScreen(pause)))));
        }
    }
}
