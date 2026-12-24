package com.gaodynasty.gdynworld.internal.fx;

import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.Sounds;
import com.gaodynasty.gdynworld.api.script.Vfx;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/** 组合特效的每一层最后放到哪去：平时是服务端发给附近的人（{@link Server}），编辑器里是只在自己电脑上放。 */
public interface VfxOut {
    void later(Vfx.Handle handle, double seconds, Runnable what);

    /** 光束两头都有，别的只看 {@code pos} / {@code entity}（两个里实体优先）。 */
    void shader(Vfx.Handle handle, String id, Shaders.Look look, Vec3 pos, @Nullable Entity entity, Vec3 end, @Nullable Entity endEntity);

    /** @param seconds 小于 0 一直喷 */
    void emitter(Vfx.Handle handle, EmitterSpec spec, double seconds, Vec3 pos, Vector3f direction, @Nullable Entity entity, float y, Vec3 end, @Nullable Entity endEntity);

    void particle(ParticleOptions particle, Vec3 pos, int count, Vec3 spread, double speed);

    /** @param loop 跟着实体循环放 {@code seconds} 秒 */
    void sound(Vfx.Handle handle, String id, SoundSource source, float volume, float pitch, Vec3 pos, @Nullable Entity entity, boolean loop, double seconds);

    void shake(Vec3 pos, double radius, double seconds, double strength);

    record Server(ServerLevel level) implements VfxOut {
        @Override
        public void later(Vfx.Handle handle, double seconds, Runnable what) { Gdyn.later(level, (int) Math.round(seconds * 20), what); }

        @Override
        public void shader(Vfx.Handle handle, String id, Shaders.Look look, Vec3 pos, @Nullable Entity entity, Vec3 end, @Nullable Entity endEntity) {
            long h;
            if (Shaders.shapeOf(look) != Shaders.Shape.BEAM) h = entity != null ? Shaders.on(entity, id, look) : Shaders.at(level, pos, id, look);
            else if (entity != null) h = endEntity != null ? Shaders.beam(entity, endEntity, id, look) : Shaders.beam(entity, end, id, look);
            else h = Shaders.beam(level, pos, end, id, look);
            handle.onStop(() -> Shaders.stop(level, h));
        }

        @Override
        public void emitter(Vfx.Handle handle, EmitterSpec spec, double seconds, Vec3 pos, Vector3f direction, @Nullable Entity entity, float y, Vec3 end, @Nullable Entity endEntity) {
            long h = EmitterNet.play(level, spec, seconds, pos, direction, entity, y, end, endEntity);
            handle.onStop(() -> EmitterNet.stop(h));
        }

        @Override
        public void particle(ParticleOptions particle, Vec3 pos, int count, Vec3 spread, double speed) {
            level.sendParticles(particle, pos.x, pos.y, pos.z, count, spread.x, spread.y, spread.z, speed);
        }

        @Override
        public void sound(Vfx.Handle handle, String id, SoundSource source, float volume, float pitch, Vec3 pos, @Nullable Entity entity, boolean loop, double seconds) {
            if (entity != null && loop) {
                long h = Sounds.loop(entity, id, volume, pitch, seconds);
                handle.onStop(() -> Sounds.stop(level, h));
            } else if (entity != null) Sounds.on(entity, id, source, volume, pitch);
            else Sounds.at(level, pos, id, source, volume, pitch);
        }

        @Override
        public void shake(Vec3 pos, double radius, double seconds, double strength) { Vfx.shake(level, pos, radius, seconds, strength); }
    }
}
