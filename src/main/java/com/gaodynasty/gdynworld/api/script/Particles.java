package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.registry.GdynParticles;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 粒子库（服务端调，走原版的粒子包）。两种：
 * <ul>
 *   <li><b>原版 / 模组注册的粒子</b>：按 ID，{@link #of}（只认不带参数的那种，比如 {@code minecraft:flame}）。</li>
 *   <li><b>贴图粒子</b> {@link #sprite}：贴图内置外置写法一样——内置 {@code 命名空间:路径}（= 资源包 {@code textures/路径.png}），
 *       外置 {@code local:particles/名字}（服务端 {@code gdynworld/packs/local/assets/particles/名字.png}，第一次用时客户端下载）。
 *       竖着排的多帧贴图写 {@code frames}，按寿命播放。</li>
 * </ul>
 * <pre>{@code
 * Particles.send(level, Particles.sprite("local:particles/spark").color(0xFFFF8844).size(0.3F).life(16).glowing(), pos, 20, 0.5, 0.05);
 * }</pre>
 */
public final class Particles {
    private Particles() {}

    /** 按 ID 取一个不带参数的粒子（没有或要参数返回 null）。 */
    @Nullable
    public static ParticleOptions of(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        ParticleType<?> t = rl == null ? null : BuiltInRegistries.PARTICLE_TYPE.get(rl);
        return t instanceof SimpleParticleType s ? s : null;
    }

    /** 一种贴图粒子（链式改参数，不可变）。 */
    public static Sprite sprite(String texture) {
        return new Sprite(texture, 0xFFFFFFFF, 0.25F, 20, 0F, 1, false, true, 0F);
    }

    /** 在一点附近撒 {@code count} 个：{@code spread} 每轴的散布（格），{@code speed} 随机速度。 */
    public static void send(ServerLevel level, ParticleOptions p, Vec3 pos, int count, double spread, double speed) {
        level.sendParticles(p, pos.x, pos.y, pos.z, count, spread, spread, spread, speed);
    }

    public static void send(ServerLevel level, ParticleOptions p, Vec3 pos, int count, double dx, double dy, double dz, double speed) {
        level.sendParticles(p, pos.x, pos.y, pos.z, count, dx, dy, dz, speed);
    }

    /** 沿一条线均匀撒（拖尾、射线）。 */
    public static void line(ServerLevel level, ParticleOptions p, Vec3 from, Vec3 to, double perBlock) {
        int n = Math.max(1, (int) Math.ceil(from.distanceTo(to) * perBlock));
        for (int i = 0; i <= n; i++) {
            Vec3 at = from.lerp(to, i / (double) n);
            level.sendParticles(p, at.x, at.y, at.z, 1, 0, 0, 0, 0);
        }
    }

    /**
     * 贴图粒子的参数。{@code color} 是 ARGB（{@code 0xFFRRGGBB}，透明度也算）；{@code size} 半边长（格）；{@code life} 刻；
     * {@code gravity} 每刻往下的加速度（负数往上飘）；{@code frames} 竖排帧数；{@code glow} 发光（叠加混合、不受光照）；
     * {@code fade} 最后三分之一淡出；{@code spin} 每刻转多少弧度。
     */
    public record Sprite(String texture, int color, float size, int life, float gravity, int frames, boolean glow, boolean fade, float spin)
            implements ParticleOptions {
        public static final MapCodec<Sprite> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.fieldOf("texture").forGetter(s -> s.texture),
                Codec.INT.optionalFieldOf("color", 0xFFFFFFFF).forGetter(s -> s.color),
                Codec.FLOAT.optionalFieldOf("size", 0.25F).forGetter(s -> s.size),
                Codec.INT.optionalFieldOf("life", 20).forGetter(s -> s.life),
                Codec.FLOAT.optionalFieldOf("gravity", 0F).forGetter(s -> s.gravity),
                Codec.INT.optionalFieldOf("frames", 1).forGetter(s -> s.frames),
                Codec.BOOL.optionalFieldOf("glow", false).forGetter(s -> s.glow),
                Codec.BOOL.optionalFieldOf("fade", true).forGetter(s -> s.fade),
                Codec.FLOAT.optionalFieldOf("spin", 0F).forGetter(s -> s.spin)
        ).apply(i, Sprite::new));
        public static final StreamCodec<RegistryFriendlyByteBuf, Sprite> STREAM_CODEC = StreamCodec.of(
                (buf, s) -> {
                    buf.writeUtf(s.texture, 256);
                    buf.writeInt(s.color);
                    buf.writeFloat(s.size);
                    buf.writeVarInt(s.life);
                    buf.writeFloat(s.gravity);
                    buf.writeVarInt(s.frames);
                    buf.writeByte((s.glow ? 1 : 0) | (s.fade ? 2 : 0));
                    buf.writeFloat(s.spin);
                },
                buf -> {
                    String t = buf.readUtf(256);
                    int c = buf.readInt();
                    float size = buf.readFloat();
                    int life = buf.readVarInt();
                    float g = buf.readFloat();
                    int frames = buf.readVarInt();
                    int flags = buf.readByte();
                    return new Sprite(t, c, size, life, g, frames, (flags & 1) != 0, (flags & 2) != 0, buf.readFloat());
                });

        public Sprite color(int argb) { return new Sprite(texture, (argb >>> 24) == 0 ? argb | 0xFF000000 : argb, size, life, gravity, frames, glow, fade, spin); }
        public Sprite size(float s) { return new Sprite(texture, color, s, life, gravity, frames, glow, fade, spin); }
        public Sprite life(int ticks) { return new Sprite(texture, color, size, Math.max(1, ticks), gravity, frames, glow, fade, spin); }
        public Sprite gravity(float g) { return new Sprite(texture, color, size, life, g, frames, glow, fade, spin); }
        public Sprite frames(int n) { return new Sprite(texture, color, size, life, gravity, Math.max(1, n), glow, fade, spin); }
        public Sprite glowing() { return new Sprite(texture, color, size, life, gravity, frames, true, fade, spin); }
        public Sprite noFade() { return new Sprite(texture, color, size, life, gravity, frames, glow, false, spin); }
        public Sprite spin(float radPerTick) { return new Sprite(texture, color, size, life, gravity, frames, glow, fade, radPerTick); }

        @Override
        public ParticleType<?> getType() {
            return GdynParticles.SPRITE.get();
        }
    }
}
