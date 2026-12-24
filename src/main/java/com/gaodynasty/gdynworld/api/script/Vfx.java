package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.fx.VfxDefs;
import com.gaodynasty.gdynworld.internal.fx.VfxExpr;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 组合特效（着色器 + 光束 + 粒子发射器 + 粒子 + 音效 + 震屏），数据驱动：每个特效是一个 JSON 定义，内置的在数据包
 * {@code data/<命名空间>/lordera_vfx/<名字>.json}，外置的在服务端 脚本包的 {@code vfx/<名字>.json}（ID {@code local:名字}，改了自动重载）。
 * 格式见脚本说明「组合特效」。都在服务端调，附近的玩家都看得见。
 * <pre>{@code
 * Vfx.play("gdynworld:slam", Vfx.args(level).at(pos).radius(6).color(0xFF453A));
 * Vfx.Handle h = Vfx.play("local:my_aura", Vfx.args(boss).set("radius", 3));   // 有循环层的返回句柄
 * h.stop();
 * Vfx.charge(boss, 2.0, 0x8E5BFF);   // 内置特效的简写
 * }</pre>
 * 颜色写 RGB（{@code 0xFF453A}）。想自己组合就直接用 {@link Shaders}、{@link Particles}、{@link Sounds}。
 */
public final class Vfx {
    private Vfx() {}

    /** 一次特效的句柄（循环的着色器、粒子、音效），{@link #stop()} 撤掉；实体没了自动停。 */
    public static final class Handle {
        private final List<Runnable> parts = new ArrayList<>();
        private boolean stopped;

        public void stop() {
            stopped = true;
            parts.forEach(Runnable::run);
            parts.clear();
        }

        /** 已经停了：晚点才放的那几层不用再放。 */
        public boolean stopped() { return stopped; }

        /** 有没有放出东西来。 */
        public boolean playing() { return !stopped && !parts.isEmpty(); }

        /** 停的时候还要做的事。 */
        public void onStop(Runnable what) { parts.add(what); }
    }

    /** 放一个特效（没有这个定义返回空句柄，并记一条警告）。 */
    public static Handle play(String id, Args args) {
        VfxDefs.Def def = VfxDefs.get(id);
        if (def == null) {
            com.mojang.logging.LogUtils.getLogger().warn("Unknown vfx {}", id);
            return new Handle();
        }
        Handle handle = new Handle();
        def.play(args, handle, new com.gaodynasty.gdynworld.internal.fx.VfxOut.Server(args.level()));
        return handle;
    }

    /** 所有特效定义的 ID（内置 + 外置）。 */
    public static List<String> ids() {
        return VfxDefs.ids();
    }

    public static Args args(ServerLevel level) {
        return new Args(level);
    }

    /** 引擎用：编辑器在本机预览，没有服务端的世界。 */
    public static Args previewArgs() {
        return new Args(null);
    }

    /** 以实体为主体（{@code self}）。 */
    public static Args args(Entity self) {
        return new Args((ServerLevel) self.level()).self(self);
    }

    /**
     * 特效参数：锚点（{@code self}、{@code target}、{@code pos}、{@code from}、{@code to}）和数值变量。定义里的表达式能读：
     * 自己设的变量、{@code color}、{@code h} / {@code w}（主体高、宽）、{@code th}（目标高）、{@code dist}（from 到 to 的距离）。
     */
    public static final class Args implements VfxExpr.Vars {
        private final ServerLevel level;
        @Nullable private Entity self, target, fromE, toE;
        @Nullable private Vec3 pos, fromP, toP;
        private int color = 0xFFFFFF;
        private final Map<String, Double> vars = new HashMap<>();

        Args(ServerLevel level) {
            this.level = level;
        }

        public Args self(Entity e) { this.self = e; return this; }
        public Args target(@Nullable Entity e) { this.target = e; return this; }
        public Args at(Vec3 p) { this.pos = p; return this; }
        public Args from(Vec3 p) { this.fromP = p; this.fromE = null; return this; }
        public Args from(Entity e) { this.fromE = e; this.fromP = null; return this; }
        public Args to(Vec3 p) { this.toP = p; this.toE = null; return this; }
        public Args to(Entity e) { this.toE = e; this.toP = null; return this; }
        public Args color(int rgb) { this.color = rgb; return this; }
        public Args radius(double r) { return set("radius", r); }
        public Args seconds(double s) { return set("seconds", s); }
        public Args set(String name, double value) { vars.put(name, value); return this; }

        public ServerLevel level() {
            return level;
        }

        @Override
        public double get(String name) {
            return switch (name) {
                case "color" -> color & 0xFFFFFFFFL;
                case "h" -> self != null ? self.getBbHeight() : 0;
                case "w" -> self != null ? self.getBbWidth() : 0;
                case "th" -> target != null ? target.getBbHeight() : 0;
                case "dist" -> {
                    Vec3 a = pos("from"), b = pos("to");
                    yield a != null && b != null ? a.distanceTo(b) : 0;
                }
                default -> vars.getOrDefault(name, 0.0);
            };
        }

        /** 锚点上的实体（没有是 null）。 */
        @Nullable
        public Entity entity(String anchor) {
            return switch (anchor) {
                case "self" -> self;
                case "target" -> target;
                case "from" -> fromE != null ? fromE : fromP == null ? self : null;
                case "to" -> toE != null ? toE : toP == null ? target : null;
                default -> null;
            };
        }

        /** 锚点的位置（实体是脚下）。 */
        @Nullable
        public Vec3 pos(String anchor) {
            Entity e = entity(anchor);
            if (e != null) {
                return e.position();
            }
            return switch (anchor) {
                case "self", "pos" -> pos;
                case "from" -> fromP;
                case "to" -> toP;
                default -> null;
            };
        }

        /** 「往前」：主体水平朝向，没有主体就是 from → to。 */
        public Vec3 facing() {
            if (self != null) {
                Vec3 l = self.getLookAngle().multiply(1, 0, 1);
                if (l.lengthSqr() > 1.0E-6) {
                    return l.normalize();
                }
            }
            Vec3 a = pos("from"), b = pos("to");
            if (a != null && b != null && a.distanceToSqr(b) > 1.0E-6) {
                return b.subtract(a).normalize();
            }
            return new Vec3(0, 0, 1);
        }
    }

    // ---- 内置特效的简写（定义在 data/gdynworld/lordera_vfx/） ----

    /** 蓄力：身上一团漩涡把周围的空气往里吸，粒子往里收。 */
    public static void charge(Entity e, double seconds, int color) {
        play("gdynworld:charge", args(e).seconds(seconds).color(color));
    }

    /** 砸地：地上一圈冲击波、空气扭曲环、尘土，附近屏幕震一下。 */
    public static void slam(ServerLevel level, Vec3 pos, double radius, int color) {
        play("gdynworld:slam", args(level).at(pos).radius(radius).color(color));
    }

    /** 爆炸：火团、扭曲冲击环、地面环、火焰和浓烟，附近屏幕震荡。 */
    public static void explosion(ServerLevel level, Vec3 pos, double radius, int color) {
        play("gdynworld:explosion", args(level).at(pos).radius(radius).color(color));
    }

    /** 闪电：一道弯曲分叉的闪电劈下来，落点闪光、冲击环、雷声（不点火、不伤害）。 */
    public static void lightning(ServerLevel level, Vec3 from, Vec3 to, int color) {
        play("gdynworld:lightning", args(level).from(from).to(to).color(color));
    }

    /** 激光：从实体到目标的一道能量光束（两头都跟着动），持续 {@code seconds} 秒。 */
    public static Handle beam(Entity from, Entity to, double seconds, int color) {
        return play("gdynworld:beam", args(from).target(to).seconds(seconds).color(color));
    }

    /** 两个点之间的激光（比如从天上照下来）。 */
    public static void beam(ServerLevel level, Vec3 from, Vec3 to, double seconds, int color) {
        play("gdynworld:beam_points", args(level).from(from).to(to).seconds(seconds).color(color));
    }

    /** 斩击：实体面前一道月牙形的刀光横扫。 */
    public static void slash(Entity e, double radius, int color) {
        play("gdynworld:slash", args(e).radius(radius).color(color));
    }

    /** 传送：原地一个漩涡、终点一闪（调用方自己把实体传过去）。 */
    public static void teleport(Entity e, Vec3 to, int color) {
        play("gdynworld:teleport", args(e).to(to).color(color));
    }

    /** 地上一个法阵（预警、召唤、范围技能），{@code seconds} 秒。 */
    public static void magicCircle(ServerLevel level, Vec3 pos, double radius, double seconds, int color) {
        play("gdynworld:magic_circle", args(level).at(pos).radius(radius).seconds(seconds).color(color));
    }

    /** 护盾：一个能量球罩着实体（一直挂着）。 */
    public static Handle shield(Entity e, double radius, int color) {
        return play("gdynworld:shield", args(e).radius(radius).color(color));
    }

    /** 光环：脚下转着的法阵 + 身上一团光（一直挂着）。 */
    public static Handle aura(Entity e, double radius, int color) {
        return play("gdynworld:aura", args(e).radius(radius).color(color));
    }

    /** 热浪：实体周围的空气一直在抖（一直挂着）。 */
    public static Handle heat(Entity e, double radius) {
        return play("gdynworld:heat", args(e).radius(radius));
    }

    /** 给弹幕挂一个发光的火球外观（弹幕没了自动停）。 */
    public static Handle fireball(Entity projectile, double radius, int color) {
        return play("gdynworld:fireball", args(projectile).radius(radius).color(color));
    }

    /** 让附近的玩家屏幕震荡一下（{@code radius} 格内，越近越强）。定义里的 {@code shake} 层也是它。 */
    public static void shake(ServerLevel level, Vec3 pos, double radius, double seconds, double strength) {
        VfxDefs.forPlayersNear(level, pos, radius, (p, k) ->
                Shaders.screen(p, "gdynworld:screen_warp", Shaders.screen().seconds(seconds).param(0, strength * k)));
    }
}
