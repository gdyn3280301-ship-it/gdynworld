package com.gaodynasty.gdynworld.api.script;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * 现成的组合特效（着色器 + 粒子 + 音效），写逻辑时一行调用，不用懂着色器。都在服务端调，附近的玩家都看得见。
 * <pre>{@code
 * Vfx.charge(boss, 2.0, 0x8E5BFF);                          // 蓄力 2 秒：身上漩涡把空气往里吸
 * Vfx.slam(level, boss.position(), 6, 0xFF453A);            // 砸地：地面冲击波 + 空气扭曲 + 屏幕震荡
 * Vfx.Handle shield = Vfx.shield(boss, 2.5, 0x4DB8FF);      // 护盾：一直挂着
 * shield.stop();                                            // 撤掉
 * Vfx.lightning(level, sky, target.position(), 0xB8E1FF);   // 天上劈下一道闪电
 * Vfx.beam(boss, target, 1.5, 0xFF2D55);                    // 1.5 秒的激光，两头跟着动
 * }</pre>
 * 颜色写 RGB（{@code 0xFF453A}）。想自己组合就直接用 {@link Shaders}（{@code at} / {@code on} / {@code beam} / {@code screen}）。
 */
public final class Vfx {
    private Vfx() {}

    /** 一个组合特效的句柄（一直挂着的那种），{@link #stop()} 撤掉。 */
    public record Handle(ServerLevel level, long[] parts) {
        public void stop() {
            for (long h : parts) {
                Shaders.stop(level, h);
            }
        }
    }

    private static ServerLevel level(Entity e) {
        return (ServerLevel) e.level();
    }

    // ---- 一次性的 ----

    /** 蓄力：身上一团漩涡把周围的空气往里吸，粒子往里收，最后一下闪光。 */
    public static void charge(Entity e, double seconds, int color) {
        ServerLevel level = level(e);
        float h = e.getBbHeight();
        Shaders.on(e, "gdynworld:vortex", Shaders.billboard(h * 1.2).seconds(seconds).y(h * 0.5).param(0, 3.0).param(1, 1.5));
        Shaders.on(e, "gdynworld:glow", Shaders.billboard(h * 0.8).seconds(seconds).y(h * 0.5).color(color).param(0, 3.0));
        Shaders.on(e, "gdynworld:magic_circle", Shaders.ground(h * 1.5).seconds(seconds).color(color).param(0, 0.6));
        Vec3 c = e.position().add(0, h * 0.5, 0);
        level.sendParticles(ParticleTypes.PORTAL, c.x, c.y, c.z, 60, h, h, h, 1.2);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.BEACON_POWER_SELECT, SoundSource.HOSTILE, 1.0F, 0.6F);
    }

    /** 砸地：地上一圈冲击波、空气被压扁的扭曲环、尘土和碎块，附近的玩家屏幕震一下。 */
    public static void slam(ServerLevel level, Vec3 pos, double radius, int color) {
        Shaders.at(level, pos, "gdynworld:shockwave", Shaders.ground(radius).seconds(0.6).color(color).param(0, 0.18));
        Shaders.at(level, pos.add(0, 1, 0), "gdynworld:shock_distort", Shaders.billboard(radius).seconds(0.5).param(0, 26));
        level.sendParticles(ParticleTypes.EXPLOSION, pos.x, pos.y + 0.3, pos.z, 6, radius * 0.4, 0.2, radius * 0.4, 0.0);
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, pos.x, pos.y + 0.2, pos.z, 30, radius * 0.5, 0.1, radius * 0.5, 0.02);
        level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.2F, 0.7F);
        shake(level, pos, radius * 2.5, 0.5, 10);
    }

    /** 爆炸：火团、扭曲冲击环、地面环、火焰和浓烟，附近屏幕震荡。 */
    public static void explosion(ServerLevel level, Vec3 pos, double radius, int color) {
        Shaders.at(level, pos.add(0, radius * 0.4, 0), "gdynworld:fireball", Shaders.billboard(radius).seconds(0.9).color(color).param(0, 3));
        Shaders.at(level, pos.add(0, 0.5, 0), "gdynworld:shock_distort", Shaders.billboard(radius * 1.6).seconds(0.6).param(0, 30));
        Shaders.at(level, pos, "gdynworld:shockwave", Shaders.ground(radius * 1.8).seconds(0.7).color(color));
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, pos.x, pos.y + 0.5, pos.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.FLAME, pos.x, pos.y + 0.5, pos.z, 40, radius * 0.3, radius * 0.3, radius * 0.3, 0.12);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, pos.x, pos.y + 0.5, pos.z, 25, radius * 0.4, radius * 0.4, radius * 0.4, 0.05);
        level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.5F, 0.9F);
        shake(level, pos, radius * 3, 0.6, 14);
    }

    /** 闪电：一道弯曲分叉的闪电劈下来，落点闪光、冲击环，带雷声（不点火、不伤害，伤害由逻辑自己算）。 */
    public static void lightning(ServerLevel level, Vec3 from, Vec3 to, int color) {
        Shaders.beam(level, from, to, "gdynworld:lightning", Shaders.beam(1.2).seconds(0.4).color(color).param(0, 0.25).param(1, 14));
        Shaders.at(level, to.add(0, 0.5, 0), "gdynworld:glow", Shaders.billboard(1.8).seconds(0.4).color(color));
        Shaders.at(level, to, "gdynworld:shockwave", Shaders.ground(3).seconds(0.4).color(color));
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, to.x, to.y + 0.3, to.z, 30, 0.6, 0.3, 0.6, 0.3);
        level.playSound(null, to.x, to.y, to.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.WEATHER, 1.5F, 1.0F);
        level.playSound(null, to.x, to.y, to.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 0.8F, 1.2F);
    }

    /** 激光：从实体到目标的一道能量光束（两头都跟着动），持续 {@code seconds} 秒。 */
    public static Handle beam(Entity from, Entity to, double seconds, int color) {
        long a = Shaders.beam(from, to, "gdynworld:energy_beam", Shaders.beam(0.35).seconds(seconds).y(from.getBbHeight() * 0.6).color(color));
        long b = Shaders.on(to, "gdynworld:glow", Shaders.billboard(1).seconds(seconds).y(to.getBbHeight() * 0.6).color(color).param(0, 4));
        level(from).playSound(null, from.getX(), from.getY(), from.getZ(), SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE, 1.0F, 1.6F);
        return new Handle(level(from), new long[] {a, b});
    }

    /** 两个点之间的激光（比如从天上照下来）。 */
    public static void beam(ServerLevel level, Vec3 from, Vec3 to, double seconds, int color) {
        Shaders.beam(level, from, to, "gdynworld:energy_beam", Shaders.beam(0.5).seconds(seconds).color(color));
        Shaders.at(level, to.add(0, 0.3, 0), "gdynworld:glow", Shaders.billboard(1.5).seconds(seconds).color(color).param(0, 4));
    }

    /** 斩击：实体面前一道月牙形的刀光横扫，带扫击粒子和声音。 */
    public static void slash(Entity e, double radius, int color) {
        ServerLevel level = level(e);
        Vec3 c = e.position().add(e.getLookAngle().multiply(1, 0, 1).normalize().scale(radius * 0.4)).add(0, e.getBbHeight() * 0.5, 0);
        Shaders.at(level, c, "gdynworld:slash", Shaders.ground(radius).seconds(0.25).color(color));
        level.sendParticles(ParticleTypes.SWEEP_ATTACK, c.x, c.y, c.z, 3, radius * 0.3, 0.1, radius * 0.3, 0);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.HOSTILE, 1.0F, 0.8F);
    }

    /** 传送：原地一个漩涡把人吸走、终点一闪（调用方自己把实体传过去）。 */
    public static void teleport(Entity e, Vec3 to, int color) {
        ServerLevel level = level(e);
        Vec3 from = e.position();
        float h = e.getBbHeight();
        Shaders.at(level, from.add(0, h * 0.5, 0), "gdynworld:vortex", Shaders.billboard(h).seconds(0.6).param(0, 4));
        Shaders.at(level, to.add(0, h * 0.5, 0), "gdynworld:glow", Shaders.billboard(h).seconds(0.5).color(color).param(0, 5));
        Shaders.at(level, to, "gdynworld:shockwave", Shaders.ground(2).seconds(0.4).color(color));
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, from.x, from.y + h * 0.5, from.z, 40, 0.4, h * 0.4, 0.4, 0.1);
        level.sendParticles(ParticleTypes.PORTAL, to.x, to.y + h * 0.5, to.z, 40, 0.4, h * 0.4, 0.4, 0.5);
        level.playSound(null, from.x, from.y, from.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 1.0F, 1.0F);
    }

    /** 地上一个法阵（预警、召唤、范围技能），{@code seconds} 秒。 */
    public static void magicCircle(ServerLevel level, Vec3 pos, double radius, double seconds, int color) {
        Shaders.at(level, pos, "gdynworld:magic_circle", Shaders.ground(radius).seconds(seconds).color(color));
        level.sendParticles(ParticleTypes.ENCHANT, pos.x, pos.y + 0.5, pos.z, 40, radius * 0.5, 0.3, radius * 0.5, 0.5);
    }

    /** 让附近的玩家屏幕震荡一下（{@code radius} 格内，越近越强）。 */
    public static void shake(ServerLevel level, Vec3 pos, double radius, double seconds, double strength) {
        for (ServerPlayer p : level.players()) {
            double d = p.position().distanceTo(pos);
            if (d <= radius) {
                double k = 1.0 - d / radius;
                Shaders.screen(p, "gdynworld:screen_warp", Shaders.screen().seconds(seconds).param(0, strength * k));
            }
        }
    }

    // ---- 一直挂着的（返回句柄，stop 撤掉；实体没了自动停） ----

    /** 护盾：一个能量球罩着实体。 */
    public static Handle shield(Entity e, double radius, int color) {
        long h = Shaders.on(e, "gdynworld:shield", Shaders.billboard(radius).loop().y(e.getBbHeight() * 0.5).color(color));
        level(e).playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.BEACON_POWER_SELECT, SoundSource.HOSTILE, 1.0F, 1.4F);
        return new Handle(level(e), new long[] {h});
    }

    /** 光环：脚下一个转着的法阵 + 身上一团光（Boss 二阶段、增益）。 */
    public static Handle aura(Entity e, double radius, int color) {
        long a = Shaders.on(e, "gdynworld:magic_circle", Shaders.ground(radius).loop().color(color).param(0, 0.25));
        long b = Shaders.on(e, "gdynworld:glow", Shaders.billboard(e.getBbHeight() * 0.7).loop().y(e.getBbHeight() * 0.5).color(color).param(1, 0.4));
        return new Handle(level(e), new long[] {a, b});
    }

    /** 热浪：实体周围的空气一直在抖（燃烧、狂暴）。 */
    public static Handle heat(Entity e, double radius) {
        long h = Shaders.on(e, "gdynworld:heat_haze", Shaders.billboard(radius).loop().y(e.getBbHeight() * 0.6).param(0, 5));
        return new Handle(level(e), new long[] {h});
    }

    /** 拖尾：给弹幕挂一个发光的火球外观（弹幕没了自动停）。 */
    public static Handle fireball(Entity projectile, double radius, int color) {
        long a = Shaders.on(projectile, "gdynworld:fireball", Shaders.billboard(radius).loop().color(color).param(0, 4));
        long b = Shaders.on(projectile, "gdynworld:heat_haze", Shaders.billboard(radius * 1.6).loop().param(0, 4));
        return new Handle(level(projectile), new long[] {a, b});
    }
}
