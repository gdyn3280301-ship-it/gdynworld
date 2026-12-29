package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.internal.physics.backend.BuildArea;
import com.gaodynasty.gdynworld.internal.physics.backend.PartLook;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** 拼一个刚体的图纸：各个组件往里加自己的盒子和质量，质心、惯量由核心算。坐标以刚体原点为准，+Y 上，+Z 前。 */
public final class BodyPlan {
    final List<Colliders.Box> boxes = new ArrayList<>();
    final List<Double> masses = new ArrayList<>();
    /** 每个盒子属于哪个零件。 */
    final List<String> parts = new ArrayList<>();
    final java.util.Map<String, PartLook> looks = new java.util.LinkedHashMap<>();
    final List<Blocks> blocks = new ArrayList<>(0);
    final java.util.Map<String, com.gaodynasty.gdynworld.internal.physics.backend.PartDig> digs = new java.util.LinkedHashMap<>();
    private String part = "";

    /**
     * 这个零件可以像方块一样选中、挖掉：有黑框、有原版裂纹，硬度、合适的工具、声音、碎屑都和 {@code like} 一样，
     * 生存模式掉 {@code drop}（空的就不掉），中键拿到的也是它。挖掉主体整个物体就没了。不写的零件挖不动。
     */
    public BodyPlan breakable(BlockState like, net.minecraft.world.item.ItemStack drop) {
        digs.put(part, new com.gaodynasty.gdynworld.internal.physics.backend.PartDig(like, drop.copy()));
        return this;
    }

    final java.util.Map<String, String> on = new java.util.HashMap<>();
    final List<com.gaodynasty.gdynworld.internal.physics.backend.Hold> holds = new ArrayList<>(0);
    final java.util.Map<String, com.gaodynasty.gdynworld.internal.physics.backend.Hold.Tack> tacks = new java.util.HashMap<>();

    /** 这个零件装在另一个零件上，不写就是装在主体上。那一个掉了，这个跟着一起走。写在 {@link #hold} 前面。 */
    public BodyPlan on(String part) {
        if (part.equals(this.part)) throw new IllegalArgumentException("A part cannot be attached to itself");
        on.put(this.part, part);
        return this;
    }

    /**
     * 这个零件在这里连着：一颗螺栓、一个焊点。可以写好几处，力按位置分给它们，一处扛不住就断，剩下的接着扛，全断了零件就掉。
     * 一处都没写的零件是焊死的，永远不会掉。撞击、挂的重物、甩、风、箭都从这里过，不用另外判断。
     *
     * @param at       连接的位置
     * @param strength 能扛多大的力。吊一格石头约 20；一辆小车以 10 格每秒撞墙，一共约 5000，引擎盖那一处分到几百
     */
    public BodyPlan hold(Vec3 at, double strength) {
        return hold(at,strength,0,0);
    }

    /** Local anchor in blocks. Endurance is a load fraction in [0,1); zero cycles disables fatigue.
     * Cycles specify nominal life under repeated zero-to-rated excursions. */
    public BodyPlan hold(Vec3 at,double strength,double endurance,int cycles) {
        if (part.isEmpty()) throw new IllegalStateException("The main body is not attached to anything");
        if (!(strength > 0) || !Double.isFinite(strength)) throw new IllegalArgumentException("Invalid hold strength");
        holds.add(new com.gaodynasty.gdynworld.internal.physics.backend.Hold(part, on.getOrDefault(part, ""), at, strength,endurance,cycles));
        return this;
    }

    /** 没有碰撞盒的零件有多重、重心在哪，会不会被甩掉要用：车轮。重量不加到物体上。 */
    public BodyPlan tack(Vec3 center, double mass) {
        if (!(mass > 0) || !Double.isFinite(mass)) throw new IllegalArgumentException("Invalid part mass");
        tacks.put(part, new com.gaodynasty.gdynworld.internal.physics.backend.Hold.Tack(center, mass));
        return this;
    }

    final java.util.Set<String> closed = new java.util.HashSet<>();
    final List<BuildArea> areas = new ArrayList<>(0);

    /**
     * 这个零件让不让玩家放方块，默认让，盒子的每个面都能放。
     */
    public BodyPlan build(boolean on) {
        if (on) closed.remove(part);
        else closed.add(part);
        return this;
    }

    /**
     * 在这个零件上划一块能放方块的平面：中心和朝向在 {@code at}，自己的 +Y 朝外，{@code width} 沿 X，{@code depth} 沿 Z。
     * 划过区域的零件只有这些地方能放，格子按区域对齐，不管碰撞盒是什么样。往已经放好的方块上接着放不受限制。
     */
    public BodyPlan buildArea(Colliders.Pose at, double width, double depth) {
        if (!(width >= 0.1 && depth >= 0.1 && width <= 256 && depth <= 256)) throw new IllegalArgumentException("Invalid build area size");
        areas.add(new BuildArea(part, at, width, depth));
        return this;
    }

    /** 模型里名字以 {@code BUILD_} 开头的平面都划成能放方块的区域，{@code asset} 写法同 {@link Colliders#fromGlb(String)}。 */
    public BodyPlan buildAreas(String asset) {
        for (var a : com.gaodynasty.gdynworld.internal.physics.movement.CollisionGlb.areas(asset)) buildArea(a.at(), a.width(), a.depth());
        return this;
    }

    record Blocks(String on, Colliders.Pose local, java.util.Map<net.minecraft.core.BlockPos, BlockState> cells) {}

    /**
     * 接下来加的盒子和外观属于这个零件，零件可以单独点、单独掰下来。空串是主体。
     * 组件的 {@link BodyPart#plan} 里不用写，名字就是组件的字段名。
     */
    public BodyPlan part(String name) {
        part = name;
        return this;
    }

    /** 一片方块。格子坐标的原点（第 (0,0,0) 格的角）放在 {@code local}。 */
    public BodyPlan blocks(Colliders.Pose local, java.util.Map<net.minecraft.core.BlockPos, BlockState> cells) {
        blocks.add(new Blocks(part, local, java.util.Map.copyOf(cells)));
        return this;
    }
    double friction = 0.6, bounce, gravity = 1;
    boolean material;
    BlockState block;
    ScriptModel model;

    /** 一个盒子：中心、全尺寸、质量。 */
    public BodyPlan box(Vec3 center, Vec3 size, double mass) {
        return box(new Colliders.Pose(center, 0, 0, 0, 1), size, mass);
    }

    public BodyPlan box(Colliders.Pose local, Vec3 size, double mass) {
        if (!(mass > 0) || !Double.isFinite(mass)) throw new IllegalArgumentException("Invalid part mass");
        added = boxes.size();
        boxes.add(new Colliders.Box(local, size));
        masses.add(mass);
        parts.add(part);
        return this;
    }

    /** 任何实心形状：球、胶囊、圆柱、凸包、几个盒子。原点放在 {@code at}，质量按体积分。 */
    public BodyPlan shape(Colliders.Pose at, Colliders.Shape shape, double mass) {
        if (!(mass > 0) || !Double.isFinite(mass)) throw new IllegalArgumentException("Invalid part mass");
        var solid = com.gaodynasty.gdynworld.internal.physics.Forms.solid(shape).moved(at);
        added = boxes.size();
        double[] each = com.gaodynasty.gdynworld.internal.physics.Forms.split(solid.boxes(), mass);
        for (int i = 0; i < each.length; i++) {
            boxes.add(solid.boxes().get(i));
            masses.add(each[i]);
            parts.add(part);
        }
        return this;
    }

    /**
     * 刚加的那个盒子（或形状）自己的摩擦和弹性，不写就跟整个刚体（{@link #material}）。
     * 冰约 0.05，木头 0.6，橡胶约 1；两个面碰在一起取两边的几何平均。
     */
    public BodyPlan grip(double friction, double bounce) {
        return last(b -> b.grip(friction, bounce));
    }

    /** 只改刚加的那个盒子的一个面，方向按盒子自己的：滑板底滑面不滑。 */
    public BodyPlan grip(net.minecraft.core.Direction face, double friction) {
        return last(b -> b.grip(face, friction));
    }

    private int added;

    private BodyPlan last(java.util.function.UnaryOperator<Colliders.Box> change) {
        if (boxes.isEmpty()) throw new IllegalStateException("Add a box first");
        for (int i = added; i < boxes.size(); i++) boxes.set(i, change.apply(boxes.get(i)));
        return this;
    }

    public BodyPlan shape(Vec3 at, Colliders.Shape shape, double mass) {
        return shape(new Colliders.Pose(at), shape, mass);
    }

    final java.util.Set<String> groups = new java.util.HashSet<>(), ignores = new java.util.HashSet<>();

    /** 整个刚体的碰撞分组，见 {@link Bodies.Builder#group}。 */
    public BodyPlan group(String... names) {
        groups.addAll(List.of(names));
        return this;
    }

    public BodyPlan ignore(String... names) {
        ignores.addAll(List.of(names));
        return this;
    }

    /** 整个刚体一份，后写的算。 */
    public BodyPlan material(double friction, double bounce) {
        this.friction = friction;
        this.bounce = bounce;
        material = true;
        return this;
    }

    double strength = 1;

    /** 身上的方块有多结实，见 {@link RigidBody#strength(double)}。 */
    public BodyPlan strength(double times) {
        strength = times;
        return this;
    }

    public BodyPlan gravityScale(double scale) {
        gravity = scale;
        material = true;
        return this;
    }

    /** 外观：方块贴到每个盒子上，或者一个 GLB 模型（原点对着物体原点）。在 {@link #part} 里写的只管那个零件。 */
    public BodyPlan look(BlockState block) {
        if (part.isEmpty()) {
            this.block = block;
            model = null;
        } else looks.put(part, PartLook.of(block));
        return this;
    }

    public BodyPlan look(ScriptModel model) {
        if (part.isEmpty()) {
            this.model = model;
            block = null;
        } else looks.put(part, new PartLook(null, model, PartLook.ORIGIN));
        return this;
    }

    /** 模型零件一共多重，不含方块。 */
    public double mass() {
        double m = 0;
        for (double v : masses) m += v;
        return m;
    }

    Bodies.Builder builder(Bodies.Builder b) {
        var spec = com.gaodynasty.gdynworld.internal.physics.backend.BodySpec.of(b);
        b.mass = mass();
        b.masses = masses.stream().mapToDouble(d -> d).toArray();
        if (material) b.material(friction, bounce).gravityScale(gravity);
        b.parts = parts.toArray(String[]::new);
        spec.looks.putAll(looks);
        spec.digs.putAll(digs);
        spec.holds.addAll(holds);
        spec.tacks.putAll(tacks);
        b.closed.addAll(closed);
        b.group(groups).ignore(ignores);
        spec.areas.addAll(areas);
        for (var p : blocks) b.blocks.add(new Bodies.Builder.Blocks(p.on, p.local, p.cells));
        b.block = block;
        b.model = model;
        b.strength = strength;
        return b;
    }
}
