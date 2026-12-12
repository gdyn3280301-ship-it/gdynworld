package com.gaodynasty.gdynworld.internal.client.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import com.gaodynasty.gdynworld.internal.script.ClientScriptLoader;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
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

    private static final class Entry {
        final ClientScriptLoader.Loaded loaded;
        boolean world = true, hud = true, tick = true, stages;
        final boolean overridesStages;

        Entry(ClientScriptLoader.Loaded loaded) {
            this.loaded = loaded;
            boolean o;
            try {
                o = loaded.script().getClass().getMethod("renderStage", WorldDraw.Stage.class, WorldDraw.class).getDeclaringClass()
                        != com.gaodynasty.gdynworld.api.script.client.ClientScript.class;
            } catch (NoSuchMethodException e) {
                o = false;
            }
            this.overridesStages = o;
        }
    }

    private ClientScripts() {}

    /** 后台编译的结果（游戏启动时开始，编好以前 {@link #scripts} 返回空的，不卡主线程）。 */
    private static volatile java.util.concurrent.CompletableFuture<List<ClientScriptLoader.Loaded>> pending;

    /** 游戏启动时在后台线程编译客户端脚本。 */
    public static void prewarm() {
        if (pending == null) {
            pending = java.util.concurrent.CompletableFuture.supplyAsync(ClientScriptLoader::loadBuiltin,
                    com.gaodynasty.gdynworld.internal.concurrent.Workers.background());
        }
    }

    private static List<Entry> scripts() {
        if (scripts == null) {
            prewarm();
            if (!pending.isDone()) {
                if (!announced) {
                    announced = true;
                    say(net.minecraft.network.chat.Component.translatable("message.gdynworld.client_scripts_compiling"));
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
                say(net.minecraft.network.chat.Component.translatable("message.gdynworld.client_scripts_loaded", list.size()));
            }
        }
        return scripts;
    }

    private static boolean announced;

    /** 左下角聊天栏一行灰字（只给自己看）。 */
    private static void say(net.minecraft.network.chat.Component text) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.player != null) {
            mc.gui.getChat().addMessage(text.copy().withStyle(net.minecraft.ChatFormatting.GRAY));
        }
    }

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
            boolean builtin = !origin.equals("server");
            String rel = id.substring(id.indexOf(':') + 1);
            String path = rel.contains("/") ? rel.substring(0, rel.lastIndexOf('/')) : "";   // 去掉最后的类名
            String group = builtin ? origin : path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : "";
            out.add(new Info(id, builtin, group, !OFF.contains(id)));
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

    /** 清掉客户端脚本登记的东西，按顺序 init 开着的脚本。 */
    private static void initAll(List<Entry> list) {
        com.gaodynasty.gdynworld.api.script.client.ClientInputs.clear();
        com.gaodynasty.gdynworld.api.script.client.ClientKeys.clear();
        com.gaodynasty.gdynworld.api.script.client.ClientAnimations.clear();
        com.gaodynasty.gdynworld.api.script.client.ClientUi.clear();
        com.gaodynasty.gdynworld.api.script.client.ClientChoices.clearRenderers();
        com.gaodynasty.gdynworld.api.script.client.NpcBadges.clear();
        com.gaodynasty.gdynworld.api.script.client.ClientEvents.clear();
        com.gaodynasty.gdynworld.api.script.client.ClientEnv.clearAll();
        for (Entry e : list) {
            boolean on = !OFF.contains(e.loaded.id());
            e.world = e.hud = e.tick = on;
            e.stages = on && e.overridesStages;
            if (!on) {
                continue;
            }
            try {
                e.loaded.script().init();
            } catch (Throwable t) {
                LOGGER.error("Client script {} failed in init", e.loaded.id(), t);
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

    private static java.util.Map<String, String> remoteScripts = java.util.Map.of();
    private static java.util.Map<String, String> receivingScripts;
    private static int receivingBytes;

    public static void receiveSnapshot(com.gaodynasty.gdynworld.internal.script.ClientScriptSync.Snapshot packet) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        boolean local = mc.hasSingleplayerServer();
        var server = mc.getCurrentServer();
        String trusted = System.getProperty("lordera.trustedClientScriptServer", "");
        if (!local && (trusted.isEmpty() || server == null || !trusted.equalsIgnoreCase(server.ip))) {
            return;
        }
        if (packet.path().isEmpty() && packet.text().equals("begin")) {
            receivingScripts = new java.util.LinkedHashMap<>();
            receivingBytes = 0;
        } else if (receivingScripts != null && packet.path().isEmpty() && packet.text().equals("end")) {
            var next = local ? java.util.Map.<String, String>of() : java.util.Map.copyOf(receivingScripts);
            receivingScripts = null;
            if (local || !next.equals(remoteScripts)) reloadFrom(next, local);
        } else if (!local && receivingScripts != null) {
            receivingBytes += packet.text().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            if (!packet.path().endsWith(".java") || packet.path().contains("..") || packet.path().startsWith("/")
                    || packet.path().contains("\\") || packet.path().contains(":")
                    || receivingBytes > com.gaodynasty.gdynworld.internal.script.ClientScriptSync.MAX_TOTAL
                    || receivingScripts.size() >= com.gaodynasty.gdynworld.internal.script.ClientScriptSync.MAX_FILES) {
                receivingScripts = null;
                return;
            }
            receivingScripts.put(packet.path(), packet.text());
        }
    }

    private static void reloadFrom(java.util.Map<String, String> sources, boolean skipIfUnchanged) {
        remoteScripts = sources;
        if (skipIfUnchanged && scripts != null) {
            // 先在后台增量检查：源码与注入锚点均未变化时保持现有脚本实例不动，零重编零闪烁
            java.util.concurrent.CompletableFuture.supplyAsync(
                    () -> ClientScriptLoader.reloadIfChanged(sources),
                    com.gaodynasty.gdynworld.internal.concurrent.Workers.background())
                    .thenAccept(loaded -> {
                        if (loaded != null) {
                            net.minecraft.client.Minecraft.getInstance().execute(() -> {
                                List<Entry> list = new ArrayList<>();
                                loaded.forEach(l -> list.add(new Entry(l)));
                                ClientScriptParams.bind(list.stream().map(e -> e.loaded).toList());
                                initAll(list);
                                scripts = list;
                                announced = false;
                            });
                        }
                    });
            return;
        }
        if (scripts != null) {
            initAll(List.of());
            scripts = null;
        }
        announced = false;
        pending = java.util.concurrent.CompletableFuture.supplyAsync(() -> ClientScriptLoader.load(sources),
                com.gaodynasty.gdynworld.internal.concurrent.Workers.background());
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        receivingScripts = null;
        if (!remoteScripts.isEmpty()) reloadFrom(java.util.Map.of(), false);
        com.gaodynasty.gdynworld.api.script.client.ClientCamera.reset();
        com.gaodynasty.gdynworld.api.script.client.ClientBones.clear();
        com.gaodynasty.gdynworld.api.script.client.ClientEnv.clearAll();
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
                try {
                    e.loaded.script().renderStage(stage, draw);
                } catch (Throwable t) {
                    LOGGER.error("Client script {} failed in renderStage; turned off", e.loaded.id(), t);
                    e.stages = false;
                }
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
                try {
                    e.loaded.script().renderWorld(draw);
                } catch (Throwable t) {
                    LOGGER.error("Client script {} failed in renderWorld; turned off", e.loaded.id(), t);
                    e.world = false;
                }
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
                try {
                    e.loaded.script().renderHud(event.getGuiGraphics(), partial);
                } catch (Throwable t) {
                    LOGGER.error("Client script {} failed in renderHud; turned off", e.loaded.id(), t);
                    e.hud = false;
                }
            }
        }
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        if (scripts == null && Minecraft.getInstance().level != null) {
            scripts();   // 进了世界：后台编好了就在主线程 init（没编好下一刻再看）
        }
        if (scripts == null || Minecraft.getInstance().level == null) {
            return;
        }
        for (Entry e : scripts) {
            if (e.tick) {
                try {
                    e.loaded.script().tick();
                } catch (Throwable t) {
                    LOGGER.error("Client script {} failed in tick; turned off", e.loaded.id(), t);
                    e.tick = false;
                }
            }
        }
    }
}
