package com.gaodynasty.gdynworld.api.script;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 内置的预告形状。都可以用 {@link Builtin#band} 改上下范围（默认脚下往下 1 格、往上 3 格）。
 * <pre>{@code
 * IntentShapes.unit()               // 就是目标那一个（跟着它走，躲不掉形状，只能打断或挡）
 * IntentShapes.circle(4)            // 半径 4 的圆
 * IntentShapes.ring(6, 3)           // 外 6 内 3 的环（站中间安全）
 * IntentShapes.line(18, 0.6)        // 从 at 沿 dir 18 格、半宽 0.6 的直线（三维，可以斜着）
 * IntentShapes.cone(7, 60)          // 半径 7、张角 60° 的扇形
 * }</pre>
 */
public final class IntentShapes {
    public static final String UNIT = "lordera:unit", CIRCLE = "lordera:circle", RING = "lordera:ring", LINE = "lordera:line", CONE = "lordera:cone";

    private IntentShapes() {}

    public static Builtin unit() {
        return new Builtin(UNIT, 0, 0, 0, 0);
    }

    public static Builtin circle(double radius) {
        return new Builtin(CIRCLE, (float) radius, 0, 1, 3);
    }

    public static Builtin ring(double outer, double inner) {
        return new Builtin(RING, (float) outer, (float) inner, 1, 3);
    }

    public static Builtin line(double length, double halfWidth) {
        return new Builtin(LINE, (float) length, (float) halfWidth, 0, 0);
    }

    /** {@code angle} 是整个张角（度）。 */
    public static Builtin cone(double radius, double angle) {
        return new Builtin(CONE, (float) radius, (float) angle, 1, 3);
    }

    /** 内置形状：{@code a}、{@code b} 按种类（圆：半径；环：外、内；线：长、半宽；扇形：半径、张角），{@code down}/{@code up} 上下范围。 */
    public record Builtin(String kind, float a, float b, float down, float up) implements IntentShape {
        /** 上下范围（相对 {@code at} 的高度，往下、往上几格）。线不用它。 */
        public Builtin band(double down, double up) {
            return new Builtin(kind, a, b, (float) down, (float) up);
        }

        @Override
        public float[] params() {
            return new float[]{a, b, down, up};
        }

        @Override
        public AABB bounds(Vec3 at, Vec3 dir) {
            return switch (kind) {
                case LINE -> new AABB(at, at.add(dir.scale(a))).inflate(b);
                case UNIT -> new AABB(at, at).inflate(0.5);
                default -> new AABB(at.x - a, at.y - down, at.z - a, at.x + a, at.y + up, at.z + a);
            };
        }

        @Override
        public boolean hits(Vec3 at, Vec3 dir, AABB box) {
            switch (kind) {
                case LINE -> {
                    AABB fat = box.inflate(b);
                    return fat.contains(at) || fat.clip(at, at.add(dir.scale(a))).isPresent();
                }
                case UNIT -> {
                    return false;   // 只有目标本身（Intent.covers 单独判断）
                }
                default -> {
                    if (box.maxY < at.y - down || box.minY > at.y + up) {
                        return false;
                    }
                    double cx = Math.clamp(at.x, box.minX, box.maxX) - at.x, cz = Math.clamp(at.z, box.minZ, box.maxZ) - at.z;
                    double near = cx * cx + cz * cz;
                    if (near > (double) a * a) {
                        return false;
                    }
                    if (kind.equals(RING)) {
                        double fx = Math.max(Math.abs(box.minX - at.x), Math.abs(box.maxX - at.x));
                        double fz = Math.max(Math.abs(box.minZ - at.z), Math.abs(box.maxZ - at.z));
                        return fx * fx + fz * fz >= (double) b * b;
                    }
                    if (kind.equals(CONE)) {
                        double ex = (box.minX + box.maxX) * 0.5 - at.x, ez = (box.minZ + box.maxZ) * 0.5 - at.z;
                        double d = Math.sqrt(ex * ex + ez * ez), r = box.getXsize() * 0.5;
                        double hl = Math.sqrt(dir.x * dir.x + dir.z * dir.z);
                        if (d <= r || hl < 1.0E-6) {
                            return true;   // 站在扇形尖上
                        }
                        double cos = (ex * dir.x + ez * dir.z) / (d * hl);
                        double half = Math.toRadians(b * 0.5) + Math.asin(Math.min(1, r / d));
                        return cos >= Math.cos(Math.min(Math.PI, half));
                    }
                    return true;
                }
            }
        }
    }
}
