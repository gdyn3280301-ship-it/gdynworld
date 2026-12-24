package com.gaodynasty.gdynworld.internal.client.sound;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.asset.AssetSync;
import com.gaodynasty.gdynworld.internal.client.asset.ClientAssets;
import com.gaodynasty.gdynworld.internal.sound.SoundNet;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.client.sounds.LoopingAudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * 客户端放音：内置的按声音事件 ID 交给原版音效引擎；外置的（{@code local:sounds/x}）从 {@link ClientAssets} 拿 OGG 字节，
 * 用原版的 Vorbis 解码器（{@link JOrbisAudioStream}）流式播放。还没下载好的先记着，下载好（最多等 5 秒）再放。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientSounds {
    /** 循环中的：句柄 → 声音。 */
    private static final Map<Long, Playing> LOOPS = new HashMap<>();
    /** 刚体上循环的，记到服务端说停为止；离得近才真的在放。 */
    private static final Map<Long, SoundNet.Play> ON_BODIES = new HashMap<>();
    /** 等下载的。 */
    private static final List<Waiting> WAITING = new ArrayList<>();

    private record Waiting(SoundNet.Play play, long deadline, @Nullable String subtitle) {}

    private ClientSounds() {}

    public static void play(SoundNet.Play p) {
        if (p.body() >= 0 && p.handle() != 0) {
            ON_BODIES.put(p.handle(), p);
            return;
        }
        play(p, null);
    }

    private static void play(SoundNet.Play p, @Nullable String subtitle) {
        if (!start(p, subtitle)) {
            WAITING.add(new Waiting(p, Util.getMillis() + 5000, subtitle));
        }
    }

    @SubscribeEvent
    static void onRegisteredSound(net.neoforged.neoforge.client.event.sound.PlaySoundEvent event) {
        var original = event.getSound();
        if (original == null || !original.getLocation().getNamespace().equals(GdynWorld.MOD_ID)
                || !original.getLocation().getPath().startsWith("sound_slot_")) {
            return;
        }
        var binding = com.gaodynasty.gdynworld.internal.slot.sound.SoundSlots.binding(original.getLocation());
        String id = binding.getString("sound");
        event.setSound(null);
        if (id.isEmpty()) {
            return;
        }
        // Resolve the vanilla instance first so it exposes the packet's volume and pitch.
        original.resolve(Minecraft.getInstance().getSoundManager());
        var pos = new net.minecraft.world.phys.Vec3(original.getX(), original.getY(), original.getZ());
        play(new SoundNet.Play(0, id, pos, -1, original.getSource(), original.getVolume(), original.getPitch(),
                original.isLooping(), -1), binding.getString("subtitle").isBlank() ? null
                : "subtitles.gdynworld." + original.getLocation().getPath());
    }

    /** 客户端脚本直接放（只有自己听得见）。 */
    public static void play(String id, double x, double y, double z, float volume, float pitch) {
        play(new SoundNet.Play(0, id, new net.minecraft.world.phys.Vec3(x, y, z), -1, SoundSource.MASTER, volume, pitch, false, -1));
    }

    // ---- 背景音乐（同一时间一首；放着时原版音乐让路） ----

    @Nullable
    private static Playing music;
    @Nullable
    private static String musicId;
    @Nullable
    private static SoundNet.Play musicWaiting;
    private static int musicFade;

    /** 换背景音乐：{@code fadeTicks} 刻淡入，旧的同样淡出。同一首正在放就只改音量。 */
    public static void music(String id, float volume, int fadeTicks) {
        if (id.equals(musicId) && music != null && !music.isStopped()) {
            music.fadeTo(volume, fadeTicks);
            return;
        }
        stopMusic(fadeTicks);
        Minecraft mc = Minecraft.getInstance();
        mc.getMusicManager().stopPlaying();
        musicId = id;
        musicFade = fadeTicks;
        musicWaiting = new SoundNet.Play(0, id, net.minecraft.world.phys.Vec3.ZERO, -1, SoundSource.MUSIC, volume, 1.0F, true, -1);
        startMusic();
    }

    /** 停背景音乐（淡出），之后原版音乐照常。 */
    public static void stopMusic(int fadeTicks) {
        if (music != null) {
            music.fadeTo(0, fadeTicks);
            music.stopWhenSilent = true;
        }
        music = null;
        musicId = null;
        musicWaiting = null;
    }

    /** 有没有在放脚本的背景音乐（原版音乐让路用）。 */
    public static boolean musicPlaying() {
        return musicId != null;
    }

    private static void startMusic() {
        SoundNet.Play p = musicWaiting;
        ResourceLocation rl = p == null ? null : ResourceLocation.tryParse(p.id());
        if (rl == null) {
            return;
        }
        byte[] data = null;
        if (AssetSync.external(rl.getNamespace())) {
            data = ClientAssets.bytes(AssetSync.key(rl) + ".ogg");
            if (data == null) {
                return;   // 等下载：每刻再看
            }
        }
        musicWaiting = null;
        Playing s = new Playing(rl, p, null, data, null);
        s.asMusic(p.volume(), musicFade);
        music = s;
        Minecraft.getInstance().getSoundManager().play(s);
    }

    @SubscribeEvent
    static void onSelectMusic(net.neoforged.neoforge.client.event.SelectMusicEvent event) {
        if (musicId != null) {
            event.setMusic(null);   // 脚本的背景音乐在放：原版不插进来
        }
    }

    public static void tune(SoundNet.Tune t) {
        SoundNet.Play p = ON_BODIES.get(t.handle());
        if (p != null) ON_BODIES.put(t.handle(), new SoundNet.Play(p.handle(), p.id(), p.pos(), -1, p.source(), t.volume(), t.pitch(), true, p.body()));
        Playing s = LOOPS.get(t.handle());
        if (s != null) s.tune(t.volume(), t.pitch());
    }

    /** 刚体看得见、听得到的开始放，走远的停。 */
    private static void bodies() {
        var cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        for (var p : ON_BODIES.values()) {
            var pose = com.gaodynasty.gdynworld.internal.client.physics.ClientBodies.shown(p.body(), 1);
            Playing s = LOOPS.get(p.handle());
            boolean on = s != null && !s.isStopped();
            double reach = 16 * Math.max(1, p.volume()) + (on ? 12 : 4);
            boolean near = pose != null && p.volume() > 0.001F && pose.position().distanceToSqr(cam) < reach * reach;
            if (on && !near) {
                LOOPS.remove(p.handle());
                s.end();
            } else if (near && !on) start(p, null);
        }
    }

    public static void stop(long handle) {
        ON_BODIES.remove(handle);
        Playing s = LOOPS.remove(handle);
        if (s != null) {
            s.end();
        }
        WAITING.removeIf(w -> w.play.handle() == handle);
    }

    /** 放出来了返回 true；外置的还没下载好返回 false。 */
    private static boolean start(SoundNet.Play p, @Nullable String subtitle) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return true;
        }
        Entity follow = p.entity() >= 0 ? mc.level.getEntity(p.entity()) : null;
        if (p.entity() >= 0 && follow == null) {
            return true;   // 实体不在客户端：不放
        }
        byte[] data = null;
        ResourceLocation rl = ResourceLocation.tryParse(p.id());
        if (rl == null) {
            return true;
        }
        if (AssetSync.external(rl.getNamespace())) {
            data = ClientAssets.bytes(AssetSync.key(rl) + ".ogg");
            if (data == null) {
                return !ClientAssets.exists(AssetSync.key(rl) + ".ogg");   // 没这个文件就算了，有就等下载
            }
        }
        Playing s = new Playing(rl, p, follow, data, subtitle);
        if (p.handle() != 0) {
            Playing old = LOOPS.put(p.handle(), s);
            if (old != null) {
                old.end();
            }
        }
        mc.getSoundManager().play(s);
        return true;
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        if (musicWaiting != null) {
            startMusic();
        }
        if (!ON_BODIES.isEmpty() && Minecraft.getInstance().level != null) bodies();
        if (WAITING.isEmpty()) {
            return;
        }
        long now = Util.getMillis();
        for (Iterator<Waiting> it = WAITING.iterator(); it.hasNext(); ) {
            Waiting w = it.next();
            if (now > w.deadline || start(w.play, w.subtitle)) {
                it.remove();
            }
        }
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        LOOPS.values().forEach(Playing::end);
        LOOPS.clear();
        ON_BODIES.clear();
        stopMusic(0);
        WAITING.clear();
    }

    /** 一个声音：可以跟着实体、可以循环；外置的自己给音频流。 */
    private static final class Playing extends AbstractTickableSoundInstance {
        @Nullable private final Entity follow;
        @Nullable private final byte[] data;
        @Nullable private final String subtitle;
        private final ResourceLocation id;
        private final int body;
        private float wantVolume = -1, wantPitch;
        private float fadeFrom, fadeTarget = -1;
        private int fadeTicks, fadeAge;
        boolean stopWhenSilent;

        /** 当背景音乐：不分方位，从静音淡入。 */
        void asMusic(float target, int fade) {
            relative = true;
            x = y = z = 0;
            attenuation = Attenuation.NONE;
            volume = fade > 0 ? 0.001F : target;
            fadeTo(target, fade);
        }

        void tune(float volume, float pitch) {
            wantVolume = volume;
            wantPitch = pitch;
        }

        /** 音量在 {@code ticks} 刻里渐变到 {@code target}。 */
        void fadeTo(float target, int ticks) {
            fadeFrom = volume;
            fadeTarget = target;
            fadeTicks = Math.max(1, ticks);
            fadeAge = 0;
        }

        Playing(ResourceLocation id, SoundNet.Play p, @Nullable Entity follow, @Nullable byte[] data, @Nullable String subtitle) {
            super(SoundEvent.createVariableRangeEvent(id), p.source(), RandomSource.create());
            this.id = id;
            this.body = p.body();
            this.follow = follow;
            this.data = data;
            this.subtitle = subtitle;
            this.volume = p.volume();
            this.pitch = p.pitch();
            this.looping = p.loop();
            this.delay = 0;
            this.relative = p.source() == SoundSource.MASTER && p.entity() < 0 && Minecraft.getInstance().player != null
                    && Minecraft.getInstance().player.position().distanceToSqr(p.pos()) < 1.0E-4;
            this.x = follow != null ? follow.getX() : p.pos().x;
            this.y = follow != null ? follow.getY() : p.pos().y;
            this.z = follow != null ? follow.getZ() : p.pos().z;
            if (relative) {
                x = y = z = 0;
                attenuation = Attenuation.NONE;
            }
        }

        @Override
        public WeighedSoundEvents resolve(SoundManager manager) {
            if (data == null) {
                return super.resolve(manager);
            }
            this.sound = new Sound(id, ConstantFloat.of(1.0F), ConstantFloat.of(1.0F), 1, Sound.Type.FILE, true, false, 16);
            return new WeighedSoundEvents(id, subtitle == null || subtitle.isBlank() ? null : subtitle);
        }

        @Override
        public CompletableFuture<AudioStream> getStream(SoundBufferLibrary library, Sound sound, boolean looping) {
            if (data == null) {
                return super.getStream(library, sound, looping);
            }
            return CompletableFuture.supplyAsync(() -> {
                try {
                    return looping ? new LoopingAudioStream(JOrbisAudioStream::new, new ByteArrayInputStream(data))
                            : new JOrbisAudioStream(new ByteArrayInputStream(data));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }, Util.nonCriticalIoPool());
        }

        @Override
        public void tick() {
            if (fadeTarget >= 0) {
                fadeAge++;
                float t = Math.min(1, fadeAge / (float) fadeTicks);
                volume = Math.max(0.001F, fadeFrom + (fadeTarget - fadeFrom) * t);
                if (t >= 1) {
                    fadeTarget = -1;
                    if (stopWhenSilent && volume <= 0.002F) {
                        stop();
                        return;
                    }
                }
            } else if (stopWhenSilent) {
                stop();
                return;
            }
            if (wantVolume >= 0) {
                volume += (wantVolume - volume) * 0.4F;
                pitch += (wantPitch - pitch) * 0.4F;
            }
            if (body >= 0) {
                var pose = com.gaodynasty.gdynworld.internal.client.physics.ClientBodies.shown(body, 1);
                if (pose == null) {
                    stop();
                    return;
                }
                x = pose.position().x;
                y = pose.position().y;
                z = pose.position().z;
            }
            if (follow != null) {
                if (follow.isRemoved()) {
                    stop();
                    return;
                }
                x = follow.getX();
                y = follow.getY();
                z = follow.getZ();
            }
        }

        void end() {
            stop();
        }
    }
}
