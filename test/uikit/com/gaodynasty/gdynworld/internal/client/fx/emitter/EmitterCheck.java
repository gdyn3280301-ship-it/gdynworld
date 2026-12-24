package com.gaodynasty.gdynworld.internal.client.fx.emitter;

import com.gaodynasty.gdynworld.internal.fx.EmitterDef;
import com.gaodynasty.gdynworld.internal.fx.EmitterSpec;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.joml.Vector3f;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** 粒子发射层的离线检查：读错误、种子、上限、碰撞、长时间、网络来回。 */
public final class EmitterCheck {
    public interface Check { void that(String name, boolean ok, String detail); }

    private static EmitterSpec spec(String json) { return EmitterDef.parse(JsonParser.parseString(json)).resolve(n -> n.equals("color") ? 0x3366FF : n.equals("radius") ? 2 : 0); }

    private static String error(String json) {
        try {
            spec(json);
            return "";
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    private static EmitterSim sim(String json, long seed, double seconds) {
        var s = new EmitterSim(spec(json), seed, seconds);
        s.place(new Vector3f(), new Vector3f(0, 1, 0), new Vector3f(4, 0, 0), 0.5f, 2);
        return s;
    }

    public static void run(Check check) throws Exception {
        String full = Files.readString(Path.of("docs/VFX-EDITOR-PLAN.md")).replace("\r", "");
        full = full.substring(full.indexOf("```json\n") + 8);
        full = full.substring(0, full.indexOf("```"));
        var plan = JsonParser.parseString(full).getAsJsonObject().get("emitter").toString();
        var s = spec(plan);
        check.that("emitter-plan", s.max() == 300 && s.shape() == EmitterSpec.Shape.CONE && s.columns() == 4 && s.color().get(2).argb() == 0x00302010, s.toString());
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        s.write(buf);
        check.that("emitter-codec", EmitterSpec.read(buf).equals(s) && buf.readableBytes() == 0, "round trip");
        try (var files = Files.list(Path.of("src/main/resources/data/gdynworld/lordera_vfx"))) {
            for (Path f : (Iterable<Path>) files::iterator) {
                for (var l : JsonParser.parseString(Files.readString(f)).getAsJsonObject().getAsJsonArray("layers")) if (l.getAsJsonObject().has("emitter")) {
                    String e = error(l.getAsJsonObject().get("emitter").toString());
                    check.that("emitter-builtin " + f.getFileName(), e.isEmpty(), e);
                }
            }
        }
        String[][] bad = {{"{}", "rate"}, {"{\"rate\":1,\"sped\":2}", "sped"}, {"{\"rate\":1,\"life\":[1]}", "life"}, {"{\"rate\":1,\"shape\":{\"type\":\"cube\"}}", "shape"},
                {"{\"rate\":1,\"color\":\"#12\"}", "color"}, {"{\"rate\":1,\"size\":{\"curve\":[[2,1]]}}", "size"}, {"{\"rate\":-1}", "rate"}, {"{\"rate\":{}}", "rate"}, {"{\"rate\":\"radius*\"}", "rate"},
                {"{\"rate\":1,\"collide\":\"yes\"}", "collide"}, {"{\"rate\":1,\"direction\":[1]}", "direction"}, {"[]", "emitter"}};
        for (String[] b : bad) check.that("emitter-error " + b[1], error(b[0]).contains(b[1]), b[0] + " -> " + error(b[0]));

        // 帧率不同，同一个种子出来的粒子一样
        String fountain = "{\"rate\":50,\"life\":[0.5,1],\"max\":200,\"speed\":[2,4],\"gravity\":-9,\"turbulence\":1,\"drag\":0.5,\"shape\":{\"type\":\"cone\",\"angle\":30}}";
        EmitterSim a = sim(fountain, 7, -1), b = sim(fountain, 7, -1), other = sim(fountain, 8, -1);
        for (int i = 0; i <= 240; i++) a.advance(i / 60.0, null);
        for (int i = 0; i <= 40; i++) b.advance(i / 10.0, null);
        other.advance(4, null);
        check.that("emitter-seed", key(a).equals(key(b)) && !key(a).equals(key(other)), a.live() + " vs " + b.live());
        check.that("emitter-rate", a.live() > 25 && a.live() < 52, "live " + a.live());

        var full2 = sim("{\"rate\":1000,\"life\":1,\"max\":100}", 1, -1);
        for (int i = 0; i < 100; i++) full2.advance(i / 30.0, null);
        check.that("emitter-cap", full2.live() == 100 && full2.capacity == 100, "live " + full2.live());

        var burst = sim("{\"burst\":30,\"life\":0.5}", 1, 0.1);
        burst.advance(0, null);
        burst.advance(0.4, null);
        int mid = burst.live();
        burst.advance(0.6, null);
        check.that("emitter-burst", mid == 30 && burst.live() == 0 && burst.done(), mid + " then " + burst.live());

        // 地面在 -1：弹起来的不掉下去，停住的不动，死掉的没了
        for (String how : new String[]{"bounce", "stop", "die"}) {
            var c = sim("{\"burst\":50,\"life\":6,\"max\":50,\"speed\":[1,3],\"gravity\":-10,\"collide\":\"" + how + "\"}", 3, 0.1);
            for (int i = 0; i <= 300; i++) c.advance(i / 60.0, (x, y, z) -> y < -1);
            float low = 0;
            var p = new Vector3f();
            for (int i = 0; i < c.capacity; i++) if (c.alive(i, c.clock())) {
                c.at(i, c.clock(), p);
                low = Math.min(low, p.y);
            }
            check.that("emitter-" + how, how.equals("die") ? c.live() == 0 : c.live() == 50 && low > -1.6f, c.live() + " alive, lowest " + low);
        }

        var old = sim("{\"rate\":20,\"life\":1,\"speed\":1}", 5, -1);
        for (int i = 0; i < 9000; i++) old.advance(i, null);
        check.that("emitter-long", old.live() >= 19 && old.live() <= 21 && old.clock() < 1100, old.live() + " at clock " + old.clock());

        for (var shape : EmitterSpec.Shape.values()) {
            var g = sim("{\"burst\":200,\"max\":200,\"life\":1,\"speed\":1,\"shape\":{\"type\":\"" + shape + "\",\"radius\":1,\"size\":2}}", 2, 0.1);
            g.advance(0.01, null);
            boolean ok = g.live() == 200;
            for (int i = 0; i < g.capacity; i++) for (int k = 0; k < 7; k++) ok &= Float.isFinite(g.data[i * EmitterSim.STRIDE + k]) && Math.abs(g.data[i * EmitterSim.STRIDE + k]) < 5;
            check.that("emitter-shape " + shape, ok, "live " + g.live());
        }
    }

    /** 活着的粒子现在各在哪，排好序。 */
    private static String key(EmitterSim s) {
        var p = new Vector3f();
        String[] out = new String[s.live()];
        int n = 0;
        for (int i = 0; i < s.capacity; i++) if (s.alive(i, s.clock())) {
            s.at(i, s.clock(), p);
            out[n++] = String.format(java.util.Locale.ROOT, "%.2f %.2f %.2f", p.x, p.y, p.z);
        }
        Arrays.sort(out);
        return String.join("\n", out);
    }
}
