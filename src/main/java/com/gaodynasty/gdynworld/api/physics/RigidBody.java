package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * 一个刚体（服务端主线程用）。物理在后台算，读到的是这一刻开始时的结果，改动从下一刻起算。
 * 单位：格、秒、质量单位；坐标和方向都是世界的。用 {@link Bodies#create} 造。
 */
public interface RigidBody extends Handle {
    /** 存档里一直不变的编号。 */
    UUID id();

    ServerLevel level();

    /** 模型零件的盒子，不含方块。 */
    Colliders.Shape shape();

    double mass();

    /** 它受的重力加速度，格/秒²，往下是正的，算上了自己的重力倍率。 */
    default double gravity() {
        return 19.62;
    }

    /** 形状原点的位置。单个盒子就是它的中心。 */
    Vec3 position();

    /** 位置和朝向，用来换算坐标：{@code pose().world(自己的坐标)}、{@code pose().rotate(自己的方向)}。 */
    Colliders.Pose pose();

    /** 质心。 */
    Vec3 center();

    Quaterniond orientation(Quaterniond out);

    /** 质心的速度（格/秒）。 */
    Vec3 velocity();

    /** 角速度（弧度/秒，世界方向）。 */
    Vec3 spin();

    /** 物体上某个世界坐标点现在的速度。 */
    default Vec3 velocityAt(Vec3 point) {
        return velocity().add(spin().cross(point.subtract(center())));
    }

    /** 冲量作用在质心：Δv = 冲量 / 质量。 */
    void push(Vec3 impulse);

    /** 冲量作用在世界坐标的一点，偏离质心就会转。 */
    void pushAt(Vec3 point, Vec3 impulse);

    /** 硬碰硬地砸一下：推的一样多，但时间很短，身上的方块吃的力大得多，够狠就断。箭、弹幕、人掉下来都走这里。 */
    default void knock(Vec3 point, Vec3 impulse) {
        pushAt(point, impulse);
    }

    void velocity(Vec3 linear, Vec3 spin);

    /** 直接搬过去，途中不算碰撞，速度保留。 */
    void teleport(Vec3 position, Quaterniondc orientation);

    /** 静下来半秒会睡着，睡着不花时间；碰到、推到、脚下方块变了会自己醒。 */
    boolean asleep();

    /** 所在区块没加载时是 false：停在原地，区块回来接着动。{@link #active} 仍是 true。 */
    boolean simulated();

    /** 存档标签（{@link Bodies.Builder#keep}），没存档的是空串。 */
    String tag();

    /** 换外观：方块贴图拉伸到每个盒子上。 */
    void look(BlockState block);

    /** 换外观：GLB 模型，原点对着形状原点。 */
    void look(ScriptModel model);

    /**
     * 在模型外壳上按一个坑，只改画面，碰撞和重量不变。跟着存档，零件掉下来坑也跟着。离得近的并成一个更深的。
     * 只对 GLB 模型有效。撞凹是内置脚本 {@code core:BasicImpacts} 调的，锤子、爆炸也可以自己调。
     *
     * @param at    坑在哪，世界坐标
     * @param push  往哪个方向凹进去
     * @param depth 多深，不超过 {@code radius}
     */
    default void dent(Vec3 at, Vec3 push, double radius, double depth) {}

    /** 绕自己 x、y、z 三根轴的转动惯量，按质心算。力矩 ÷ 它 = 每秒转快多少（弧度）。 */
    default double[] inertia() {
        double r = mass() * 0.4;
        return new double[]{r, r, r};
    }

    /** 现在有几个坑。 */
    default int dents() {
        return 0;
    }

    /** 全修平。 */
    default void mend() {}

    /** 贴在盒子上的方块外观，没有是 null。 */
    @org.jetbrains.annotations.Nullable BlockState block();

    /**
     * 撞击冲量（质量 × 速度变化）达到 {@code minImpulse} 时调，一刻最多几次。静静压着不算撞。
     * 跟着 {@code owner} 撤掉。
     */
    Handle onHit(ScriptBase owner, double minImpulse, Consumer<Hit> action);

    /**
     * @param body    被撞的（登记的那个）
     * @param other   撞上的另一个刚体，撞的是地形或生物时是 null
     * @param point   接触点
     * @param normal  从对方指向自己的方向
     * @param impulse 冲量大小
     */
    record Hit(RigidBody body, @org.jetbrains.annotations.Nullable RigidBody other, Vec3 point, Vec3 normal, double impulse) {}

    /**
     * 玩家对着它点右键或左键时调。登记了的刚体会挡住点击，不会点到后面的方块。车门开关、上车用这个。
     * 跟着 {@code owner} 撤掉。
     */
    Handle onTouch(ScriptBase owner, Consumer<Touch> action);

    /**
     * @param part   点到的零件（{@link BodyPlan#part}，组件的字段名），不属于哪个零件的是空串
     * @param attack 左键；false 是右键
     */
    record Touch(RigidBody body, String part, net.minecraft.server.level.ServerPlayer player, Vec3 point, boolean attack) {}

    // ---- 零件 ----

    /** 现在还在上面的零件名。 */
    java.util.List<String> parts();

    /** 世界里这一点最近的是哪个零件，不属于哪个的是空串。撞击回调里用它看撞的是哪。 */
    String partAt(Vec3 point);

    /**
     * 把一个零件掰下来，变成单独的物体，带着当时的速度飞，靠在它上面的方块跟着走。标签是「原来的标签#零件名」。
     * 没有这个零件，或者物体就剩它了，返回 null。
     */
    @org.jetbrains.annotations.Nullable RigidBody breakOff(String part);

    /** 零件的一处连接断了时调（{@link BodyPlan#hold}）。跟着 {@code owner} 撤掉。 */
    default Handle onLoose(ScriptBase owner, Consumer<Loose> action) {
        throw new UnsupportedOperationException("Part holds need the built-in physics backend");
    }

    /**
     * @param at    断在哪，世界坐标
     * @param left  还剩几处连着，0 是掉了
     * @param piece 掉下来的那块，装在它上面的也在里面；还没掉、或者它没有碰撞盒，是 null
     */
    record Loose(RigidBody body, String part, Vec3 at, int left, @org.jetbrains.annotations.Nullable RigidBody piece) {}

    /** 这个零件装得还有多牢，1 是全新的，0 是掉了，一处都没写的一直是 1。 */
    default double firmness(String part) {
        return 1;
    }

    /** 零件在物体上挪一下、转一下：被撞歪的板、掀起一边的引擎盖。碰撞、外观、能放方块的区域都跟着，连接还在原处。上面盖了方块的零件挪不动。{@code by} 是物体的坐标。 */
    default void shift(String part, Colliders.Pose by) {
        throw new UnsupportedOperationException("Shifting parts needs the built-in physics backend");
    }

    /**
     * Server thread. Permanently push one local face inward by a distance in blocks.
     * Keeps the opposite face fixed and preserves mass. Returns actual travel, zero for
     * unsupported parts. The script selects the material law and minimum remaining thickness.
     */
    default double compress(String part, net.minecraft.core.Direction face, double distance, double minimum) {
        return 0;
    }

    /**
     * Server thread. Press a square patch into a named box, keeping a solid rim wherever
     * the footprint stops short of an edge. Point and push are in world space, lengths in blocks.
     * Returns actual travel or zero when unsupported, outside the part or over the shape budget.
     */
    default double indent(String part, Vec3 point, Vec3 push, double radius, double depth, double minimum) {
        return 0;
    }

    /** 把离 {@code at} 最近的一处弄松这么多（和 {@link BodyPlan#hold} 的强度一个单位），松到头就断。挨打会自动这样。 */
    default void loosen(String part, Vec3 at, double amount) {}

    /**
     * 零件挨打时调：玩家近战、箭、爆炸。撞击不在这里，用 {@link #onHit}。登记了的物体左键会挡住点击。跟着 {@code owner} 撤掉。
     */
    Handle onDamage(ScriptBase owner, Consumer<Damage> action);

    /**
     * @param part   挨打的零件，规则同 {@link Touch}
     * @param amount 原版伤害（剑、箭的伤害，爆炸按距离算）
     * @param source 谁打的，爆炸没有来源时是 null
     */
    record Damage(RigidBody body, String part, Vec3 point, double amount, @org.jetbrains.annotations.Nullable net.minecraft.world.entity.Entity source) {}

    /**
     * 装一个零件上去，变成物体的一部分（柱子、栏杆、箱子模型）：重量和碰撞都算物体的，不会晃也不会脱开，以后能 {@link #breakOff}。
     * 自己会动的（炮塔、门）别用这个，单独造一个再用 {@link Joints} 连。
     *
     * @param at   零件的原点放在物体上的哪里
     * @param plan 往里加盒子、外观、方块，坐标以零件自己的原点为准
     * @return 真正用的名字，重名时后面加数字
     */
    String mount(String part, Colliders.Pose at, Consumer<BodyPlan> plan);

    // ---- 碰撞分组 ----

    /** 属于哪几组，不碰哪几组，见 {@link Bodies.Builder#group}。 */
    java.util.Set<String> groups();

    java.util.Set<String> ignores();

    /** 换掉，两份都是新的整份。 */
    void groups(java.util.Collection<String> in, java.util.Collection<String> ignore);

    // ---- 方块 ----

    /** 身上的方块变了：放、挖、拉杆扳了、灯亮了，不管是谁弄的。每刻开头通知，同一格一刻里变几次只算一次。跟着 {@code owner} 撤掉。 */
    Handle onBlock(ScriptBase owner, Consumer<BlockChange> action);

    record BlockChange(RigidBody body, BlockPiece piece, net.minecraft.core.BlockPos cell, BlockState from, BlockState to) {}

    /** 身上的方块片。 */
    java.util.List<? extends BlockPiece> pieces();

    /**
     * 在 {@code local}（第 (0,0,0) 格的角在物体上的位置和朝向）这里开一片方块。已经有一片格子正好对齐的，就用那一片。
     * 开了以后马上往里放方块，空着的一刻以后会自己没掉。
     */
    BlockPiece piece(Colliders.Pose local);

    /**
     * 身上的方块有多结实，是平常的几倍，0 是怎么都压不断。中间被挖断、炸断照样会分开。
     * 每种方块能撑多大的力按它的抗爆性定；伸得太长、挂得太重、甩得太快、撞得太狠会从最吃紧的地方断开，见 {@link Bodies#SPLIT}。
     */
    void strength(double times);

    double strength();

    /** 空气对它的作用乘几倍，阻力和升力都算，0 是像在真空里。默认 1。 */
    default double drag() {
        return 0;
    }

    default void drag(double times) {}

    /** 一片薄的面这一刻受的风：在哪、多大（世界坐标和方向）、是不是失速了。 */
    record Lift(Vec3 at, Vec3 force, boolean stalled) {}

    /** 身上每一片平的面：方块搭的翅膀（宽的切成几条）和 {@link Wing} 都算。和 {@link #loads()} 一样，读了才开始记。 */
    default java.util.List<Lift> lifts() {
        return java.util.List.of();
    }

    /** 身上用 {@link Wing#add} 装的翼面。 */
    default java.util.List<Wing> wings() {
        return java.util.List.of();
    }

    /** 方块围出来的房间。方块刚变过的话要几刻才更新。 */
    default java.util.List<AirRoom> rooms() {
        return java.util.List.of();
    }

    /** 这一点（世界坐标）在哪间里，不在是 null。 */
    default @org.jetbrains.annotations.Nullable AirRoom room(Vec3 at) {
        for (AirRoom r : rooms()) if (r.contains(at)) return r;
        return null;
    }

    /** 身上的方块现在最吃紧的地方用掉了几成强度，1 以上是过载，撑不了多久；睡着了是睡着前的。没有方块是 0。 */
    double stress();

    /** 物体上一处受的力：在哪、多大，世界坐标和方向。 */
    record Load(Vec3 at, Vec3 force) {}

    /**
     * 上一刻有哪些力作用在它上面：地面和别的物体的接触、连接、空气、水、推它的脚本。重力和均匀的力不在里面。
     * 第一次读之后才开始记，两秒没人读就停；睡着了是睡着前最后那份（一直睡着的会被叫醒一次）。调试和画箭头用。
     */
    default java.util.List<Load> loads() {
        return java.util.List.of();
    }

    /** 客户端认这个物体用的编号，每次开服都不一样。发给客户端脚本，那边用 {@code ClientPhysics.pose(编号, ...)} 拿画面上的位置。 */
    default int syncId() {
        return -1;
    }

    /** 最吃紧的地方，世界坐标；没有是 null。 */
    @org.jetbrains.annotations.Nullable Vec3 weakest();

    /** 玩家能不能往模型零件上放方块，默认能；分零件、分区域用 {@link BodyPlan#build} 和 {@link BodyPlan#buildArea}。登记了 {@link #onTouch} 的要潜行才放，和对着箱子放方块一样。不进存档。 */
    void buildable(boolean on);

    /** 脚本自己记的东西，存档的刚体会跟着存。键带上包名。 */
    net.minecraft.nbt.CompoundTag data();

    /** Query an optional script key without allocating an empty tag on an untouched body. */
    default boolean hasData(String key) { return data().contains(key); }
}
