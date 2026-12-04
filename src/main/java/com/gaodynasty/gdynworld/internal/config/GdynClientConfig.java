package com.gaodynasty.gdynworld.internal.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 客户端设置(config/gdynworld-client.toml),从暂停菜单中的GdynWorld按钮编辑。
 */
public final class GdynClientConfig {
    /** 单元面板如何显示基本指令按钮(移动，停止，挖掘。和建筑指令)。 */
    public enum BasicButtons {
        DEFAULT, COMPACT, HIDDEN;

        public BasicButtons next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.EnumValue<BasicButtons> BASIC_BUTTONS;
    private static final ModConfigSpec.BooleanValue BARK_BUBBLES;
    private static final ModConfigSpec.BooleanValue BARK_CHAT;
    private static final ModConfigSpec.BooleanValue SHOW_FPS;
    private static final ModConfigSpec.IntValue LOD_MEDIUM;
    private static final ModConfigSpec.IntValue LOD_FAR;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        BASIC_BUTTONS = b.comment("Basic command buttons in the unit panel: DEFAULT (with hotkeys), COMPACT (no hotkey labels), HIDDEN")
                .defineEnum("basicButtons", BasicButtons.DEFAULT);
        b.push("barks");
        BARK_BUBBLES = b.comment("Show lines as bubbles above NPCs").define("bubbles", true);
        BARK_CHAT = b.comment("Also log lines in chat").define("chat", false);
        b.pop();
        SHOW_FPS = b.comment("Show FPS in the top-left corner of control mode").define("showFps", true);
        b.push("lod");
        LOD_MEDIUM = b.comment("NPCs farther than this (blocks, scaled by how big they look on screen) drop the shadow and script animation layers (armor stays until the far tier)")
                .defineInRange("medium", 48, 4, 512);
        LOD_FAR = b.comment("NPCs farther than this are not drawn in control mode (faction dots, selection and picking stay)")
                .defineInRange("far", 96, 8, 1024);
        b.pop();
        SPEC = b.build();
    }

    private GdynClientConfig() {}

    private static <T> T get(ModConfigSpec.ConfigValue<T> value, T fallback) {
        return SPEC.isLoaded() ? value.get() : fallback;
    }

    private static <T> void set(ModConfigSpec.ConfigValue<T> value, T v) {
        value.set(v);
        value.save();
    }

    public static BasicButtons basicButtons() {
        return get(BASIC_BUTTONS, BasicButtons.DEFAULT);
    }

    public static void setBasicButtons(BasicButtons value) {
        set(BASIC_BUTTONS, value);
    }

    public static int lodMedium() {
        return SPEC.isLoaded() ? LOD_MEDIUM.get() : 48;
    }

    public static int lodFar() {
        return SPEC.isLoaded() ? LOD_FAR.get() : 96;
    }

    public static boolean showFps() {
        return get(SHOW_FPS, true);
    }

    public static void setShowFps(boolean value) {
        set(SHOW_FPS, value);
    }

    public static boolean barkBubbles() {
        return get(BARK_BUBBLES, true);
    }

    public static void setBarkBubbles(boolean value) {
        set(BARK_BUBBLES, value);
    }

    public static boolean barkChat() {
        return get(BARK_CHAT, false);
    }

    public static void setBarkChat(boolean value) {
        set(BARK_CHAT, value);
    }
}
