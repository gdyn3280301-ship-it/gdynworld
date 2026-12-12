package com.gaodynasty.gdynworld.internal.registry;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Particles;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class GdynParticles {
    public static final DeferredRegister<ParticleType<?>> REGISTER = DeferredRegister.create(Registries.PARTICLE_TYPE, GdynWorld.MOD_ID);

    /** 贴图粒子：贴图按 ID 取（内置资源或外置 {@code server:particles/x}），颜色、大小、寿命、重力、帧数、发光都在参数里。 */
    public static final DeferredHolder<ParticleType<?>, ParticleType<Particles.Sprite>> SPRITE = REGISTER.register("sprite",
            () -> new ParticleType<Particles.Sprite>(false) {
                @Override
                public MapCodec<Particles.Sprite> codec() {
                    return Particles.Sprite.CODEC;
                }

                @Override
                public StreamCodec<? super RegistryFriendlyByteBuf, Particles.Sprite> streamCodec() {
                    return Particles.Sprite.STREAM_CODEC;
                }
            });

    private GdynParticles() {}
}
