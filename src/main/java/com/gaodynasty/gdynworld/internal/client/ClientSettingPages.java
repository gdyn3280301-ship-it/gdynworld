package com.gaodynasty.gdynworld.internal.client;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.client.ClientSettings;
import com.gaodynasty.gdynworld.internal.client.script.ClientScriptParams;
import com.gaodynasty.gdynworld.internal.client.script.ClientScriptsScreen;
import com.gaodynasty.gdynworld.internal.client.script.ScriptText;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.network.chat.Component;
import java.util.Locale;
import java.util.Map;

/** Client settings definitions. Widgets, navigation and server drafts belong to the screen. */
final class ClientSettingPages {
    private static final String P = GdynSettingsScreen.P;

    private ClientSettingPages() {}

    static void register(Map<String, ClientSettings.PageDef> clientPages) {
        page(clientPages, "general", 0, ClientSettingPages::buildGeneralPage);
        page(clientPages, "visuals", 1, ClientSettingPages::buildVisualsPage);
        page(clientPages, "far", 2, ClientSettingPages::buildFarPage);
        page(clientPages, "speed", 3, ClientSettingPages::buildSpeedPage);
        page(clientPages, "sound", 4, ClientSettingPages::buildSoundPage);
        page(clientPages, "shaders", 5, ClientSettingPages::buildShadersPage);
        page(clientPages, "external_scripts", 6, ClientSettingPages::buildExternalClientPage);
    }

    private static void page(Map<String, ClientSettings.PageDef> clientPages, String name, int order, java.util.function.Consumer<ClientSettings.Page> builder) {
        String id = GdynWorld.MOD_ID + ":" + name;
        clientPages.put(id, new ClientSettings.PageDef(id, Component.translatable(P + "page." + name), order, builder));
    }

    private static void buildGeneralPage(ClientSettings.Page page) {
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

    private static void buildVisualsPage(ClientSettings.Page page) {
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

    private static void buildFarPage(ClientSettings.Page page) {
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

    private static void buildSpeedPage(ClientSettings.Page page) {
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
        page.toggle("glb_compute", Component.translatable(P + "glb_compute"),
                Component.translatable(P + "glb_compute.desc"),
                GdynClientConfig::glbCompute, GdynClientConfig::setGlbCompute);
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
        page.toggle("npc_instancing", Component.translatable(P + "npc_instancing"),
                Component.translatable(P + "npc_instancing.desc"),
                GdynClientConfig::npcInstancing, GdynClientConfig::setNpcInstancing);
        page.toggle("npc_far_proxy", Component.translatable(P + "npc_far_proxy"),
                Component.translatable(P + "npc_far_proxy.desc"),
                GdynClientConfig::npcFarProxy, GdynClientConfig::setNpcFarProxy);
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

    private static void buildSoundPage(ClientSettings.Page page) {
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
    private static void buildShadersPage(ClientSettings.Page page) {
        appendScriptParams(page, true);
    }

    private static void buildExternalClientPage(ClientSettings.Page page) {
        page.section(Component.translatable(P + "section.manage_scripts"));
        com.gaodynasty.gdynworld.internal.client.script.ScriptTrust.settings(page);
        page.action("client_scripts",
                Component.translatable(P + "client_scripts"),
                Component.translatable(P + "client_scripts.desc"),
                Component.translatable(P + "client_scripts.open"),
                screen -> net.minecraft.client.Minecraft.getInstance().setScreen(new ClientScriptsScreen(screen)));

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

    private static void appendScriptParams(ClientSettings.Page page, boolean onlyShaders) {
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
                        GdynSettingsScreen.number(d.param().min()), GdynSettingsScreen.number(d.param().max()), GdynSettingsScreen.number(d.param().stepSize()));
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

    private static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }
}
