package com.gaodynasty.lordera.creation.mcp;

import com.gaodynasty.gdynworld.api.test.Inspect;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.gaodynasty.gdynworld.internal.profile.Report;
import com.gaodynasty.gdynworld.internal.profile.Sampler;
import com.gaodynasty.lordera.creation.CreationExpansion;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

/** 调试工具：截图、查看、逐刻记录、跑脚本测试，和玩家自己按的「标记问题」。只对本机单人存档。 */
@EventBusSubscriber(modid = CreationExpansion.MOD_ID, value = Dist.CLIENT)
final class McpDebug {
    record Picture(byte[] png, String text) {}

    private record Tracing(Inspect.Recording recording, CompletableFuture<String> done) {}

    private static final int WIDEST = 1280, MARKS = 50;
    private static final Inspect.Recent RECENT = new Inspect.Recent();
    /** 只在服务端线程碰。 */
    private static final List<Tracing> TRACES = new ArrayList<>();
    private static final KeyMapping MARK = new KeyMapping("key.lordera_creation.mark", GLFW.GLFW_KEY_F8, "key.categories.lordera_creation");
    private static final Map<String, TestRun> RUNS = new ConcurrentHashMap<>();
    private static final Pattern FILTER = Pattern.compile("[\\w./,:#\\[\\]-]{0,200}");

    private McpDebug() {}

    // ---- 截图 ----

    static Picture screenshot(boolean mark) throws Exception {
        if (mark) {
            Path dir = lastMark();
            if (dir == null) throw new McpTools.Failure("no_mark");
            return new Picture(Files.readAllBytes(dir.resolve("shot.png")), Files.readString(dir.resolve("inspect.txt"))
                    + "trace: " + Minecraft.getInstance().gameDirectory.toPath().toRealPath().relativize(dir.resolve("trace.csv").toRealPath()).toString().replace('\\', '/') + "\n"
                    + (Files.exists(dir.resolve("profile.json")) ? "profile (last 30 s): " + Files.readString(dir.resolve("profile.json")) + "\n" : ""));
        }
        var done = new CompletableFuture<byte[]>().orTimeout(20, TimeUnit.SECONDS);
        Minecraft.getInstance().execute(() -> {
            try {
                local();
                done.complete(grab());
            } catch (Throwable t) { done.completeExceptionally(t); }
        });
        return new Picture(done.get(), null);
    }

    /** 当前画面，缩到 1280 宽以内。只在渲染线程。 */
    private static byte[] grab() throws java.io.IOException {
        try (var full = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            int w = Math.min(WIDEST, full.getWidth()), h = Math.max(1, full.getHeight() * w / full.getWidth());
            if (w == full.getWidth()) return full.asByteArray();
            try (var small = new NativeImage(w, h, false)) {
                full.resizeSubRectTo(0, 0, full.getWidth(), full.getHeight(), small);
                return small.asByteArray();
            }
        }
    }

    private static void local() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) throw new McpTools.Failure("world");
        if (mc.getSingleplayerServer() == null) throw new McpTools.Failure("local_only");
    }

    // ---- 查看和记录 ----

    private interface Job { void run(ServerPlayer player, CompletableFuture<String> done) throws Exception; }

    private static String onServer(Job job) throws Exception {
        var done = new CompletableFuture<String>().orTimeout(30, TimeUnit.SECONDS);
        var mc = Minecraft.getInstance();
        mc.execute(() -> {
            try {
                local();
                var server = mc.getSingleplayerServer();
                var id = mc.player.getUUID();
                server.execute(() -> {
                    try {
                        ServerPlayer p = server.getPlayerList().getPlayer(id);
                        if (p == null) throw new McpTools.Failure("world");
                        job.run(p, done);
                    } catch (Throwable t) { done.completeExceptionally(t); }
                });
            } catch (Throwable t) { done.completeExceptionally(t); }
        });
        return done.get();
    }

    static String diagnostics(String tool,JsonObject args) throws Exception {
        String side=McpFiles.optionalString(args,"side","server");
        int limit=McpFiles.number(args,"limit",100,1,500);
        String query=switch(tool) {
            case "lordera_symbols" -> McpFiles.string(args,"query");
            case "lordera_reload_preview" -> McpFiles.string(args,"source");
            default -> "";
        };
        if(query.length()>512) throw new McpTools.Failure("params");
        if(side.equals("server")) return onServer((p,done)->done.complete(snapshot(tool,query,limit,false)));
        if(!side.equals("client")) throw new McpTools.Failure("params");
        var done=new CompletableFuture<String>();
        Minecraft.getInstance().execute(()->{
            try { local(); done.complete(snapshot(tool,query,limit,true)); }
            catch(Throwable ex) { done.completeExceptionally(ex); }
        });
        return done.get(30,TimeUnit.SECONDS);
    }

    private static String snapshot(String tool,String query,int limit,boolean client) {
        var out=new JsonObject();
        out.addProperty("side",client?"client":"server");
        var json=McpConfig.JSON;
        switch(tool) {
            case "lordera_symbols" -> out.add("symbols",json.toJsonTree(client
                    ? com.gaodynasty.gdynworld.internal.client.script.ClientScripts.symbols(query,limit)
                    : com.gaodynasty.gdynworld.internal.script.ScriptDiagnostics.symbols(query,limit)));
            case "lordera_reload_preview" -> {
                var affected=client ? com.gaodynasty.gdynworld.internal.client.script.ClientScripts.preview(query)
                        : com.gaodynasty.gdynworld.internal.script.ScriptDiagnostics.preview(query);
                out.addProperty("source",query);
                out.addProperty("loaded",affected.contains(query));
                out.addProperty("total",affected.size());
                out.add("affected",json.toJsonTree(affected.stream().limit(limit).toList()));
            }
            default -> {
                var tasks=client ? com.gaodynasty.gdynworld.api.script.client.ClientCoroutines.active()
                        : com.gaodynasty.gdynworld.api.script.Coroutines.active();
                var listeners=com.gaodynasty.gdynworld.internal.co.Signals.listeners(client);
                out.add("profile",json.toJsonTree(com.gaodynasty.gdynworld.internal.script.CallbackProfiler.rows(false)
                        .stream().limit(limit).toList()));
                out.add("reuse",json.toJsonTree(com.gaodynasty.gdynworld.api.script.ScriptProfile.reuse().stream().limit(limit).toList()));
                out.add("faults",json.toJsonTree(com.gaodynasty.gdynworld.api.script.ScriptFaults.snapshot().stream().limit(limit).toList()));
                var pools=new java.util.TreeMap<String,Integer>();
                for(var pool:com.gaodynasty.gdynworld.internal.slot.SlotPool.all()) pools.put(pool.key,pool.size());
                out.add("slotCapacities",json.toJsonTree(pools));
                out.addProperty("java",Runtime.version().feature());
                out.add("retiredScriptLoaders",json.toJsonTree(com.gaodynasty.gdynworld.internal.profile.Leaks.Loaders.retired()));
                out.addProperty("processLiveScriptLoaders",com.gaodynasty.gdynworld.internal.profile.Leaks.Loaders.alive());
                out.addProperty("taskCount",tasks.size());
                out.addProperty("listenerCount",listeners.stream().mapToInt(v->v.count()).sum());
                out.add("tasks",json.toJsonTree(tasks.stream().limit(limit).toList()));
                out.add("listeners",json.toJsonTree(listeners.stream().limit(limit).toList()));
                if(client) {
                    out.add("bodyTimeline",json.toJsonTree(com.gaodynasty.gdynworld.internal.client.physics.ClientBodies.timeline()));
                    out.add("render",json.toJsonTree(com.gaodynasty.gdynworld.api.render.RenderMetrics.current()));
                    out.add("gpuAllocations",json.toJsonTree(com.gaodynasty.gdynworld.internal.client.fx.GpuRes.allocations()
                            .stream().limit(limit).toList()));
                    out.addProperty("gpuBytes",com.gaodynasty.gdynworld.api.render.GpuResources.bytes());
                    out.add("renderBindings",json.toJsonTree(com.gaodynasty.gdynworld.api.render.RenderHooks.bindingCounts()));
                }
            }
        }
        return out.toString();
    }

    static String inspect(String id) throws Exception {
        return onServer((p, done) -> done.complete(Inspect.describe(p, target(p, id))));
    }

    static String trace(String id, int ticks) throws Exception {
        if (ticks < 1 || ticks > 200) throw new McpTools.Failure("params");
        return onServer((p, done) -> {
            if (p.server.isPaused()) throw new McpTools.Failure("paused");
            var r = Inspect.record(target(p, id), ticks);
            if (r == null) throw new McpTools.Failure("no_target");
            TRACES.add(new Tracing(r, done));
        });
    }

    private static @Nullable Object target(ServerPlayer p, String id) {
        Object o = Inspect.find(p, id);
        if (o == null && !id.isBlank()) throw new McpTools.Failure("no_target");
        return o;
    }

    @SubscribeEvent
    static void serverTick(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (!server.isSingleplayer()) return;
        var owner = server.getSingleplayerProfile();
        ServerPlayer p = owner == null ? null : server.getPlayerList().getPlayer(owner.getId());
        if (p == null) RECENT.clear();
        else RECENT.tick(p);
        TRACES.removeIf(t -> {
            if (t.done.isDone()) return true;
            if (!t.recording.tick()) return false;
            t.done.complete(t.recording.csv());
            return true;
        });
    }

    // ---- 标记问题 ----

    @EventBusSubscriber(modid = CreationExpansion.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    static final class Keys {
        @SubscribeEvent
        static void keys(RegisterKeyMappingsEvent event) { event.register(MARK); }
    }

    @SubscribeEvent
    static void clientTick(ClientTickEvent.Post event) {
        while (MARK.consumeClick()) mark();
    }

    private static Path marks() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("gdynworld/marks");
    }

    private static void mark() {
        var mc = Minecraft.getInstance();
        try {
            local();
            byte[] png = grab();
            var id = mc.player.getUUID();
            var server = mc.getSingleplayerServer();
            Path dir = marks().resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")));
            server.execute(() -> {
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p == null) return;
                Component said;
                try {
                    String text = Inspect.describe(p, Inspect.aimed(p)), csv = RECENT.csv();
                    Files.createDirectories(dir);
                    Files.write(dir.resolve("shot.png"), png);
                    Files.writeString(dir.resolve("trace.csv"), csv);
                    Files.writeString(dir.resolve("inspect.txt"), text);
                    trim();
                    // 「卡顿记录」开着：把刚才那几十秒的采样也存下
                    if (Sampler.running()) Workers.background().execute(() -> {
                        try {
                            var report = Report.recent(30);
                            if (report != null) report.write(dir);
                        } catch (java.io.IOException | RuntimeException e) {
                            com.mojang.logging.LogUtils.getLogger().warn("Could not save the profile of a mark", e);
                        }
                    });
                    said = Component.translatable("message.lordera_creation.mark.saved", dir.getFileName().toString()).withStyle(ChatFormatting.GRAY);
                } catch (Exception e) {
                    said = Component.translatable("message.lordera_creation.mark.failed", e.toString()).withStyle(ChatFormatting.RED);
                }
                p.sendSystemMessage(said);
            });
        } catch (McpTools.Failure f) {
            if (mc.player != null) mc.player.displayClientMessage(Component.translatable(McpText.PREFIX + "error." + f.key), true);
        } catch (Exception e) {
            mc.player.displayClientMessage(Component.translatable("message.lordera_creation.mark.failed", e.toString()), false);
        }
    }

    private static List<Path> allMarks() throws java.io.IOException {
        if (!Files.isDirectory(marks())) return List.of();
        try (var list = Files.list(marks())) {
            return list.filter(d -> d.getFileName().toString().matches("\\d{8}-\\d{6}-\\d{3}")).sorted().toList();
        }
    }

    private static @Nullable Path lastMark() throws java.io.IOException {
        var all = allMarks();
        for (int i = all.size() - 1; i >= 0; i--) if (Files.exists(all.get(i).resolve("inspect.txt"))) return all.get(i);   // 最后写的文件，有它才算完整
        return null;
    }

    /** 只留最近的，只删自己写的。 */
    private static void trim() throws java.io.IOException {
        var all = allMarks();
        for (Path d : all.subList(0, Math.max(0, all.size() - MARKS))) {
            for (String f : List.of("inspect.txt", "shot.png", "trace.csv", "profile.json", "flame.html")) Files.deleteIfExists(d.resolve(f));
            try { Files.delete(d); } catch (java.nio.file.DirectoryNotEmptyException kept) { /* 玩家自己放了东西 */ }
        }
    }

    // ---- 跑脚本测试（test/run.py，只有开发环境有） ----

    private static final class TestRun {
        final Process process;
        final StringBuffer out = new StringBuffer();
        final Thread reader;

        TestRun(Process process) {
            this.process = process;
            reader = Thread.ofPlatform().daemon().name("Lordera test output").start(() -> {
                try (var in = process.inputReader(java.nio.charset.StandardCharsets.UTF_8)) {
                    for (String s; (s = in.readLine()) != null; ) if (out.length() < 200_000) out.append(s).append('\n');
                } catch (java.io.IOException ignored) { }
            });
        }
    }

    static String test(JsonObject a) throws Exception {
        String job = McpFiles.present(a, "job") ? McpFiles.string(a, "job") : "";
        if (job.isEmpty()) {
            Path root = root();
            String filter = McpFiles.present(a, "filter") ? McpFiles.string(a, "filter") : "";
            int times = McpFiles.present(a, "times") ? a.get("times").getAsInt() : 0;
            if (!FILTER.matcher(filter).matches() || filter.startsWith("-") || times < 0 || times > 50) throw new McpTools.Failure("params");
            RUNS.values().removeIf(r -> !r.process.isAlive() && r.out.isEmpty());
            if (RUNS.values().stream().filter(r -> r.process.isAlive()).count() >= 2) throw new McpTools.Failure("busy");
            if (RUNS.size() > 16) RUNS.values().removeIf(r -> !r.process.isAlive());
            var command = new ArrayList<>(List.of("python", root.resolve("test/run.py").toString()));
            if (!filter.isEmpty()) command.add(filter);
            if (McpFiles.optionalBoolean(a, "changed", false)) command.add("--changed");
            if (McpFiles.optionalBoolean(a, "view", false)) command.add("--view");
            if (McpFiles.optionalBoolean(a, "verbose", false)) command.add("-v");
            if (times > 0) { command.add("--times"); command.add(Integer.toString(times)); }
            job = UUID.randomUUID().toString();
            RUNS.put(job, new TestRun(new ProcessBuilder(command).directory(root.toFile()).redirectErrorStream(true).start()));
        }
        TestRun r = RUNS.get(job);
        if (r == null) throw new McpTools.Failure("unknown_job");
        var result = new JsonObject();
        boolean done = r.process.waitFor(45, TimeUnit.SECONDS);
        if (done) {
            r.reader.join(2000);
            RUNS.remove(job);
            result.addProperty("ok", r.process.exitValue() == 0);
        } else result.addProperty("job", job);
        result.addProperty("done", done);
        result.addProperty("output", r.out.toString());
        return result.toString();
    }

    private static Path root() {
        String root = System.getProperty("lordera.testRoot", "");
        if (root.isEmpty() || !Files.isRegularFile(Path.of(root, "test", "run.py"))) throw new McpTools.Failure("no_tests");
        return Path.of(root);
    }
}
