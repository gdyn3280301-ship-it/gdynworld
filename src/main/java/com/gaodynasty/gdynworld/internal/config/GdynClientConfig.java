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

    /** 高清 GLB 模型贴图过滤等级（类似大型游戏的贴图过滤 / 各向异性过滤选项，实时生效）。 */
    public enum TextureFiltering {
        OFF, BILINEAR, TRILINEAR, ANISO_4X, ANISO_8X, ANISO_16X;

        public TextureFiltering next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    /** 自有界面库的主题，名字就是样式表文件名。 */
    public enum UiTheme { DUSK, PAPER, VANILLA, GLASS }

    /** 快速飞行时画什么。 */
    public enum Airflow {
        OFF(false, false), TRAILS(true, false), STREAKS(false, true), ALL(true, true);

        public final boolean trails, streaks;

        Airflow(boolean trails, boolean streaks) {
            this.trails = trails;
            this.streaks = streaks;
        }

        public Airflow next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.EnumValue<BasicButtons> BASIC_BUTTONS;
    private static final ModConfigSpec.EnumValue<TextureFiltering> GLB_TEXTURE_FILTERING;
    private static final ModConfigSpec.BooleanValue SHOW_FPS, RENDER_PROFILE, AUTO_BUDGET;
    private static final ModConfigSpec.IntValue TARGET_FPS;
    private static final ModConfigSpec.BooleanValue SHOW_PAUSE_BUTTON;
    private static final ModConfigSpec.BooleanValue SELECT_MOBS;
    private static final ModConfigSpec.BooleanValue ASSET_NOTICES;
    private static final ModConfigSpec.BooleanValue CUSTOM_RENDERING;
    private static final ModConfigSpec.BooleanValue MODEL_BLOOM, MODEL_LIGHTS, BENDING, SOUND_ECHO, SOUND_MUFFLE, SOUND_DOPPLER;
    private static final ModConfigSpec.EnumValue<Airflow> AIRFLOW;
    private static final ModConfigSpec.EnumValue<UiTheme> UI_THEME;
    private static final ModConfigSpec.IntValue UI_FROST;
    private static final ModConfigSpec.BooleanValue WORLD_HDR, AUTO_EXPOSURE;
    private static final ModConfigSpec.IntValue LOD_MEDIUM;
    private static final ModConfigSpec.IntValue LOD_FAR, DECOR, SHIP_VIEW;
    private static final ModConfigSpec.BooleanValue FAR_TERRAIN, ITEM_BATCHING;
    private static final ModConfigSpec.IntValue FAR_DISTANCE, FAR_DISK;
    private static final ModConfigSpec.EnumValue<FarQuality> FAR_QUALITY;
    private static final ModConfigSpec.BooleanValue FAR_GENERATE;
    private static final ModConfigSpec.BooleanValue ITEM_PHYSICS;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        BASIC_BUTTONS = b.comment("Basic command buttons in the unit panel: DEFAULT (with hotkeys), COMPACT (no hotkey labels), HIDDEN")
                .defineEnum("basicButtons", BasicButtons.DEFAULT);
        GLB_TEXTURE_FILTERING = b.comment("Texture filtering & anisotropic filtering for GLB models (eliminates distance shimmering/noise): OFF, BILINEAR, TRILINEAR, ANISO_4X, ANISO_8X, ANISO_16X")
                .defineEnum("glbTextureFiltering", TextureFiltering.ANISO_8X);
        AUTO_BUDGET = b.define("autoRenderBudget",false);
        TARGET_FPS = b.defineInRange("renderTargetFps",60,30,240);
        RENDER_PROFILE = b.define("renderProfile",false);
        SHOW_FPS = b.comment("Show FPS in the top-left corner of control mode").define("showFps", true);
        SHOW_PAUSE_BUTTON = b.comment("Show the compact Lord Era settings emblem button next to Options on the pause menu").define("showPauseButton", true);
        SELECT_MOBS = b.comment("Control mode can box-select and command vanilla and modded mobs (your own side's, or any if you are OP)").define("selectMobs", false);
        ASSET_NOTICES = b.comment("Show a toast when the server replaces an external asset this client has used").define("assetNotices", true);
        CUSTOM_RENDERING = b.comment("Batch NPC draws and draw model effects with Lord Era's own shaders (turned off automatically while a shader pack is in use)")
                .define("customRendering", true);
        MODEL_BLOOM = b.define("modelBloom", true);
        MODEL_LIGHTS = b.define("modelLights", true);
        SOUND_ECHO = b.comment("Echo in caves, rooms and ship cabins").define("soundEcho", true);
        SOUND_MUFFLE = b.comment("Sounds behind walls and under water are dull").define("soundMuffle", true);
        SOUND_DOPPLER = b.comment("Pitch shifts when a sound source or you move fast").define("soundDoppler", true);
        BENDING = b.comment("Draw blocks on ships and machines bending under load").define("bending", true);
        AIRFLOW = b.comment("Drawn around fast ships and planes: wing tip trails, wind streaks, both or nothing").defineEnum("flightEffect", Airflow.TRAILS);
        UI_THEME = b.comment("Look of the workbench, editors and script screens").defineEnum("uiTheme", UiTheme.DUSK);
        UI_FROST = b.comment("Frosted glass behind menus, drop-downs, tooltips and notices, percent; 0 keeps them solid").defineInRange("uiFrost", 0, 0, 100);
        SHIP_VIEW = b.comment("How much the view leans with the ship or vehicle you are on, percent; 0 keeps the horizon level").defineInRange("shipView", 0, 0, 100);
        DECOR = b.comment("How many decorative physics pieces (debris, ragdoll limbs) may exist at once on this client; 0 turns them off").defineInRange("decor", 400, 0, 4000);
        WORLD_HDR = b.define("worldHdr",false);
        AUTO_EXPOSURE = b.define("autoExposure",false);
        ITEM_PHYSICS = b.comment("Dropped items tumble in the air and lie flat on the ground instead of floating and spinning").define("itemPhysics", true);
        ITEM_BATCHING = b.comment("Draw many copies of the same item (drops, item frames, displays, held items) with one instanced draw call; looks the same as vanilla").define("itemBatching", true);
        b.push("farTerrain");
        FAR_TERRAIN = b.comment("Remember terrain you have been to and draw it simplified beyond the render distance").define("enabled", false);
        FAR_DISTANCE = b.comment("How far to draw it, chunks").defineInRange("distance", 96, 16, 256);
        FAR_GENERATE = b.comment("Also ask the server for places you have never been to; it generates them in the background").define("generate", true);
        FAR_QUALITY = b.comment("How soon distant terrain turns coarse").defineEnum("quality", FarQuality.MEDIUM);
        FAR_DISK = b.comment("Disk space for one server or save, MB; the oldest places are dropped first").defineInRange("diskMb", 512, 64, 16384);
        b.pop();
        b.push("lod");
        LOD_MEDIUM = b.comment("NPCs farther than this (blocks, scaled by how big they look on screen) drop the shadow and script animation layers (armor stays until the far tier)")
                .defineInRange("medium", 48, 4, 512);
        LOD_FAR = b.comment("NPCs farther than this are not drawn in control mode (faction dots, selection and picking stay)")
                .defineInRange("far", 96, 8, 1024);
        b.pop();
        SPEC = b.build();
    }

    private GdynClientConfig() {}

    public enum FarQuality {
        LOW, MEDIUM, HIGH;

        public FarQuality next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    public static boolean itemPhysics() { return get(ITEM_PHYSICS, true); }
    public static void setItemPhysics(boolean value) { set(ITEM_PHYSICS, value); }
    public static boolean itemBatching() { return get(ITEM_BATCHING, true); }
    public static void setItemBatching(boolean value) { set(ITEM_BATCHING, value); }
    public static boolean farTerrain() { return get(FAR_TERRAIN, false); }
    public static void setFarTerrain(boolean value) { set(FAR_TERRAIN, value); }
    public static int farDistance() { return get(FAR_DISTANCE, 96); }
    public static void setFarDistance(int value) { set(FAR_DISTANCE, Math.clamp(value, 16, 256)); }
    public static boolean farGenerate() { return get(FAR_GENERATE, true); }
    public static void setFarGenerate(boolean value) { set(FAR_GENERATE, value); }
    public static FarQuality farQuality() { return get(FAR_QUALITY, FarQuality.MEDIUM); }
    public static void setFarQuality(FarQuality value) { set(FAR_QUALITY, value); }
    public static int farDisk() { return get(FAR_DISK, 512); }
    public static void setFarDisk(int value) { set(FAR_DISK, Math.clamp(value, 64, 16384)); }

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

    public static TextureFiltering glbTextureFiltering() {
        return get(GLB_TEXTURE_FILTERING, TextureFiltering.ANISO_8X);
    }

    public static void setGlbTextureFiltering(TextureFiltering value) {
        set(GLB_TEXTURE_FILTERING, value);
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
    public static boolean autoExposure() { return get(AUTO_EXPOSURE,false); }
    public static void setAutoExposure(boolean value) { set(AUTO_EXPOSURE,value); }

    public static boolean soundEcho() { return get(SOUND_ECHO,true); }
    public static void setSoundEcho(boolean value) { set(SOUND_ECHO,value); }
    public static boolean soundMuffle() { return get(SOUND_MUFFLE,true); }
    public static void setSoundMuffle(boolean value) { set(SOUND_MUFFLE,value); }
    public static boolean soundDoppler() { return get(SOUND_DOPPLER,true); }
    public static void setSoundDoppler(boolean value) { set(SOUND_DOPPLER,value); }
    public static boolean modelLights() { return get(MODEL_LIGHTS,true); }
    public static Airflow airflow() { return get(AIRFLOW, Airflow.TRAILS); }
    public static void setAirflow(Airflow value) { set(AIRFLOW,value); }
    public static UiTheme uiTheme() { return get(UI_THEME, UiTheme.DUSK); }
    public static void setUiTheme(UiTheme value) {
        set(UI_THEME, value);
        com.gaodynasty.gdynworld.api.ui.Ui.setTheme(value.name().toLowerCase(java.util.Locale.ROOT));
    }
    public static int uiFrost() { return get(UI_FROST,0); }
    public static void setUiFrost(int value) { set(UI_FROST,Math.clamp(value,0,100)); }
    public static int shipView() { return get(SHIP_VIEW,0); }
    public static void setShipView(int value) { set(SHIP_VIEW,Math.clamp(value,0,100)); }
    public static int decor() { return get(DECOR,400); }
    public static void setDecor(int value) { set(DECOR,Math.clamp(value,0,4000)); }
    public static boolean bending() { return get(BENDING,true); }
    public static void setBending(boolean value) { set(BENDING,value); }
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

    public static boolean assetNotices() {
        return get(ASSET_NOTICES, true);
    }

    public static void setAssetNotices(boolean value) {
        set(ASSET_NOTICES, value);
    }
}
