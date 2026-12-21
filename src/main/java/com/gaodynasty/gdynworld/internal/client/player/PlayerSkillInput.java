package com.gaodynasty.gdynworld.internal.client.player;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.client.ClientPlayerSkills;
import com.gaodynasty.gdynworld.api.script.client.ClientUi;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;

/**
 * 玩家技能的按键（不在控制模式时）：技能键（默认 Alt + 1～6）放当前页对应槽里的技能，反引号 ` 切技能页，侧键（鼠标 5）打开技能界面，
 * 退格中止行为树里正在做的事。只管输入；技能栏、技能界面都由客户端脚本画（内置 {@code core:PlayerHud}，
 * 界面 ID {@code player_skills}，经 {@link ClientUi#replaceScreen}）。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class PlayerSkillInput {
    private static final String CATEGORY = "key.categories." + GdynWorld.MOD_ID + ".player_skills";

    /** 一页的技能键（默认 Alt + 1～6，和 WASD、快捷栏的 1～9 不打架）。 */
    public static final KeyMapping[] KEYS = {
            alt("player_skill_slot_1", GLFW.GLFW_KEY_1), alt("player_skill_slot_2", GLFW.GLFW_KEY_2), alt("player_skill_slot_3", GLFW.GLFW_KEY_3),
            alt("player_skill_slot_4", GLFW.GLFW_KEY_4), alt("player_skill_slot_5", GLFW.GLFW_KEY_5), alt("player_skill_slot_6", GLFW.GLFW_KEY_6)};
    /** 切技能页（默认反引号）。 */
    public static final KeyMapping PAGE = key("player_skill_page", GLFW.GLFW_KEY_GRAVE_ACCENT);
    public static final KeyMapping MENU = new KeyMapping("key." + GdynWorld.MOD_ID + ".player_skill_menu", KeyConflictContext.IN_GAME,
            InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_5, CATEGORY);
    public static final KeyMapping CANCEL = key("player_cancel", GLFW.GLFW_KEY_BACKSPACE);

    private PlayerSkillInput() {}

    @SubscribeEvent
    static void onLogout(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        ClientPlayerSkills.clear();
    }

    private static KeyMapping alt(String name, int code) {
        return new KeyMapping("key." + GdynWorld.MOD_ID + "." + name, KeyConflictContext.IN_GAME,
                net.neoforged.neoforge.client.settings.KeyModifier.ALT, InputConstants.Type.KEYSYM, code, CATEGORY);
    }

    private static KeyMapping key(String name, int code) {
        return new KeyMapping("key." + GdynWorld.MOD_ID + "." + name, KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM, code, CATEGORY);
    }

    @SubscribeEvent
    static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        for (KeyMapping k : KEYS) {
            event.register(k);
        }
        event.register(PAGE);
        event.register(MENU);
        event.register(CANCEL);
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        boolean free = mc.player != null && mc.screen == null;
        for (int i = 0; i < KEYS.length; i++) {
            while (KEYS[i].consumeClick()) {
                if (free) {
                    ClientPlayerSkills.castSlot(ClientPlayerSkills.page() * ClientPlayerSkills.PAGE_SIZE + i);
                }
            }
        }
        while (PAGE.consumeClick()) {
            if (free) {
                ClientPlayerSkills.nextPage();
            }
        }
        while (MENU.consumeClick()) {
            if (free) {
                openMenu();
            }
        }
        while (CANCEL.consumeClick()) {
            if (free) {
                ClientPlayerSkills.cancel();
            }
        }
    }

    /** 打开技能界面（客户端脚本没登记就什么都不做）。 */
    public static void openMenu() {
        Minecraft mc = Minecraft.getInstance();
        net.minecraft.client.gui.screens.Screen s = ClientUi.screen("player_skills", mc.screen, () -> null);
        if (s != null) {
            mc.setScreen(s);
        }
    }
}
