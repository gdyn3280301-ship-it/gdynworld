package com.gaodynasty.gdynworld.internal.fx;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Particles;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.Sounds;
import com.gaodynasty.gdynworld.api.script.Vfx;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.ToDoubleFunction;

/**
 * 组合特效的定义（数据驱动）：
 * <ul>
 *   <li><b>内置</b>：数据包 {@code data/<命名空间>/lordera_vfx/<名字>.json} → {@code 命名空间:名字}（模组、数据包都能加，{@code /reload} 重载）。</li>
 *   <li><b>外置</b>：服务端 {@code gdynworld/vfx/<名字>.json} → {@code server:名字}，改了自动重载。</li>
 * </ul>
 * 格式见脚本说明「组合特效」。每个定义是一串层（着色器、光束、粒子、音效、震屏），数值可以写表达式。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class VfxDefs {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static volatile Map<String, Def> builtin = Map.of();
    private static volatile Map<String, Def> external = Map.of();
    @Nullable
    private static com.gaodynasty.gdynworld.internal.concurrent.FileWatch watch;

    private VfxDefs() {}

    @Nullable
    public static Def get(String id) {
        Def d = external.get(id);
        return d != null ? d : builtin.get(id);
    }

    public static List<String> ids() {
        List<String> out = new ArrayList<>(builtin.keySet());
        out.addAll(external.keySet());
        out.sort(null);
        return out;
    }

    public static Path root() {
        return FMLPaths.GAMEDIR.get().resolve("gdynworld").resolve("vfx");
    }

    // ---- 加载 ----

    @SubscribeEvent
    static void onReload(AddReloadListenerEvent event) {
        event.addListener(new SimpleJsonResourceReloadListener(new com.google.gson.Gson(), "lordera_vfx") {
            @Override
            protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
                Map<String, Def> out = new HashMap<>();
                files.forEach((id, json) -> {
                    try {
                        out.put(id.toString(), Def.parse(json.getAsJsonObject()));
                    } catch (RuntimeException e) {
                        LOGGER.error("Bad vfx definition {}: {}", id, e.getMessage());
                    }
                });
                builtin = Map.copyOf(out);
            }
        });
    }

    @SubscribeEvent
    static void onStarted(ServerStartedEvent event) {
        external = readExternal();
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 20 != 7) {
            return;
        }
        if (watch == null) {
            watch = com.gaodynasty.gdynworld.internal.concurrent.FileWatch.of("vfx", root());
        }
        if (watch.changed()) {
            com.gaodynasty.gdynworld.internal.concurrent.Workers.io(VfxDefs::readExternal)
                    .thenAccept(m -> com.gaodynasty.gdynworld.internal.concurrent.Workers.onServer(() -> {
                        external = m;
                        LOGGER.info("External vfx reloaded: {}", m.keySet());
                    }));
        }
    }

    private static Map<String, Def> readExternal() {
        Map<String, Def> out = new HashMap<>();
        Path root = root();
        if (!Files.isDirectory(root)) {
            return out;
        }
        try (var walk = Files.walk(root)) {
            for (Path p : (Iterable<Path>) walk::iterator) {
                String rel = root.relativize(p).toString().replace('\\', '/').toLowerCase(Locale.ROOT);
                if (!Files.isRegularFile(p) || !rel.endsWith(".json")) {
                    continue;
                }
                String id = "server:" + rel.substring(0, rel.length() - 5);
                try {
                    out.put(id, Def.parse(JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject()));
                } catch (RuntimeException e) {
                    LOGGER.error("Bad vfx definition {}: {}", id, e.getMessage());
                }
            }
        } catch (IOException e) {
            LOGGER.warn("Could not read external vfx", e);
        }
        return Map.copyOf(out);
    }

    // ---- 定义 ----

    /** 一个组合特效：一串层。 */
    public record Def(List<Layer> layers) {
        static Def parse(JsonObject o) {
            List<Layer> layers = new ArrayList<>();
            for (JsonElement e : o.getAsJsonArray("layers")) {
                layers.add(Layer.parse(e.getAsJsonObject()));
            }
            return new Def(List.copyOf(layers));
        }

        public void play(Vfx.Args args, List<Long> shaderHandles, List<Long> soundHandles) {
            for (Layer l : layers) {
                double delay = l.delay.applyAsDouble(args);
                if (delay > 0) {
                    com.gaodynasty.gdynworld.api.script.Gdyn.later(args.level(), (int) Math.round(delay * 20),
                            () -> l.run(args, shaderHandles, soundHandles));
                } else {
                    l.run(args, shaderHandles, soundHandles);
                }
            }
        }
    }

    private enum Kind { SHADER, BEAM, PARTICLE, SOUND, SHAKE }

    /** 一层。字段按种类取，用不到的是默认值。 */
    private record Layer(Kind kind, String id, String at, String from, String to, boolean follow, boolean loop,
                         Shaders.Shape shape, ToDoubleFunction<VfxExpr.Vars> size, ToDoubleFunction<VfxExpr.Vars> seconds,
                         ToDoubleFunction<VfxExpr.Vars> y, ToDoubleFunction<VfxExpr.Vars> forward,
                         @Nullable ToDoubleFunction<VfxExpr.Vars> color, List<ToDoubleFunction<VfxExpr.Vars>> params,
                         @Nullable ParticleOptions particle, ToDoubleFunction<VfxExpr.Vars> count,
                         ToDoubleFunction<VfxExpr.Vars>[] spread, ToDoubleFunction<VfxExpr.Vars> speed,
                         ToDoubleFunction<VfxExpr.Vars> volume, ToDoubleFunction<VfxExpr.Vars> pitch, SoundSource source,
                         ToDoubleFunction<VfxExpr.Vars> strength, ToDoubleFunction<VfxExpr.Vars> delay) {

        @SuppressWarnings("unchecked")
        static Layer parse(JsonObject o) {
            Kind kind;
            String id;
            if (o.has("shader")) { kind = Kind.SHADER; id = o.get("shader").getAsString(); }
            else if (o.has("beam")) { kind = Kind.BEAM; id = o.get("beam").getAsString(); }
            else if (o.has("particle")) { kind = Kind.PARTICLE; id = o.get("particle").isJsonPrimitive() ? o.get("particle").getAsString() : ""; }
            else if (o.has("sound")) { kind = Kind.SOUND; id = o.get("sound").getAsString(); }
            else if (o.has("shake")) { kind = Kind.SHAKE; id = ""; }
            else throw new IllegalArgumentException("layer needs one of shader / beam / particle / sound / shake");

            ParticleOptions particle = null;
            if (kind == Kind.PARTICLE) {
                JsonElement p = o.get("particle");
                if (p.isJsonPrimitive()) {
                    particle = Particles.of(id);
                    if (particle == null) {
                        throw new IllegalArgumentException("unknown particle " + id + " (only particles without options)");
                    }
                } else {
                    particle = Particles.Sprite.CODEC.codec().parse(JsonOps.INSTANCE, p).getOrThrow(IllegalArgumentException::new);
                }
            }
            List<ToDoubleFunction<VfxExpr.Vars>> params = new ArrayList<>();
            if (o.has("params")) {
                JsonElement pe = o.get("params");
                if (pe.isJsonArray()) {
                    for (JsonElement e : pe.getAsJsonArray()) params.add(num(e));
                } else {
                    for (int i = 0; i < 4; i++) params.add(pe.getAsJsonObject().has(String.valueOf(i)) ? num(pe.getAsJsonObject().get(String.valueOf(i))) : null);
                }
            }
            ToDoubleFunction<VfxExpr.Vars>[] spread = new ToDoubleFunction[] {VfxExpr.ZERO, VfxExpr.ZERO, VfxExpr.ZERO};
            if (o.has("spread")) {
                JsonElement s = o.get("spread");
                if (s.isJsonArray()) {
                    JsonArray a = s.getAsJsonArray();
                    for (int i = 0; i < 3 && i < a.size(); i++) spread[i] = num(a.get(i));
                } else {
                    var f = num(s);
                    spread = new ToDoubleFunction[] {f, f, f};
                }
            }
            String shape = str(o, "shape", kind == Kind.SHADER ? "billboard" : "beam");
            return new Layer(kind, id,
                    str(o, "at", ""), str(o, "from", "self"), str(o, "to", "target"),
                    o.has("follow") && o.get("follow").getAsBoolean(), o.has("loop") && o.get("loop").getAsBoolean(),
                    Shaders.Shape.valueOf(shape.toUpperCase(Locale.ROOT)),
                    numOr(o, kind == Kind.BEAM ? "width" : "size", 1), numOr(o, "seconds", 1),
                    numOr(o, "y", 0), numOr(o, "forward", 0),
                    o.has("color") ? VfxDefs.color(o.get("color")) : null, params,
                    particle, numOr(o, "count", 1), spread, numOr(o, "speed", 0),
                    numOr(o, "volume", 1), numOr(o, "pitch", 1),
                    SoundSource.valueOf(str(o, "source", "hostile").toUpperCase(Locale.ROOT)),
                    numOr(o, "strength", 10), numOr(o, "delay", 0));
        }

        void run(Vfx.Args a, List<Long> shaders, List<Long> sounds) {
            ServerLevel level = a.level();
            switch (kind) {
                case SHADER -> {
                    Shaders.Look look = look(a, switch (shape) {
                        case GROUND -> Shaders.ground(size.applyAsDouble(a));
                        case BEAM -> Shaders.beam(size.applyAsDouble(a));
                        case SCREEN -> Shaders.screen();
                        default -> Shaders.billboard(size.applyAsDouble(a));
                    });
                    Entity e = follow ? a.entity(anchor()) : null;
                    if (e != null) {
                        shaders.add(Shaders.on(e, id, look.y(y.applyAsDouble(a))));
                    } else {
                        Vec3 p = point(a);
                        if (p != null) shaders.add(Shaders.at(level, p, id, look));
                    }
                }
                case BEAM -> {
                    Shaders.Look look = look(a, Shaders.beam(size.applyAsDouble(a))).y(y.applyAsDouble(a));
                    Entity fe = a.entity(from), te = a.entity(to);
                    Vec3 fp = a.pos(from), tp = a.pos(to);
                    if (fe != null && te != null) shaders.add(Shaders.beam(fe, te, id, look));
                    else if (fe != null && tp != null) shaders.add(Shaders.beam(fe, tp, id, look));
                    else if (fp != null && tp != null) shaders.add(Shaders.beam(level, fp, tp, id, look));
                }
                case PARTICLE -> {
                    Vec3 p = point(a);
                    if (p != null && particle != null) {
                        level.sendParticles(particle, p.x, p.y, p.z, (int) Math.round(count.applyAsDouble(a)),
                                spread[0].applyAsDouble(a), spread[1].applyAsDouble(a), spread[2].applyAsDouble(a), speed.applyAsDouble(a));
                    }
                }
                case SOUND -> {
                    float v = (float) volume.applyAsDouble(a), pt = (float) pitch.applyAsDouble(a);
                    Entity e = a.entity(anchor());
                    if (loop && e != null) {
                        sounds.add(Sounds.loop(e, id, v, pt, seconds.applyAsDouble(a)));
                    } else if (follow && e != null) {
                        Sounds.on(e, id, source, v, pt);
                    } else {
                        Vec3 p = point(a);
                        if (p != null) Sounds.at(level, p, id, source, v, pt);
                    }
                }
                case SHAKE -> {
                    Vec3 p = point(a);
                    if (p != null) {
                        Vfx.shake(level, p, size.applyAsDouble(a), seconds.applyAsDouble(a), strength.applyAsDouble(a));
                    }
                }
            }
        }

        private Shaders.Look look(Vfx.Args a, Shaders.Look look) {
            if (loop) look.loop(); else look.seconds(seconds.applyAsDouble(a));
            if (color != null) look.color((int) (long) color.applyAsDouble(a));
            for (int i = 0; i < params.size() && i < 4; i++) {
                if (params.get(i) != null) look.param(i, params.get(i).applyAsDouble(a));
            }
            return look;
        }

        private String anchor() {
            return at.isEmpty() ? "self" : at;
        }

        /** 这一层的位置：锚点 + 往前 {@code forward} 格 + 往上 {@code y} 格。 */
        @Nullable
        private Vec3 point(Vfx.Args a) {
            Vec3 p = a.pos(anchor());
            if (p == null) {
                return null;
            }
            double f = forward.applyAsDouble(a);
            if (f != 0) {
                p = p.add(a.facing().scale(f));
            }
            return p.add(0, y.applyAsDouble(a), 0);
        }
    }

    private static String str(JsonObject o, String key, String def) {
        return o.has(key) ? o.get(key).getAsString() : def;
    }

    private static ToDoubleFunction<VfxExpr.Vars> numOr(JsonObject o, String key, double def) {
        return o.has(key) ? num(o.get(key)) : VfxExpr.constant(def);
    }

    private static ToDoubleFunction<VfxExpr.Vars> num(JsonElement e) {
        return e.getAsJsonPrimitive().isNumber() ? VfxExpr.constant(e.getAsDouble()) : VfxExpr.compile(e.getAsString());
    }

    /** 颜色：数字、{@code "#RRGGBB"}、或表达式（通常就是 {@code "color"}）。 */
    private static ToDoubleFunction<VfxExpr.Vars> color(JsonElement e) {
        if (e.getAsJsonPrimitive().isString() && e.getAsString().startsWith("#")) {
            long c = Long.parseLong(e.getAsString().substring(1), 16);
            return VfxExpr.constant(c);
        }
        return num(e);
    }

    /** 给 {@code Vfx.shake} 用：对附近每个玩家。 */
    public static void forPlayersNear(ServerLevel level, Vec3 pos, double radius, java.util.function.BiConsumer<ServerPlayer, Double> f) {
        for (ServerPlayer p : level.players()) {
            double d = p.position().distanceTo(pos);
            if (d <= radius) {
                f.accept(p, 1.0 - d / radius);
            }
        }
    }
}
