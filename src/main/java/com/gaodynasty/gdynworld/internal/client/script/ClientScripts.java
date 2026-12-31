package com.gaodynasty.gdynworld.internal.client.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import com.gaodynasty.gdynworld.internal.script.ClientScriptLoader;
import com.gaodynasty.gdynworld.internal.script.ClientManifest;
import com.gaodynasty.gdynworld.internal.script.ClientScriptSync;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import com.gaodynasty.gdynworld.internal.client.fx.RenderProfile;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * 客户端脚本的运行：第一次进世界时编译、注册内置客户端脚本（按稳定 ID 排好），然后每帧 / 每刻调它们。
 * 一个脚本的回调出错就关掉它这个回调，不影响别的。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientScripts {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static List<Entry> scripts;
    // 编译失败会保留上一次成功的字节码，禁止跨连接复用远端缓存。
    public static java.util.Set<String> preview(String source) { return loader.preview(source); }
    public static java.util.List<com.gaodynasty.gdynworld.internal.script.ScriptDiagnostics.Symbol> symbols(String query,int limit) {
        return loader.symbols(query,limit);
    }
    private static ClientScriptLoader loader = new ClientScriptLoader();
    private static boolean usedRemote;

    private static final class Entry {
        final ClientScriptLoader.Loaded loaded;
        boolean world = true, hud = true, tick = true, stages;
        final boolean overridesStages;

        Entry(ClientScriptLoader.Loaded loaded) {
            this.loaded = loaded;
            boolean o = overrides(loaded.script().getClass(), com.gaodynasty.gdynworld.api.script.client.ClientScript.class);
            o |= loaded.script().engineStagesInParts();
            this.overridesStages = o;
        }

        private static boolean overrides(Class<?> cls, Class<?> base) {
            try {
                return cls.getMethod("renderStage", WorldDraw.Stage.class, WorldDraw.class).getDeclaringClass() != base;
            } catch (NoSuchMethodException e) {
                return false;
            }
        }
    }

    private ClientScripts() {}

    /** 后台编译的结果（游戏启动时开始，编好以前 {@link #scripts} 返回空的，不卡主线程）。 */
    private static volatile java.util.concurrent.CompletableFuture<List<ClientScriptLoader.Loaded>> pending;

    /** 游戏启动时在后台线程编译客户端脚本。 */
    public static void prewarm() {
        if (pending == null) {
            pending = java.util.concurrent.CompletableFuture.supplyAsync(loader::loadBuiltin,
                    com.gaodynasty.gdynworld.internal.concurrent.Workers.background());
        }
    }

    private static List<Entry> scripts() {
        if (scripts == null) {
            // 可信联机等待首份清单，禁止登录时短暂启用本地已删除的副本。
            if (!Minecraft.getInstance().hasSingleplayerServer() && ScriptTrust.trusted()) return List.of();
            prewarm();
            if (!pending.isDone()) {
                if (!announced) {
                    announced = true;
                    com.gaodynasty.gdynworld.api.script.client.ClientNotices.busy(com.gaodynasty.gdynworld.api.script.Notices.CLIENT_SCRIPTS, net.minecraft.network.chat.Component.translatable("message.gdynworld.client_scripts_compiling"), -1);
                }
                return List.of();   // 还在后台编：这一帧先不跑脚本
            }
            List<Entry> list = new ArrayList<>();
            try {
                pending.join().forEach(l -> list.add(new Entry(l)));
                ClientScriptParams.bind(list.stream().map(e -> e.loaded).toList());   // 本机存的参数值在 init 之前恢复
                OFF.addAll(loadOff());
                initAll(list);
            } catch (Throwable t) {
                LOGGER.error("Loading client scripts failed", t);
            }
            scripts = list;
            if (announced) {
                com.gaodynasty.gdynworld.api.script.client.ClientNotices.say(com.gaodynasty.gdynworld.api.script.Notices.CLIENT_SCRIPTS, com.gaodynasty.gdynworld.api.script.Notices.Level.GOOD, net.minecraft.network.chat.Component.translatable("message.gdynworld.client_scripts_loaded", list.size()));
            }
        }
        return scripts;
    }

    private static boolean announced;

    /** 客户端脚本装好了没有。 */
    public static boolean ready() { return scripts != null; }

    /** 服务器这一份处理完了没有，装好、失败、不信任都算。 */
    private static boolean settled;

    public static boolean settled() { return settled; }

    // ---- 启停（本机记住） ----

    private static final java.util.Set<String> OFF = new java.util.LinkedHashSet<>();

    /** 一个客户端脚本的信息（脚本管理界面用）。 */
    public record Info(String id, boolean builtin, String group, boolean enabled) {}

    /** 加载了的客户端脚本（还没编好是空的）。 */
    public static List<Info> list() {
        List<Info> out = new ArrayList<>();
        for (Entry e : scripts == null ? List.<Entry>of() : scripts) {
            String id = e.loaded.id();
            String origin = id.contains(":") ? id.substring(0, id.indexOf(':')) : "";
            boolean builtin = origin.equals("core") || net.neoforged.fml.ModList.get().isLoaded(origin);
            String path = id.substring(id.indexOf(':') + 1);
            String folder = path.lastIndexOf('/') < 0 ? "" : path.substring(0, path.lastIndexOf('/'));
            out.add(new Info(id, builtin, builtin ? origin : origin + "/" + folder, !OFF.contains(id)));   // 内置按模组、外置按包分组
        }
        return out;
    }

    /** 开 / 关一个客户端脚本：记在本机，重新 init 开着的（不重编）。 */
    public static void setEnabled(String id, boolean on) {
        if (on ? OFF.remove(id) : OFF.add(id)) {
            saveOff();
            if (scripts != null) {
                initAll(scripts);
            }
        }
    }

    /** 清掉客户端脚本登记的东西，先关闭旧脚本实例，再按顺序 init 开着的脚本。 */
    private static int initErrors;

    private static void initAll(List<Entry> list) {
        initErrors = 0;
        closeAll(scripts);
        com.gaodynasty.gdynworld.api.script.client.ClientCamera.clearScripted();
        com.gaodynasty.gdynworld.api.script.client.ClientHud.clear();
        com.gaodynasty.gdynworld.internal.client.fx.ShaderFx.clearClient();
        com.gaodynasty.gdynworld.api.script.client.ClientCamera.reset();
        com.gaodynasty.gdynworld.api.script.client.ClientBones.clear();
        com.gaodynasty.gdynworld.api.script.client.ClientInputs.clear();
        com.gaodynasty.gdynworld.api.script.client.ClientKeys.clear();
        com.gaodynasty.gdynworld.api.script.client.ClientAnimations.clear();
        com.gaodynasty.gdynworld.api.script.client.ClientUi.clear();
        com.gaodynasty.gdynworld.api.ui.Ui.purge(com.gaodynasty.gdynworld.internal.script.ScriptClasses.clientOwned());
        com.gaodynasty.gdynworld.api.script.client.ClientChoices.clearRenderers();
        com.gaodynasty.gdynworld.api.script.client.NpcBadges.clear();
        com.gaodynasty.gdynworld.api.script.SharedCache.clearSide(true);
        com.gaodynasty.gdynworld.api.script.ScriptFaults.clear();
        com.gaodynasty.gdynworld.api.script.client.ClientEvents.clear();
        com.gaodynasty.gdynworld.api.script.client.ClientPlayerModels.clearRenderers();
        com.gaodynasty.gdynworld.api.script.client.ClientEnv.clearAll();
        com.gaodynasty.gdynworld.api.render.RenderHooks.clearAll();
        ScriptOwner.purgeTables(c -> true);
        com.gaodynasty.gdynworld.internal.co.CoTask.purgeClient(c -> true);
        com.gaodynasty.gdynworld.internal.co.Signals.purge(com.gaodynasty.gdynworld.internal.script.ScriptClasses.clientOwned());
        for (Entry e : list) {
            start(e);
        }
    }

    /** 按开关设好回调标记，开着的 init。 */
    private static void start(Entry e) {
        boolean on = !OFF.contains(e.loaded.id());
        e.world = e.hud = e.tick = on;
        e.stages = on && e.overridesStages;
        if (!on) {
            return;
        }
        try {
            e.loaded.script().engineInit();
        } catch (Throwable t) {
            initErrors++;
            LOGGER.error("Client script {} failed in init", e.loaded.id(), t);
        }
    }

    /** 撤掉被顶掉的脚本类登记的东西（没改的脚本登记的留着）。 */
    private static void purge(ClientScriptLoader next) {
        java.util.function.Predicate<Class<?>> stale = next::stale;
        com.gaodynasty.gdynworld.internal.client.fx.ShaderFx.purgeClient(stale);
        com.gaodynasty.gdynworld.api.script.client.ClientCamera.purge(stale);
        com.gaodynasty.gdynworld.api.script.client.ClientHud.purge(stale);
        com.gaodynasty.gdynworld.api.script.client.ClientInputs.purge(stale);
        com.gaodynasty.gdynworld.api.script.client.ClientKeys.purge(stale);
        com.gaodynasty.gdynworld.api.script.client.ClientAnimations.purge(stale);
        com.gaodynasty.gdynworld.api.script.client.ClientUi.purge(stale);
        com.gaodynasty.gdynworld.api.ui.Ui.purge(stale, next::current);
        com.gaodynasty.gdynworld.api.script.client.ClientChoices.purge(stale);
        com.gaodynasty.gdynworld.api.script.client.NpcBadges.purge(stale);
        com.gaodynasty.gdynworld.api.script.SharedCache.clearSide(true);
        com.gaodynasty.gdynworld.api.script.client.ClientEvents.purge(stale);
        com.gaodynasty.gdynworld.api.script.client.ClientPlayerModels.purge(stale);
        com.gaodynasty.gdynworld.api.script.client.ClientEnv.purge(stale);
        com.gaodynasty.gdynworld.api.render.RenderHooks.purge(stale);
        com.gaodynasty.gdynworld.internal.client.physics.DecorWorld.purge(stale);
        ScriptOwner.purgeTables(stale);
        com.gaodynasty.gdynworld.internal.co.CoTask.purgeClient(stale);
        com.gaodynasty.gdynworld.internal.co.Signals.purge(stale);
    }

    private static void closeAll(@org.jetbrains.annotations.Nullable List<Entry> list) {
        if (list == null) {
            return;
        }
        for (Entry e : list) {
            try {
                e.loaded.script().engineClose();
            } catch (Throwable t) {
                LOGGER.error("Client script {} failed in close", e.loaded.id(), t);
            }
        }
    }

    private static java.nio.file.Path offFile() {
        return net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("gdynworld-client-scripts-off.txt");
    }

    private static List<String> loadOff() {
        try {
            return java.nio.file.Files.exists(offFile()) ? java.nio.file.Files.readAllLines(offFile()) : List.of();
        } catch (java.io.IOException e) {
            return List.of();
        }
    }

    private static void saveOff() {
        try {
            java.nio.file.Files.write(offFile(), OFF);
        } catch (java.io.IOException e) {
            LOGGER.warn("Could not save client script switches", e);
        }
    }

    private static ClientScriptSync.Offer offer;
    private static ClientManifest.Incoming incoming;
    private static java.util.Map<String, String> activeFiles = java.util.Map.of();
    private static String activeVersion = "-";
    private static final java.util.concurrent.atomic.AtomicLong RELOAD_GEN = new java.util.concurrent.atomic.AtomicLong();
    private static java.util.concurrent.CompletableFuture<Void> queue = java.util.concurrent.CompletableFuture.completedFuture(null);

    private static boolean trusted() {
        return Minecraft.getInstance().hasSingleplayerServer() || ScriptTrust.trusted();
    }

    public static void receiveOffer(ClientScriptSync.Offer next) {
        RELOAD_GEN.incrementAndGet();
        offer = next;
        settled = false;
        incoming = null;
        if (!trusted()) {
            if (usedRemote) {
                initAll(List.of());
                scripts = List.of();
                loader = new ClientScriptLoader();
                usedRemote = false;
                activeFiles = java.util.Map.of();
                activeVersion = "-";
            }
            reloadFrom(java.util.Map.of(), true);
            return;
        }
        incoming = new ClientManifest.Incoming(next.manifest(), next.changed(), activeFiles);
        if (incoming.complete()) finish();
    }

    public static void receiveSnapshot(ClientScriptSync.Snapshot packet) {
        if (incoming == null || packet.batch() != offer.batch()) return;
        try {
            incoming.accept(packet.path(), packet.text());
        } catch (IllegalArgumentException invalid) {
            incoming = null;
            report(ClientScriptSync.State.INVALID, 1);
            return;
        }
        if (incoming.complete()) finish();
    }

    private static void finish() {
        var received = incoming;
        incoming = null;
        try {
            if (!trusted()) {
                receiveOffer(offer);
                return;
            }
            reloadFrom(received.finish(), false);
        } catch (IllegalArgumentException invalid) {
            report(ClientScriptSync.State.INVALID, 1);
        }
    }

    private static void reloadFrom(java.util.Map<String, String> sources, boolean localOnly) {
        long gen = RELOAD_GEN.get();
        var base = loader;
        boolean force = scripts == null || initErrors != 0;
        // 只在后台修改候选库。新清单到达或离线都会作废旧任务。
        queue = queue.<Void>handleAsync((ignored, previousError) -> {
            if (gen != RELOAD_GEN.get()) return null;
            var candidate = base.fork();
            if (gen != RELOAD_GEN.get()) return null;
            var batch = candidate.load(sources, force, !localOnly);
            Minecraft.getInstance().execute(() -> {
                if (gen != RELOAD_GEN.get()) return;
                if (!localOnly && !trusted()) {
                    receiveOffer(offer);
                    return;
                }
                if (batch.errors() != 0) {
                    report(ClientScriptSync.State.FAILED, batch.errors());
                    return;
                }
                try {
                    if (batch.scripts() != null) install(batch.scripts(), candidate);
                    loader = candidate;
                    usedRemote = !localOnly;
                    activeFiles = sources;
                    activeVersion = localOnly ? "-" : offer.manifest().version();
                } catch (Throwable t) {
                    LOGGER.error("Client script installation failed", t);
                    report(ClientScriptSync.State.FAILED, 1);
                    return;
                }
                report(localOnly ? ClientScriptSync.State.LOCAL : ClientScriptSync.State.READY, 0);
            });
            return null;
        }, com.gaodynasty.gdynworld.internal.concurrent.Workers.background()).exceptionally(error -> {
            Minecraft.getInstance().execute(() -> {
                if (gen != RELOAD_GEN.get()) return;
                LOGGER.error("Client script compilation failed", error);
                report(ClientScriptSync.State.FAILED, 1);
            });
            return null;
        });
    }

    /**
     * 换上新一批脚本。类没换的脚本（没改、也不依赖改了的）是同一个对象：不 close、不重新 init，它登记的东西也留着；
     * 只 close 被换掉和删掉的，撤掉它们登记的，再 init 新的。一个都没留下（第一次、整套重来）就全部重新 init。
     */
    private static void install(List<ClientScriptLoader.Loaded> loaded, ClientScriptLoader candidate) {
        var previous = scripts == null ? List.<Entry>of() : scripts;
        java.util.Map<ClientScriptLoader.Loaded, Entry> old = new java.util.IdentityHashMap<>();
        previous.forEach(e -> old.put(e.loaded, e));
        var next = new ArrayList<Entry>();
        var fresh = new ArrayList<Entry>();
        for (var l : loaded) {
            Entry e = old.remove(l);
            if (e == null) {
                e = new Entry(l);
                fresh.add(e);
            }
            next.add(e);
        }
        OFF.addAll(loadOff());
        try {
            ClientScriptParams.bind(loaded);
            if (fresh.size() == next.size() || initErrors != 0) {
                initAll(next);
            } else {
                initErrors = 0;
                closeAll(new ArrayList<>(old.values()));   // 被换掉、删掉的
                purge(candidate);
                scripts = next;
                fresh.forEach(ClientScripts::start);
                LOGGER.info("Client scripts: kept {}, replaced {}, removed {}", next.size() - fresh.size(), fresh.size(), old.size());
            }
            if (initErrors > 0) throw new IllegalStateException("Client script init errors: " + initErrors);
            scripts = next;
            pending = null;
            announced = false;
        } catch (Throwable t) {
            // 重新绑定上一批注册项。脚本自行产生的外部副作用无法自动撤销。
            scripts = next;
            try {
                ClientScriptParams.bind(previous.stream().map(e -> e.loaded).toList());
                initAll(previous);
            } finally {
                scripts = previous;
                if (initErrors != 0) activeVersion = "-";
            }
            throw t;
        }
    }

    private static void report(ClientScriptSync.State state, int errors) {
        settled = true;
        if (Minecraft.getInstance().getConnection() == null || offer == null) return;
        int count = scripts == null ? 0 : scripts.size();
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                new ClientScriptSync.Receipt(offer.batch(), activeVersion, count, errors, state));
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        if (scripts == null && !usedRemote && offer == null) return;   // 从主菜单进世界也会来一次：启动时编好的留着用
        com.gaodynasty.gdynworld.api.script.client.ClientPlayerModels.clearPlayers();
        offer = null;
        settled = false;
        incoming = null;
        activeFiles = java.util.Map.of();
        activeVersion = "-";
        RELOAD_GEN.incrementAndGet();
        loader = usedRemote || pending != null && !pending.isDone() ? new ClientScriptLoader() : loader.fork();   // 服务器给的代码不留；本机的留着，下次进世界不用重编
        usedRemote = false;
        if (scripts != null) initAll(List.of());
        scripts = null;
        pending = null;
        announced = false;
        com.gaodynasty.gdynworld.internal.client.fx.ShaderFx.clearClient();
        com.gaodynasty.gdynworld.api.script.client.ClientCamera.reset();
        com.gaodynasty.gdynworld.api.script.client.ClientBones.clear();
        com.gaodynasty.gdynworld.api.script.client.ClientEnv.clearAll();
        com.gaodynasty.gdynworld.api.render.RenderHooks.clearAll();
        com.gaodynasty.gdynworld.api.script.client.ClientAnimations.clearVersioned();
        com.gaodynasty.gdynworld.api.script.client.ClientChoices.disconnect();   // 服务端声明的动画按连接缓存：换服、断开就清
    }

    @SubscribeEvent
    static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        scripts();   // 进世界：后台已经编好就马上 init，没编好由每刻再看
    }

    private static WorldDraw.Stage stageOf(RenderLevelStageEvent.Stage s) {
        if (s == RenderLevelStageEvent.Stage.AFTER_SKY) {
            return WorldDraw.Stage.SKY;
        } else if (s == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) {
            return WorldDraw.Stage.SOLID;
        } else if (s == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return WorldDraw.Stage.ENTITIES;
        } else if (s == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return WorldDraw.Stage.TRANSLUCENT;
        } else if (s == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return WorldDraw.Stage.PARTICLES;
        } else if (s == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            return WorldDraw.Stage.WEATHER;
        }
        return null;
    }

    @SubscribeEvent
    static void onRenderLevel(RenderLevelStageEvent event) {
        if (com.gaodynasty.gdynworld.internal.client.fx.ZoomPass.active()) return;
        WorldDraw.Stage stage = stageOf(event.getStage());
        if (stage == null || scripts == null || event.getPoseStack() == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        WorldDraw draw = null;
        for (Entry e : scripts) {
            if (e.stages) {
                if (draw == null) {
                    draw = new WorldDraw(event.getPoseStack(), mc.renderBuffers().bufferSource(), event.getCamera().getPosition(),
                            event.getPartialTick().getGameTimeDeltaPartialTick(false), stage);
                }
                long started=RenderProfile.scriptStart();
                try {
                    e.loaded.script().engineRenderStage(stage, draw);
                } catch (Throwable t) {
                    LOGGER.error("Client script {} failed in renderStage; turned off", e.loaded.id(), t);
                    e.stages = false;
                } finally { RenderProfile.scriptEnd(e.loaded.id(),started); }
            }
        }
        if (draw != null) {
            draw.flush();
        }
        if (stage != WorldDraw.Stage.TRANSLUCENT) {
            return;
        }
        draw = new WorldDraw(event.getPoseStack(), mc.renderBuffers().bufferSource(), event.getCamera().getPosition(),
                event.getPartialTick().getGameTimeDeltaPartialTick(false));
        var profiler = mc.getProfiler();
        for (Entry e : scripts) {
            if (e.world) {
                profiler.push(e.loaded.id());   // 每个客户端脚本一段（工地标记、虚影……）
                long started=RenderProfile.scriptStart();
                try {
                    e.loaded.script().engineRenderWorld(draw);
                } catch (Throwable t) {
                    LOGGER.error("Client script {} failed in renderWorld; turned off", e.loaded.id(), t);
                    e.world = false;
                } finally { RenderProfile.scriptEnd(e.loaded.id(),started); }
                profiler.pop();
            }
        }
        profiler.push("lordera:intents");
        com.gaodynasty.gdynworld.api.script.client.ClientIntents.engineRender(draw);   // 预告（画法是客户端脚本登记的）
        profiler.pop();
        draw.flush();
    }

    @SubscribeEvent
    static void onRenderGui(RenderGuiEvent.Post event) {
        if (scripts == null) {
            return;
        }
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        for (Entry e : scripts) {
            if (e.hud) {
                long started=RenderProfile.scriptStart();
                try {
                    e.loaded.script().engineRenderHud(event.getGuiGraphics(), partial);
                } catch (Throwable t) {
                    LOGGER.error("Client script {} failed in renderHud; turned off", e.loaded.id(), t);
                    e.hud = false;
                } finally { RenderProfile.scriptEnd(e.loaded.id(),started); }
            }
        }
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        com.gaodynasty.gdynworld.internal.co.CoTask.tickClient(Minecraft.getInstance());
        if (scripts == null && Minecraft.getInstance().level != null) {
            scripts();   // 进了世界：后台编好了就在主线程 init（没编好下一刻再看）
        }
        if (scripts == null || Minecraft.getInstance().level == null) {
            return;
        }
        com.gaodynasty.gdynworld.internal.client.asset.GlbControllers.tick();   // 动画标记
        for (Entry e : scripts) {
            if (e.tick) {
                try {
                    e.loaded.script().engineTick();
                } catch (Throwable t) {
                    LOGGER.error("Client script {} failed in tick; turned off", e.loaded.id(), t);
                    e.tick = false;
                }
            }
        }
    }
}
