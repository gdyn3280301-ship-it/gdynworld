package com.gaodynasty.gdynworld.internal.testing;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.co.CoTask;
import com.gaodynasty.gdynworld.internal.pack.Packs;
import com.gaodynasty.gdynworld.internal.profile.Report;
import com.gaodynasty.gdynworld.internal.profile.Sampler;
import com.gaodynasty.gdynworld.internal.profile.Traffic;
import com.gaodynasty.gdynworld.internal.script.ScriptImports;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;
import com.gaodynasty.gdynworld.internal.script.TestScripts;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configurator;
import org.apache.logging.log4j.core.config.Property;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 常开的测试服：等 {@code requests/} 里的请求文件，重载脚本，一条条跑测试，把结果写到 {@code results/<编号>/}。
 * 无画面的跑在原版测试服里（它不限速，刻跑多快算多快），靠一条永远不结束的 GameTest 撑着不退出；带画面的跑在测试客户端的单人世界里。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class TestHost {
    private static final org.slf4j.Logger LOGGER = LogUtils.getLogger();
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final long IDLE_EXIT_MS = 20 * 60_000, LOAD_LIMIT_MS = 60_000;

    private record Request(String id, String filter, boolean changed, int times, boolean view, boolean list, boolean guest, boolean bench, boolean profile) {}

    private record Case(TestScripts.Entry entry, Method method, Test spec, @Nullable Double value, int round, String name) {
        int timeout() {
            return Math.max(1, spec.timeout());
        }
    }

    /** 正在跑的一条。 */
    private static final class Run {
        final Case test;
        final Path dir;
        final long began = System.nanoTime();
        final TestSite site;
        ScriptTest instance;
        CoTask task;
        boolean started;
        String failure;

        Run(Case test, Path dir, MinecraftServer server) {
            this.test = test;
            this.dir = dir;
            site = new TestSite(server.overworld(), dir, test.spec.sizeX(), test.spec.sizeZ());
        }
    }

    private static @Nullable Request request;
    private static final ArrayDeque<Case> QUEUE = new ArrayDeque<>();
    private static @Nullable Run run;
    private static JsonArray results = new JsonArray();
    private static JsonObject report = new JsonObject();
    private static long requestBegan, lastWork = System.currentTimeMillis();
    private static boolean ready;
    /** 上次没过的，{@code --changed} 时一起带上。 */
    private static final Set<String> FAILED = new HashSet<>();
    /** 测试客户端登记：关掉整个客户端。 */
    public static volatile @Nullable Runnable quit;

    private TestHost() {}

    // ---- 撑着原版测试服不退出 ----

    @net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
    public static final class Hold {
        @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = Integer.MAX_VALUE)
        public static void lordera_test_host(GameTestHelper helper) {}
    }

    @EventBusSubscriber(modid = GdynWorld.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
    static final class Register {
        @SubscribeEvent
        static void register(RegisterGameTestsEvent event) {
            if (TestMode.ON) event.register(Hold.class);
        }
    }

    @SubscribeEvent
    static void onStarted(ServerStartedEvent event) {
        if (!TestMode.ON) return;
        Configurator.setLevel("net.minecraft.gametest.framework.GameTestServer", Level.WARN);   // 每 20 刻一行进度条
        ((Logger) LogManager.getRootLogger()).addAppender(LogTap.open());
        MinecraftServer server = event.getServer();
        GameRules rules = server.getGameRules();
        for (var key : List.of(GameRules.RULE_DOMOBSPAWNING, GameRules.RULE_WEATHER_CYCLE, GameRules.RULE_DAYLIGHT, GameRules.RULE_DOFIRETICK, GameRules.RULE_ANNOUNCE_ADVANCEMENTS))
            rules.getRule(key).set(false, server);
        rules.getRule(GameRules.RULE_DO_IMMEDIATE_RESPAWN).set(true, server);   // 真玩家死了停在死亡画面，后面的测试就都等不到地面
        server.overworld().setDayTime(5000);
        server.overworld().setWeatherParameters(1_000_000, 0, false, false);
    }

    // ---- 每刻 ----

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (!TestMode.ON) return;
        MinecraftServer server = event.getServer();
        Guests.pace(server);
        try {
            if ((run != null || request != null) && server.getTickCount() % 40 == 0 && stopAsked()) {
                stop(server);
                return;
            }
            if (run != null) {
                advance(server);
                // 测试服不限速，一刻不到一毫秒：不等的话，后台寻路这些要几毫秒的活会晚回来几十刻，机器越忙越晚
                if (Shots.camera == null && !request.guest && !request.bench) com.gaodynasty.gdynworld.internal.concurrent.Workers.settle(100);
            }
            else if (request != null) next(server);
            else idle(server);
        } catch (IOException e) {
            LOGGER.error("Test host failed", e);
            stop(server);
        }
    }

    /** 跑到一半有人让停。 */
    private static boolean stopAsked() throws IOException {
        try (var list = Files.newDirectoryStream(Files.createDirectories(TestMode.DIR.resolve("requests")), "*.json")) {
            for (Path p : list) if (JsonParser.parseString(Files.readString(p)).getAsJsonObject().has("stop")) {
                Files.delete(p);
                return true;
            }
        }
        return false;
    }

    private static void idle(MinecraftServer server) throws IOException {
        if (!ready) {
            if (ScriptRuntime.types().isEmpty()) return;   // 第一次编译还没好
            ready = true;
            lastWork = System.currentTimeMillis();
            write(TestMode.DIR.resolve("ready.json"), "{\"pid\":" + ProcessHandle.current().pid() + ",\"view\":" + (Shots.camera != null) + "}");
        }
        Path file = null;
        Path inbox = Files.createDirectories(TestMode.DIR.resolve("requests"));
        try (var list = Files.newDirectoryStream(inbox, "*.json")) {
            for (Path p : list) if (file == null || p.compareTo(file) < 0) file = p;
        }
        if (file == null) {
            if (System.currentTimeMillis() - lastWork > IDLE_EXIT_MS) stop(server);
            else if (quit == null) try {
                Thread.sleep(25);   // 原版测试服不限速，闲着别空转
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return;
        }
        JsonObject o = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        Files.delete(file);
        if (o.has("stop")) {
            stop(server);
            return;
        }
        if (o.has("check")) {
            check(file.getFileName().toString().replace(".json", ""), JSON.fromJson(o.get("check"), String[].class));
            return;
        }
        String id = file.getFileName().toString().replace(".json", "");
        request = new Request(id, text(o, "filter"), flag(o, "changed"), o.has("times") ? o.get("times").getAsInt() : 0, flag(o, "view"), flag(o, "list"), flag(o, "guest"), flag(o, "bench"), flag(o, "profile"));
        Guests.want(server, request.guest);
        requestBegan = System.nanoTime();
        results = new JsonArray();
        report = new JsonObject();
        reloading = true;
        Packs.refresh();
        ScriptImports.prepare(server, List.of(), () -> {
            ScriptRuntime.reload(server);
            reloading = false;
            collect();
        });
    }

    private static boolean reloading;

    /** 只查这几个文件能不能加载，不重载。 */
    private static void check(String id, String[] files) {
        lastWork = System.currentTimeMillis();
        com.gaodynasty.gdynworld.internal.concurrent.Workers.background().execute(() -> {
            JsonObject o;
            try {
                o = com.gaodynasty.gdynworld.internal.script.ScriptCheck.run(List.of(files));
            } catch (RuntimeException e) {
                o = new JsonObject();
                o.addProperty("ok", false);
                o.addProperty("error", e.toString());
            }
            try {
                write(Files.createDirectories(TestMode.DIR.resolve("results").resolve(id)).resolve("result.json"), JSON.toJson(o));
            } catch (IOException e) {
                LOGGER.error("Could not write the check result", e);
            }
        });
    }

    private static void collect() {
        var errors = new JsonArray();
        ScriptRuntime.errors().forEach((path, list) -> list.forEach(e -> errors.add(path.toString().replace('\\', '/') + ": " + e)));
        report.add("compile", errors);
        QUEUE.clear();
        var names = new JsonArray();
        List<Case> cases = new ArrayList<>();
        for (TestScripts.Entry e : TestScripts.all()) {
            Method[] methods;
            try {
                methods = e.type().getMethods();
            } catch (RuntimeException | LinkageError x) {
                // 方法签名里有客户端的类，专服上连列方法都不行：这一份只能带 --view 跑，别拖垮别的
                LOGGER.warn("Skipped tests in {}: {}", e.id(), x.toString());
                if (request.view) errors.add(e.id() + ": " + x);
                continue;
            }
            Arrays.sort(methods, Comparator.comparing(Method::getName));
            for (Method m : methods) {
                Test t = m.getAnnotation(Test.class);
                if (t == null) continue;
                String base = e.id().replace(":tests/", "/") + "." + m.getName();
                double[] values = t.values();
                int times = request.times > 0 ? request.times : Math.max(1, t.times());
                for (int v = 0; v < Math.max(1, values.length); v++) for (int i = 0; i < times; i++) {
                    Double value = values.length == 0 ? null : values[v];
                    String name = base + (value == null ? "" : "[" + (value == Math.rint(value) ? Long.toString(value.longValue()) : value.toString()) + "]") + (times > 1 ? "#" + (i + 1) : "");
                    var c = new Case(e, m, t, value, i, name);
                    if (matches(c, base)) cases.add(c);
                }
            }
        }
        TestScripts.touched();
        for (Case c : cases) names.add(c.name);
        if (request.list) report.add("names", names);
        else QUEUE.addAll(cases);
    }

    private static boolean matches(Case c, String base) {
        if (c.spec.guests() > 0 != request.guest) return false;
        if (request.changed && !TestScripts.affected(c.entry) && !FAILED.contains(base)) return false;
        if (request.filter.isEmpty()) return true;
        String n = c.name.toLowerCase(Locale.ROOT);
        for (String f : request.filter.toLowerCase(Locale.ROOT).split(",")) if (n.contains(f.strip())) return true;
        return false;
    }

    private static void next(MinecraftServer server) throws IOException {
        if (reloading || request.guest && !request.list && !Guests.here()) return;
        Case c = QUEUE.poll();
        if (c == null) {
            finish();
            return;
        }
        Shots.wanted = request.view;
        Shots.benching = request.bench;
        Path dir = TestMode.DIR.resolve("results").resolve(request.id).resolve(c.name.replaceAll("[^\\p{L}\\p{N}._\\[\\]#-]", "_"));
        Files.createDirectories(dir);
        run = new Run(c, dir, server);
    }

    private static void advance(MinecraftServer server) throws IOException {
        Run r = run;
        if (!r.started) {
            if (!r.site.ready() || !r.site.seen() || request.guest && !Guests.at(r.site)) {
                if (System.nanoTime() - r.began > LOAD_LIMIT_MS * 1_000_000L) {
                    r.failure = "The test ground never finished loading";
                    end(r);
                }
                return;
            }
            // 物理和脚本里有「每 N 刻一次」的事，都从同一个节拍开始，结果才对得上。不限速时这点刻数不花什么时间
            if (Shots.camera == null && !request.guest && server.overworld().getGameTime() % 200 != 0) return;
            r.started = true;
            LogTap.begin();
            if (request.profile) {
                Sampler.start(60);
                Traffic.start();
            }
            try {
                r.site.prepare();
                r.instance = r.test.entry.type().getDeclaredConstructor().newInstance();
                r.task = CoTask.launchTest(r.instance, server.overworld(), () -> invoke(r));
            } catch (Throwable t) {
                Throwable why = t instanceof Wrapped || t instanceof InvocationTargetException ? t.getCause() : t;
                fail(r, why);
            }
        } else {
            try {
                r.site.tick();
            } catch (Throwable t) {
                fail(r, t);
            }
        }
        if (r.failure == null && r.task != null && r.task.failure() != null) {
            var bad = r.site.checks().stream().filter(c -> !c.ok()).findFirst();
            r.failure = bad.map(c -> c.name() + " = " + c.value() + ", expected " + c.wanted()).orElseGet(() -> firstError("The test threw: " + r.task.failure()));
        }
        if (r.failure == null && r.task != null && !r.task.done()) {
            if (r.site.ticks() < r.test.timeout()) return;
            r.failure = "Still waiting (" + r.task.waiting() + ") after " + r.site.ticks() + " ticks";
        }
        end(r);
    }

    private static final class Wrapped extends RuntimeException {
        Wrapped(Throwable cause) {
            super(cause);
        }
    }

    private static void invoke(Run r) {
        try {
            if (r.test.value != null) r.test.method.invoke(r.instance, r.site, r.test.value);
            else r.test.method.invoke(r.instance, r.site);
        } catch (InvocationTargetException e) {
            throw new Wrapped(e.getCause());
        } catch (ReflectiveOperationException | IllegalArgumentException e) {
            throw new Wrapped(new IllegalStateException("A @Test method must be public void name(TestSite)"
                    + (r.test.value != null ? " or name(TestSite, double) when it has values" : ""), e));
        }
    }

    private static void fail(Run r, Throwable t) {
        if (!(t instanceof com.gaodynasty.gdynworld.api.script.CoFailed)) LOGGER.error("Test {} failed", r.test.name, t);
        r.failure = t instanceof com.gaodynasty.gdynworld.api.script.CoFailed ? t.getMessage() : t.toString();
    }

    private static String firstError(String or) {
        var errors = LogTap.errors();
        return errors.isEmpty() ? or : errors.getFirst();
    }

    private static void end(Run r) throws IOException {
        run = null;
        TickBench.close();
        Report profile = Report.stop();
        if (profile != null) profile.write(r.dir);
        try {
            if (r.task != null) r.task.cancel();
            if (r.instance != null) r.instance.engineCloseOwned();
            if (request.guest) Guests.reset();
            r.site.close();
        } catch (Throwable t) {
            LOGGER.error("Cleaning up after {} failed", r.test.name, t);
        }
        List<String> errors = LogTap.errors();
        if (r.failure == null && !errors.isEmpty() && !r.test.spec.allowErrors()) r.failure = "Logged an error: " + errors.getFirst();
        var o = new JsonObject();
        o.addProperty("name", r.test.name);
        o.addProperty("ok", r.failure == null);
        o.addProperty("ticks", r.site.ticks());
        o.addProperty("ms", (System.nanoTime() - r.began) / 1_000_000);
        if (r.failure != null) o.addProperty("reason", r.failure);
        o.add("checks", JSON.toJsonTree(r.site.checks()));
        o.add("notes", JSON.toJsonTree(r.site.notes()));
        if (r.failure != null) o.add("peaks", JSON.toJsonTree(r.site.trace().peakLines()));
        o.add("errors", JSON.toJsonTree(errors));
        if (r.site.benches().size() > 0) o.add("bench", r.site.benches());
        if (profile != null) o.add("profile", profile.summary());
        o.add("shots", JSON.toJsonTree(r.site.shots()));
        o.addProperty("dir", r.dir.toString().replace('\\', '/'));
        Files.writeString(r.dir.resolve("result.json"), JSON.toJson(o));
        if (!r.site.trace().isEmpty()) Files.writeString(r.dir.resolve("trace.csv"), r.site.trace().csv());
        Files.writeString(r.dir.resolve("log.txt"), String.join("\n", LogTap.end()));
        results.add(o);
        String base = r.test.name.replaceAll("[\\[#].*", "");
        if (r.failure != null) FAILED.add(base);
        else if (r.test.round == 0) FAILED.remove(base);
    }

    private static void finish() throws IOException {
        report.add("tests", results);
        report.addProperty("ms", (System.nanoTime() - requestBegan) / 1_000_000);
        Path dir = Files.createDirectories(TestMode.DIR.resolve("results").resolve(request.id));
        write(dir.resolve("result.json"), JSON.toJson(report));
        request = null;
        lastWork = System.currentTimeMillis();
    }

    private static void stop(MinecraftServer server) {
        Guests.close();
        Runnable q = quit;
        if (q != null) q.run();
        else server.halt(false);
    }

    private static String text(JsonObject o, String key) {
        return o.has(key) ? o.get(key).getAsString() : "";
    }

    private static boolean flag(JsonObject o, String key) {
        return o.has(key) && o.get(key).getAsBoolean();
    }

    /** 先写临时文件再改名：另一头看到文件时一定是写完的。 */
    private static void write(Path file, String text) throws IOException {
        Path part = file.resolveSibling(file.getFileName() + ".part");
        Files.createDirectories(file.getParent());
        Files.writeString(part, text);
        Files.move(part, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    /** 抄下一条测试期间的日志。 */
    private static final class LogTap extends AbstractAppender {
        private static final List<String> LINES = Collections.synchronizedList(new ArrayList<>());
        private static final List<String> ERRORS = Collections.synchronizedList(new ArrayList<>());
        private static volatile boolean on;

        private LogTap() {
            super("LorderaTests", null, null, true, Property.EMPTY_ARRAY);
        }

        static LogTap open() {
            var tap = new LogTap();
            tap.start();
            return tap;
        }

        static void begin() {
            LINES.clear();
            ERRORS.clear();
            on = true;
        }

        static List<String> errors() {
            synchronized (ERRORS) {
                return List.copyOf(ERRORS);
            }
        }

        static List<String> end() {
            on = false;
            synchronized (LINES) {
                return List.copyOf(LINES);
            }
        }

        @Override public void append(LogEvent e) {
            if (!on || LINES.size() > 5000) return;
            String text = e.getMessage().getFormattedMessage();
            Throwable t = e.getThrown();
            LINES.add("[" + e.getLevel() + "] " + e.getLoggerName().replaceAll(".*\\.", "") + ": " + text);
            if (t != null) {
                var trace = new java.io.StringWriter();
                t.printStackTrace(new java.io.PrintWriter(trace));
                LINES.add(trace.toString());
            }
            if (e.getLevel().isMoreSpecificThan(Level.ERROR) && e.getLoggerName().startsWith("com.gaodynasty")) ERRORS.add(t == null ? text : text + ": " + t + where(t));
        }

        /** 栈里第一行脚本代码。 */
        private static String where(Throwable t) {
            for (var s : t.getStackTrace()) if (!s.getClassName().startsWith("com.gaodynasty") && !s.getClassName().startsWith("java") && !s.getClassName().startsWith("jdk") && !s.getClassName().startsWith("net."))
                return " at " + s.getFileName() + ":" + s.getLineNumber();
            return "";
        }
    }
}
