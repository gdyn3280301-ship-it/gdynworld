package com.gaodynasty.gdynworld.internal.client.sound;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.asset.AssetSync;
import com.gaodynasty.gdynworld.internal.client.asset.ClientAssets;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.gaodynasty.gdynworld.internal.sound.Pcm;
import com.gaodynasty.gdynworld.internal.sound.SoundDef;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.audio.SoundBuffer;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.shorts.ShortArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.BufferUtils;

import javax.sound.sampled.AudioFormat;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.SoftReference;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 声音事件的定义和采样从哪来：脚本包里的（跟别的素材一样按需下载）、资源包里的、现场合成的。短的整个解开放进声卡，
 * 这样能从中间接着放、不占流式声道，双声道的自动混成单声道（不然没有方位）；长的边放边解。
 */
public final class Samples {
    /** 我们自己解的采样在原版缓存里用这个命名空间。 */
    public static final String SPACE = "gdynsound";
    private static final int LONG_BYTES = 400 * 1024;
    private static final org.slf4j.Logger LOGGER = LogUtils.getLogger();

    /**
     * 一条可以放的采样。
     *
     * @param sound 交给原版的
     * @param data 边放边解的外置文件，其余是 null
     */
    record Take(Sound sound, float volume, float pitch, @Nullable Loaded loaded, byte @Nullable [] data, float length) {
        /** 多少秒，还不知道是 -1。 */
        float seconds() {
            return loaded != null ? loaded.seconds : length;
        }

        /** 重载过音效以后再放：把自己登记回去。 */
        void ready() {
            if (loaded != null) LOADED.putIfAbsent(sound.getLocation(), loaded);
        }

        /** 能不能从中间接着放。 */
        boolean seeks() {
            return loaded != null;
        }
    }

    static final class Loaded {
        private final Callable<Pcm> from;
        private SoftReference<Pcm> kept = new SoftReference<>(null);
        private CompletableFuture<Pcm> loading;
        volatile float seconds = -1;
        volatile boolean failed;

        Loaded(Callable<Pcm> from) {
            this.from = from;
        }

        synchronized CompletableFuture<Pcm> pcm() {
            Pcm have = kept.get();
            if (have != null) return CompletableFuture.completedFuture(have);
            if (loading != null) return loading;
            CompletableFuture<Pcm> f = loading = CompletableFuture.supplyAsync(() -> {
                try {
                    return from.call();
                } catch (Exception e) {
                    throw new CompletionException(e);
                }
            }, Workers.background());
            f.whenComplete((p, e) -> {
                synchronized (this) {
                    loading = null;
                    if (p != null) {
                        kept = new SoftReference<>(p);
                        seconds = p.seconds();
                    } else failed = true;
                }
            });
            return f;
        }
    }

    private static final Map<ResourceLocation, Loaded> LOADED = new ConcurrentHashMap<>();
    /** 定义：脚本包的按内容哈希记，资源包的按 ID 记。 */
    private static final Map<String, SoundDef> DEFS = new HashMap<>();
    private static final Set<String> WARNED = new HashSet<>();
    private static final Map<String, String> ERRORS = new HashMap<>();

    private Samples() {}

    /** 原版重载音效时一起扔掉。 */
    public static void clear() {
        LOADED.keySet().removeIf(k -> k.getPath().startsWith("res/"));
        DEFS.clear();
        WARNED.clear();
    }

    // ---- 定义 ----

    /** 找一个声音事件；还在下载是 null。没写过定义的 ID 当成单个声音。 */
    static @Nullable SoundDef def(String id, float volume, String bus) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) return SoundDef.plain(id, volume, bus);
        String key, text;
        if (AssetSync.external(rl.getNamespace())) {
            String path = AssetSync.key(rl) + ".sound.json";
            if (!ClientAssets.exists(path)) return SoundDef.plain(id, volume, bus);
            key = ClientAssets.hash(path);
            SoundDef d = DEFS.get(key);
            if (d != null) return d;
            byte[] b = ClientAssets.bytes(path);
            if (b == null) return null;
            text = new String(b, StandardCharsets.UTF_8);
        } else {
            key = id;
            SoundDef d = DEFS.get(key);
            if (d != null) return d;
            var r = Minecraft.getInstance().getResourceManager().getResource(rl.withPath("lordera_sounds/" + rl.getPath() + ".json"));
            if (r.isEmpty()) return SoundDef.plain(id, volume, bus);
            try (InputStream in = r.get().open()) {
                text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                return SoundDef.plain(id, volume, bus);
            }
        }
        SoundDef d;
        try {
            d = SoundDef.parse(JsonParser.parseString(text).getAsJsonObject());
            ERRORS.remove(id);
        } catch (RuntimeException e) {
            LOGGER.warn("Bad sound event {}: {}", id, e.getMessage());
            ERRORS.put(id, String.valueOf(e.getMessage()));
            d = SoundDef.plain(id, volume, bus);
        }
        DEFS.put(key, d);
        return d;
    }

    /** 写错了的声音事件和错在哪。 */
    public static Map<String, String> errors() {
        return Map.copyOf(ERRORS);
    }

    // ---- 采样 ----

    /** 还在下载是 {@code null}；根本没有这个声音抛 {@link IllegalArgumentException}。 */
    static @Nullable Take take(SoundDef.Sample s, boolean mono, RandomSource random) {
        if (s.synth() != null) {
            var synth = s.synth();
            return own("synth/" + Integer.toHexString(synth.hashCode()), s, synth::render, mono);
        }
        ResourceLocation rl = ResourceLocation.tryParse(s.id());
        if (rl == null) throw missing(s.id());
        if (AssetSync.external(rl.getNamespace())) {
            String path = AssetSync.key(rl) + ".ogg";
            boolean wav = !ClientAssets.exists(path);
            if (wav) path = AssetSync.key(rl) + ".wav";
            String hash = ClientAssets.hash(path);
            if (hash == null) throw missing(s.id());
            var had = LOADED.get(key(hash, mono));
            if (had != null) return new Take(sound(key(hash, mono), false), s.volume(), s.pitch(), had, null, -1);
            byte[] data = ClientAssets.bytes(path);
            if (data == null) return null;
            if (!wav && data.length > LONG_BYTES) return new Take(sound(rl, true), s.volume(), s.pitch(), null, data, length(data));
            return own(hash, s, wav ? () -> Pcm.wav(data) : () -> ogg(new ByteArrayInputStream(data)), mono);
        }
        var events = Minecraft.getInstance().getSoundManager().getSoundEvent(rl);
        Sound one = events == null ? null : events.getSound(random);
        if (one == SoundManager.EMPTY_SOUND) one = null;
        if (one == null) {
            if (Minecraft.getInstance().getResourceManager().getResource(Sound.SOUND_LISTER.idToFile(rl)).isEmpty()) throw missing(s.id());
            one = sound(rl, false);
        }
        float v = s.volume() * one.getVolume().sample(random), p = s.pitch() * one.getPitch().sample(random);
        if (one.shouldStream()) return new Take(sound(one.getLocation(), true), v, p, null, null, -1);
        ResourceLocation file = one.getPath();
        return own("res/" + file.getNamespace() + "/" + file.getPath(), new SoundDef.Sample(s.id(), null, v, p, 1), () -> {
            try (InputStream in = Minecraft.getInstance().getResourceManager().open(file)) {
                return ogg(in);
            }
        }, mono);
    }

    private static IllegalArgumentException missing(String id) {
        if (WARNED.add(id)) LOGGER.warn("No sound {}", id);
        return new IllegalArgumentException(id);
    }

    private static ResourceLocation key(String name, boolean mono) {
        return ResourceLocation.fromNamespaceAndPath(SPACE, name + (mono ? "/one" : "/all"));
    }

    private static Take own(String name, SoundDef.Sample s, Callable<Pcm> from, boolean mono) {
        ResourceLocation key = key(name, mono);
        Loaded l = LOADED.computeIfAbsent(key, k -> new Loaded(mono ? () -> from.call().mono() : from));
        l.pcm();
        return new Take(sound(key, false), s.volume(), s.pitch(), l, null, -1);
    }

    /** 原版按 {@code 16 × 音量} 线性减；远近我们自己算，所以给它一个大得没影响的距离。 */
    private static Sound sound(ResourceLocation at, boolean stream) {
        return new Sound(at, ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE, stream, false, 1_000_000);
    }

    /** 原版要声音数据时，我们自己解的那些从这里给。 */
    public static CompletableFuture<SoundBuffer> buffer(ResourceLocation path) {
        String p = path.getPath();
        Loaded l = LOADED.get(path.withPath(p.substring("sounds/".length(), p.length() - ".ogg".length())));
        if (l == null) return CompletableFuture.failedFuture(new IOException("gone: " + path));
        return l.pcm().thenApply(pcm -> {
            var out = BufferUtils.createByteBuffer(pcm.data().length * 2);
            out.asShortBuffer().put(pcm.data());
            return new SoundBuffer(out, new AudioFormat(pcm.rate(), 16, pcm.channels(), true, false));
        });
    }

    public static Pcm ogg(InputStream in) throws IOException {
        try (var s = new JOrbisAudioStream(in)) {
            var f = s.getFormat();
            ShortArrayList out = new ShortArrayList(1 << 16);
            while (s.readChunk(v -> out.add((short) Math.clamp((int) (v * 32767.5F - 0.5F), -32768, 32767)))) {}
            return new Pcm(out.toShortArray(), f.getChannels(), (int) f.getSampleRate());
        }
    }

    /** OGG 有多长：最后一页写着一共多少帧。 */
    private static float length(byte[] d) {
        if (d.length < 48) return -1;
        int rate = d[40] & 0xFF | (d[41] & 0xFF) << 8 | (d[42] & 0xFF) << 16;
        for (int i = d.length - 27; i > 0; i--) {
            if (d[i] != 'O' || d[i + 1] != 'g' || d[i + 2] != 'g' || d[i + 3] != 'S') continue;
            long n = 0;
            for (int k = 7; k >= 0; k--) n = n << 8 | d[i + 6 + k] & 0xFF;
            return rate <= 0 || n <= 0 ? -1 : n / (float) rate;
        }
        return -1;
    }
}
