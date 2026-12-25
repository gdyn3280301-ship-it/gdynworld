package com.gaodynasty.gdynworld.internal.profile;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 把 {@link Sampler} 记的东西整理成一份报告：火焰图、最费时的方法和脚本、卡住的那几下。 */
public final class Report {
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    /** 超过这么久算卡了一下（毫秒）。 */
    private static final double SLOW_FRAME = 33, SLOW_TICK = 50;
    private static final String OURS = "com.gaodynasty.gdynworld.";
    /** 这些是在等，不是在算。 */
    private static final Set<String> WAITING = Set.of("net.minecraft.server.MinecraftServer.waitUntilNextTick", "com.mojang.blaze3d.systems.RenderSystem.limitDisplayFPS",
            "net.minecraft.client.Minecraft.managedBlock");

    private static final class Node {
        final String name;
        int count;
        final Map<String, Node> kids = new HashMap<>();

        Node(String name) {
            this.name = name;
        }

        JsonObject json(int least) {
            var o = new JsonObject();
            o.addProperty("n", name);
            o.addProperty("c", count);
            var k = new JsonArray();
            kids.values().stream().filter(x -> x.count >= least).sorted(Comparator.comparingInt((Node x) -> x.count).reversed()).forEach(x -> k.add(x.json(least)));
            if (!k.isEmpty()) o.add("k", k);
            return o;
        }
    }

    /** 数一数各个名字，一个样本里同名的只算一次。 */
    private static final class Tally {
        final Map<String, Integer> counts = new HashMap<>();

        void add(String name) {
            counts.merge(name, 1, Integer::sum);
        }

        JsonArray top(int n, int total) {
            var out = new JsonArray();
            counts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey())).limit(n).forEach(e -> {
                var o = new JsonObject();
                o.addProperty("name", e.getKey());
                o.addProperty("percent", round(100.0 * e.getValue() / Math.max(1, total)));
                out.add(o);
            });
            return out;
        }
    }

    /** 完整的，{@code trees} 里是火焰图。 */
    public final JsonObject full;

    private Report(JsonObject full) {
        this.full = full;
    }

    /** 停下来出报告；没在记返回 null。 */
    public static @Nullable Report stop() {
        var d = Sampler.stop();
        if (d == null) return null;
        Report r = of(d, Integer.MAX_VALUE);
        if (Traffic.running()) {
            Traffic.stop();
            r.traffic(Traffic.snapshot());
        }
        return r;
    }

    /** 不停，只看最近这么多秒。 */
    public static @Nullable Report recent(int seconds) {
        var d = Sampler.data();
        return d == null ? null : of(d, seconds);
    }

    private static Report of(Sampler.Data d, int seconds) {
        synchronized (d) {
            return build(d, seconds);
        }
    }

    private static Report build(Sampler.Data d, int seconds) {
        int size = Math.min(d.n, d.time.length), first = d.n - size;
        long end = size == 0 ? System.nanoTime() : d.time[(d.n - 1) % d.time.length];
        long start = Math.max(size == 0 ? d.began : d.time[first % d.time.length], seconds > 1000 ? Long.MIN_VALUE : end - seconds * 1_000_000_000L);
        var names = new String[d.frames.size()];
        var script = new String[names.length];
        var part = new String[names.length];
        var waiting = new boolean[names.length];
        for (int i = 0; i < names.length; i++) {
            StackTraceElement e = d.frames.get(i);
            names[i] = name(e);
            script[i] = script(e);
            part[i] = part(e.getClassName());
            waiting[i] = WAITING.contains(e.getClassName() + "." + e.getMethodName());
        }

        var out = new JsonObject();
        out.addProperty("seconds", round((end - start) / 1e9));
        var trees = new JsonObject();
        for (int kind = 0; kind < Sampler.KINDS; kind++) {
            var root = new Node(Sampler.NAMES[kind]);
            Tally self = new Tally(), total = new Tally(), scripts = new Tally(), parts = new Tally();
            int busy = 0, idle = 0;
            for (int j = first; j < d.n; j++) {
                int i = j % d.time.length;
                if (d.kind[i] != kind || d.time[i] < start) continue;
                int[] s = d.stack[i];
                if (idle(s, waiting)) {
                    idle++;
                    continue;
                }
                busy++;
                root.count++;
                Node at = root;
                var seen = new HashSet<String>();
                for (int k = s.length - 1; k >= 0; k--) {
                    at = at.kids.computeIfAbsent(names[s[k]], Node::new);
                    at.count++;
                    if (seen.add(names[s[k]])) total.add(names[s[k]]);
                }
                self.add(names[s[0]]);
                String who = first(s, script), where = first(s, part);
                if (who != null) scripts.add(who);
                if (where != null) parts.add(where);
            }
            if (busy + idle == 0) continue;
            var o = new JsonObject();
            o.addProperty("samples", busy + idle);
            o.addProperty("busyPercent", round(100.0 * busy / (busy + idle)));
            o.add("self", self.top(15, busy));
            // 每个样本都有的那几层（线程入口、主循环）说明不了什么
            int all = busy;
            total.counts.values().removeIf(c -> c > all * 0.95);
            o.add("total", total.top(25, busy));
            o.add("parts", parts.top(12, busy));
            o.add("scripts", scripts.top(15, busy));
            out.add(Sampler.NAMES[kind], o);
            trees.add(Sampler.NAMES[kind], root.json(Math.max(1, busy / 1000)));
        }

        var gcs = List.copyOf(d.gcs).stream().filter(g -> g.end() >= start).toList();
        out.add("frames", times(d.draws, start));
        out.add("ticks", times(d.ticks, start));
        var spikes = new ArrayList<JsonObject>();
        spikes(d, d.draws, Sampler.RENDER, SLOW_FRAME, start, end, names, script, gcs, spikes);
        spikes(d, d.ticks, Sampler.SERVER, SLOW_TICK, start, end, names, script, gcs, spikes);
        out.addProperty("spikeCount", spikes.size());
        var worst = new JsonArray();
        spikes.stream().sorted(Comparator.comparingDouble((JsonObject o) -> -o.get("ms").getAsDouble())).limit(20).forEach(worst::add);
        out.add("spikes", worst);
        var gc = new JsonObject();
        gc.addProperty("count", gcs.size());
        gc.addProperty("totalMs", gcs.stream().mapToLong(Sampler.Gc::ms).sum());
        gc.addProperty("worstMs", gcs.stream().mapToLong(Sampler.Gc::ms).max().orElse(0));
        out.add("gc", gc);
        var bytes = List.copyOf(d.bytes).stream().filter(b -> b.time() >= start && b.server() + b.render() > 0).toList();
        if (bytes.size() > 1) {
            var a = bytes.getFirst();
            var b = bytes.getLast();
            double s = (b.time() - a.time()) / 1e9 * 1048576;
            var o = new JsonObject();
            if (a.server() > 0) o.addProperty("server", round((b.server() - a.server()) / s));
            if (a.render() > 0) o.addProperty("render", round((b.render() - a.render()) / s));
            out.add("allocMBperSecond", o);
        }
        out.add("trees", trees);
        return new Report(out);
    }

    /** 最占流量的包，每秒多少字节。同一种包发给几个人的合在一起。 */
    private void traffic(Traffic.Snapshot s) {
        record Kind(boolean server, boolean out, String type) {}
        var sums = new HashMap<Kind, long[]>();
        for (var row : s.rows()) {
            long[] v = sums.computeIfAbsent(new Kind(row.server(), row.out(), row.type()), k -> new long[2]);
            v[0] += Math.max(0, row.bytes());
            v[1] += row.count();
        }
        double seconds = Math.max(0.001, s.seconds());
        var rows = new JsonArray();
        sums.entrySet().stream().sorted(Comparator.comparingLong((Map.Entry<Kind, long[]> e) -> -e.getValue()[0])).limit(20).forEach(e -> {
            var o = new JsonObject();
            o.addProperty("name", e.getKey().type());
            o.addProperty("side", e.getKey().server() ? "server" : "client");
            o.addProperty("way", e.getKey().out() ? "sent" : "received");
            o.addProperty("bytesPerSecond", Math.round(e.getValue()[0] / seconds));
            o.addProperty("perSecond", round(e.getValue()[1] / seconds));
            rows.add(o);
        });
        if (rows.isEmpty()) return;
        var o = new JsonObject();
        if (s.wireOut() >= 0) {
            o.addProperty("wireSentPerSecond", Math.round(s.wireOut() / seconds));
            o.addProperty("wireReceivedPerSecond", Math.round(s.wireIn() / seconds));
        }
        o.add("packets", rows);
        full.add("traffic", o);
    }

    /** 从里往外第一个有名字的。 */
    private static @Nullable String first(int[] stack, String[] names) {
        for (int f : stack) if (names[f] != null) return names[f];
        return null;
    }

    private static boolean idle(int[] stack, boolean[] waiting) {
        for (int f : stack) if (waiting[f]) return true;
        return false;
    }

    private static void spikes(Sampler.Data d, Sampler.Spans spans, int kind, double slow, long start, long end, String[] names, String[] script, List<Sampler.Gc> gcs, List<JsonObject> out) {
        int size = Math.min(spans.n, spans.from.length);
        for (int j = spans.n - size; j < spans.n; j++) {
            long a = spans.from[j % spans.from.length], b = spans.to[j % spans.from.length];
            double ms = (b - a) / 1e6;
            if (ms < slow || a < start) continue;
            var o = new JsonObject();
            o.addProperty("kind", kind == Sampler.RENDER ? "frame" : "tick");
            o.addProperty("secondsAgo", round((end - b) / 1e9));
            o.addProperty("ms", round(ms));
            o.addProperty("gcMs", gcs.stream().filter(g -> g.end() > a && g.end() - g.ms() * 1_000_000 < b).mapToLong(Sampler.Gc::ms).sum());
            var root = new Node("");
            var scripts = new Tally();
            int from = Math.max(0, d.n - d.time.length);
            for (int i = lower(d, from, a); i < d.n; i++) {
                int at = i % d.time.length;
                if (d.time[at] > b) break;
                if (d.kind[at] != kind) continue;
                root.count++;
                Node n = root;
                int[] s = d.stack[at];
                for (int k = s.length - 1; k >= 0; k--) {
                    n = n.kids.computeIfAbsent(names[s[k]], Node::new);
                    n.count++;
                }
                String who = first(s, script);
                if (who != null) scripts.add(who);
            }
            o.addProperty("samples", root.count);
            // 顺着最多的那一支往里走，走到分散开为止
            var path = new JsonArray();
            for (Node n = root; ; ) {
                Node best = n.kids.values().stream().max(Comparator.comparingInt((Node x) -> x.count)).orElse(null);
                if (best == null || best.count * 3 < root.count) break;
                if (best.count < root.count || path.size() > 0) path.add(best.name + " " + 100 * best.count / root.count + "%");
                n = best;
            }
            while (path.size() > 12) path.remove(0);
            o.add("path", path);
            if (!scripts.counts.isEmpty()) o.add("scripts", scripts.top(3, root.count));
            out.add(o);
        }
    }

    /** 第一个不早于 at 的样本。时间是递增的，二分。 */
    private static int lower(Sampler.Data d, int from, long at) {
        int lo = from, hi = d.n;
        while (lo < hi) {
            int mid = lo + hi >>> 1;
            if (d.time[mid % d.time.length] < at) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    private static JsonObject times(Sampler.Spans spans, long start) {
        int size = Math.min(spans.n, spans.from.length);
        double[] ms = new double[size];
        int n = 0;
        for (int i = 0; i < size; i++) if (spans.from[i] >= start) ms[n++] = (spans.to[i] - spans.from[i]) / 1e6;
        return stats(Arrays.copyOf(ms, n));
    }

    /** 中位、P95、P99、最长（毫秒），和最慢 1% 的平均。 */
    public static JsonObject stats(double[] ms) {
        var o = new JsonObject();
        o.addProperty("count", ms.length);
        if (ms.length == 0) return o;
        double[] s = ms.clone();
        Arrays.sort(s);
        o.addProperty("p50", round(s[s.length / 2]));
        o.addProperty("p95", round(s[(int) (s.length * 0.95)]));
        o.addProperty("p99", round(s[(int) (s.length * 0.99)]));
        int slow = Math.max(1, s.length / 100);
        o.addProperty("slowest1", round(Arrays.stream(s, s.length - slow, s.length).average().orElse(0)));
        o.addProperty("worst", round(s[s.length - 1]));
        return o;
    }

    private static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }

    /** 脚本的类装在没名字的加载器、没名字的模块里，别的都有名字。 */
    private static @Nullable String script(StackTraceElement e) {
        if (e.getModuleName() != null || e.getClassLoaderName() != null || e.getClassName().startsWith("java.") || e.getClassName().startsWith("jdk.") || e.getClassName().startsWith(OURS)) return null;
        String c = e.getClassName();
        int inner = c.indexOf('$');
        return inner < 0 ? c : c.substring(0, inner);
    }

    /** 属于我们的哪一块：{@code physics}、{@code npc}…… */
    private static @Nullable String part(String cls) {
        if (cls.startsWith(OURS + "internal.")) {
            String[] p = cls.substring(OURS.length() + 9).split("\\.");
            return p.length > 2 && (p[0].equals("client") || p[0].equals("physics")) ? p[0] + "." + p[1] : p[0];
        }
        if (cls.startsWith(OURS)) return "api";
        return cls.startsWith("net.minecraft.world.level.chunk") || cls.startsWith("net.minecraft.world.level.levelgen") || cls.startsWith("net.minecraft.server.level.Chunk") ? "minecraft chunks" : null;
    }

    private static String name(StackTraceElement e) {
        String c = e.getClassName();
        int hidden = c.indexOf('/');   // 隐藏类的编号每次不一样
        if (hidden >= 0) c = c.substring(0, hidden);
        return c.replaceFirst("^com\\.gaodynasty\\.gdynworld\\.", "~").replaceAll("\\$\\$Lambda.*", "\\$\\$Lambda") + "." + e.getMethodName();
    }

    /** 不带火焰图的，给人和 AI 直接看。 */
    public JsonObject summary() {
        var o = new JsonObject();
        full.entrySet().forEach(e -> {
            if (!e.getKey().equals("trees")) o.add(e.getKey(), e.getValue());
        });
        return o;
    }

    /** 写 {@code profile.json}（摘要）和 {@code flame.html}（单个网页，双击就能看）。 */
    public void write(Path dir) throws IOException {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("profile.json"), new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create().toJson(summary()));
        try (var in = Report.class.getResourceAsStream("/assets/gdynworld/profile/flame.html")) {
            if (in == null) throw new IOException("flame.html is missing from the jar");
            String page = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("flame.html"), page.replace("/*DATA*/null", GSON.toJson(full).replace("</", "<\\/")));
        }
    }
}
