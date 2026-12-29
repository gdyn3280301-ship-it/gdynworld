package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.internal.physics.backend.Backends;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniondc;

import java.util.Objects;
import java.util.function.DoubleUnaryOperator;

/**
 * 刚体之间的连接。一个物体能往 3 个方向平移、绕 3 根轴转动，连接就是取消其中几个：
 * 轴承取消 5 个留 1 个转动，滑轨取消 5 个留 1 个平移，球头取消 3 个平移。机械本身不在核心里，用这些在脚本里拼。
 *
 * <p>跟着 {@code owner} 撤掉；两头都是存档的刚体（{@link Bodies.Builder#keep}）时归世界、一起存档，用 {@link #between} 找回来。
 * 任何一头没了，连接就没了。
 */
public final class Joints {
    private Joints() {}

    public interface Joint extends Handle {
        /** 锁死的方向、顶到头的限位受力（质量·格/秒²）或力矩超过就断，0 = 这一项不会断。需要 {@link Bodies.Feature#BREAK}。 */
        Joint breakAt(double force, double torque);

        /** 上一刻的受力，和 {@link #breakAt} 同一个口径。第一次读之后才开始量；后端不支持时是 NaN。 */
        default double force() {
            return Double.NaN;
        }

        /** 上一刻的力矩，同 {@link #force}。 */
        default double torque() {
            return Double.NaN;
        }

        /** 被拉断时调一次；装在上面的那个（{@link #second}）没了也算。自己 {@link #close}、{@link #first} 没了不调。 */
        Joint onBreak(Runnable action);

        RigidBody first();

        /** 另一头；装在世界上的是 null。 */
        @Nullable RigidBody second();

        /** 哪一种：{@code hinge custom rope gear rail}。 */
        String kind();

        /** 装在第一个物体的哪里，现在的世界坐标。齿轮没有安装点，是质心。 */
        Vec3 at();

        /** 另一头现在在哪；装在世界上的就是那一点。 */
        Vec3 atSecond();

        /** 装上时的第一根轴（铰链的轴、滑轨的方向）现在朝哪，跟着第一个物体走。 */
        Vec3 axis();

        /** 脚本自己记的东西，两头都存档时跟着存。键带上包名。 */
        net.minecraft.nbt.CompoundTag data();
    }

    /** 角度都是度，装上的那一刻是 0。 */
    public interface Hinge extends Joint {
        Hinge limits(double min, double max);

        /** 拉向一个角度的弹簧：力矩 = 刚度 × 角度差（弧度）- 阻尼 × 角速度（弧度/秒），不超过 maxTorque。 */
        Hinge servo(double degrees, double stiffness, double damping, double maxTorque);

        /**
         * 自己定力的弹簧：{@code force} 给出走到哪（度）时用多大的力（力矩），正的往大的方向推，负的往回拉。
         * 只在 from 到 to 之间取 65 个点，两头以外按端点算；登记完就不再调它。越压越硬、过了死点往另一边翻、一段一段的手感都这样写。
         * 需要 {@link Bodies.Feature#CUSTOM}。
         */
        Hinge spring(double from, double to, DoubleUnaryOperator torque, double damping);

        /** 匀速转。需要 {@link Bodies.Feature#MOTOR}。 */
        Hinge motor(double degreesPerSecond, double maxTorque);

        /** 关掉弹簧和马达，自由转（限位留着）。 */
        Hinge release();

        double angle();
    }

    /** 六个方向，按装上时给的那三根轴（跟着 {@link Joint#first} 走）。 */
    public enum Axis {
        MOVE_X, MOVE_Y, MOVE_Z, TURN_X, TURN_Y, TURN_Z;

        public boolean turns() {
            return ordinal() >= 3;
        }
    }

    /**
     * 六个方向各设各的，刚装上全锁着（等于焊死）。平移的单位是格，转动的是度；装上的那一刻都是 0。
     * 限位、弹簧、马达会顺手把那个方向放开。TURN_X 可以整圈转，TURN_Y、TURN_Z 用来歪，别超过 90 度。
     * 需要 {@link Bodies.Feature#CUSTOM}。
     */
    public interface Custom extends Joint {
        Custom free(Axis... axes);

        Custom lock(Axis... axes);

        Custom limits(Axis axis, double min, double max);

        /** 力 = 刚度 × 差多少 - 阻尼 × 速度，不超过 most。转动的刚度、阻尼按弧度算。 */
        Custom spring(Axis axis, double target, double stiffness, double damping, double most);

        /**
         * 自己定力的弹簧：{@code force} 给出走到哪（格或度）时用多大的力（转动的是力矩），正的往大的方向推，负的往回拉。
         * 只在 from 到 to 之间取 65 个点，两头以外按端点算；登记完就不再调它。越压越硬、过了死点往另一边翻、一段一段的手感都这样写。
         * 需要 {@link Bodies.Feature#CUSTOM}。
         */
        Custom spring(Axis axis, double from, double to, DoubleUnaryOperator force, double damping);

        /** 匀速（格/秒、度/秒），最多出这么大的力（力矩）。 */
        Custom motor(Axis axis, double speed, double most);

        /** 关掉这个方向的弹簧和马达，限位留着。 */
        Custom release(Axis axis);

        /** 这个方向现在走了多少。 */
        double value(Axis axis);
    }

    /** 两点之间的距离，两个物体照样会互相碰。刚装上是绳子：最长就是现在这么长。 */
    public interface Rope extends Joint {
        /** 0 到 max 是绳子，min = max 是硬杆。 */
        Rope range(double min, double max);

        /** 换成弹簧（不再限长短）。 */
        Rope spring(double length, double stiffness, double damping, double most);

        /**
         * 自己定力的弹簧：{@code force} 给出走到哪（格，两点的距离）时用多大的力（拉近是负的），正的往大的方向推，负的往回拉。
         * 只在 from 到 to 之间取 65 个点，两头以外按端点算；登记完就不再调它。越压越硬、过了死点往另一边翻、一段一段的手感都这样写。
         * 需要 {@link Bodies.Feature#CUSTOM}。
         */
        Rope spring(double from, double to, DoubleUnaryOperator force, double damping);

        /** 绞盘：每秒放出（负的是收回）这么多格。限长照样管用，先放开再收。 */
        Rope motor(double speed, double most);

        Rope release();

        double length();
    }

    /** 轨道怎么扣住车。 */
    public enum Grip {
        /** 只拉住那一点，车能随便转。 */
        POINT,
        /** 还不让往两边歪。一辆车前后各扣一处就用这个，转弯时车身自己会顺过来。 */
        ROLL,
        /** 朝向完全跟着轨道。只扣一处时用。 */
        ALIGN
    }

    /** 沿一条曲线滑：过山车、电梯、索道、龙门吊。位置是从曲线起点走了多少格，速度往终点是正的。不接驱动就自己滑，没有摩擦。 */
    public interface Rail extends Joint {
        Curve curve();

        Rail grip(Grip grip);

        /** 匀速拉，最多出这么大的力。速度 0 就是刹车。 */
        Rail motor(double speed, double most);

        /** 弹簧拉向某个位置，写法同 {@link Custom#spring}。 */
        Rail spring(double target, double stiffness, double damping, double most);

        /** 只能在这一段里走。首尾相接的别用。 */
        Rail limits(double min, double max);

        Rail release();

        double position();

        double speed();

        /** 从没接上的一头滑出去时调，{@code true} 是从终点出去的。连接已经没了，车带着速度飞。 */
        Rail onLeave(java.util.function.Consumer<Boolean> action);
    }

    public interface Gear extends Joint {
        /** 传的力超过这么大就打滑，0 = 不打滑。 */
        Gear slipAt(double force);
    }

    /** 齿轮的一头：绕世界方向 {@code axis} 转，或沿它平移。轴跟着物体走。 */
    public record Motion(Vec3 axis, boolean slides) {
        public static Motion turn(Vec3 axis) {
            return new Motion(axis, false);
        }

        public static Motion slide(Vec3 axis) {
            return new Motion(axis, true);
        }
    }

    /**
     * 车轮：自己找地面，撑着车身，在接触点上抓地。方向按车身自己的轴：+Y 往上，+Z 往前，轮轴沿 X。
     * 核心只有这些；发动机、差速、手感都在脚本里，每刻改 {@link #drive}、{@link #brake}、{@link #steer}。
     * 需要 {@link Bodies.Feature#WHEEL}。
     */
    public interface Wheel extends Handle {
        /** 弹簧最多压进 travel 格；撑住的力 = 刚度 × 压进多少 + 阻尼 × 压的速度。 */
        Wheel suspension(double travel, double stiffness, double damping);

        /** 普通路面上的抓地系数；{@code bySlip} 是打滑 0（纯滚动）到 1（完全在滑）时剩几成，只在这里取一次样。 */
        Wheel tyre(double grip, DoubleUnaryOperator bySlip);

        /** 轮子转起来的惯量，越大起步越肉、离地越不容易空转。 */
        Wheel inertia(double inertia);

        /** 转向（度），正的往左（+X）。 */
        Wheel steer(double degrees);

        /** 朝胎面速度 speed（格/秒，负的倒车）加速，胎面上最多出 force 的力；force 填 0 是空挡。 */
        Wheel drive(double speed, double force);

        /** 刹车，胎面上最多出 force 的力，踩着时不管 {@link #drive}。0 = 松开。 */
        Wheel brake(double force);

        /** 胎面速度（格/秒）。 */
        double speed();

        /** 0 = 纯滚动，1 = 完全在滑，悬空是 0。 */
        double slip();

        /** 地面撑着它的力，悬空是 0。 */
        double load();

        /** 上一物理刻驱动轴实际输出的平均扭矩，带符号，不含独立刹车。 */
        double driveTorque();

        double compression();

        boolean grounded();

        /** 踩着的方块；踩着刚体或悬空时是 null。 */
        @Nullable BlockPos ground();

        /** 轮心现在的位置。 */
        Vec3 hub();

        /** 外观：方块拼成一个八角柱，或者 GLB 模型（原点在轮心，轮轴沿 X）。只是看的，不参与碰撞。 */
        Wheel look(BlockState block);

        Wheel look(ScriptModel model);
    }

    /** 按现在的相对位置焊死。{@code b} 填 null = 钉在世界上（需要 {@link Bodies.Feature#CUSTOM}）。 */
    public static Joint fix(ScriptBase owner, RigidBody a, @Nullable RigidBody b) {
        Objects.requireNonNull(owner);
        var backend = Backends.of(a.level());
        if (b == null) Backends.require(backend, Bodies.Feature.CUSTOM);
        return backend.fix(owner, a, b);
    }

    /** 绕世界坐标 {@code pivot} 的 {@code axis} 转。{@code b} 填 null = 装在世界上不动的一点。 */
    public static Hinge hinge(ScriptBase owner, RigidBody a, @Nullable RigidBody b, Vec3 pivot, Vec3 axis) {
        Objects.requireNonNull(owner);
        return Backends.of(a.level()).hinge(owner, a, b, point(pivot), direction(axis));
    }

    /** 六向连接。{@code frame} 把 X、Y、Z 转到想要的三根轴，世界坐标。 */
    public static Custom custom(ScriptBase owner, RigidBody a, @Nullable RigidBody b, Vec3 pivot, Quaterniondc frame) {
        Objects.requireNonNull(owner);
        if (!frame.isFinite() || frame.lengthSquared() < 1e-12) throw new IllegalArgumentException("Invalid joint frame");
        return Backends.of(a.level()).custom(owner, a, b, point(pivot), frame);
    }

    /** 滑轨：只能沿 {@code axis}（世界方向）平移，用 {@link Axis#MOVE_X} 设限位、弹簧、马达。 */
    public static Custom slider(ScriptBase owner, RigidBody a, @Nullable RigidBody b, Vec3 pivot, Vec3 axis) {
        Vec3 d = direction(axis);
        return custom(owner, a, b, pivot, new org.joml.Quaterniond().rotationTo(1, 0, 0, d.x, d.y, d.z)).free(Axis.MOVE_X);
    }

    /** 球头：共用一点，随便转。 */
    public static Custom ball(ScriptBase owner, RigidBody a, @Nullable RigidBody b, Vec3 pivot) {
        return custom(owner, a, b, pivot, new org.joml.Quaterniond()).free(Axis.TURN_X, Axis.TURN_Y, Axis.TURN_Z);
    }

    /** 绳子，两头系在世界坐标的两点上。{@code b} 填 null = 系在世界上。 */
    public static Rope rope(ScriptBase owner, RigidBody a, Vec3 onA, @Nullable RigidBody b, Vec3 onB) {
        Objects.requireNonNull(owner);
        return Backends.of(a.level()).rope(owner, a, point(onA), b, point(onB));
    }

    /**
     * 把两个物体的运动绑在一起：{@code a 的速度 × ratioA + b 的速度 × ratioB = 0}（弧度/秒、格/秒）。
     * 两个咬合的齿轮填各自的半径；齿条填齿轮半径和 -1。只管比例，各自的轴承、滑轨另外装。
     */
    public static Gear gear(ScriptBase owner, RigidBody a, Motion onA, double ratioA, RigidBody b, Motion onB, double ratioB) {
        Objects.requireNonNull(owner);
        if (!Double.isFinite(ratioA) || !Double.isFinite(ratioB) || ratioA == 0 || ratioB == 0) throw new IllegalArgumentException("Invalid gear ratio");
        return Backends.of(a.level()).gear(owner, a, new Motion(direction(onA.axis), onA.slides), ratioA, b, new Motion(direction(onB.axis), onB.slides), ratioB);
    }

    /**
     * 把物体扣在一条曲线上，只能沿着它滑。{@code onBody} 是扣住的那一点（世界坐标），会被拉到曲线上最近的地方。
     * {@code facing} 是物体现在的哪个朝向算顺着轨道（X 朝前、Y 朝上），null 是就按现在的样子算。
     * {@code on} 填 null 是铺在世界上；填一个物体，轨道就跟着它动。曲线用现在的世界坐标写。
     * 设了 {@link Joint#breakAt} 的，甩得太狠会脱轨。需要 {@link Bodies.Feature#CUSTOM}。
     */
    public static Rail rail(ScriptBase owner, RigidBody body, Vec3 onBody, @Nullable Quaterniondc facing, @Nullable RigidBody on, Curve curve) {
        Objects.requireNonNull(owner);
        if (facing != null && (!facing.isFinite() || facing.lengthSquared() < 1e-12)) throw new IllegalArgumentException("Invalid joint frame");
        var turn = facing != null ? facing : new org.joml.Quaterniond(curve.turn(curve.nearest(point(onBody)), new org.joml.Quaternionf()));
        return Backends.of(body.level()).rail(owner, body, onBody, turn, on, Objects.requireNonNull(curve));
    }

    /** 装一个车轮。{@code hub} 是轮子垂到底时轮心的位置，按车身自己的坐标（原点是 {@link RigidBody#position}）。跟着 {@code owner} 撤掉，不单独存档。 */
    public static Wheel wheel(ScriptBase owner, RigidBody body, Vec3 hub, double radius, double width) {
        Objects.requireNonNull(owner);
        if (!(radius > 0.05 && radius < 16 && width > 0 && width < 16)) throw new IllegalArgumentException("Invalid wheel size");
        return Backends.of(body.level()).wheel(owner, body, point(hub), radius, width);
    }

    /** 两个刚体之间现有的第一个连接，没有是 null。重载脚本以后用它找回存档的连接。 */
    public static @Nullable Joint between(RigidBody a, @Nullable RigidBody b) {
        for (Joint j : Backends.of(a.level()).joints(a)) if (j.first() == a && j.second() == b || j.first() == b && j.second() == a) return j;
        return null;
    }

    /** 这个物体上的全部连接。 */
    public static java.util.List<? extends Joint> of(RigidBody body) {
        return java.util.List.copyOf(Backends.of(body.level()).joints(body));
    }

    /** 这个维度里的全部连接。 */
    public static java.util.List<Joint> all(net.minecraft.server.level.ServerLevel level) {
        var backend = Backends.of(level);
        var out = new java.util.ArrayList<Joint>();
        for (var b : backend.all(level)) for (Joint j : backend.joints(b)) if (j.first() == b) out.add(j);
        return out;
    }

    private static Vec3 point(Vec3 p) {
        if (!Double.isFinite(p.lengthSqr())) throw new IllegalArgumentException("Invalid joint position");
        return p;
    }

    private static Vec3 direction(Vec3 d) {
        if (!(d.lengthSqr() > 1e-12) || !Double.isFinite(d.lengthSqr())) throw new IllegalArgumentException("Invalid joint axis");
        return d.normalize();
    }

    /** Server-thread snapshot in creation order. Reacquire handles after Bodies.TRANSFERRED. */
    public static java.util.List<? extends Wheel> wheels(RigidBody body) {
        return Backends.of(body.level()).wheels(body);
    }
}
