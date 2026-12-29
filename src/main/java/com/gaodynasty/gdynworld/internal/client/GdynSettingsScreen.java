package com.gaodynasty.gdynworld.internal.client;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.client.ClientSettings;
import com.gaodynasty.gdynworld.internal.client.script.ClientScriptParams;
import com.gaodynasty.gdynworld.internal.client.script.ClientScriptsScreen;
import com.gaodynasty.gdynworld.internal.client.script.ScriptText;
import com.gaodynasty.gdynworld.internal.client.ui.TextButton;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.client.ui.UiWindow;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.pack.Packs;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 领主纪元统一设置中心：
 * <ul>
 *   <li>顶部作用域栏：在「客户端」与「服务端 (OP)」之间一键切换，并提供「打开本地文件夹」快捷入口；</li>
 *   <li>左侧分类栏：按当前作用域独立展示客户端或服务端各自的二级分类；</li>
 *   <li>右侧可滚动内容区：客户端即时生效；服务端支持草稿编辑、单字段冲突高亮、重置与统一应用。</li>
 * </ul>
 */
public class GdynSettingsScreen extends Screen {
    public enum Scope { CLIENT, SERVER }

    private static final int W = 448;
    private static final int H = 278;
    private static final int TOP_BAR_H = 24;
    private static final int SIDEBAR_W = 112;
    private static final int SIDEBAR_ROW = 20;
    private static final int ROW = 20;
    private static final int SECTION_H = 16;
    private static final int SERVER_BAR_H = 24;
    private static final String P = "config.gdynworld.";

    private static final int SERVER_ACCENT = 0xFFC27D1A;
    private static final int SERVER_ACCENT_LIGHT = 0xFFFFC95C;
    private static final int CONFLICT_FILL = 0x38FF3B4E;
    private static final int CONFLICT_TEXT = 0xFFFF6B78;
    private static final int SUCCESS_TEXT = 0xFF66E698;
    private static final long TOAST_MS = 2800L;

    @Nullable
    private static Component toastMessage;
    private static boolean toastError;
    private static long toastUntilMs;

    public static void showToast(@Nullable Component message, boolean error) {
        toastMessage = message;
        toastError = error;
        toastUntilMs = message == null ? 0L : System.currentTimeMillis() + TOAST_MS;
    }

    private record SidebarTab(String id, Component title, int order) {}

    private record ItemRow(
            @Nullable String serverKey,
            @Nullable Component section,
            @Nullable Component label,
            @Nullable Component hint,
            @Nullable Component help,
            boolean requiresRestart,
            @Nullable AbstractWidget widget) {}

    @Nullable
    private final Screen parent;
    private final List<SidebarTab> sidebarTabs = new ArrayList<>();
    private final Map<String, ClientSettings.PageDef> clientPages = new LinkedHashMap<>();
    private final Map<String, ServerSettingsBridge.Page> serverPages = new LinkedHashMap<>();
    private final List<ItemRow> activeRows = new ArrayList<>();

    // 服务端编辑草稿与冲突状态（按 field.key 索引）
    private record Draft(ServerSettingsBridge.FieldKind kind, ServerSettingsBridge.Change change) {}
    private final Map<String, Draft> serverDrafts = new LinkedHashMap<>();
    private final Map<String, ServerSettingsBridge.Conflict> serverConflicts = new LinkedHashMap<>();
    @Nullable
    private Component serverStatusMsg;
    private boolean serverStatusOk;
    private boolean submitting;

    private Scope scope = Scope.CLIENT;
    private String selectedPageId = "";
    private String selectedClientPageId = "";
    private String selectedServerPageId = "";
    private int scrollY;
    /** 左边分类栏从第几个开始画。 */
    private int sideTop;
    private int contentTotalH;
    private UiWindow window;
    private TextButton doneButton;
    @Nullable
    private TextButton refreshButton;
    @Nullable
    private TextButton resetButton;
    @Nullable
    private TextButton applyButton;

    public GdynSettingsScreen(@Nullable Screen parent) {
        super(Component.translatable("gui." + GdynWorld.MOD_ID + ".settings.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        rebuildTabIndex();
        int winH = Math.min(H, Math.max(180, height - 28));
        int winW = Math.min(W, Math.max(320, width - 20));
        if (window == null) {
            window = new UiWindow("gdyn_settings", title, (width - winW) / 2,
                    Math.max(6, (height - winH) / 2 - UiWindow.TITLE_HEIGHT / 2),
                    winW, winH, false, false, true, true);
            window.setVisible(true);
        }
        window.clampTo(width, height);
        if (ServerSettingsBridge.inWorld() && ServerSettingsBridge.hasBackend()) {
            ServerSettingsBridge.requestSnapshot();
        }
        rebuildActivePageWidgets();
    }

    /** 后端收到服务端快照或应用回包时由 {@link ServerSettingsBridge} 回调刷新。 */
    void onServerUpdate(boolean snapshotUpdated) {
        if (snapshotUpdated) {
            rebuildTabIndex();
            // 清理已经与最新服务端值一致的草稿
            Map<String, ServerSettingsBridge.Field> latest = allServerFields();
            serverDrafts.entrySet().removeIf(e -> {
                var f = latest.get(e.getKey());
                return f == null || f.kind() != e.getValue().kind() || !ServerSettingsBridge.canEdit()
                        || f.value().equals(e.getValue().change().newValue());
            });
            serverConflicts.keySet().retainAll(serverDrafts.keySet());
        } else {
            submitting = false;
            var res = ServerSettingsBridge.lastResult();
            if (res != null) {
                serverConflicts.clear();
                if (res.ok()) {
                    serverDrafts.clear();
                    serverStatusOk = true;
                    serverStatusMsg = res.message() != null ? res.message()
                            : Component.translatable(P + "server.apply_ok");
                    ServerSettingsBridge.requestSnapshot();
                } else {
                    for (var c : res.conflicts()) {
                        serverConflicts.put(c.key(), c);
                    }
                    serverStatusOk = false;
                    serverStatusMsg = res.message() != null ? res.message()
                            : (!res.conflicts().isEmpty()
                                    ? Component.translatable(P + "server.conflict_summary", res.conflicts().size())
                                    : Component.translatable(P + "server.apply_failed"));
                }
            }
        }
        if (window != null) {
            rebuildActivePageWidgets();
        }
    }

    private void rebuildTabIndex() {
        clientPages.clear();
        serverPages.clear();

        page("general", 0, this::buildGeneralPage);
        page("visuals", 1, this::buildVisualsPage);
        page("far", 2, this::buildFarPage);
        page("speed", 3, this::buildSpeedPage);
        page("sound", 4, this::buildSoundPage);
        page("shaders", 5, this::buildShadersPage);
        page("external_scripts", 6, this::buildExternalClientPage);
        for (var p : ClientSettings.pages()) {
            clientPages.put(p.id(), p);
        }

        for (var sp : ServerSettingsBridge.pages()) {
            serverPages.put(sp.id(), sp);
        }

        // 客户端与服务端各自展示自己的二级分类
        sidebarTabs.clear();
        if (scope == Scope.CLIENT) {
            for (var p : clientPages.values()) {
                sidebarTabs.add(new SidebarTab(p.id(), p.title(), p.order()));
            }
        } else {
            for (var sp : serverPages.values()) {
                sidebarTabs.add(new SidebarTab(sp.id(), sp.title(), sp.order()));
            }
        }
        sidebarTabs.sort(Comparator.comparingInt(SidebarTab::order).thenComparing(SidebarTab::id));

        String preferred = scope == Scope.CLIENT ? selectedClientPageId : selectedServerPageId;
        if (sidebarTabs.stream().anyMatch(t -> t.id().equals(preferred))) {
            selectedPageId = preferred;
        } else if (!sidebarTabs.isEmpty()) {
            selectedPageId = sidebarTabs.get(0).id();
            if (scope == Scope.CLIENT) {
                selectedClientPageId = selectedPageId;
            } else {
                selectedServerPageId = selectedPageId;
            }
        } else {
            selectedPageId = "";
        }
    }

    private void page(String name, int order, java.util.function.Consumer<ClientSettings.Page> builder) {
        String id = GdynWorld.MOD_ID + ":" + name;
        clientPages.put(id, new ClientSettings.PageDef(id, Component.translatable(P + "page." + name), order, builder));
    }

    private void buildGeneralPage(ClientSettings.Page page) {
        page.section(Component.translatable(P + "section.control"));
        page.cycle("basic_buttons",
                Component.translatable(P + "basic_buttons"),
                Component.translatable(P + "basic_buttons.desc"),
                () -> Component.translatable(P + "basic_buttons." + lower(GdynClientConfig.basicButtons().name())),
                () -> GdynClientConfig.setBasicButtons(GdynClientConfig.basicButtons().next()));
        page.toggle("show_fps",
                Component.translatable(P + "show_fps"),
                Component.translatable(P + "show_fps.desc"),
                GdynClientConfig::showFps,
                GdynClientConfig::setShowFps);
        page.toggle("select_mobs",
                Component.translatable(P + "select_mobs"),
                Component.translatable(P + "select_mobs.desc"),
                GdynClientConfig::selectMobs,
                GdynClientConfig::setSelectMobs);
        page.section(Component.translatable(P + "section.interface"));
        page.cycle("ui_theme", Component.translatable(P + "ui_theme"),
                Component.translatable(P + "ui_theme.desc"),
                () -> Component.translatable(P + "ui_theme." + lower(GdynClientConfig.uiTheme().name())),
                () -> {
                    var all = GdynClientConfig.UiTheme.values();
                    GdynClientConfig.setUiTheme(all[(GdynClientConfig.uiTheme().ordinal() + 1) % all.length]);
                });
        page.number("ui_frost", Component.translatable(P + "ui_frost"),
                Component.translatable(P + "ui_frost.desc"), 0, 100, 10,
                () -> (double) GdynClientConfig.uiFrost(),
                v -> GdynClientConfig.setUiFrost((int) Math.round(v)));
        page.toggle("show_pause_button",
                Component.translatable(P + "show_pause_button"),
                Component.translatable(P + "show_pause_button.desc"),
                GdynClientConfig::showPauseButton,
                GdynClientConfig::setShowPauseButton);
        page.toggle("asset_notices",
                Component.translatable(P + "asset_notices"),
                Component.translatable(P + "asset_notices.desc"),
                GdynClientConfig::assetNotices,
                GdynClientConfig::setAssetNotices);
        page.section(Component.translatable(P + "section.typing"));
        page.toggle("ime_control", Component.translatable(P + "ime_control"), Component.translatable(P + "ime_control.desc"),
                GdynClientConfig::imeControl, GdynClientConfig::setImeControl);
        page.toggle("pinyin_search", Component.translatable(P + "pinyin_search"), Component.translatable(P + "pinyin_search.desc"),
                GdynClientConfig::pinyinSearch, GdynClientConfig::setPinyinSearch);
        page.toggle("pinyin_fuzzy", Component.translatable(P + "pinyin_fuzzy"), Component.translatable(P + "pinyin_fuzzy.desc"),
                GdynClientConfig::pinyinFuzzy, GdynClientConfig::setPinyinFuzzy);
    }

    private void buildVisualsPage(ClientSettings.Page page) {
        page.section(Component.translatable(P + "section.visuals_main"));
        page.toggle("custom_rendering",
                Component.translatable(P + "custom_rendering"),
                Component.translatable(P + "custom_rendering.desc"),
                GdynClientConfig::customRendering,
                GdynClientConfig::setCustomRendering);
        page.section(Component.translatable(P + "section.light"));
        page.toggle("world_hdr", Component.translatable(P + "world_hdr"),
                Component.translatable(P + "world_hdr.desc"),
                GdynClientConfig::worldHdr, GdynClientConfig::setWorldHdr);
        page.toggle("auto_exposure", Component.translatable(P + "auto_exposure"),
                Component.translatable(P + "auto_exposure.desc"),
                GdynClientConfig::autoExposure, GdynClientConfig::setAutoExposure);
        page.toggle("model_bloom", Component.translatable(P + "model_bloom"),
                Component.translatable(P + "model_bloom.desc"),
                GdynClientConfig::modelBloom, GdynClientConfig::setModelBloom);
        page.cycle("glb_texture_filtering",
                Component.translatable(P + "glb_texture_filtering"),
                Component.translatable(P + "glb_texture_filtering.desc"),
                () -> Component.translatable(P + "glb_texture_filtering." + lower(GdynClientConfig.glbTextureFiltering().name())),
                () -> {
                    GdynClientConfig.setGlbTextureFiltering(GdynClientConfig.glbTextureFiltering().next());
                    com.gaodynasty.gdynworld.internal.client.asset.ClientAssets.refreshGlbTextureFiltering();
                });
        page.section(Component.translatable(P + "section.blocks"));
        page.toggle("joined_textures", Component.translatable(P + "joined_textures"),
                Component.translatable(P + "joined_textures.desc"),
                GdynClientConfig::joinedTextures, GdynClientConfig::setJoinedTextures);
        page.section(Component.translatable(P + "section.objects"));
        page.toggle("item_physics", Component.translatable(P + "item_physics"),
                Component.translatable(P + "item_physics.desc"),
                GdynClientConfig::itemPhysics, GdynClientConfig::setItemPhysics);
        page.number("decor", Component.translatable(P + "decor"),
                Component.translatable(P + "decor.desc"), 0, 2000, 50,
                () -> (double) GdynClientConfig.decor(),
                v -> GdynClientConfig.setDecor((int) Math.round(v)));
        page.toggle("bending", Component.translatable(P + "bending"),
                Component.translatable(P + "bending.desc"),
                GdynClientConfig::bending, GdynClientConfig::setBending);
        page.cycle("airflow", Component.translatable(P + "airflow"),
                Component.translatable(P + "airflow.desc"),
                () -> Component.translatable(P + "airflow." + lower(GdynClientConfig.airflow().name())),
                () -> GdynClientConfig.setAirflow(GdynClientConfig.airflow().next()));
        page.number("ship_view", Component.translatable(P + "ship_view"),
                Component.translatable(P + "ship_view.desc"), 0, 100, 10,
                () -> (double) GdynClientConfig.shipView(),
                v -> GdynClientConfig.setShipView((int) Math.round(v)));
        page.toggle("vehicle_camera", Component.translatable(P + "vehicle_camera"),
                Component.translatable(P + "vehicle_camera.desc"),
                GdynClientConfig::vehicleCamera, GdynClientConfig::setVehicleCamera);
        page.number("vehicle_distance", Component.translatable(P + "vehicle_distance"),
                Component.translatable(P + "vehicle_distance.desc"), 40, 250, 10,
                () -> (double) GdynClientConfig.vehicleDistance(),
                v -> GdynClientConfig.setVehicleDistance((int) Math.round(v)));
        page.number("vehicle_lean", Component.translatable(P + "vehicle_lean"),
                Component.translatable(P + "vehicle_lean.desc"), 0, 100, 10,
                () -> (double) GdynClientConfig.vehicleLean(),
                v -> GdynClientConfig.setVehicleLean((int) Math.round(v)));
    }

    private void buildFarPage(ClientSettings.Page page) {
        page.section(Component.translatable(P + "section.far"));
        page.toggle("far_terrain", Component.translatable(P + "far_terrain"),
                Component.translatable(P + "far_terrain.desc"),
                GdynClientConfig::farTerrain, GdynClientConfig::setFarTerrain);
        page.toggle("far_generate", Component.translatable(P + "far_generate"),
                Component.translatable(P + "far_generate.desc"),
                GdynClientConfig::farGenerate, GdynClientConfig::setFarGenerate);
        page.number("far_distance", Component.translatable(P + "far_distance"),
                Component.translatable(P + "far_distance.desc"), 32, 256, 16,
                () -> (double) GdynClientConfig.farDistance(),
                v -> GdynClientConfig.setFarDistance((int) Math.round(v)));
        page.cycle("far_quality", Component.translatable(P + "far_quality"),
                Component.translatable(P + "far_quality.desc"),
                () -> Component.translatable(P + "far_quality." + lower(GdynClientConfig.farQuality().name())),
                () -> GdynClientConfig.setFarQuality(GdynClientConfig.farQuality().next()));
        page.number("far_disk", Component.translatable(P + "far_disk"),
                Component.translatable(P + "far_disk.desc"), 64, 4096, 64,
                () -> (double) GdynClientConfig.farDisk(),
                v -> GdynClientConfig.setFarDisk((int) Math.round(v)));
    }

    private void buildSpeedPage(ClientSettings.Page page) {
        page.section(Component.translatable(P + "section.framerate"));
        page.number("render_scale", Component.translatable(P + "render_scale"),
                Component.translatable(P + "render_scale.desc"), 50, 100, 5,
                () -> (double) GdynClientConfig.renderScale(),
                v -> GdynClientConfig.setRenderScale((int) Math.round(v)));
        page.toggle("auto_budget", Component.translatable(P + "auto_budget"),
                Component.translatable(P + "auto_budget.desc"), GdynClientConfig::autoBudget, GdynClientConfig::setAutoBudget);
        page.number("target_fps", Component.translatable(P + "target_fps"),
                Component.translatable(P + "target_fps.desc"), 30, 240, 5,
                () -> (double) GdynClientConfig.targetFps(),
                v -> GdynClientConfig.setTargetFps((int) Math.round(v)));
        page.toggle("auto_scale", Component.translatable(P + "auto_scale"),
                Component.translatable(P + "auto_scale.desc"),
                GdynClientConfig::autoScale, GdynClientConfig::setAutoScale);
        page.toggle("idle_fps", Component.translatable(P + "idle_fps"),
                Component.translatable(P + "idle_fps.desc"),
                GdynClientConfig::idleFps, GdynClientConfig::setIdleFps);
        page.section(Component.translatable(P + "section.batches"));
        page.toggle("terrain_batches", Component.translatable(P + "terrain_batches"),
                Component.translatable(P + "terrain_batches.desc"),
                GdynClientConfig::terrainBatches, GdynClientConfig::setTerrainBatches);
        page.toggle("still_blocks", Component.translatable(P + "still_blocks"),
                Component.translatable(P + "still_blocks.desc"),
                GdynClientConfig::stillBlocks, GdynClientConfig::setStillBlocks);
        page.toggle("shader_cache", Component.translatable(P + "shader_cache"),
                Component.translatable(P + "shader_cache.desc"),
                GdynClientConfig::shaderCache, GdynClientConfig::setShaderCache);
        page.toggle("entity_batching", Component.translatable(P + "entity_batching"),
                Component.translatable(P + "entity_batching.desc"),
                GdynClientConfig::entityBatching, GdynClientConfig::setEntityBatching);
        page.toggle("stream_uploads", Component.translatable(P + "stream_uploads"),
                Component.translatable(P + "stream_uploads.desc"),
                GdynClientConfig::streamUploads, GdynClientConfig::setStreamUploads);
        page.toggle("rest_batching", Component.translatable(P + "rest_batching"),
                Component.translatable(P + "rest_batching.desc"),
                GdynClientConfig::restBatching, GdynClientConfig::setRestBatching);
        page.toggle("item_batching", Component.translatable(P + "item_batching"),
                Component.translatable(P + "item_batching.desc"),
                GdynClientConfig::itemBatching, GdynClientConfig::setItemBatching);
        page.section(Component.translatable(P + "section.culling"));
        page.toggle("cull_hidden", Component.translatable(P + "cull_hidden"),
                Component.translatable(P + "cull_hidden.desc"),
                GdynClientConfig::cullHidden, GdynClientConfig::setCullHidden);
        page.toggle("borderless_fullscreen", Component.translatable(P + "borderless_fullscreen"),
                Component.translatable(P + "borderless_fullscreen.desc"),
                GdynClientConfig::borderlessFullscreen, GdynClientConfig::setBorderlessFullscreen);
        page.toggle("async_occlusion", Component.translatable(P + "async_occlusion"),
                Component.translatable(P + "async_occlusion.desc"),
                GdynClientConfig::asyncOcclusion, GdynClientConfig::setAsyncOcclusion);
        page.toggle("compact_quads", Component.translatable(P + "compact_quads"),
                Component.translatable(P + "compact_quads.desc"),
                GdynClientConfig::compactQuads, GdynClientConfig::setCompactQuads);
        page.toggle("fast_npc_models", Component.translatable(P + "fast_npc_models"),
                Component.translatable(P + "fast_npc_models.desc"),
                GdynClientConfig::fastNpcModels, GdynClientConfig::setFastNpcModels);
        page.toggle("hud_batch", Component.translatable(P + "hud_batch"),
                Component.translatable(P + "hud_batch.desc"),
                GdynClientConfig::hudBatch, GdynClientConfig::setHudBatch);
        page.toggle("light_quit", Component.translatable(P + "light_quit"),
                Component.translatable(P + "light_quit.desc"),
                GdynClientConfig::lightQuit, GdynClientConfig::setLightQuit);
        page.toggle("npc_vertex_batch", Component.translatable(P + "npc_vertex_batch"),
                Component.translatable(P + "npc_vertex_batch.desc"),
                GdynClientConfig::npcVertexBatch, GdynClientConfig::setNpcVertexBatch);
        page.toggle("piece_compute", Component.translatable(P + "piece_compute"),
                Component.translatable(P + "piece_compute.desc"),
                GdynClientConfig::pieceCompute, GdynClientConfig::setPieceCompute);
        page.toggle("piece_indirect", Component.translatable(P + "piece_indirect"),
                Component.translatable(P + "piece_indirect.desc"),
                GdynClientConfig::pieceIndirect, GdynClientConfig::setPieceIndirect);
        page.toggle("piece_batch", Component.translatable(P + "piece_batch"),
                Component.translatable(P + "piece_batch.desc"),
                GdynClientConfig::pieceBatch, GdynClientConfig::setPieceBatch);
        page.toggle("async_piece_mesh", Component.translatable(P + "async_piece_mesh"),
                Component.translatable(P + "async_piece_mesh.desc"),
                GdynClientConfig::asyncPieceMesh, GdynClientConfig::setAsyncPieceMesh);
        page.toggle("debris_budget", Component.translatable(P + "debris_budget"),
                Component.translatable(P + "debris_budget.desc"),
                GdynClientConfig::debrisBudget, GdynClientConfig::setDebrisBudget);
        page.toggle("secondary_clouds", Component.translatable(P + "secondary_clouds"),
                Component.translatable(P + "secondary_clouds.desc"),
                GdynClientConfig::secondaryClouds, GdynClientConfig::setSecondaryClouds);
        page.toggle("local_mesh", Component.translatable(P + "local_mesh"),
                Component.translatable(P + "local_mesh.desc"),
                GdynClientConfig::localMesh, GdynClientConfig::setLocalMesh);
        page.toggle("depth_cull", Component.translatable(P + "depth_cull"),
                Component.translatable(P + "depth_cull.desc"),
                GdynClientConfig::depthCull, GdynClientConfig::setDepthCull);
        page.toggle("predict_ride", Component.translatable(P + "predict_ride"),
                Component.translatable(P + "predict_ride.desc"),
                GdynClientConfig::predictRide, GdynClientConfig::setPredictRide);
        page.toggle("terrain_budget", Component.translatable(P + "terrain_budget"),
                Component.translatable(P + "terrain_budget.desc"),
                GdynClientConfig::terrainBudget, GdynClientConfig::setTerrainBudget);
        page.toggle("burst_updates", Component.translatable(P + "burst_updates"),
                Component.translatable(P + "burst_updates.desc"),
                GdynClientConfig::burstUpdates, GdynClientConfig::setBurstUpdates);
        page.toggle("smooth_body_motion", Component.translatable(P + "smooth_body_motion"),
                Component.translatable(P + "smooth_body_motion.desc"),
                GdynClientConfig::smoothBodyMotion, GdynClientConfig::setSmoothBodyMotion);
        page.toggle("cache_sky_samples", Component.translatable(P + "cache_sky_samples"),
                Component.translatable(P + "cache_sky_samples.desc"),
                GdynClientConfig::cacheSkySamples, GdynClientConfig::setCacheSkySamples);
        page.toggle("cull_leaves", Component.translatable(P + "cull_leaves"),
                Component.translatable(P + "cull_leaves.desc"),
                GdynClientConfig::cullLeaves, GdynClientConfig::setCullLeaves);
        page.section(Component.translatable(P + "section.reload"));
        page.toggle("hot_content", Component.translatable(P + "hot_content"),
                Component.translatable(P + "hot_content.desc"),
                GdynClientConfig::hotContent, GdynClientConfig::setHotContent);
        page.toggle("quiet_reload", Component.translatable(P + "quiet_reload"),
                Component.translatable(P + "quiet_reload.desc"),
                GdynClientConfig::quietReload, GdynClientConfig::setQuietReload);
        page.section(Component.translatable(P + "section.portals"));
        page.number("portal_views", Component.translatable(P + "portal_views"),
                Component.translatable(P + "portal_views.desc"), 0, 4, 1,
                () -> (double) GdynClientConfig.portalViews(),
                v -> GdynClientConfig.setPortalViews((int) Math.round(v)));
        page.number("portal_depth", Component.translatable(P + "portal_depth"),
                Component.translatable(P + "portal_depth.desc"), 0, 8, 1,
                () -> (double) GdynClientConfig.portalDepth(),
                v -> GdynClientConfig.setPortalDepth((int) Math.round(v)));
        page.section(Component.translatable(P + "section.diagnosis"));
        page.toggle("render_profile", Component.translatable(P + "render_profile"),
                Component.translatable(P + "render_profile.desc"), GdynClientConfig::renderProfile, GdynClientConfig::setRenderProfile);
        page.toggle("hitch_log", Component.translatable(P + "hitch_log"),
                Component.translatable(P + "hitch_log.desc"), GdynClientConfig::hitchLog, GdynClientConfig::setHitchLog);
    }

    private void buildSoundPage(ClientSettings.Page page) {
        page.section(Component.translatable(P + "section.space"));
        page.toggle("sound_echo", Component.translatable(P + "sound_echo"),
                Component.translatable(P + "sound_echo.desc"),
                GdynClientConfig::soundEcho, GdynClientConfig::setSoundEcho);
        page.toggle("sound_muffle", Component.translatable(P + "sound_muffle"),
                Component.translatable(P + "sound_muffle.desc"),
                GdynClientConfig::soundMuffle, GdynClientConfig::setSoundMuffle);
        page.toggle("sound_doppler", Component.translatable(P + "sound_doppler"),
                Component.translatable(P + "sound_doppler.desc"),
                GdynClientConfig::soundDoppler, GdynClientConfig::setSoundDoppler);
        page.toggle("sound_travel", Component.translatable(P + "sound_travel"), Component.translatable(P + "sound_travel.desc"),
                GdynClientConfig::soundTravel, GdynClientConfig::setSoundTravel);
        page.toggle("sound_headphones", Component.translatable(P + "sound_headphones"), Component.translatable(P + "sound_headphones.desc"),
                () -> net.minecraft.client.Minecraft.getInstance().options.directionalAudio().get(),
                v -> {
                    net.minecraft.client.Minecraft.getInstance().options.directionalAudio().set(v);
                    net.minecraft.client.Minecraft.getInstance().options.save();
                });
        page.section(Component.translatable(P + "section.mixing"));
        page.toggle("sound_dynamics", Component.translatable(P + "sound_dynamics"), Component.translatable(P + "sound_dynamics.desc"),
                GdynClientConfig::soundDynamics, GdynClientConfig::setSoundDynamics);
        page.number("sound_voices", Component.translatable(P + "sound_voices"), Component.translatable(P + "sound_voices.desc"), 8, 200, 8,
                () -> (double) GdynClientConfig.soundVoices(), v -> GdynClientConfig.setSoundVoices((int) Math.round(v)));
    }

    /** 光影脚本的参数都在这一页，引擎自己的画面开关在「画面」和「性能」。 */
    private void buildShadersPage(ClientSettings.Page page) {
        appendScriptParams(page, true);
    }

    private void buildExternalClientPage(ClientSettings.Page page) {
        page.section(Component.translatable(P + "section.manage_scripts"));
        com.gaodynasty.gdynworld.internal.client.script.ScriptTrust.settings(page);
        page.action("client_scripts",
                Component.translatable(P + "client_scripts"),
                Component.translatable(P + "client_scripts.desc"),
                Component.translatable(P + "client_scripts.open"),
                screen -> minecraft.setScreen(new ClientScriptsScreen(screen)));

        appendScriptParams(page, false);
    }

    private static boolean isShaderScript(String scriptId) {
        String lower = scriptId.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("/shaders/") || lower.contains(":shaders/")
                || lower.contains("/visuals/") || lower.contains(":visuals/")
                || lower.contains("shader");
    }

    /** 「包:文件夹/脚本/内部类」里取有名字的那一段，内部类没起名就用外面那层的。 */
    private static Component sectionName(String scriptId) {
        String[] parts = scriptId.substring(scriptId.indexOf(':') + 1).split("[/$]");
        String name = parts[parts.length - 1];
        for (int i = parts.length - 1; i >= 0; i--) if (ScriptText.lookup("script." + parts[i]) != null) {
            name = parts[i];
            break;
        }
        return ScriptText.scriptName(name);
    }

    private void appendScriptParams(ClientSettings.Page page, boolean onlyShaders) {
        String lastScript = null;
        for (var d : ClientScriptParams.all()) {
            if (isShaderScript(d.scriptId()) != onlyShaders) continue;
            if (!d.scriptId().equals(lastScript)) {
                lastScript = d.scriptId();
                page.section(sectionName(d.scriptId()));
            }
            String labelKey = d.param().label().isEmpty()
                    ? "param." + d.scriptId().replace('/', '.').replace(':', '.') + "." + d.id()
                    : d.param().label();
            Component label = ScriptText.get(labelKey, d.id());
            Component customHint = d.param().hint().isEmpty() ? null : ScriptText.get(d.param().hint(), d.param().hint());
            if (d.isBoolean()) {
                page.toggle(d.id(), label, null,
                        () -> d.get() > 0,
                        v -> ClientScriptParams.set(d, v ? 1 : 0));
                if (customHint != null) page.withHelp(customHint);
            } else {
                Component rangeHint = Component.translatable(P + "client_param.range",
                        number(d.param().min()), number(d.param().max()), number(d.param().stepSize()));
                page.number(d.id(), label, rangeHint,
                        d.param().min(), d.param().max(), d.param().stepSize(),
                        d::get,
                        v -> ClientScriptParams.set(d, v));
                if (customHint != null) {
                    page.withHelp(customHint.copy().append(Component.literal("\n")).append(rangeHint));
                }
            }
        }
    }

    private void rebuildActivePageWidgets() {
        clearWidgets();
        activeRows.clear();
        refreshButton = null;
        resetButton = null;
        applyButton = null;

        int totalH = 6;
        if (scope == Scope.CLIENT) {
            var def = clientPages.get(selectedPageId);
            if (def != null) {
                ClientSettings.Page builder = new ClientSettings.Page();
                def.builder().accept(builder);
                totalH += buildClientRows(builder.build());
            }
        } else if (ServerSettingsBridge.inWorld() && ServerSettingsBridge.hasBackend()) {
            var sp = serverPages.get(selectedPageId);
            if (sp != null) {
                totalH += buildServerRows(sp.fields());
            }
            refreshButton = addRenderableWidget(new TextButton(0, 0, Math.max(42, font.width(Component.translatable(P + "server.refresh")) + 10), 14,
                    Component.translatable(P + "server.refresh"),
                    () -> {
                        serverStatusMsg = null;
                        ServerSettingsBridge.requestSnapshot();
                    }));
            if (ServerSettingsBridge.canEdit()) {
                resetButton = addRenderableWidget(new TextButton(0, 0, 52, 16,
                        () -> Component.translatable(serverConflicts.isEmpty() ? P + "server.reset" : P + "server.use_server"),
                        () -> {
                            serverDrafts.clear();
                            serverConflicts.clear();
                            serverStatusMsg = null;
                            ServerSettingsBridge.requestSnapshot();
                            rebuildActivePageWidgets();
                        }, () -> false));
                applyButton = addRenderableWidget(new TextButton(0, 0, 82, 16,
                        this::applyButtonLabel,
                        this::onClickApply,
                        () -> !serverConflicts.isEmpty()));
            }
        }

        contentTotalH = totalH + 6;
        scrollY = Math.clamp(scrollY, 0, maxScroll());
    }

    private int buildClientRows(List<ClientSettings.Entry> entries) {
        int h = 0;
        for (ClientSettings.Entry raw : entries) {
            Component help = null;
            ClientSettings.Entry entry = raw;
            if (raw instanceof ClientSettings.WithHelp wh) {
                entry = wh.entry();
                help = wh.help();
            }
            if (entry instanceof ClientSettings.Section s) {
                activeRows.add(new ItemRow(null, s.title(), null, null, null, false, null));
                h += SECTION_H;
            } else if (entry instanceof ClientSettings.Toggle t) {
                TextButton b = new TextButton(0, 0, 116, 16,
                        () -> onOff(t.get().getAsBoolean()),
                        () -> t.set().accept(!t.get().getAsBoolean()),
                        () -> false);
                activeRows.add(new ItemRow(null, null, t.label(), t.hint(), help, false, addRenderableWidget(b)));
                h += ROW;
            } else if (entry instanceof ClientSettings.Cycle c) {
                TextButton b = new TextButton(0, 0, 116, 16, c.value(), c.next(), () -> false);
                activeRows.add(new ItemRow(null, null, c.label(), c.hint(), help, false, addRenderableWidget(b)));
                h += ROW;
            } else if (entry instanceof ClientSettings.NumberOpt n) {
                boolean isInt = n.step() == Math.rint(n.step()) && n.min() == Math.rint(n.min()) && n.max() == Math.rint(n.max());
                NumberSlider slider = new NumberSlider(0, 0, 116, 16, n.min(), n.max(), n.step(), isInt,
                        UiTheme.ACCENT, n.get(), n.set());
                Component hint = n.hint() != null ? n.hint()
                        : Component.translatable(P + "client_param.range", number(n.min()), number(n.max()), number(n.step()));
                activeRows.add(new ItemRow(null, null, n.label(), hint, help, false, addRenderableWidget(slider)));
                h += ROW;
            } else if (entry instanceof ClientSettings.TextOpt tx) {
                EditBox box = new EditBox(font, 0, 0, 114, 14, tx.label());
                box.setMaxLength(tx.maxLength());
                String initial = tx.get().get();
                box.setValue(initial != null ? initial : "");
                box.setResponder(tx.set());
                box.setBordered(false);
                activeRows.add(new ItemRow(null, null, tx.label(), tx.hint(), help, false, addRenderableWidget(box)));
                h += ROW;
            } else if (entry instanceof ClientSettings.Action a) {
                TextButton b = new TextButton(0, 0, 116, 16, a::buttonText, () -> a.onClick().accept(this), () -> false);
                activeRows.add(new ItemRow(null, null, a.label(), a.hint(), help, false, addRenderableWidget(b)));
                h += ROW;
            }
        }
        return h;
    }

    private int buildServerRows(List<ServerSettingsBridge.Field> fields) {
        int h = 0;
        boolean editable = ServerSettingsBridge.canEdit() && !submitting;
        String lastSec = null;
        for (var f : fields) {
            if (f.section() != null) {
                String secStr = f.section().getString();
                if (!secStr.equals(lastSec)) {
                    lastSec = secStr;
                    activeRows.add(new ItemRow(null, f.section(), null, null, null, false, null));
                    h += SECTION_H;
                }
            }
            AbstractWidget widget = createServerWidget(f, editable);
            Component help = f.key().startsWith("gdynworld:script") ? f.hint() : null;
            activeRows.add(new ItemRow(f.key(), null, f.label(), f.hint(), help, f.requiresRestart(), addRenderableWidget(widget)));
            h += ROW;
        }
        return h;
    }

    private AbstractWidget createServerWidget(ServerSettingsBridge.Field f, boolean editable) {
        switch (f.kind()) {
            case BOOL -> {
                TextButton b = new TextButton(0, 0, 116, 16,
                        () -> onOff(Boolean.parseBoolean(draftOrServer(f))),
                        () -> {
                            if (!editable) return;
                            boolean cur = Boolean.parseBoolean(draftOrServer(f));
                            setDraft(f, Boolean.toString(!cur));
                        }, () -> false);
                b.active = editable;
                return b;
            }
            case ENUM -> {
                TextButton b = new TextButton(0, 0, 116, 16,
                        () -> f.label().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t
                                ? Component.translatableWithFallback(t.getKey() + "." + draftOrServer(f), draftOrServer(f)) : Component.literal(draftOrServer(f)),
                        () -> {
                            if (!editable || f.options().isEmpty()) return;
                            String cur = draftOrServer(f);
                            int idx = f.options().indexOf(cur);
                            String next = f.options().get((idx + 1) % f.options().size());
                            setDraft(f, next);
                        }, () -> false);
                b.active = editable;
                return b;
            }
            case INT, DOUBLE -> {
                boolean isInt = f.kind() == ServerSettingsBridge.FieldKind.INT;
                NumberSlider slider = new NumberSlider(0, 0, 116, 16, f.min(), f.max(), Math.max(1e-6, f.step()), isInt,
                        SERVER_ACCENT,
                        () -> parseDouble(draftOrServer(f), f.min()),
                        v -> {
                            if (!editable) return;
                            String formatted = isInt ? Long.toString(Math.round(v)) : number(v);
                            setDraft(f, formatted);
                        });
                slider.active = editable;
                return slider;
            }
            case SECRET -> {
                boolean configured = !f.value().isEmpty();
                if (!editable) {
                    EditBox state = new EditBox(font, 0, 0, 114, 14, f.label());
                    state.setBordered(false);
                    state.setValue(Component.translatable(P + (configured ? "server.secret.set" : "server.secret.unset")).getString());
                    state.setTextColorUneditable(0xFF999999);
                    state.setEditable(false);
                    state.active = false;
                    return state;
                }
                return new SecretBox(f);
            }
            case STRING -> {
                EditBox box = new EditBox(font, 0, 0, 114, 14, f.label());
                box.setMaxLength(Math.max(1, f.maxLength()));
                box.setValue(draftOrServer(f));
                box.setEditable(editable);
                box.active = editable;
                box.setBordered(false);
                box.setResponder(v -> {
                    if (editable) setDraft(f, v);
                });
                return box;
            }
        }
        throw new IllegalStateException();
    }

    /** 已保存的密钥和掩码都不放进编辑框。空框按 Delete 明确清除，单纯聚焦不会创建草稿。 */
    private final class SecretBox extends EditBox {
        private final ServerSettingsBridge.Field field;
        private String lastInput;

        SecretBox(ServerSettingsBridge.Field field) {
            super(GdynSettingsScreen.this.font, 0, 0, 114, 14, field.label());
            this.field = field;
            setMaxLength(field.maxLength());
            setBordered(false);
            Draft draft = serverDrafts.get(field.key());
            lastInput = draft == null ? "" : draft.change().newValue();
            setValue(lastInput);
            setFormatter((part, offset) -> Component.literal("*".repeat(part.length())).getVisualOrderText());
            updateHint();
            setResponder(value -> {
                if (lastInput.equals(value)) return;
                lastInput = value;
                setDraft(field, value);
                updateHint();
            });
        }

        private void updateHint() {
            String key = field.value().isEmpty() ? "enter" : serverDrafts.containsKey(field.key()) && getValue().isEmpty()
                    ? "clearing" : "replace";
            setHint(Component.translatable(P + "server.secret." + key).withStyle(net.minecraft.ChatFormatting.GRAY));
        }

        @Override protected net.minecraft.network.chat.MutableComponent createNarrationMessage() {
            return getMessage().copy();
        }

        @Override public boolean keyPressed(int key, int scan, int modifiers) {
            if (isFocused() && key == GLFW.GLFW_KEY_DELETE && getValue().isEmpty() && !field.value().isEmpty()) {
                setDraft(field, "");
                updateHint();
                return true;
            }
            return super.keyPressed(key, scan, modifiers);
        }
    }

    private String draftOrServer(ServerSettingsBridge.Field f) {
        Draft draft = serverDrafts.get(f.key());
        return draft == null ? f.value() : draft.change().newValue();
    }

    private void setDraft(ServerSettingsBridge.Field f, String newVal) {
        if (submitting || !ServerSettingsBridge.canEdit()) return;
        serverConflicts.remove(f.key());
        serverStatusMsg = null;
        if (newVal.equals(f.value())) {
            serverDrafts.remove(f.key());
        } else {
            // 收到广播后控件会重建，继续输入时仍使用第一次编辑的基线。
            Draft previous = serverDrafts.get(f.key());
            String expected = previous == null ? f.value() : previous.change().expectedValue();
            long rev = previous == null ? f.rev() : previous.change().expectedRev();
            serverDrafts.put(f.key(), new Draft(f.kind(), new ServerSettingsBridge.Change(f.key(), expected, rev, newVal)));
        }
    }

    private Component applyButtonLabel() {
        if (submitting) return Component.translatable(P + "server.applying");
        if (!serverConflicts.isEmpty()) return Component.translatable(P + "server.force_apply");
        int n = serverDrafts.size();
        return n > 0
                ? Component.translatable(P + "server.apply_count", n)
                : Component.translatable(P + "server.apply");
    }

    private void onClickApply() {
        if (submitting || serverDrafts.isEmpty() || !ServerSettingsBridge.canEdit()) return;
        Map<String, ServerSettingsBridge.Field> fields = allServerFields();
        List<ServerSettingsBridge.Change> changes = new ArrayList<>();
        for (var e : serverDrafts.entrySet()) {
            var f = fields.get(e.getKey());
            if (f == null || f.kind() != e.getValue().kind()) continue;
            var change = e.getValue().change();
            var conflict = serverConflicts.get(e.getKey());
            if (conflict != null) {
                // 仅覆盖用户看到的冲突版本。此后再有广播仍需重新确认。
                change = new ServerSettingsBridge.Change(f.key(), conflict.serverValue(), conflict.serverRev(), change.newValue());
            }
            changes.add(change);
        }
        if (changes.isEmpty()) return;
        submitting = true;
        serverStatusMsg = null;
        rebuildActivePageWidgets();
        ServerSettingsBridge.submitChanges(changes, false);
    }

    private Map<String, ServerSettingsBridge.Field> allServerFields() {
        Map<String, ServerSettingsBridge.Field> map = new LinkedHashMap<>();
        for (var p : serverPages.values()) {
            for (var f : p.fields()) {
                map.put(f.key(), f);
            }
        }
        return map;
    }

    private boolean pageHasDraft(String pageId) {
        var sp = serverPages.get(pageId);
        if (sp == null) return false;
        for (var f : sp.fields()) {
            if (serverDrafts.containsKey(f.key())) return true;
        }
        return false;
    }

    private boolean pageHasConflict(String pageId) {
        var sp = serverPages.get(pageId);
        if (sp == null) return false;
        for (var f : sp.fields()) {
            if (serverConflicts.containsKey(f.key())) return true;
        }
        return false;
    }

    private int bodyTop() {
        return window.contentY() + TOP_BAR_H;
    }

    private boolean showServerFooter() {
        return scope == Scope.SERVER && applyButton != null && resetButton != null
                && (!serverDrafts.isEmpty() || !serverConflicts.isEmpty() || serverStatusMsg != null);
    }

    private int footerHeight() {
        return showServerFooter() ? SERVER_BAR_H : 0;
    }

    private int sideRows() {
        return Math.max(1, (window.contentHeight() - TOP_BAR_H - 14) / SIDEBAR_ROW);
    }

    private int maxSideTop() {
        return Math.max(0, sidebarTabs.size() - sideRows());
    }

    private int viewBottom() {
        return window.contentY() + window.contentHeight() - footerHeight();
    }

    private int viewHeight() {
        return Math.max(20, viewBottom() - bodyTop());
    }

    private int maxScroll() {
        return Math.max(0, contentTotalH - viewHeight());
    }

    private static double parseDouble(String s, double fallback) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String number(double v) {
        return v == Math.rint(v) ? Long.toString((long) v) : String.format(Locale.ROOT, "%.2f", v);
    }

    private static Component onOff(boolean on) {
        return Component.translatable(on ? "options.on" : "options.off");
    }

    private static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderTransparentBackground(g);
        window.render(g, font, mouseX, mouseY);
        if (!window.isVisible()) {
            onClose();
            return;
        }

        int cx = window.contentX();
        int cy = window.contentY();
        int cw = window.contentWidth();
        int ch = window.contentHeight();
        int bodyY = cy + TOP_BAR_H;
        int sideW = Math.min(SIDEBAR_W, cw / 3);
        int contentLeft = cx + sideW;
        int contentRight = cx + cw;
        int footerTop = cy + ch - footerHeight();

        // 1. 顶部作用域切换栏（客户端 / 服务端）
        renderTopScopeBar(g, cx, cy, cw, mouseX, mouseY, partialTick);

        // 2. 左侧固定分类导航栏（切客户端/服务端时保持不变）
        g.fill(cx, bodyY, contentLeft, cy + ch, UiTheme.TITLE);
        g.fill(contentLeft - 1, bodyY, contentLeft, cy + ch, UiTheme.BEVEL_DARK);

        int sy = bodyY + 6;
        sideTop = Math.clamp(sideTop, 0, maxSideTop());
        if (sideTop > 0) g.drawCenteredString(font, "▴", cx + sideW / 2, bodyY - 1, UiTheme.TEXT_SUBTLE);
        if (sideTop < maxSideTop()) g.drawCenteredString(font, "▾", cx + sideW / 2, cy + ch - 9, UiTheme.TEXT_SUBTLE);
        for (SidebarTab tab : sidebarTabs.subList(sideTop, Math.min(sidebarTabs.size(), sideTop + sideRows()))) {
            boolean active = tab.id().equals(selectedPageId);
            boolean hover = mouseX >= cx && mouseX < contentLeft - 1 && mouseY >= sy && mouseY < sy + SIDEBAR_ROW;
            int accentBar = scope == Scope.SERVER ? SERVER_ACCENT_LIGHT : UiTheme.ACCENT_HOVER;
            if (active) {
                g.fill(cx + 2, sy, contentLeft - 2, sy + SIDEBAR_ROW - 1, UiTheme.SELECTION_FILL);
                g.fill(cx + 2, sy, cx + 4, sy + SIDEBAR_ROW - 1, accentBar);
            } else if (hover) {
                g.fill(cx + 2, sy, contentLeft - 2, sy + SIDEBAR_ROW - 1, UiTheme.BUTTON_HOVER);
            }
            int textColor = active ? UiTheme.TEXT_ON_ACCENT : (hover ? UiTheme.TEXT : UiTheme.TEXT_SUBTLE);
            String label = font.plainSubstrByWidth(tab.title().getString(), sideW - 18);
            g.drawString(font, label, cx + 8, sy + 6, textColor, false);

            // 服务端作用域下，若该分类有草稿/冲突，在侧边栏右侧亮小点
            if (scope == Scope.SERVER) {
                if (pageHasConflict(tab.id())) {
                    g.drawString(font, "!", contentLeft - 10, sy + 6, CONFLICT_TEXT, false);
                } else if (pageHasDraft(tab.id())) {
                    g.drawString(font, "●", contentLeft - 11, sy + 6, SERVER_ACCENT_LIGHT, false);
                }
            }
            sy += SIDEBAR_ROW;
        }

        // 3. 右侧可滚动内容区（直达底部，无多余底栏）
        scrollY = Math.clamp(scrollY, 0, maxScroll());
        int padX = contentLeft + 10;
        int rightEdge = contentRight - 12;
        Component hoverTooltip = isHoveringLocalFolder(cx, cy, mouseX, mouseY)
                ? Component.translatable(P + "open_local_folder.desc")
                : null;

        if (activeRows.isEmpty()) {
            Component emptyText = emptyMessage();
            g.drawCenteredString(font, emptyText, (contentLeft + contentRight) / 2, (bodyY + footerTop) / 2 - 4, UiTheme.TEXT_SUBTLE);
        } else {
            int y = bodyY + 6 - scrollY;
            g.enableScissor(contentLeft, bodyY, contentRight, footerTop);
            for (ItemRow r : activeRows) {
                if (r.section() != null) {
                    if (y + SECTION_H > bodyY && y < footerTop) {
                        int secColor = scope == Scope.SERVER ? SERVER_ACCENT_LIGHT : UiTheme.ACCENT_HOVER;
                        g.drawString(font, r.section(), padX, y + 2, secColor, false);
                        g.fill(padX, y + 12, rightEdge, y + 13, UiTheme.BEVEL_DARK);
                    }
                    y += SECTION_H;
                    continue;
                }
                boolean visible = y >= bodyY - 2 && y + ROW <= footerTop + 2;
                AbstractWidget w = r.widget();
                if (w != null) w.visible = visible;
                if (visible) {
                    ServerSettingsBridge.Conflict conflict = r.serverKey() != null ? serverConflicts.get(r.serverKey()) : null;
                    boolean dirty = r.serverKey() != null && serverDrafts.containsKey(r.serverKey());
                    if (conflict != null) {
                        g.fill(contentLeft + 2, y - 1, contentRight - 6, y + ROW - 2, CONFLICT_FILL);
                        g.drawString(font, "!", padX - 7, y + 4, CONFLICT_TEXT, false);
                    } else if (dirty) {
                        g.drawString(font, "●", padX - 8, y + 4, SERVER_ACCENT_LIGHT, false);
                    }

                    boolean cut = false;
                    if (r.label() != null) {
                        Component displayLabel = r.requiresRestart()
                                ? r.label().copy().append(Component.literal(" *").withStyle(s -> s.withColor(SERVER_ACCENT_LIGHT)))
                                : r.label();
                        int labelColor = conflict != null ? CONFLICT_TEXT : UiTheme.TEXT;
                        int room = rightEdge - (w == null ? 0 : w instanceof EditBox ? 116 : w.getWidth()) - padX - 4;
                        cut = font.width(displayLabel) > room;
                        if (cut) g.drawString(font, font.plainSubstrByWidth(displayLabel.getString(), room - font.width("…")) + "…", padX, y + 4, labelColor, false);
                        else g.drawString(font, displayLabel, padX, y + 4, labelColor, false);
                    }
                    if (w instanceof EditBox box) {
                        int boxW = 116;
                        int bx = rightEdge - boxW;
                        UiDraw.sunken(g, bx, y, boxW, 16, UiTheme.WELL_DARK, 1.0F);
                        box.setPosition(bx + 4, y + 4);
                        if (box.isFocused()) {
                            box.render(g, mouseX, mouseY, partialTick);
                        } else {
                            String val = box.getValue();
                            String clipped = font.plainSubstrByWidth(val, boxW - 8);
                            g.drawCenteredString(font, clipped, bx + boxW / 2, y + 4, UiTheme.TEXT);
                        }
                    } else if (w != null) {
                        w.setPosition(rightEdge - w.getWidth(), y);
                        w.render(g, mouseX, mouseY, partialTick);
                    }

                    if (mouseX >= contentLeft && mouseX < contentRight
                            && mouseY >= Math.max(bodyY, y) && mouseY < Math.min(footerTop, y + ROW)) {
                        if (conflict != null) {
                            String who = conflict.modifiedBy() != null ? conflict.modifiedBy() : "OP";
                            hoverTooltip = Component.translatable(P + "server.conflict_row",
                                    conflict.yourValue(), conflict.serverValue(), who);
                        } else {
                            Component tip = r.help() != null && !r.help().getString().isBlank() ? r.help() : r.hint();
                            boolean empty = tip == null || tip.getString().isBlank();
                            // 名字写不下的，悬停时给全名
                            if (cut) hoverTooltip = empty ? r.label() : r.label().copy().append("\n").append(tip);
                            else if (!empty) hoverTooltip = tip;
                        }
                    }
                }
                y += ROW;
            }
            g.disableScissor();

            int maxS = maxScroll();
            if (maxS > 0) {
                int trackH = Math.max(16, footerTop - bodyY - 8);
                int thumbH = Math.max(18, (int) ((double) viewHeight() / contentTotalH * trackH));
                int thumbY = bodyY + 4 + (int) ((double) scrollY / maxS * (trackH - thumbH));
                g.fill(contentRight - 5, bodyY + 4, contentRight - 2, footerTop - 4, UiTheme.WELL_DARK);
                g.fill(contentRight - 5, thumbY, contentRight - 2, thumbY + thumbH, UiTheme.BEVEL_LIGHT);
            }
        }

        // 4. 服务端有未提交修改时按需显示精简提交条，其余情况不占底部空间
        if (applyButton != null && resetButton != null) {
            boolean showBar = showServerFooter();
            boolean hasChanges = !serverDrafts.isEmpty() || !serverConflicts.isEmpty();
            applyButton.visible = showBar && hasChanges;
            resetButton.visible = showBar && hasChanges;
            if (showBar) {
                g.fill(contentLeft, footerTop, contentRight, footerTop + 1, UiTheme.BEVEL_DARK);
                int btnY = footerTop + 4;
                int btnRight = contentRight - 8;
                if (applyButton.visible) {
                    applyButton.active = !submitting;
                    applyButton.setPosition(btnRight - applyButton.getWidth(), btnY);
                    applyButton.render(g, mouseX, mouseY, partialTick);
                    btnRight -= applyButton.getWidth() + 6;
                }
                if (resetButton.visible) {
                    resetButton.setPosition(btnRight - resetButton.getWidth(), btnY);
                    resetButton.render(g, mouseX, mouseY, partialTick);
                }
                if (serverStatusMsg != null) {
                    int color = serverStatusOk ? SUCCESS_TEXT : CONFLICT_TEXT;
                    g.drawString(font, serverStatusMsg, padX, btnY + 4, color, false);
                }
            }
        }

        // 5. 按钮操作浮层提示（悬浮胶囊，不占底栏空间）
        long now = System.currentTimeMillis();
        if (toastMessage != null && now < toastUntilMs) {
            int accent = toastError ? CONFLICT_TEXT : SUCCESS_TEXT;
            String text = font.plainSubstrByWidth(toastMessage.getString(), Math.max(60, contentRight - contentLeft - 36));
            int tw = font.width(text);
            int pillW = tw + 16;
            int pillH = 16;
            int px = contentLeft + (contentRight - contentLeft - pillW) / 2;
            int py = footerTop - pillH - 8;
            g.fill(px - 1, py - 1, px + pillW + 1, py + pillH + 1, accent);
            g.fill(px, py, px + pillW, py + pillH, 0xE6141820);
            g.drawString(font, text, px + 8, py + 4, accent, false);
        }
        if (hoverTooltip != null) {
            var lines = font.split(hoverTooltip, 220);
            if (lines.size() > 1 && font.width(lines.getLast()) <= 10) lines = font.split(hoverTooltip, 230);   // 别让句号独占一行
            g.renderTooltip(font, lines, mouseX, mouseY);
        }
    }

    private void renderTopScopeBar(GuiGraphics g, int cx, int cy, int cw, int mouseX, int mouseY, float partialTick) {
        g.fill(cx, cy, cx + cw, cy + TOP_BAR_H, UiTheme.TITLE);
        g.fill(cx, cy + TOP_BAR_H - 1, cx + cw, cy + TOP_BAR_H, UiTheme.BEVEL_DARK);

        int tabW = 68;
        int tabH = 16;
        int tabY = cy + 4;
        int clientX = cx + 8;
        int serverX = clientX + tabW + 4;

        drawScopePill(g, clientX, tabY, tabW, tabH, Component.translatable(P + "scope.client"),
                scope == Scope.CLIENT, UiTheme.ACCENT, UiTheme.ACCENT_HOVER, mouseX, mouseY);
        drawScopePill(g, serverX, tabY, tabW, tabH, Component.translatable(P + "scope.server"),
                scope == Scope.SERVER, SERVER_ACCENT, SERVER_ACCENT_LIGHT, mouseX, mouseY);

        Component folderLabel = Component.translatable(P + "open_local_folder");
        int folderX = serverX + tabW + 6;
        int folderW = localFolderWidth(folderLabel);
        drawScopePill(g, folderX, tabY, folderW, tabH, folderLabel,
                false, UiTheme.ACCENT, UiTheme.ACCENT_HOVER, mouseX, mouseY);

        int rightX = cx + cw - 8;
        if (scope == Scope.SERVER && refreshButton != null) {
            refreshButton.setPosition(rightX - refreshButton.getWidth(), cy + 5);
            refreshButton.render(g, mouseX, mouseY, partialTick);
            rightX -= refreshButton.getWidth() + 8;
        }

        Component badge;
        int badgeColor;
        if (scope == Scope.CLIENT) {
            badge = Component.translatable(P + "scope.client_badge");
            badgeColor = UiTheme.TEXT_SUBTLE;
        } else if (!ServerSettingsBridge.inWorld()) {
            badge = Component.translatable(P + "scope.not_in_world");
            badgeColor = UiTheme.TEXT_SUBTLE;
        } else if (!ServerSettingsBridge.hasBackend()) {
            badge = Component.translatable(P + "scope.no_backend");
            badgeColor = UiTheme.TEXT_SUBTLE;
        } else if (!ServerSettingsBridge.canEdit()) {
            badge = Component.translatable(P + "scope.readonly");
            badgeColor = SERVER_ACCENT_LIGHT;
        } else {
            badge = Component.translatable(P + "scope.server_badge");
            badgeColor = SERVER_ACCENT_LIGHT;
        }
        int bw = font.width(badge);
        if (rightX - bw > folderX + folderW + 6) {
            g.drawString(font, badge, rightX - bw, cy + 8, badgeColor, false);
        }
    }

    private int localFolderWidth(Component label) {
        return Math.max(72, font.width(label) + 12);
    }

    private boolean isHoveringLocalFolder(int cx, int cy, double mx, double my) {
        int tabW = 68, tabH = 16, tabY = cy + 4;
        int folderX = cx + 8 + tabW + 4 + tabW + 6;
        int folderW = localFolderWidth(Component.translatable(P + "open_local_folder"));
        return mx >= folderX && mx < folderX + folderW && my >= tabY && my < tabY + tabH;
    }

    private void openLocalFolder() {
        try {
            Packs.writable();
            Path dir = Packs.globalRoot();
            Files.createDirectories(dir);
            Util.getPlatform().openPath(dir);
        } catch (Exception ignored) {
        }
    }

    private void drawScopePill(GuiGraphics g, int x, int y, int w, int h, Component text,
                               boolean active, int activeFill, int activeTop, int mouseX, int mouseY) {
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        int bg = active ? activeFill : (hover ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON);
        g.fill(x, y, x + w, y + h, bg);
        g.fill(x, y, x + w, y + 1, active ? activeTop : UiTheme.BUTTON_LIGHT);
        g.fill(x, y + h - 1, x + w, y + h, UiTheme.BUTTON_DARK);
        int textColor = active ? UiTheme.TEXT_ON_ACCENT : (hover ? UiTheme.TEXT : UiTheme.TEXT_SUBTLE);
        g.drawCenteredString(font, text, x + w / 2, y + 4, textColor);
    }

    private Component emptyMessage() {
        if (scope == Scope.CLIENT) {
            return Component.translatable(P + "empty.client");
        }
        if (!ServerSettingsBridge.inWorld()) {
            return Component.translatable(P + "empty.not_in_world");
        }
        if (!ServerSettingsBridge.hasBackend()) {
            return Component.translatable(P + "empty.no_backend");
        }
        return Component.translatable(P + "empty.server");
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // 由 render() 统一绘制
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // 文本框或滑条直接输入模式下不抢方向键，避免干扰输入与光标移动
        if (getFocused() instanceof EditBox box && box.isFocused()) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (getFocused() instanceof NumberSlider slider && slider.isEditing()) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT) {
            if (scope != Scope.CLIENT) {
                switchScope(Scope.CLIENT);
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_RIGHT) {
            if (scope != Scope.SERVER) {
                switchScope(Scope.SERVER);
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_UP && !sidebarTabs.isEmpty()) {
            stepSidebar(-1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DOWN && !sidebarTabs.isEmpty()) {
            stepSidebar(1);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void switchScope(Scope next) {
        if (scope == Scope.CLIENT) {
            selectedClientPageId = selectedPageId;
        } else {
            selectedServerPageId = selectedPageId;
        }
        scope = next;
        scrollY = 0;
        sideTop = 0;
        if (next == Scope.SERVER) {
            serverStatusMsg = null;
            if (ServerSettingsBridge.inWorld() && ServerSettingsBridge.hasBackend()) {
                ServerSettingsBridge.requestSnapshot();
            }
        }
        rebuildTabIndex();
        playClick();
        rebuildActivePageWidgets();
    }

    private void stepSidebar(int delta) {
        int size = sidebarTabs.size();
        if (size <= 1) return;
        int cur = 0;
        for (int i = 0; i < size; i++) {
            if (sidebarTabs.get(i).id().equals(selectedPageId)) {
                cur = i;
                break;
            }
        }
        int next = (cur + delta + size) % size;
        sideTop = Math.clamp(sideTop, next - sideRows() + 1, next);
        selectedPageId = sidebarTabs.get(next).id();
        if (scope == Scope.CLIENT) {
            selectedClientPageId = selectedPageId;
        } else {
            selectedServerPageId = selectedPageId;
        }
        scrollY = 0;
        playClick();
        rebuildActivePageWidgets();
    }

    private void playClick() {
        if (minecraft != null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0 && window != null && window.isVisible()) {
            int cx = window.contentX();
            int cy = window.contentY();
            // 顶部作用域切换点击检测
            int tabW = 68, tabH = 16, tabY = cy + 4;
            int clientX = cx + 8;
            int serverX = clientX + tabW + 4;
            if (my >= tabY && my < tabY + tabH) {
                if (mx >= clientX && mx < clientX + tabW && scope != Scope.CLIENT) {
                    switchScope(Scope.CLIENT);
                    return true;
                }
                if (mx >= serverX && mx < serverX + tabW && scope != Scope.SERVER) {
                    switchScope(Scope.SERVER);
                    return true;
                }
                int folderX = serverX + tabW + 6;
                int folderW = localFolderWidth(Component.translatable(P + "open_local_folder"));
                if (mx >= folderX && mx < folderX + folderW) {
                    playClick();
                    openLocalFolder();
                    return true;
                }
            }

            // 左侧边栏点击检测
            int bodyY = cy + TOP_BAR_H;
            int sideW = Math.min(SIDEBAR_W, window.contentWidth() / 3);
            if (mx >= cx && mx < cx + sideW - 1 && my >= bodyY + 6 && my < cy + window.contentHeight() - 4) {
                int row = (int) ((my - (bodyY + 6)) / SIDEBAR_ROW), idx = row < sideRows() ? sideTop + row : -1;
                if (idx >= 0 && idx < sidebarTabs.size()) {
                    String nextId = sidebarTabs.get(idx).id();
                    if (!nextId.equals(selectedPageId)) {
                        selectedPageId = nextId;
                        if (scope == Scope.CLIENT) {
                            selectedClientPageId = selectedPageId;
                        } else {
                            selectedServerPageId = selectedPageId;
                        }
                        scrollY = 0;
                        playClick();
                        rebuildActivePageWidgets();
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(mx, my, button) || window.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollYDelta) {
        if (window != null && window.isVisible() && maxSideTop() > 0 && mx >= window.contentX()
                && mx < window.contentX() + Math.min(SIDEBAR_W, window.contentWidth() / 3)
                && my >= bodyTop() && my < window.contentY() + window.contentHeight()) {
            sideTop = Math.clamp(sideTop - (int) Math.signum(scrollYDelta), 0, maxSideTop());
            return true;
        }
        if (window != null && window.isVisible() && maxScroll() > 0) {
            int contentLeft = window.contentX() + Math.min(SIDEBAR_W, window.contentWidth() / 3);
            if (mx >= contentLeft && mx < window.contentX() + window.contentWidth()
                    && my >= bodyTop() && my < viewBottom()) {
                scrollY = Math.clamp(scrollY - (int) (scrollYDelta * 16), 0, maxScroll());
                return true;
            }
        }
        return super.mouseScrolled(mx, my, scrollX, scrollYDelta);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        return window.mouseDragged(mx, my) || super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        window.mouseReleased();
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    /**
     * 数值滑条（兼支持右键/双击直接键盘输入精确数值，回车确认、Esc 取消）。
     */
    private final class NumberSlider extends AbstractWidget {
        private final double min, max, step;
        private final boolean integer;
        private final int fillColor;
        private final DoubleSupplier getter;
        private final DoubleConsumer setter;
        private boolean dragging;
        private boolean editing;
        private String editBuf = "";
        private long lastClickMs;

        NumberSlider(int x, int y, int w, int h, double min, double max, double step, boolean integer,
                     int fillColor, DoubleSupplier getter, DoubleConsumer setter) {
            super(x, y, w, h, Component.empty());
            this.min = min;
            this.max = Math.max(min, max);
            this.step = Math.max(1e-6, step);
            this.integer = integer;
            this.fillColor = fillColor;
            this.getter = getter;
            this.setter = setter;
        }

        boolean isEditing() {
            return editing;
        }

        private double snap(double raw) {
            double clamped = Math.clamp(raw, min, max);
            double snapped = min + Math.round((clamped - min) / step) * step;
            snapped = Math.clamp(snapped, min, max);
            return integer ? Math.round(snapped) : Math.round(snapped * 10000.0) / 10000.0;
        }

        private void applyFromMouse(double mx) {
            if (!active || max <= min) return;
            double ratio = Math.clamp((mx - (getX() + 3)) / Math.max(1.0, getWidth() - 6.0), 0.0, 1.0);
            setter.accept(snap(min + ratio * (max - min)));
        }

        private void beginEdit() {
            if (!active) return;
            editing = true;
            double cur = getter.getAsDouble();
            editBuf = integer ? Long.toString(Math.round(cur)) : number(cur);
            setFocused(true);
        }

        private void commitEdit() {
            if (!editing) return;
            editing = false;
            try {
                double parsed = Double.parseDouble(editBuf.trim());
                if (Double.isFinite(parsed)) {
                    setter.accept(Math.clamp(integer ? Math.round(parsed) : parsed, min, max));
                }
            } catch (NumberFormatException ignored) {
            }
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            UiDraw.sunken(g, x, y, w, h, UiTheme.WELL_DARK, 1.0F);

            if (editing) {
                g.fill(x + 1, y + 1, x + w - 1, y + 2, UiTheme.ACCENT_HOVER);
                g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, UiTheme.ACCENT_HOVER);
                String cursor = (System.currentTimeMillis() / 450L) % 2 == 0 ? "_" : "";
                String shown = font.plainSubstrByWidth(editBuf + cursor, w - 10);
                g.drawString(font, shown, x + 5, y + 4, UiTheme.TEXT_ON_ACCENT, false);
                return;
            }

            double cur = Math.clamp(getter.getAsDouble(), min, max);
            double ratio = max > min ? (cur - min) / (max - min) : 0.0;
            int innerW = w - 2;
            int fillW = (int) Math.round(ratio * innerW);
            int barCol = !active ? UiTheme.SLOT : fillColor;
            if (fillW > 0) {
                g.fill(x + 1, y + 1, x + 1 + fillW, y + h - 1, barCol);
            }
            // 滑块手柄
            int thumbX = x + 1 + Math.clamp(fillW - 2, 0, Math.max(0, innerW - 4));
            int thumbCol = !active ? UiTheme.BEVEL_DARK : (dragging || isHoveredOrFocused() ? UiTheme.TEXT_ON_ACCENT : UiTheme.BEVEL_LIGHT);
            g.fill(thumbX, y + 1, thumbX + 4, y + h - 1, thumbCol);

            String text = integer ? Long.toString(Math.round(cur)) : number(cur);
            int textCol = active ? UiTheme.TEXT_ON_ACCENT : UiTheme.TEXT_SUBTLE;
            g.drawCenteredString(font, text, x + w / 2, y + 4, textCol);
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (!visible || !active) return false;
            if (isMouseOver(mx, my)) {
                if (button == 1) {
                    beginEdit();
                    return true;
                }
                if (button == 0) {
                    long now = System.currentTimeMillis();
                    if (!editing && now - lastClickMs < 280L) {
                        beginEdit();
                        lastClickMs = 0L;
                        return true;
                    }
                    lastClickMs = now;
                    if (editing) {
                        commitEdit();
                    }
                    dragging = true;
                    applyFromMouse(mx);
                    playClick();
                    return true;
                }
            } else if (editing) {
                commitEdit();
            }
            return false;
        }

        @Override
        public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
            if (dragging && button == 0 && active) {
                applyFromMouse(mx);
                return true;
            }
            return false;
        }

        @Override
        public boolean mouseReleased(double mx, double my, int button) {
            if (dragging && button == 0) {
                dragging = false;
                return true;
            }
            return false;
        }

        @Override
        public boolean charTyped(char ch, int modifiers) {
            if (!editing) return false;
            if ((ch >= '0' && ch <= '9') || (ch == '-' && editBuf.isEmpty()) || (!integer && ch == '.' && !editBuf.contains("."))) {
                if (editBuf.length() < 14) {
                    editBuf += ch;
                }
                return true;
            }
            return false;
        }

        @Override
        public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
            if (!editing) return false;
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                commitEdit();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                editing = false;
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !editBuf.isEmpty()) {
                editBuf = editBuf.substring(0, editBuf.length() - 1);
                return true;
            }
            return true;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput narration) {
            defaultButtonNarrationText(narration);
        }
    }
}
