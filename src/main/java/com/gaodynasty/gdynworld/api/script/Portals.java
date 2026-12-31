package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.portal.Door;
import com.gaodynasty.gdynworld.internal.portal.Doors;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;

import java.util.ArrayList;
import java.util.List;

/**
 * 同维度传送门连在一起，从一扇的正面看得到、走得进另一扇的正面。
 * 跨维度连接传送内置物理刚体及座位乘客。过门时映射出口方块碰撞，重心过面后整组交接。
 * 客户端只画跨界方块切面，不渲染整个远端世界。
 * 门是平的、单面的，朝向随意（立着、躺在地上、贴在天花板上、歪着），大小、轮廓随意，还能边开着边挪、转、变形。
 * 两扇大小不一样，看过去就是放大缩小的；{@link Portal#resize} 打开以后活物穿过去也跟着变大变小。
 * 玩家、生物、掉落物、箭、刚体都能过，速度和朝向跟着转；刚体能一半在这边、一半在那边，两边都受力。
 *
 * <p>核心只管看穿和过去，门框、声音这些由脚本自己加。门不存档，重开世界就没了。背面什么都没有，要双面的就背靠背再开一对。</p>
 */
public final class Portals {
    private static final int POINTS = 128;

    private Portals() {}

    /** Server thread. Remove only the accumulated portal scale, even after the door has closed. */
    public static boolean resetScale(net.minecraft.world.entity.LivingEntity entity) {
        if (!(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) return false;
        return Doors.resetScale(entity);
    }

    /** 一扇门。{@code ticks} 都是用几刻慢慢变过去，0 是马上；上一次还没变完就从现在的样子接着变。 */
    public static final class Portal {
        private final ServerLevel level;
        private final int id;
        private Door seen;

        private Portal(ServerLevel level, Door made) {
            this.level = level;
            id = made.id();
            seen = made;
        }

        private Door now() {
            Door d = Doors.of(level).get(id);
            return d == null ? seen : (seen = d);
        }

        /** 正在变的，从变完的样子接着改：几个动作可以连着写，时间按最后一个算。 */
        private Door goal() {
            Door d = Doors.of(level).goal(id);
            return d == null ? now() : d;
        }

        public ServerLevel level() { return level; }

        /** 门的正中间。 */
        public Vec3 center() { return now().at(); }

        /** 正面朝外的方向。 */
        public Vec3 normal() { return now().normal(); }

        /** 门的上边朝哪。 */
        public Vec3 up() { return now().up(); }

        public double width() { return now().width(); }

        public double height() { return now().height(); }

        public boolean open() { return Doors.of(level).get(id) != null; }

        /** 连着的另一扇，没有是 null。 */
        public @Nullable Portal other() {
            var exit = Doors.of(level).exit(id);
            if (exit != null) return new Portal(exit.level(),exit.door());
            Door now = Doors.of(level).get(id), to = now == null ? null : Doors.of(level).get(now.to());
            return to == null ? null : new Portal(level, to);
        }

        /** 双向连接并断开各自旧连接。跨维可带同生命周期关节组和单层座位乘客。
         * 跨维后旧句柄失效，用 Bodies.TRANSFERRED 接收目标维度的新句柄。 */
        public void link(Portal other) {
            if (other.level != level) {
                Doors.of(level).linkBodies(id,other.level,other.id);
                return;
            }
            if (other.id == id) throw new IllegalArgumentException("A portal cannot lead to itself");
            Doors.of(level).link(id, other.id);
        }

        private Portal change(Vec3 at, Quaterniondc turn, double width, double height, float @Nullable [] shape, int ticks) {
            Doors.of(level).change(id, at, turn, width, height, shape, ticks);
            return this;
        }

        private static float @Nullable [] shape(Door d) {
            return d.rect() ? null : d.shape();
        }

        /** 挪到 center，朝向不变。 */
        public Portal move(Vec3 center, int ticks) {
            Door d = goal();
            return change(finite(center), d.turn(), d.width(), d.height(), shape(d), ticks);
        }

        /** 挪到 center，正面朝 normal，上边尽量朝 up。 */
        public Portal place(Vec3 center, Vec3 normal, Vec3 up, int ticks) {
            Door d = goal();
            return change(finite(center), facing(normal, up), d.width(), d.height(), shape(d), ticks);
        }

        /** 在门面里转多少度，从正面看是逆时针。一次别超过 180 度，不然会从近的那边转过去。 */
        public Portal roll(double degrees, int ticks) {
            Door d = goal();
            return change(d.at(), new Quaterniond(d.turn()).rotateZ(Math.toRadians(degrees)), d.width(), d.height(), shape(d), ticks);
        }

        /** 变大变小，正中间不动。 */
        public Portal size(double width, double height, int ticks) {
            Portals.size(width, height);
            Door d = goal();
            return change(d.at(), d.turn(), width, height, shape(d), ticks);
        }

        /** 换个轮廓：x、y 交替，-0.5 到 0.5，按宽高的比例算，3 到 128 个点，边不能互相交叉。null 是长方形。{@link #polygon}、{@link #star} 有现成的。 */
        public Portal shape(float @Nullable [] outline, int ticks) {
            Door d = goal();
            return change(d.at(), d.turn(), d.width(), d.height(), outline == null ? null : tidy(outline), ticks);
        }

        /** 活物穿过这扇门时，跟着两扇门的大小之比变大变小。从小门走回大门就变回来。 */
        public Portal resize(boolean on) {
            Doors.of(level).resize(id, on);
            return this;
        }

        /** Whether living entities change scale when entering this end. */
        public boolean resizing() { return now().resize(); }

        public void close() { Doors.of(level).close(id); }

        @Override public boolean equals(Object o) { return o instanceof Portal p && p.id == id; }

        @Override public int hashCode() { return id; }
    }

    private static Vec3 finite(Vec3 v) {
        if (!Double.isFinite(v.x + v.y + v.z)) throw new IllegalArgumentException("Portal position " + v);
        return v;
    }

    private static Quaterniondc facing(Vec3 normal, Vec3 up) {
        if (!(finite(normal).lengthSqr() > 1e-8)) throw new IllegalArgumentException("Portal normal is zero");
        return Door.facing(normal, finite(up));
    }

    private static void size(double width, double height) {
        if (!(width >= 0.25 && width <= 16 && height >= 0.25 && height <= 16)) throw new IllegalArgumentException("Portal size 0.25..16");
    }

    private static float[] tidy(float[] s) {
        int n = s.length / 2;
        if (s.length % 2 != 0 || n < 3 || n > POINTS) throw new IllegalArgumentException("Portal outline 3.." + POINTS + " points");
        double area = 0;
        for (int i = 0; i < n; i++) {
            float x = s[i * 2], y = s[i * 2 + 1];
            if (!(Math.abs(x) <= 0.5F && Math.abs(y) <= 0.5F)) throw new IllegalArgumentException("Portal outline must stay within -0.5..0.5");
            int k = (i + 1) % n;
            area += x * s[k * 2 + 1] - s[k * 2] * y;
        }
        if (Math.abs(area) < 1e-3) throw new IllegalArgumentException("Portal outline has no area");
        if (area > 0) return s.clone();
        float[] out = new float[s.length];
        for (int i = 0; i < n; i++) {
            out[i * 2] = s[(n - 1 - i) * 2];
            out[i * 2 + 1] = s[(n - 1 - i) * 2 + 1];
        }
        return out;
    }

    /** 正多边形的轮廓，边多了就是圆（48 就很圆）。 */
    public static float[] polygon(int sides) {
        return ring(sides, i -> 0.5);
    }

    /** 星形，{@code inner} 是凹进去的角离中心多远，0 到 1。 */
    public static float[] star(int points, double inner) {
        if (!(inner > 0.05 && inner <= 1)) throw new IllegalArgumentException("Star inner 0.05..1");
        return ring(points * 2, i -> i % 2 == 0 ? 0.5 : 0.5 * inner);
    }

    private static float[] ring(int n, java.util.function.IntToDoubleFunction far) {
        if (n < 3 || n > POINTS) throw new IllegalArgumentException("Portal outline 3.." + POINTS + " points");
        float[] out = new float[n * 2];
        for (int i = 0; i < n; i++) {
            double a = Math.PI / 2 + i * 2 * Math.PI / n, r = far.applyAsDouble(i);
            out[i * 2] = (float) (Math.cos(a) * r);
            out[i * 2 + 1] = (float) (Math.sin(a) * r);
        }
        return out;
    }

    /**
     * 开一扇立着的门。
     * @param foot 门底边的正中间
     * @param yaw 正面朝哪边：和实体的朝向同一个算法，要正面对着玩家就写玩家的朝向加 180
     * @return 服务端关了传送门、或者这个维度开满了，是 null
     */
    public static @Nullable Portal open(ServerLevel level, Vec3 foot, float yaw, double width, double height) {
        if (!Float.isFinite(yaw)) throw new IllegalArgumentException("Portal yaw " + yaw);
        size(width, height);
        return made(level, Doors.of(level).open(finite(foot).add(0, height / 2, 0), Door.upright(yaw), width, height));
    }

    /**
     * 开一扇朝向随意的门。贴着墙、地面开就往外挪 0.02 格，门洞后面的方块不会挡住从正面进来的东西。
     * @param center 正中间
     * @param normal 正面朝哪，不用是单位长
     * @param up 上边尽量朝哪；躺在地上的门用它定哪边是头
     */
    public static @Nullable Portal open(ServerLevel level, Vec3 center, Vec3 normal, Vec3 up, double width, double height) {
        size(width, height);
        return made(level, Doors.of(level).open(finite(center), facing(normal, up), width, height));
    }

    private static @Nullable Portal made(ServerLevel level, @Nullable Door d) {
        return d == null ? null : new Portal(level, d);
    }

    public static List<Portal> all(ServerLevel level) {
        var out = new ArrayList<Portal>();
        for (Door d : Doors.all(level)) out.add(new Portal(level, d));
        return out;
    }
}
