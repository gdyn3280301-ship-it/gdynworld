package com.gaodynasty.gdynworld.internal.client.testing;

import com.gaodynasty.gdynworld.internal.client.fx.RenderProfile;
import com.gaodynasty.gdynworld.internal.profile.Report;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * 镜头钉住，放开帧率上限，分几段记每帧多久、显卡每一步多久。几段之间差多少就是这次自己的波动。
 * 给了开关就按「关开开关」的次序来回切，机器发热、后台有事对两边一样。
 */
final class ClientBench {
    /** 换段以后先扔掉这么久：刚切换时要重建网格、编译着色器。卡了一下（过 {@link #STALL}）就从那以后重新数，最多等 {@link #LIMIT}。 */
    private static final long SETTLE = 700_000_000L, STALL = 100_000_000L, LIMIT = 15_000_000_000L;
    private static final boolean[] ORDER = {false, true, true, false};

    private static final class Numbers {
        double[] a = new double[1024];
        int n;

        void add(double v) {
            if (n == a.length) a = Arrays.copyOf(a, n * 2);
            a[n++] = v;
        }

        double[] all() {
            return Arrays.copyOf(a, n);
        }
    }

    /** 一边的数。 */
    private static final class Side {
        final Numbers frames = new Numbers(), cpu = new Numbers();
        final Map<String, Numbers> gpu = new LinkedHashMap<>();
        final JsonArray medians = new JsonArray();

        JsonObject json() {
            var o = new JsonObject();
            o.add("frame", Report.stats(frames.all()));
            o.add("cpu", Report.stats(cpu.all()));
            var g = new JsonObject();
            gpu.forEach((k, v) -> {
                if (v.n * 10 > frames.n) g.add(k, Report.stats(v.all()));   // 刚关掉的那一步会迟到几个读数，不算
            });
            o.add("gpu", g);
            o.add("rounds", medians);
            return o;
        }
    }

    final Vec3 from, to;
    final CompletableFuture<JsonObject> done = new CompletableFuture<>();
    private final long length;
    private final int rounds;
    private final @Nullable Consumer<Boolean> toggle;
    private final Side[] sides = {new Side(), new Side()};
    private final Map<String, Double> pending = new LinkedHashMap<>();
    private int round = -1, mark;
    /** 有开关时先开、关各走一遍不记，编译着色器这些第一次才有的事都在这里做完。 */
    private int dry;
    private long since, last, began, switched;
    private boolean warm;

    ClientBench(Vec3 from, Vec3 to, double seconds, @Nullable Consumer<Boolean> toggle) {
        this.from = from;
        this.to = to;
        this.toggle = toggle;
        rounds = toggle == null ? 5 : 8;
        dry = toggle == null ? 0 : 2;
        length = (long) (seconds * 1e9 / rounds);
    }

    private boolean on() {
        return toggle != null && (dry > 0 ? dry == 2 : ORDER[round % 4]);
    }

    /** 渲染线程，画之前。画面稳定了才开始。 */
    void before(boolean settled) {
        if (round < 0) {
            if (!settled) return;
            var w = Minecraft.getInstance().getWindow();
            w.setFramerateLimit(260);   // 原版的「不限」
            w.updateVsync(false);
            RenderProfile.capture(new RenderProfile.Tap() {
                @Override public void time(String name, double ms) {
                    pending.merge(name, ms, Double::sum);
                }

                @Override public void frame() {
                    if (warm) pending.forEach((k, v) -> sides[on() ? 1 : 0].gpu.computeIfAbsent(k, x -> new Numbers()).add(v));
                    pending.clear();
                }
            });
            round = 0;
            restart();
        }
        began = System.nanoTime();
    }

    void after() {
        if (round < 0) return;
        long now = System.nanoTime();
        Side s = sides[on() ? 1 : 0];
        if (warm) {
            s.frames.add((now - last) / 1e6);
            s.cpu.add((now - began) / 1e6);
        } else if (now - last > STALL && now - switched < LIMIT) {
            since = now;
        } else if (now - since > SETTLE && dry > 0) {
            dry--;
            restart();
            return;
        } else if (now - since > SETTLE) {
            warm = true;
            mark = s.frames.n;
            since = now;
        }
        last = now;
        if (!warm || now - since < length) return;
        double[] mine = Arrays.copyOfRange(s.frames.a, mark, s.frames.n);
        Arrays.sort(mine);
        if (mine.length > 0) s.medians.add(Math.round(mine[mine.length / 2] * 1000) / 1000.0);
        if (round + 1 < rounds) {
            round++;
            restart();
            return;
        }
        close();
        var out = new JsonObject();
        if (toggle == null) out = sides[0].json();
        else {
            out.add("off", sides[0].json());
            out.add("on", sides[1].json());
        }
        done.complete(out);
    }

    private void restart() {
        warm = false;
        since = last = switched = System.nanoTime();
        if (toggle != null) toggle.accept(on());
    }

    void close() {
        RenderProfile.capture(null);
        if (toggle != null) toggle.accept(false);
        var mc = Minecraft.getInstance();
        mc.getWindow().setFramerateLimit(mc.options.framerateLimit().get());
        mc.getWindow().updateVsync(mc.options.enableVsync().get());
    }
}
