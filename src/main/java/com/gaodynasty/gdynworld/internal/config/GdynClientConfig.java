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
    private static final ModConfigSpec.BooleanValue SHOW_FPS, RENDER_PROFILE, AUTO_BUDGET;
    private static final ModConfigSpec.IntValue TARGET_FPS;
    private static final ModConfigSpec.BooleanValue SHOW_PAUSE_BUTTON;
    private static final ModConfigSpec.BooleanValue SELECT_MOBS;
    private static final ModConfigSpec.BooleanValue CUSTOM_RENDERING;
    private static final ModConfigSpec.BooleanValue MODEL_BLOOM, MODEL_LIGHTS;
    private static final ModConfigSpec.BooleanValue CONTACT_AO, REFLECTIONS, WORLD_HDR, AUTO_EXPOSURE, SUN_SHADOWS;
    private static final ModConfigSpec.IntValue LOD_MEDIUM;
    private static final ModConfigSpec.IntValue LOD_FAR;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        BASIC_BUTTONS = b.comment("Basic command buttons in the unit panel: DEFAULT (with hotkeys), COMPACT (no hotkey labels), HIDDEN")
                .defineEnum("basicButtons", BasicButtons.DEFAULT);
        AUTO_BUDGET = b.define("autoRenderBudget",false);
        TARGET_FPS = b.defineInRange("renderTargetFps",60,30,240);
        RENDER_PROFILE = b.define("renderProfile",false);
        SHOW_FPS = b.comment("Show FPS in the top-left corner of control mode").define("showFps", true);
        SHOW_PAUSE_BUTTON = b.comment("Show the compact Lord Era settings emblem button next to Options on the pause menu").define("showPauseButton", true);
        SELECT_MOBS = b.comment("Control mode can box-select and command vanilla and modded mobs (your own side's, or any if you are OP)").define("selectMobs", false);
        CUSTOM_RENDERING = b.comment("Batch NPC draws and draw model effects with Lord Era's own shaders (turned off automatically while a shader pack is in use)")
                .define("customRendering", true);
        MODEL_BLOOM = b.define("modelBloom", true);
        MODEL_LIGHTS = b.define("modelLights", true);
        CONTACT_AO = b.define("contactAO", false);
        REFLECTIONS = b.define("screenReflections", false);
        WORLD_HDR = b.define("worldHdr",false);
        AUTO_EXPOSURE = b.define("autoExposure",true);
        SUN_SHADOWS = b.define("sunShadows",false);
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

    public static boolean customRendering() {
        return get(CUSTOM_RENDERING, true);
    }

    public static boolean worldHdr() { return get(WORLD_HDR,false); }
    public static void setWorldHdr(boolean value) { set(WORLD_HDR,value); }
    public static boolean autoExposure() { return get(AUTO_EXPOSURE,true); }
    public static void setAutoExposure(boolean value) { set(AUTO_EXPOSURE,value); }
    public static boolean sunShadows() { return get(SUN_SHADOWS,false); }
    public static void setSunShadows(boolean value) { set(SUN_SHADOWS,value); }

    public static boolean reflections() { return get(REFLECTIONS,false); }
    public static void setReflections(boolean value) { set(REFLECTIONS,value); }

    public static boolean contactAO() { return get(CONTACT_AO,false); }
    public static void setContactAO(boolean value) { set(CONTACT_AO,value); }

    public static boolean modelLights() { return get(MODEL_LIGHTS,true); }
    public static boolean modelBloom() { return get(MODEL_BLOOM,true); }
    public static void setModelBloom(boolean value) { set(MODEL_BLOOM,value); }

    public static void setCustomRendering(boolean value) {
        set(CUSTOM_RENDERING, value);
    }

    public static boolean autoBudget() { return get(AUTO_BUDGET,false); }
    public static void setAutoBudget(boolean value) { set(AUTO_BUDGET,value); }
    public static int targetFps() { return get(TARGET_FPS,60); }
    public static void setTargetFps(int value) { set(TARGET_FPS,Math.clamp(value,30,240)); }

    public static boolean renderProfile() { return get(RENDER_PROFILE,false); }
    public static void setRenderProfile(boolean value) { set(RENDER_PROFILE,value); }

    public static boolean showFps() {
        return get(SHOW_FPS, true);
    }

    public static void setShowFps(boolean value) {
        set(SHOW_FPS, value);
    }

    public static boolean showPauseButton() {
        return get(SHOW_PAUSE_BUTTON, true);
    }

    public static void setShowPauseButton(boolean value) {
        set(SHOW_PAUSE_BUTTON, value);
    }

    public static boolean selectMobs() {
        return get(SELECT_MOBS, false);
    }

    public static void setSelectMobs(boolean value) {
        set(SELECT_MOBS, value);
    }
}
