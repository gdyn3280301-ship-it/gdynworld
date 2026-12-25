package com.gaodynasty.gdynworld.internal.client.sound;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.asset.AssetSync;
import com.gaodynasty.gdynworld.internal.client.asset.ClientAssets;
import com.gaodynasty.gdynworld.internal.sound.MusicDef;
import com.gaodynasty.gdynworld.internal.sound.SoundDef;
import com.gaodynasty.gdynworld.internal.sound.SoundNet;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * 客户端放音的入口：服务端发来的、客户端脚本要放的都从这里进 {@link Mixer}。脚本包里的还没下载好就先记着，好了再放（一次性的最多等 5 秒）。
 * 背景音乐也在这里，同一时间一首。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientSounds {
    private record Waiting(Mixer.Start start, String bus, long deadline) {}

    /** 等下载的。 */
    private static final List<Waiting> WAITING = new ArrayList<>();
    /** 客户端自己放的循环，句柄往负数走，不和服务端的撞。 */
    private static long next = -1;

    private ClientSounds() {}

    // ---- 声音 ----

    public static void play(SoundNet.Play p) {
        var mc = Minecraft.getInstance();
        if (p.handle() != 0) {
            var old = Mixer.find(p.handle());
            if (old != null) {   // 走近了补发的：已经在响
                old.tune(p.volume(), p.pitch(), p.params());
                return;
            }
            WAITING.removeIf(w -> w.start.handle() == p.handle());
        }
        boolean mine = p.source() == SoundSource.MASTER && p.entity() < 0 && mc.player != null && mc.player.position().distanceToSqr(p.pos()) < 1.0E-4;
        play(new Mixer.Start(p.id(), p.handle(), p.pos(), p.entity(), p.body(), mine, p.event() ? null : p.source(), p.volume(), p.pitch(), p.params()), busOf(p.source()));
    }

    private static String busOf(SoundSource s) {
        return switch (s) {
            case MASTER -> "ui";
            case HOSTILE -> "combat";
            case NEUTRAL, PLAYERS -> "creature";
            case AMBIENT, WEATHER -> "ambient";
            case MUSIC, RECORDS -> "music";
            case VOICE -> "voice";
            default -> "world";
        };
    }

    private static void play(Mixer.Start s, String bus) {
        if (Minecraft.getInstance().level != null && !begin(s, bus)) WAITING.add(new Waiting(s, bus, s.handle() != 0 ? Long.MAX_VALUE : Util.getMillis() + 5000));
    }

    /** 还没下载好返回 false。 */
    private static boolean begin(Mixer.Start s, String bus) {
        SoundDef def = Samples.def(s.id(), s.volume(), bus);
        return def != null && Mixer.start(s, def) != null;
    }

    /** 客户端脚本直接放（只有自己听得见）。{@code pos} 是 null 就不分方位。 */
    public static long play(String id, @Nullable Vec3 pos, int entity, int body, boolean loop, float volume, float pitch, Map<String, Float> params) {
        long handle = loop ? next-- : 0;
        boolean flat = pos == null && entity < 0 && body < 0;
        play(new Mixer.Start(id, handle, pos == null ? Vec3.ZERO : pos, entity, body, flat, null, volume, pitch, params), flat ? "ui" : "world");
        return handle;
    }

    /** 编辑器试听：定义还没存盘。 */
    public static long audition(String id, SoundDef def, Map<String, Float> params, double distance) {
        long handle = def.loop ? next-- : 0;
        Mixer.start(new Mixer.Start(id, handle, ahead(distance), -1, -1, distance <= 0, null, 1, 1, params), def);
        return handle;
    }

    /** 试听的挪远挪近：在镜头前面这么远。 */
    public static void move(long handle, double distance) {
        var e = Mixer.find(handle);
        if (e == null) return;
        e.pos = ahead(distance);
        e.flat = distance <= 0;
    }

    private static Vec3 ahead(double distance) {
        var c = Minecraft.getInstance().gameRenderer.getMainCamera();
        return c.getPosition().add(new Vec3(c.getLookVector()).scale(distance));
    }

    public static void tune(SoundNet.Tune t) {
        tune(t.handle(), t.volume(), t.pitch(), t.params());
    }

    public static void tune(long handle, float volume, float pitch, Map<String, Float> params) {
        var e = Mixer.find(handle);
        if (e != null) e.tune(volume, pitch, params);
        WAITING.replaceAll(w -> {
            var s = w.start;
            if (s.handle() != handle) return w;
            Map<String, Float> all = new HashMap<>(s.params());
            all.putAll(params);
            return new Waiting(new Mixer.Start(s.id(), handle, s.pos(), s.entity(), s.body(), s.flat(), s.source(), volume, pitch, all, s.subtitle()), w.bus, w.deadline);
        });
    }

    public static void stop(long handle) {
        var e = Mixer.find(handle);
        if (e != null) e.end();
        WAITING.removeIf(w -> w.start.handle() == handle);
    }

    /** 脚本声明的声音空位：换成它绑定的那个。 */
    @SubscribeEvent
    static void onRegisteredSound(net.neoforged.neoforge.client.event.sound.PlaySoundEvent event) {
        var original = event.getSound();
        if (original == null || original instanceof Playing || !original.getLocation().getNamespace().equals(GdynWorld.MOD_ID)
                || !original.getLocation().getPath().startsWith("sound_slot_")) return;
        var binding = com.gaodynasty.gdynworld.internal.slot.sound.SoundSlots.binding(original.getLocation());
        String id = binding.getString("sound");
        event.setSound(null);
        if (id.isEmpty()) return;
        original.resolve(Minecraft.getInstance().getSoundManager());   // 解析过才知道音量和音调
        play(new Mixer.Start(id, 0, new Vec3(original.getX(), original.getY(), original.getZ()), -1, -1, original.isRelative(), original.getSource(), original.getVolume(), original.getPitch(), Map.of(),
                binding.getString("subtitle").isBlank() ? null : "subtitles.gdynworld." + original.getLocation().getPath()), busOf(original.getSource()));
    }

    // ---- 背景音乐（同一时间一首；放着时原版音乐让路） ----

    private static final class Music extends AbstractTickableSoundInstance {
        final MusicStream stream;
        float target, step;
        boolean leaving;
        int age;

        Music(MusicStream stream, float volume, int fade) {
            super(SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "music")), SoundSource.MUSIC, RandomSource.create());
            this.stream = stream;
            relative = true;
            attenuation = Attenuation.NONE;
            this.volume = fade > 0 ? 0.001F : volume;
            to(volume, fade);
        }

        void to(float target, int ticks) {
            this.target = target;
            step = Math.abs(target - volume) / Math.max(1, ticks);
        }

        @Override
        public void tick() {
            age++;
            volume = volume < target ? Math.min(target, volume + step) : Math.max(target, volume - step);
            if (leaving && volume <= 0.002F) stop();
        }

        @Override
        public WeighedSoundEvents resolve(SoundManager manager) {
            sound = new Sound(location, ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE, true, false, 16);
            return new WeighedSoundEvents(location, null);
        }

        @Override
        public CompletableFuture<AudioStream> getStream(SoundBufferLibrary library, Sound sound, boolean looping) {
            return CompletableFuture.completedFuture(stream);
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }
    }

    private static @Nullable Music music;
    private static @Nullable String musicId;
    private static float musicVolume;
    private static int musicFade;
    private static boolean opening, opened;
    private static @Nullable String section;
    private static final Map<String, Float> MUSIC_PARAMS = new HashMap<>();

    /** 换背景音乐：{@code fadeTicks} 刻淡入，旧的同样淡出。同一首正在放就只改音量。 */
    public static void music(String id, float volume, int fadeTicks) {
        musicVolume = volume;
        if (id.equals(musicId)) {
            if (music != null) music.to(volume, fadeTicks);
            return;
        }
        stopMusic(fadeTicks);
        Minecraft.getInstance().getMusicManager().stopPlaying();
        musicId = id;
        musicFade = fadeTicks;
        openMusic();
    }

    /** 停背景音乐（淡出），之后原版音乐照常。 */
    public static void stopMusic(int fadeTicks) {
        if (music != null) {
            music.leaving = true;
            music.to(0, fadeTicks);
        }
        music = null;
        musicId = null;
        section = null;
        opening = opened = false;
        MUSIC_PARAMS.clear();
    }

    /** 有没有在放脚本的背景音乐（原版音乐让路用）。 */
    public static boolean musicPlaying() {
        return musicId != null;
    }

    /** 改背景音乐的参数，比如战况多激烈。换歌就忘。 */
    public static void musicParam(String name, float value) {
        MUSIC_PARAMS.put(name, value);
        if (music != null) music.stream.param(name, value);
    }

    /** 换段落，这一小节放完才换。 */
    public static void musicSection(String name) {
        section = name;
        if (music != null) music.stream.section(name);
    }

    /** 正在放哪一段，没在放是 null。 */
    public static @Nullable String musicSection() {
        return music == null ? null : music.stream.playing();
    }

    /** 文件都下载好了才开始。 */
    private static void openMusic() {
        String id = musicId;
        if (id == null || opening || opened) return;
        MusicDef def = musicDef(id);
        if (def == null) return;
        Set<String> need = new HashSet<>();
        def.sections().values().forEach(s -> s.layers().forEach(l -> need.add(l.sound())));
        Map<String, byte[]> outside = new HashMap<>();
        Map<String, ResourceLocation> inside = new HashMap<>();
        for (String f : need) {
            ResourceLocation rl = ResourceLocation.tryParse(f);
            if (rl == null) continue;
            if (AssetSync.external(rl.getNamespace())) {
                String path = AssetSync.key(rl) + ".ogg";
                if (!ClientAssets.exists(path)) path = AssetSync.key(rl) + ".wav";
                if (!ClientAssets.exists(path)) continue;
                byte[] d = ClientAssets.bytes(path);
                if (d == null) return;   // 等下载：每刻再看
                outside.put(f, d);
            } else {
                var events = Minecraft.getInstance().getSoundManager().getSoundEvent(rl);
                inside.put(f, events == null ? Sound.SOUND_LISTER.idToFile(rl) : events.getSound(RandomSource.create()).getPath());
            }
        }
        if (outside.isEmpty() && inside.isEmpty()) {
            opened = true;
            return;
        }
        opening = true;
        String from = section != null && def.sections().containsKey(section) ? section : def.start();
        Map<String, Float> params = Map.copyOf(MUSIC_PARAMS);
        CompletableFuture.supplyAsync(() -> {
            inside.forEach((k, v) -> {
                try (InputStream in = Minecraft.getInstance().getResourceManager().open(v)) {
                    outside.put(k, in.readAllBytes());
                } catch (IOException e) {
                    LogUtils.getLogger().warn("No music file {}", v);
                }
            });
            return new MusicStream(def, outside, from, params);
        }, Util.nonCriticalIoPool()).whenCompleteAsync((stream, error) -> {
            opening = false;
            if (error != null) {
                LogUtils.getLogger().warn("Could not open music {}", id, error);
                opened = true;
                return;
            }
            if (!id.equals(musicId)) {   // 等的时候又换了
                stream.close();
                return;
            }
            opened = true;
            MUSIC_PARAMS.forEach(stream::param);
            if (section != null) stream.section(section);
            music = new Music(stream, musicVolume, musicFade);
            Minecraft.getInstance().getSoundManager().play(music);
        }, Minecraft.getInstance());
    }

    /** 没写过 {@code music} 的就是整首循环；还在下载是 null。 */
    private static @Nullable MusicDef musicDef(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) return MusicDef.plain(id);
        String text;
        if (AssetSync.external(rl.getNamespace())) {
            String path = AssetSync.key(rl) + ".sound.json";
            if (!ClientAssets.exists(path)) return MusicDef.plain(id);
            byte[] b = ClientAssets.bytes(path);
            if (b == null) return null;
            text = new String(b, StandardCharsets.UTF_8);
        } else {
            var r = Minecraft.getInstance().getResourceManager().getResource(rl.withPath("lordera_sounds/" + rl.getPath() + ".json"));
            if (r.isEmpty()) return MusicDef.plain(id);
            try (InputStream in = r.get().open()) {
                text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                return MusicDef.plain(id);
            }
        }
        try {
            MusicDef d = MusicDef.parse(JsonParser.parseString(text).getAsJsonObject());
            return d == null ? MusicDef.plain(id) : d;
        } catch (RuntimeException e) {
            LogUtils.getLogger().warn("Bad music {}: {}", id, e.getMessage());
            return MusicDef.plain(id);
        }
    }

    @SubscribeEvent
    static void onSelectMusic(net.neoforged.neoforge.client.event.SelectMusicEvent event) {
        if (musicId != null) event.setMusic(null);   // 脚本的背景音乐在放：原版不插进来
    }

    // ---- 每刻 ----

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        openMusic();
        // 游戏卡住太久，声音放断了：从断的地方接上（那一段自己放到头的除外）
        if (music != null && music.age > 20 && !Minecraft.getInstance().isPaused() && !Minecraft.getInstance().getSoundManager().isActive(music)) {
            if (music.stream.over()) stopMusic(0);
            else {
                music = null;
                opened = false;
            }
        }
        if (WAITING.isEmpty()) return;
        long now = Util.getMillis();
        List<Waiting> all = new ArrayList<>(WAITING);
        WAITING.clear();
        for (Iterator<Waiting> it = all.iterator(); it.hasNext(); ) {
            Waiting w = it.next();
            if (now <= w.deadline && !begin(w.start, w.bus)) WAITING.add(w);
        }
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        Mixer.clear();
        stopMusic(0);
        WAITING.clear();
    }

    @SubscribeEvent
    static void onClone(ClientPlayerNetworkEvent.Clone event) {
        // 换了维度：那边的都没了，这边的服务端会重新说
        if (event.getOldPlayer().level() != event.getNewPlayer().level()) {
            Mixer.clear();
            WAITING.clear();
        }
    }
}
