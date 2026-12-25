package com.gaodynasty.gdynworld.internal.client.sound;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.sound.SoundDef;
import net.minecraft.Util;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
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
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.CompletableFuture;
import java.util.function.DoubleSupplier;

/** 真占着一个声道的一层声音。多响、在哪都由 {@link Mixer} 每刻填，自己什么都不算。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
final class Playing extends AbstractTickableSoundInstance {
    final Mixer.Event event;
    final Samples.Take take;
    private final @Nullable String subtitle;
    private final SoundDef.@Nullable Grain grain;
    private final DoubleSupplier grainAt;
    /** 从第几秒开始放。 */
    volatile float from;

    Playing(ResourceLocation id, SoundSource source, Mixer.Event event, Samples.Take take, boolean loop, @Nullable String subtitle, SoundDef.@Nullable Grain grain, DoubleSupplier grainAt) {
        super(SoundEvent.createVariableRangeEvent(id), source, RandomSource.create());
        this.event = event;
        this.take = take;
        this.subtitle = subtitle;
        this.grain = grain;
        this.grainAt = grainAt;
        this.looping = loop && grain == null;
        this.delay = 0;
        if (!event.spatial()) {
            relative = true;
            attenuation = Attenuation.NONE;
        }
    }

    void set(float volume, float pitch, Vec3 at) {
        this.volume = volume;
        this.pitch = pitch;
        if (relative) return;
        x = at.x;
        y = at.y;
        z = at.z;
    }

    void end() {
        stop();
    }

    @Override
    public WeighedSoundEvents resolve(SoundManager manager) {
        take.ready();
        Sound s = take.sound();
        sound = grain == null ? s : new Sound(s.getLocation(), s.getVolume(), s.getPitch(), 1, Sound.Type.FILE, true, false, 1_000_000);
        return new WeighedSoundEvents(location, subtitle == null || subtitle.isBlank() ? null : subtitle);
    }

    @Override
    public CompletableFuture<AudioStream> getStream(SoundBufferLibrary library, Sound sound, boolean looping) {
        if (grain != null && take.loaded() != null) return take.loaded().pcm().thenApply(p -> new GrainStream(p, grain.size(), grainAt));
        byte[] data = take.data();
        if (data == null) return super.getStream(library, sound, looping);
        return CompletableFuture.supplyAsync(() -> {
            try {
                return looping ? new LoopingAudioStream(JOrbisAudioStream::new, new ByteArrayInputStream(data)) : new JOrbisAudioStream(new ByteArrayInputStream(data));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, Util.nonCriticalIoPool());
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {}

    /** 音频线程上，刚开始放：跳到该接着的地方。 */
    @SubscribeEvent
    static void onStart(PlaySoundSourceEvent event) {
        if (event.getSound() instanceof Playing p && p.from > 0.03F) {
            AL10.alSourcef(event.getChannel().source, AL11.AL_SEC_OFFSET, p.from);
            AL10.alGetError();
        }
    }
}
