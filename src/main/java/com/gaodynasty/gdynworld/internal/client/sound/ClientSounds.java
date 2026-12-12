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
 * 客户端放音：内置的按声音事件 ID 交给原版音效引擎；外置的（{@code server:sounds/x}）从 {@link ClientAssets} 拿 OGG 字节，
 * 用原版的 Vorbis 解码器（{@link JOrbisAudioStream}）流式播放。还没下载好的先记着，下载好（最多等 5 秒）再放。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientSounds {
    /** 循环中的：句柄 → 声音。 */
    private static final Map<Long, Playing> LOOPS = new HashMap<>();
    /** 等下载的。 */
    private static final List<Waiting> WAITING = new ArrayList<>();

    private record Waiting(SoundNet.Play play, long deadline, @Nullable String subtitle) {}

    private ClientSounds() {}

    public static void play(SoundNet.Play p) {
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
                original.isLooping(), 0), binding.getString("subtitle").isBlank() ? null
                : "subtitles.gdynworld." + original.getLocation().getPath());
    }

    /** 客户端脚本直接放（只有自己听得见）。 */
    public static void play(String id, double x, double y, double z, float volume, float pitch) {
        play(new SoundNet.Play(0, id, new net.minecraft.world.phys.Vec3(x, y, z), -1, SoundSource.MASTER, volume, pitch, false, 0));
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
        musicWaiting = new SoundNet.Play(0, id, net.minecraft.world.phys.Vec3.ZERO, -1, SoundSource.MUSIC, volume, 1.0F, true, 0);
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
        if (rl.getNamespace().equals(AssetSync.NAMESPACE)) {
            data = ClientAssets.bytes(rl.getPath() + ".ogg");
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

    public static void stop(long handle) {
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
        if (rl.getNamespace().equals(AssetSync.NAMESPACE)) {
            data = ClientAssets.bytes(rl.getPath() + ".ogg");
            if (data == null) {
                return !ClientAssets.exists(rl.getPath() + ".ogg");   // 没这个文件就算了，有就等下载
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
        stopMusic(0);
        WAITING.clear();
    }

    /** 一个声音：可以跟着实体、可以循环；外置的自己给音频流。 */
    private static final class Playing extends AbstractTickableSoundInstance {
        @Nullable private final Entity follow;
        @Nullable private final byte[] data;
        @Nullable private final String subtitle;
        private final ResourceLocation id;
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
