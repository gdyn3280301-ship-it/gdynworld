package com.gaodynasty.gdynworld.internal.client.sound;

import com.gaodynasty.gdynworld.internal.client.physics.ClientBodies;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.sound.SoundDef;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 混音器：正在响的声音事件、谁占真的声道、总线。每个客户端刻在原版推进声音之前算一次。
 * <ul>
 *   <li><b>限流</b>：同一个事件同时最多几个、多久内只响一次，满了留更响的。</li>
 *   <li><b>虚拟声道</b>：太远、太轻、排不上的只走时间不占声道，轮到了从该到的地方接着放。</li>
 *   <li><b>总线</b>：一类声音一条，能整条压低、整条变闷；响的声音放出来时别的自动让开。原版的声音按音量分类归到对应的总线。</li>
 * </ul>
 */
public final class Mixer {
    /** 比这还轻就当听不见。 */
    private static final float SILENT = 0.003F;
    private static final RandomSource RANDOM = RandomSource.create();

    // ---- 总线 ----

    public static final class Bus {
        public final String name;
        final @Nullable String parent;
        final SoundSource source;
        private final Map<Object, Hold> holds = new LinkedHashMap<>();
        float gain = 1, high = 1;
        /** 这一刻有几个在响、合起来多响，调试面板看。 */
        public int voices;
        public float level;

        Bus(String name, @Nullable String parent, SoundSource source) {
            this.name = name;
            this.parent = parent;
            this.source = source;
        }

        public float gain() {
            return gain;
        }

        public float high() {
            return high;
        }
    }

    private static final class Hold {
        float to, high, in, out, k;
        /** 到哪一刻为止，0 是一直。 */
        long until;
        boolean over;
    }

    private static final Map<String, Bus> BUSES = new LinkedHashMap<>();

    static {
        bus("world", null, SoundSource.BLOCKS);
        bus("combat", "world", SoundSource.HOSTILE);
        bus("creature", "world", SoundSource.NEUTRAL);
        bus("vehicle", "world", SoundSource.NEUTRAL);
        bus("physics", "world", SoundSource.BLOCKS);
        bus("ambient", "world", SoundSource.AMBIENT);
        bus("music", null, SoundSource.MUSIC);
        bus("ui", null, SoundSource.MASTER);
        bus("voice", null, SoundSource.VOICE);
    }

    private static void bus(String name, @Nullable String parent, SoundSource source) {
        BUSES.put(name, new Bus(name, parent, source));
    }

    static Bus bus(String name) {
        Bus b = BUSES.get(name);
        return b != null ? b : BUSES.get("world");
    }

    static Bus bus(SoundInstance s) {
        if (s instanceof Playing p) return p.event.bus;
        return bus(switch (s.getSource()) {
            case MASTER -> "ui";
            case MUSIC, RECORDS -> "music";
            case WEATHER, AMBIENT -> "ambient";
            case HOSTILE -> "combat";
            case NEUTRAL, PLAYERS -> "creature";
            case VOICE -> "voice";
            default -> "world";
        });
    }

    public static List<Bus> buses() {
        return List.copyOf(BUSES.values());
    }

    /**
     * 压住一条总线。同一个 {@code key} 再来一次是改。
     *
     * @param to 剩几成响，{@code high} 高频剩几成（小就闷）
     * @param seconds 多久后放开，0 是直到 {@link #release}
     */
    public static void hold(Object key, String bus, float to, float high, float attack, float release, double seconds) {
        Hold h = bus(bus).holds.computeIfAbsent(key, k -> new Hold());
        h.to = Math.clamp(to, 0, 1);
        h.high = Math.clamp(high, 0, 1);
        h.in = Math.max(0.05F, attack);
        h.out = Math.max(0.05F, release);
        h.until = seconds <= 0 ? 0 : tick + Math.max(1, Math.round(seconds * 20));
        h.over = false;
    }

    public static void release(Object key) {
        for (Bus b : BUSES.values()) {
            Hold h = b.holds.get(key);
            if (h != null) h.over = true;
        }
    }

    private static void buses(boolean dynamics) {
        for (Bus b : BUSES.values()) {
            float g = 1, hi = 1;
            for (var it = b.holds.values().iterator(); it.hasNext(); ) {
                Hold h = it.next();
                boolean on = !h.over && (h.until == 0 || tick < h.until);
                h.k = on ? Math.min(1, h.k + 0.05F / h.in) : Math.max(0, h.k - 0.05F / h.out);
                if (!on && h.k == 0) {
                    it.remove();
                    continue;
                }
                g *= Mth.lerp(h.k, 1, h.to);
                hi *= Mth.lerp(h.k, 1, h.high);
            }
            Bus up = b.parent == null ? null : BUSES.get(b.parent);
            b.gain = up == null ? g : g * up.gain;
            b.high = up == null ? hi : hi * up.high;
            b.voices = 0;
            b.level = 0;
        }
        top = Math.max(0, top - 0.8F);
        if (!dynamics) top = 0;
    }

    /** 现在最响的有多响（分贝，约莫的），慢慢往下掉。 */
    private static float top;

    /** 有特别响的在响时，这个声音让开几成。自己就是响的那个、界面、音乐、说话的不让。 */
    static float yield(SoundInstance s, Bus b) {
        if (top < 88 || b.name.equals("ui") || b.name.equals("music") || b.name.equals("voice")) return 1;
        if (s instanceof Playing p && p.event.level > top - 14) return 1;
        return (float) Math.pow(10, -Math.min(14, (top - 88) * 0.6F) / 20);
    }

    // ---- 声音事件 ----

    private static final class Part {
        final SoundDef.Layer layer;
        final Samples.Take take;
        final boolean loop;
        float time, volume, pitch, score;
        @Nullable Playing playing;
        boolean over;
        int tried, since;

        Part(SoundDef.Layer layer, Samples.Take take, boolean loop) {
            this.layer = layer;
            this.take = take;
            this.loop = loop;
            time = -layer.delay();
        }
    }

    public static final class Event {
        public final String id;
        final ResourceLocation at;
        public final SoundDef def;
        final Bus bus;
        final SoundSource source;
        final long handle;
        final @Nullable String subtitle;
        final int entity, body;
        float volume, pitch, shownVolume, shownPitch;
        final float jitterVolume, jitterPitch;
        private final Map<String, Float> want = new HashMap<>(), now = new java.util.concurrent.ConcurrentHashMap<>();
        Vec3 pos;
        volatile boolean flat;
        private List<Part> parts = List.of();
        private float wait, age, fade = 1;
        private boolean ending;
        private final long born = tick;
        /** 离耳朵几格、大概多少分贝、剩几成响。 */
        public float distance, level, audible;

        Event(Start s, SoundDef def) {
            id = s.id;
            at = ResourceLocation.parse(s.id);
            this.def = def;
            bus = bus(def.bus);
            source = s.source != null ? s.source : bus.source;
            handle = s.handle;
            subtitle = s.subtitle != null ? s.subtitle : def.subtitle;
            entity = s.entity;
            body = s.body;
            volume = shownVolume = s.volume;
            pitch = shownPitch = s.pitch;
            pos = s.pos;
            flat = s.flat;
            jitterVolume = 1 + (RANDOM.nextFloat() * 2 - 1) * def.volumeJitter;
            jitterPitch = 1 + (RANDOM.nextFloat() * 2 - 1) * def.pitchJitter;
            def.params.forEach((k, p) -> now.put(k, s.params.getOrDefault(k, p.start())));
            s.params.forEach((k, v) -> now.putIfAbsent(k, v));
            want.putAll(now);
        }

        boolean spatial() {
            return def.spatial && !flat;
        }

        public boolean real() {
            for (Part p : parts) if (p.playing != null) return true;
            return false;
        }

        public Vec3 position() {
            return pos;
        }

        public Map<String, Float> params() {
            return Map.copyOf(now);
        }

        void tune(float volume, float pitch, Map<String, Float> params) {
            this.volume = volume;
            this.pitch = pitch;
            want.putAll(params);
        }

        /** 停：循环的很快淡出，免得「啪」一声。 */
        void end() {
            ending = true;
        }

        private double param(String name) {
            return name.equals(SoundDef.DISTANCE) ? distance : name.equals(SoundDef.TIME) ? age : now.getOrDefault(name, 0F);
        }

        private float falloff() {
            if (!spatial()) return 1;
            if (def.plain) return Math.max(0, 1 - distance / (16 * Math.max(1, shownVolume)));   // 原版的规矩：越响传得越远
            return def.falloff(distance);
        }

        private float loudness() {
            return Math.min(1, shownVolume) * jitterVolume * def.volume.at(this::param) * falloff() * fade;
        }
    }

    /** 要放的一个声音。 */
    record Start(String id, long handle, Vec3 pos, int entity, int body, boolean flat, @Nullable SoundSource source, float volume, float pitch, Map<String, Float> params, @Nullable String subtitle) {
        Start(String id, long handle, Vec3 pos, int entity, int body, boolean flat, @Nullable SoundSource source, float volume, float pitch, Map<String, Float> params) {
            this(id, handle, pos, entity, body, flat, source, volume, pitch, params, null);
        }
    }

    private static final List<Event> EVENTS = new ArrayList<>();
    private static final Map<String, Integer> LAST = new HashMap<>();
    private static final Map<String, Long> STARTED = new HashMap<>();
    private static long tick;
    private static int refused, virtual, real;

    private Mixer() {}

    /** 开始响。还有采样在下载返回 null；被限流挡掉的返回一个不响的。 */
    static @Nullable Event start(Start s, SoundDef def) {
        boolean mono = def.spatial && !s.flat;
        List<Part> parts = new ArrayList<>();
        for (int i = 0; i < def.layers.size(); i++) {
            var l = def.layers.get(i);
            var pick = pick(s.id + "#" + i, l.samples());
            Samples.Take t;
            try {
                t = Samples.take(pick, mono || l.grain() != null, RANDOM);
            } catch (IllegalArgumentException e) {
                continue;   // 没有这个声音：别的层照放
            }
            if (t == null) return null;
            parts.add(new Part(l, t, l.loop() != null ? l.loop() : def.loop || s.handle != 0));
        }
        Event e = new Event(s, def);
        e.parts = parts;
        place(e, Acoustics.ear());
        if (def.travel && GdynClientConfig.soundTravel()) e.wait = e.distance / (float) Acoustics.SPEED_OF_SOUND;
        if (parts.isEmpty() || s.handle == 0 && !admit(e)) return e;
        STARTED.put(s.id, tick);
        EVENTS.add(e);
        if (def.duck != null) {
            var d = def.duck;
            hold(e, d.bus(), d.to(), d.high(), d.attack(), d.release(), 0);
        }
        return e;
    }

    /** 不连着放同一条。 */
    private static SoundDef.Sample pick(String key, List<SoundDef.Sample> of) {
        if (of.size() == 1) return of.getFirst();
        int last = LAST.getOrDefault(key, -1), total = 0;
        for (int i = 0; i < of.size(); i++) if (i != last) total += of.get(i).weight();
        int r = RANDOM.nextInt(total);
        for (int i = 0; i < of.size(); i++) {
            if (i == last || (r -= of.get(i).weight()) >= 0) continue;
            LAST.put(key, i);
            return of.get(i);
        }
        return of.getFirst();
    }

    private static boolean admit(Event e) {
        int same = 0;
        Event weakest = null, recent = null;
        boolean soon = e.def.cooldown > 0 && tick - STARTED.getOrDefault(e.id, -1000L) < e.def.cooldown * 20;
        for (Event o : EVENTS) {
            if (o.ending || o.handle != 0 || !o.id.equals(e.id)) continue;
            same++;
            if (weakest == null || o.loudness() < weakest.loudness()) weakest = o;
            if (recent == null || o.born > recent.born) recent = o;
        }
        Event rival = soon && recent != null ? recent : same >= e.def.limit ? weakest : null;
        if (rival == null && !soon) return true;
        if (rival != null && e.loudness() > rival.loudness() * 1.2F) {
            rival.end();
            return true;
        }
        refused++;
        return false;
    }

    private static boolean place(Event e, Vec3 ear) {
        if (e.body >= 0) {
            var pose = ClientBodies.shown(e.body, 1);
            if (pose == null) return false;
            e.pos = pose.position();
        } else if (e.entity >= 0) {
            var level = Minecraft.getInstance().level;
            Entity who = level == null ? null : level.getEntity(e.entity);
            if (who == null || who.isRemoved()) return false;
            e.pos = who.position();
        }
        e.distance = e.spatial() ? (float) e.pos.distanceTo(ear) : 0;
        return true;
    }

    /** 原版推进声音之前。 */
    public static void tick(SoundManagerView engine) {
        tick++;
        buses(GdynClientConfig.soundDynamics());
        Vec3 ear = Acoustics.ear();
        List<Part> want = new ArrayList<>();
        Map<Part, Event> of = new HashMap<>();
        for (var it = EVENTS.iterator(); it.hasNext(); ) {
            Event e = it.next();
            // 别处的刚体、还没走近的：循环的先留着，回来接着响
            boolean here = place(e, ear);
            if (!here && e.handle == 0) e.ending = true;
            if (e.ending) e.fade = e.parts.stream().anyMatch(p -> p.playing != null) ? e.fade - 0.5F : 0;
            boolean alive = !e.ending || e.fade > 0;
            if (alive) alive = step(e, here, engine, want, of);
            if (alive) continue;
            e.parts.forEach(Mixer::silence);
            release(e);
            it.remove();
        }
        choose(want, of, engine);
    }

    private static boolean step(Event e, boolean here, SoundManagerView engine, List<Part> want, Map<Part, Event> of) {
        e.shownVolume += (e.volume - e.shownVolume) * 0.4F;
        e.shownPitch += (e.pitch - e.shownPitch) * 0.4F;
        e.want.forEach((k, v) -> {
            var p = e.def.params.get(k);
            float have = e.now.getOrDefault(k, v), to = p == null ? v : Math.clamp(v, p.min(), p.max());
            e.now.put(k, p == null || p.smooth() <= 0 ? to : have + (to - have) * (1 - (float) Math.exp(-0.05F / p.smooth())));
        });
        if (e.wait > 0) {
            e.wait -= 0.05F;
            return true;
        }
        e.age += 0.05F;
        float loud = here ? e.loudness() : 0, pitch = e.shownPitch * e.jitterPitch * e.def.pitch.at(e::param), most = 0;
        boolean any = false;
        for (Part p : e.parts) {
            if (p.over) continue;
            any = true;
            p.pitch = Math.clamp(pitch * p.take.pitch() * p.layer.pitch().at(e::param), 0.5F, 2);
            p.volume = loud * p.take.volume() * p.layer.volume().at(e::param);
            float length = p.take.seconds();
            if (p.time < 0) {
                p.time += 0.05F;
                continue;
            }
            if (p.playing != null) {
                p.since++;
                if (!engine.active(p.playing) && p.since > 2) {
                    // 放完了，或者声卡重开过
                    p.playing = null;
                    if (!p.loop && (length < 0 || p.time > length - 0.3F || !p.take.seeks())) p.over = true;
                    else p.tried = 10;
                }
            }
            if (length > 0 || p.playing != null) p.time += 0.05F * p.pitch;
            if (length > 0 && p.time >= length) {
                if (p.loop) p.time %= length;
                else if (p.playing == null || p.time > length + 1) {
                    silence(p);
                    p.over = true;
                }
            }
            if (!p.loop && p.take.loaded() != null && p.take.loaded().failed) p.over = true;
            if (p.over) continue;
            most = Math.max(most, p.volume);
            p.score = p.volume * e.bus.gain * (0.4F + e.def.priority / 80F) * (p.playing != null ? 1.3F : 1);
            if (p.volume * e.bus.gain > (p.playing != null ? SILENT * 0.5F : SILENT)) {
                want.add(p);
                of.put(p, e);
            } else silence(p);
        }
        e.audible = most;
        e.level = most <= 0 ? 0 : e.def.loud + 20 * (float) Math.log10(Math.max(1e-4F, most));
        if (e.real()) top = Math.max(top, e.level);
        return any;
    }

    private static void choose(List<Part> want, Map<Part, Event> of, SoundManagerView engine) {
        int room = GdynClientConfig.soundVoices();
        want.sort((a, b) -> Float.compare(b.score, a.score));
        Map<String, Integer> loops = new HashMap<>();
        real = virtual = 0;
        for (Part p : want) {
            Event e = of.get(p);
            boolean crowded = e.handle != 0 && loops.merge(e.id, 1, Integer::sum) > e.def.limit * Math.max(1, e.parts.size());
            if (real >= room || crowded) {
                silence(p);
                virtual++;
                continue;
            }
            real++;
            e.bus.voices++;
            e.bus.level += p.volume;
            if (p.playing == null) {
                if (p.tried-- > 0) continue;
                var s = new Playing(e.at, e.source, e, p.take, p.loop, e.parts.getFirst() == p ? e.subtitle : null, p.layer.grain(),
                        p.layer.grain() == null ? () -> 0 : () -> p.layer.grain().at().at(e::param));
                if (p.take.seeks() && p.layer.grain() == null) {
                    float length = p.take.seconds();
                    s.from = length > 0 ? p.time % length : 0;
                }
                p.playing = s;
                p.since = 0;
                p.tried = 20;
                s.set(p.volume, p.pitch, e.pos);
                engine.play(s);
            } else p.playing.set(p.volume, p.pitch, e.pos);
        }
        virtual += (int) EVENTS.stream().filter(e -> !e.real()).count();
    }

    private static void silence(Part p) {
        if (p.playing == null) return;
        p.playing.end();
        p.playing = null;
        p.tried = 0;
    }

    /** 这一层自己的高频还剩几成。 */
    static float high(Playing p) {
        Event e = p.event;
        float h = e.def.high.at(e::param);
        for (Part q : e.parts) if (q.playing == p) h *= q.layer.high().at(e::param);
        return h;
    }

    static @Nullable Event find(long handle) {
        for (Event e : EVENTS) if (e.handle == handle && !e.ending) return e;
        return null;
    }

    static void clear() {
        for (Event e : EVENTS) e.parts.forEach(Mixer::silence);
        EVENTS.clear();
        for (Bus b : BUSES.values()) b.holds.clear();
        top = 0;
    }

    // ---- 看的 ----

    public static List<Event> events() {
        return List.copyOf(EVENTS);
    }

    /** 占着声道的、只走时间的、被限流挡掉的（从开游戏起）。 */
    public static int[] counts() {
        return new int[]{real, virtual, refused};
    }

    public static float top() {
        return top;
    }

    /** 原版声音引擎里我们要用的两样，它正在自己的 tick 里。 */
    public interface SoundManagerView {
        void play(SoundInstance s);

        boolean active(SoundInstance s);
    }
}
