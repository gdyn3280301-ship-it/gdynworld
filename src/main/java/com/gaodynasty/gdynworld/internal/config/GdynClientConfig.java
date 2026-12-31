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
    private static final ModConfigSpec.BooleanValue SHOW_FPS, PIECE_COMPUTE, PIECE_BATCH, PIECE_INDIRECT, RENDER_PROFILE, AUTO_BUDGET, HITCH_LOG;
    private static final ModConfigSpec.IntValue TARGET_FPS;
    private static final ModConfigSpec.BooleanValue SHOW_PAUSE_BUTTON;
    private static final ModConfigSpec.BooleanValue SELECT_MOBS;
    private static final ModConfigSpec.BooleanValue ASSET_NOTICES;
    private static final ModConfigSpec.BooleanValue CUSTOM_RENDERING;
    private static final ModConfigSpec.BooleanValue MODEL_BLOOM, MODEL_LIGHTS, BENDING, SOUND_TRAVEL, SOUND_DYNAMICS, SOUND_ECHO, SOUND_MUFFLE, SOUND_DOPPLER;
    private static final ModConfigSpec.EnumValue<Airflow> AIRFLOW;
    private static final ModConfigSpec.EnumValue<UiTheme> UI_THEME;
    private static final ModConfigSpec.IntValue UI_FROST, PORTAL_VIEWS, PORTAL_DEPTH;
    private static final ModConfigSpec.BooleanValue WORLD_HDR, AUTO_EXPOSURE;
    private static final ModConfigSpec.IntValue LOD_MEDIUM;
    private static final ModConfigSpec.IntValue LOD_FAR, DECOR, SHIP_VIEW, VEHICLE_LEAN, VEHICLE_DISTANCE, SOUND_VOICES;
    private static final ModConfigSpec.BooleanValue VEHICLE_CAMERA;
    private static final ModConfigSpec.BooleanValue NPC_INSTANCING, NPC_FAR_PROXY;
    private static final ModConfigSpec.BooleanValue GLB_COMPUTE;
    private static final ModConfigSpec.BooleanValue FAR_TERRAIN, ITEM_BATCHING, TERRAIN_BATCHES, STILL_BLOCKS, REST_BATCHING, ENTITY_BATCHING, STREAM_UPLOADS, SHADER_CACHE, CULL_HIDDEN, CULL_LEAVES, JOINED_TEXTURES, IDLE_FPS, HOT_CONTENT, QUIET_RELOAD;
    private static final ModConfigSpec.IntValue RENDER_SCALE;
    private static final ModConfigSpec.BooleanValue AUTO_SCALE;
    private static final ModConfigSpec.IntValue FAR_DISTANCE, FAR_DISK;
    private static final ModConfigSpec.EnumValue<FarQuality> FAR_QUALITY;
    private static final ModConfigSpec.BooleanValue FAR_GENERATE, SMOOTH_BODY_MOTION, TERRAIN_BUDGET, LOCAL_MESH, DEPTH_CULL, PREDICT_RIDE, BURST_UPDATES, SECONDARY_CLOUDS, DEBRIS_BUDGET, DEBRIS_ADMISSION, ASYNC_PIECE_MESH, NPC_VERTEX_BATCH, LIGHT_QUIT, HUD_BATCH, FAST_NPC_MODELS, COMPACT_QUADS, ASYNC_OCCLUSION, BORDERLESS_FULLSCREEN, SKY_SAMPLES;
    private static final ModConfigSpec.BooleanValue ITEM_PHYSICS;
    private static final ModConfigSpec.BooleanValue IME_CONTROL, PINYIN_SEARCH, PINYIN_FUZZY;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        BASIC_BUTTONS = b.comment("Basic command buttons in the unit panel: DEFAULT (with hotkeys), COMPACT (no hotkey labels), HIDDEN")
                .defineEnum("basicButtons", BasicButtons.DEFAULT);
        GLB_TEXTURE_FILTERING = b.comment("Texture filtering & anisotropic filtering for GLB models (eliminates distance shimmering/noise): OFF, BILINEAR, TRILINEAR, ANISO_4X, ANISO_8X, ANISO_16X")
                .defineEnum("glbTextureFiltering", TextureFiltering.ANISO_8X);
        AUTO_BUDGET = b.define("autoRenderBudget",false);
        TARGET_FPS = b.defineInRange("renderTargetFps",60,30,240);
        PIECE_COMPUTE = b.define("pieceCompute",true);
        PIECE_INDIRECT = b.define("pieceIndirect",false);
        PIECE_BATCH = b.define("pieceBatch",true);
        RENDER_PROFILE = b.define("renderProfile",false);
        HITCH_LOG = b.comment("Keep samples of the last 30 seconds for the mark-a-problem key").define("hitchLog", false);
        SHOW_FPS = b.comment("Show FPS in the top-left corner of control mode").define("showFps", true);
        SHOW_PAUSE_BUTTON = b.comment("Show the compact Lord Era settings emblem button next to Options on the pause menu").define("showPauseButton", true);
        SELECT_MOBS = b.comment("Control mode can box-select and command vanilla and modded mobs (your own side's, or any if you are OP)").define("selectMobs", false);
        ASSET_NOTICES = b.comment("Show a toast when the server replaces an external asset this client has used").define("assetNotices", true);
        CUSTOM_RENDERING = b.comment("Batch NPC draws and draw model effects with Lord Era's own shaders (turned off automatically while a shader pack is in use)")
                .define("customRendering", true);
        MODEL_BLOOM = b.define("modelBloom", true);
        MODEL_LIGHTS = b.define("modelLights", true);
        SOUND_TRAVEL = b.comment("Far explosions are heard after they are seen").define("soundTravel", true);
        SOUND_DYNAMICS = b.comment("Very loud sounds push quieter ones back for a moment").define("soundDynamics", true);
        SOUND_VOICES = b.comment("How many scripted sounds may really play at once; the rest keep time silently").defineInRange("soundVoices", 64, 8, 200);
        SOUND_ECHO = b.comment("Echo in caves, rooms and ship cabins").define("soundEcho", true);
        SOUND_MUFFLE = b.comment("Sounds behind walls and under water are dull").define("soundMuffle", true);
        SOUND_DOPPLER = b.comment("Pitch shifts when a sound source or you move fast").define("soundDoppler", true);
        BENDING = b.comment("Draw blocks on ships and machines bending under load").define("bending", true);
        AIRFLOW = b.comment("Drawn around fast ships and planes: wing tip trails, wind streaks, both or nothing").defineEnum("flightEffect", Airflow.TRAILS);
        UI_THEME = b.comment("Look of the workbench, editors and script screens").defineEnum("uiTheme", UiTheme.DUSK);
        PORTAL_VIEWS = b.comment("How many portals show what is on the other side at once; each one draws part of the world again").defineInRange("portalViews", 2, 0, 4);
        PORTAL_DEPTH = b.comment("How many portals deep you can see when portals show other portals. 0 turns looking through portals off").defineInRange("portalDepth", 3, 0, 8);
        UI_FROST = b.comment("Frosted glass behind menus, drop-downs, tooltips and notices, percent; 0 keeps them solid").defineInRange("uiFrost", 0, 0, 100);
        SHIP_VIEW = b.comment("How much the view leans with the ship or vehicle you are on, percent; 0 keeps the horizon level").defineInRange("shipView", 0, 0, 100);
        VEHICLE_CAMERA = b.comment("Third person while riding a vehicle: orbit the whole vehicle from a distance that fits its size").define("vehicleCamera", true);
        VEHICLE_DISTANCE = b.comment("How far that camera stays away, percent").defineInRange("vehicleDistance", 100, 40, 250);
        VEHICLE_LEAN = b.comment("How much the first person view leans sideways with the vehicle you sit in, percent").defineInRange("vehicleLean", 100, 0, 100);
        DECOR = b.comment("How many decorative physics pieces (debris, ragdoll limbs) may exist at once on this client; 0 turns them off").defineInRange("decor", 400, 0, 4000);
        IME_CONTROL = b.comment("Switch the input method off while nothing takes text, so keys go straight to the game (Windows only)").define("imeControl", true);
        PINYIN_SEARCH = b.comment("Search boxes find Chinese names by pinyin, full or initials").define("pinyinSearch", true);
        PINYIN_FUZZY = b.comment("Pinyin search treats z/zh, c/ch, s/sh, an/ang, en/eng, in/ing as the same").define("pinyinFuzzy", false);
        WORLD_HDR = b.define("worldHdr",false);
        AUTO_EXPOSURE = b.define("autoExposure",false);
        ITEM_PHYSICS = b.comment("Dropped items tumble in the air and lie flat on the ground instead of floating and spinning").define("itemPhysics", true);
        ITEM_BATCHING = b.comment("Draw many copies of the same item (drops, item frames, displays, held items) with one instanced draw call; looks the same as vanilla").define("itemBatching", true);
        TERRAIN_BATCHES = b.comment("Keep the terrain in shared buffers, draw it a region at a time and skip faces that point away; looks the same as vanilla").define("terrainBatches", true);
        HOT_CONTENT = b.comment("Swap in new script item and block textures and models one by one instead of reloading every resource").define("hotContent", true);
        QUIET_RELOAD = b.comment("Reload resources in the background while you keep playing, without the full screen loading picture").define("quietReload", true);
        STILL_BLOCKS = b.comment("Keep closed chests, beds, shulker boxes and decorated pots as one mesh per section instead of rebuilding them every frame").define("stillBlocks", true);
        SHADER_CACHE = b.comment("Keep linked shader programs on disk so they need not be linked again next time").define("shaderCache", true);
        GLB_COMPUTE = b.comment("Compute GLB animation blends and joint matrices on OpenGL 4.3 hardware")
                .define("glbCompute",true);
        ENTITY_BATCHING = b.comment("Draw entities, block entities and name tags together, one draw per texture instead of one per creature").define("entityBatching", true);
        STREAM_UPLOADS = b.comment("Write short lived vertices (text, interface, creatures, particles) into one mapped buffer").define("streamUploads", true);
        REST_BATCHING = b.comment("Draw physics objects that have come to rest together, one mesh per area, until they move again").define("restBatching", true);
        JOINED_TEXTURES = b.comment("Same blocks side by side (glass, sandstone, bookshelves) show no border between them").define("joinedTextures", true);
        CULL_LEAVES = b.comment("Do not draw leaf faces deep inside tree crowns").define("cullLeaves", false);
        CULL_HIDDEN = b.comment("Do not draw creatures, items and small block entities completely behind solid blocks").define("cullHidden", true);
        BORDERLESS_FULLSCREEN = b.define("borderlessFullscreen", false);
        ASYNC_OCCLUSION = b.define("asyncOcclusion", true);
        COMPACT_QUADS = b.define("compactQuads", false);
        FAST_NPC_MODELS = b.define("fastNpcModels", true);
        HUD_BATCH = b.define("hudBatch", false);
        LIGHT_QUIT = b.define("lightQuit", false);
        NPC_VERTEX_BATCH = b.define("npcVertexBatch", true);
        NPC_INSTANCING = b.define("npcInstancing", true);
        NPC_FAR_PROXY = b.define("npcFarProxy", true);
        ASYNC_PIECE_MESH = b.define("asyncPieceMesh", true);
        DEBRIS_ADMISSION = b.define("debrisAdmission", true);
        DEBRIS_BUDGET = b.define("debrisBudget", true);
        SECONDARY_CLOUDS = b.define("secondaryClouds", true);
        LOCAL_MESH = b.define("localMesh", false);
        DEPTH_CULL = b.define("depthCull", false);
        PREDICT_RIDE = b.define("predictRide", true);
        TERRAIN_BUDGET = b.define("terrainBudget", true);
        BURST_UPDATES = b.define("burstUpdates", true);
        SMOOTH_BODY_MOTION = b.define("smoothBodyMotion", true);
        SKY_SAMPLES = b.define("cacheSkySamples", true);
        IDLE_FPS = b.comment("At most 30 fps while the window is in the background, 5 while minimised").define("idleFps", true);
        RENDER_SCALE = b.comment("Draw the world at this percentage of the window size and sharpen it back up; the hand, HUD and screens stay at full size").defineInRange("renderScale", 100, 50, 100);
        AUTO_SCALE = b.comment("Lower the world resolution step by step when frames take longer than the budget (needs the adaptive budget)").define("autoScale", false);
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

    public static boolean imeControl() { return get(IME_CONTROL, true); }
    public static void setImeControl(boolean value) { set(IME_CONTROL, value); }
    public static boolean pinyinSearch() { return get(PINYIN_SEARCH, true); }
    public static void setPinyinSearch(boolean value) { set(PINYIN_SEARCH, value); }
    public static boolean pinyinFuzzy() { return get(PINYIN_FUZZY, false); }
    public static void setPinyinFuzzy(boolean value) { set(PINYIN_FUZZY, value); }

    public static boolean itemPhysics() { return get(ITEM_PHYSICS, true); }
    public static void setItemPhysics(boolean value) { set(ITEM_PHYSICS, value); }
    public static boolean terrainBatches() { return get(TERRAIN_BATCHES, true); }
    public static void setTerrainBatches(boolean value) { set(TERRAIN_BATCHES, value); }

    public static boolean hotContent() { return get(HOT_CONTENT, true); }
    public static void setHotContent(boolean value) { set(HOT_CONTENT, value); }
    public static boolean quietReload() { return get(QUIET_RELOAD, true); }
    public static void setQuietReload(boolean value) { set(QUIET_RELOAD, value); }
    public static boolean stillBlocks() { return get(STILL_BLOCKS, true); }
    public static void setStillBlocks(boolean value) { set(STILL_BLOCKS, value); }

    public static boolean cullLeaves() { return get(CULL_LEAVES, false); }
    public static void setCullLeaves(boolean value) {
        set(CULL_LEAVES, value);
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.level != null) mc.levelRenderer.allChanged();
    }
    public static boolean joinedTextures() { return get(JOINED_TEXTURES, true); }
    public static void setJoinedTextures(boolean value) {
        set(JOINED_TEXTURES, value);
        com.gaodynasty.gdynworld.internal.client.joined.JoinedModels.refresh();
    }
    public static boolean shaderCache() { return get(SHADER_CACHE, true); }
    public static void setShaderCache(boolean value) { set(SHADER_CACHE, value); }
    public static void setGlbCompute(boolean value) { set(GLB_COMPUTE,value); }
    public static boolean glbCompute() { return get(GLB_COMPUTE,true); }
    public static boolean entityBatching() { return get(ENTITY_BATCHING, true); }
    public static void setEntityBatching(boolean value) { set(ENTITY_BATCHING, value); }
    public static boolean streamUploads() { return get(STREAM_UPLOADS, true); }
    public static void setStreamUploads(boolean value) { set(STREAM_UPLOADS, value); }
    public static boolean restBatching() { return get(REST_BATCHING, true); }
    public static void setRestBatching(boolean value) { set(REST_BATCHING, value); }
    public static boolean cullHidden() { return get(CULL_HIDDEN, true); }
    public static boolean borderlessFullscreen() { return get(BORDERLESS_FULLSCREEN, false); }
    public static void setBorderlessFullscreen(boolean value) { set(BORDERLESS_FULLSCREEN, value); }
    public static boolean asyncOcclusion() { return get(ASYNC_OCCLUSION, true); }
    public static void setAsyncOcclusion(boolean value) { set(ASYNC_OCCLUSION, value); }
    public static boolean compactQuads() { return get(COMPACT_QUADS, false); }
    public static void setCompactQuads(boolean value) { set(COMPACT_QUADS, value); }
    public static boolean fastNpcModels() { return get(FAST_NPC_MODELS, true); }
    public static void setFastNpcModels(boolean value) { set(FAST_NPC_MODELS, value); }
    public static boolean hudBatch() { return get(HUD_BATCH, false); }
    public static void setHudBatch(boolean value) { set(HUD_BATCH, value); }
    public static boolean lightQuit() { return get(LIGHT_QUIT, false); }
    public static void setLightQuit(boolean value) { set(LIGHT_QUIT, value); }
    public static boolean npcInstancing() { return get(NPC_INSTANCING, true); }
    public static void setNpcInstancing(boolean value) { set(NPC_INSTANCING, value); }
    public static boolean npcFarProxy() { return get(NPC_FAR_PROXY, true); }
    public static void setNpcFarProxy(boolean value) { set(NPC_FAR_PROXY, value); }
    public static boolean npcVertexBatch() { return get(NPC_VERTEX_BATCH, true); }
    public static void setNpcVertexBatch(boolean value) { set(NPC_VERTEX_BATCH, value); }
    public static boolean asyncPieceMesh() { return get(ASYNC_PIECE_MESH, true); }
    public static void setAsyncPieceMesh(boolean value) { set(ASYNC_PIECE_MESH, value); }
    public static boolean debrisAdmission() { return get(DEBRIS_ADMISSION,true); }
    public static boolean debrisBudget() { return get(DEBRIS_BUDGET, true); }
    public static void setDebrisBudget(boolean value) { set(DEBRIS_BUDGET, value); }
    public static boolean secondaryClouds() { return get(SECONDARY_CLOUDS, true); }
    public static void setSecondaryClouds(boolean value) { set(SECONDARY_CLOUDS, value); }
    public static boolean localMesh() { return get(LOCAL_MESH, false); }
    public static void setLocalMesh(boolean value) { set(LOCAL_MESH, value); }
    public static boolean depthCull() { return get(DEPTH_CULL, false); }
    public static void setDepthCull(boolean value) { set(DEPTH_CULL, value); }
    public static boolean predictRide() { return get(PREDICT_RIDE, true); }
    public static void setPredictRide(boolean value) { set(PREDICT_RIDE, value); }
    public static boolean terrainBudget() { return get(TERRAIN_BUDGET, true); }
    public static void setTerrainBudget(boolean value) { set(TERRAIN_BUDGET, value); }
    public static boolean burstUpdates() { return get(BURST_UPDATES, true); }
    public static void setBurstUpdates(boolean value) { set(BURST_UPDATES, value); }
    public static boolean smoothBodyMotion() { return get(SMOOTH_BODY_MOTION, true); }
    public static void setSmoothBodyMotion(boolean value) { set(SMOOTH_BODY_MOTION, value); }
    public static boolean cacheSkySamples() { return get(SKY_SAMPLES, true); }
    public static void setCacheSkySamples(boolean value) { set(SKY_SAMPLES, value); }
    public static void setCullHidden(boolean value) { set(CULL_HIDDEN, value); }

    public static int renderScale() { return get(RENDER_SCALE, 100); }

    public static void setRenderScale(int v) { set(RENDER_SCALE, Math.clamp(v, 50, 100)); }

    public static boolean autoScale() { return get(AUTO_SCALE, false); }

    public static void setAutoScale(boolean v) { set(AUTO_SCALE, v); }

    public static boolean idleFps() { return get(IDLE_FPS, true); }
    public static void setIdleFps(boolean value) { set(IDLE_FPS, value); }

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

    public static boolean soundTravel() { return get(SOUND_TRAVEL,true); }
    public static void setSoundTravel(boolean value) { set(SOUND_TRAVEL,value); }
    public static boolean soundDynamics() { return get(SOUND_DYNAMICS,true); }
    public static void setSoundDynamics(boolean value) { set(SOUND_DYNAMICS,value); }
    public static int soundVoices() { return get(SOUND_VOICES,64); }
    public static void setSoundVoices(int value) { set(SOUND_VOICES,value); }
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
    public static int portalViews() { return get(PORTAL_VIEWS, 2); }
    public static void setPortalViews(int value) { set(PORTAL_VIEWS, Math.clamp(value, 0, 4)); }
    public static int portalDepth() { return get(PORTAL_DEPTH, 3); }
    public static void setPortalDepth(int value) { set(PORTAL_DEPTH, Math.clamp(value, 0, 8)); }
    public static int uiFrost() { return get(UI_FROST,0); }
    public static void setUiFrost(int value) { set(UI_FROST,Math.clamp(value,0,100)); }
    public static int shipView() { return get(SHIP_VIEW,0); }
    public static void setShipView(int value) { set(SHIP_VIEW,Math.clamp(value,0,100)); }
    public static boolean vehicleCamera() { return get(VEHICLE_CAMERA,true); }
    public static void setVehicleCamera(boolean value) { set(VEHICLE_CAMERA,value); }
    public static int vehicleDistance() { return get(VEHICLE_DISTANCE,100); }
    public static void setVehicleDistance(int value) { set(VEHICLE_DISTANCE,Math.clamp(value,40,250)); }
    public static int vehicleLean() { return get(VEHICLE_LEAN,100); }
    public static void setVehicleLean(int value) { set(VEHICLE_LEAN,Math.clamp(value,0,100)); }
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

    public static boolean hitchLog() { return get(HITCH_LOG, false); }
    public static void setHitchLog(boolean value) { set(HITCH_LOG, value); }
    public static void setPieceCompute(boolean value) { set(PIECE_COMPUTE,value); }
    public static boolean pieceIndirect() { return get(PIECE_INDIRECT,false); }
    public static void setPieceIndirect(boolean value) { set(PIECE_INDIRECT,value); }
    public static void setPieceBatch(boolean value) { set(PIECE_BATCH,value); }
    public static boolean pieceCompute() { return get(PIECE_COMPUTE,true); }
    public static boolean pieceBatch() { return get(PIECE_BATCH,true); }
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
