package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.internal.physics.backend.Backends;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyRay;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 刚体：有质量、会倒、会滚、会叠起来、能站人的东西。由服务端设置「物理 → 后端」选谁来算，默认是内置引擎。
 *
 * <pre>{@code
 * RigidBody crate = Bodies.create(this, level, Colliders.box(1, 1, 1))
 *         .at(pos).mass(1).look(Blocks.OAK_PLANKS.defaultBlockState()).spawn();
 * crate.push(new Vec3(0, 8, 0));
 * crate.onHit(this, 3, hit -> level.playSound(...));
 * }</pre>
 *
 * 默认归脚本：脚本摘掉、重载时跟着没。{@link Builder#keep} 的归世界：写进存档，重载脚本也留着，用 {@link #kept} 找回来。
 * 只有显式造出来的才参与，世界里的方块和建筑不会自己变成刚体。
 */
public final class Bodies {
    private Bodies() {}

    /** 不是每个后端都会的事。用了当前后端不会的会直接抛错。 */
    public enum Feature {
        /** 几个盒子拼成的形状。 */
        COMPOUND,
        /** 摩擦、弹性、重力倍率。 */
        MATERIAL,
        /** {@link RigidBody#onHit}。 */
        HIT,
        /** {@link Builder#keep}。 */
        KEEP,
        /** {@link Joints.Hinge#motor}。 */
        MOTOR,
        /** {@link Joints.Joint#breakAt}、装在世界上的铰链。 */
        BREAK,
        /** {@link Joints#custom}、{@link Joints#rope}、{@link Joints#gear}。 */
        CUSTOM,
        /** {@link Joints#wheel}。 */
        WHEEL,
        /** {@link Bodies#surface}，和冰、黏液块按原版滑度的摩擦。 */
        SURFACE,
        /** 身上带方块：{@link RigidBody#piece}、{@link Builder#blocks}。 */
        BLOCKS,
        /** 球、胶囊、圆柱、凸包。 */
        SHAPES,
        /** 碰撞分组。 */
        GROUPS,
        /** {@link Softs}。 */
        SOFT
    }

    /** 碰撞分组里固定的两组：世界的方块；生物、玩家和箭。 */
    public static final String WORLD = "world", LIVING = "living";

    /** 这个维度能不能用刚体。内置后端一直能。 */
    public static boolean available(ServerLevel level) {
        return Backends.of(level).ready(level);
    }

    public static boolean supports(ServerLevel level, Feature feature) {
        return Backends.of(level).supports(feature);
    }

    /** 正在用的后端：{@code builtin}、{@code sable}。 */
    public static String backend(ServerLevel level) {
        return Backends.of(level).id();
    }

    /** 形状用 {@link Colliders} 的盒子（现在不收三角网格）。 */
    public static Builder create(ScriptBase owner, ServerLevel level, Colliders.Shape shape) {
        return new com.gaodynasty.gdynworld.internal.physics.backend.BodySpec(Objects.requireNonNull(owner), level, shape);
    }

    /** 全是方块的物体（船、升降台），没有模型零件：接着用 {@link Builder#blocks} 放方块。 */
    public static Builder create(ScriptBase owner, ServerLevel level) {
        return new com.gaodynasty.gdynworld.internal.physics.backend.BodySpec(Objects.requireNonNull(owner), level, Colliders.Shape.NONE);
    }

    /** {@link RigidBody#mount} 用：一个零件的图纸，搬到物体上的 {@code at}。 */
    public static Builder part(ServerLevel level, String name, Colliders.Pose at, java.util.function.Consumer<BodyPlan> plan) {
        var in = new BodyPlan().part(name);
        plan.accept(in);
        in.part(name);
        if (in.boxes.isEmpty()) throw new IllegalArgumentException("A mounted part needs at least one box");
        if (in.parts.stream().anyMatch(p -> !p.equals(name))) throw new IllegalArgumentException("A mounted part cannot contain other parts");
        var out = new BodyPlan().part(name);
        for (int i = 0; i < in.boxes.size(); i++) out.box(at.then(in.boxes.get(i).local()), in.boxes.get(i).size(), in.masses.get(i));
        in.looks.forEach((k, l) -> out.looks.put(k, new com.gaodynasty.gdynworld.internal.physics.backend.PartLook(l.block(), l.model(), at.then(l.at()))));
        for (var b : in.blocks) out.blocks(at.then(b.local()), b.cells());
        out.digs.putAll(in.digs);
        out.closed.addAll(in.closed);
        for (var h : in.holds) out.holds.add(h.relocated(name,at.world(h.at)));
        in.tacks.forEach((k, t) -> out.tack(at.world(t.center()), t.mass()));
        for (var a : in.areas) out.buildArea(at.then(a.at()), a.width(), a.depth());
        return out.builder(new com.gaodynasty.gdynworld.internal.physics.backend.BodySpec(null, level, new Colliders.Shape(out.boxes, List.of())));
    }

    /**
     * 按刚体脚本拼一个：问脚本和它的组件要形状、质量、外观，造出来归世界（标签就是脚本 ID），挂上脚本。
     * {@code position} 是图纸原点放在哪。脚本没有或不是 {@link BodyScript} 时抛错。
     */
    public static RigidBody assemble(ServerLevel level, String script, Vec3 position, Quaterniondc rotation) {
        var plan = new BodyPlan();
        com.gaodynasty.gdynworld.internal.script.ScriptRuntime.planBody(script, o -> {
            if (o instanceof BodyScript s) s.plan(plan);
            else if (o instanceof BodyPart p) p.plan(plan.part(p.name()));
        });
        if (plan.boxes.isEmpty() && plan.blocks.isEmpty()) throw new IllegalStateException("Body script " + script + " has no shape: add boxes in plan()");
        return plan.builder(new com.gaodynasty.gdynworld.internal.physics.backend.BodySpec(null, level, new Colliders.Shape(plan.boxes, List.of()))).at(position).rotation(rotation).keep(script).script(script).spawn();
    }

    /** 比这慢的磕碰不发 {@link #IMPACT}，格/秒。 */
    public static final double IMPACT_SPEED = 1.5;

    /**
     * 任何一个刚体撞上东西（地面、方块、另一个刚体）。撞出什么声音、会不会坏由规则脚本决定，内置的是 {@code core:BasicImpacts}。
     * 撞一下的速度大约是 {@code 冲量 / 质量}。只关心某一个的用 {@link RigidBody#onHit}。
     */
    public static final com.gaodynasty.gdynworld.api.script.Signal<RigidBody.Hit> IMPACT = new com.gaodynasty.gdynworld.api.script.Signal<>("lordera:body_impact");

    /** Server thread. Move a persistent built-in joint group to another loaded level.
     * Destination is the new root origin in blocks. Relative poses, velocities and UUIDs survive.
     * Occupied seats require entity-ticking destination chunks. Old handles close. Reacquire other members by UUID. Runtime-only devices must be rebuilt
     * by the body's script on attach. The caller checks permissions and landing clearance. */
    public static RigidBody transfer(RigidBody root,ServerLevel destination,Vec3 at) {
        return com.gaodynasty.gdynworld.internal.physics.builtin.BuiltinBackend.transfer(root,destination,at);
    }

    public enum Phase { BEGIN, STAY, END }
    /** Positive normal load, once per pair per simulated tick. Null other means terrain.
     * Normal points from body to other. END carries the last point and zero impulse.
     * Sleeping without solver rows ends a load even when the bodies still geometrically touch. */
    public record Contact(Phase phase,RigidBody body,@Nullable RigidBody other,Vec3 point,
                          Vec3 localPoint,@Nullable Vec3 otherLocalPoint,Vec3 normal,double impulse) {}
    public static final com.gaodynasty.gdynworld.api.script.Signal<Contact> CONTACT =
            new com.gaodynasty.gdynworld.api.script.Signal<>("lordera:body_contact");

    /** Fired after all source handles close. The root is included in members. Server thread only. */
    public record Transfer(ServerLevel source, RigidBody root, List<RigidBody> members, boolean portal) {}
    public static final com.gaodynasty.gdynworld.api.script.Signal<Transfer> TRANSFERRED =
            new com.gaodynasty.gdynworld.api.script.Signal<>("lordera:body_transferred");

    /**
     * 两样东西蹭着：在地上拖、贴着墙滑。{@code a}、{@code b} 有一个可能是 null（世界里的方块）。
     *
     * @param power 每秒磨掉多少动能，质量单位 × 格² / 秒³；越重、压得越紧、滑得越快越大
     */
    public record Rub(ServerLevel level, @Nullable RigidBody a, @Nullable RigidBody b, Vec3 at, Vec3 normal, double power) {}

    /** 蹭着的时候每刻发，一个物体可能好几处。没人听就不算。刮擦声、火星用。 */
    public static final com.gaodynasty.gdynworld.api.script.Signal<Rub> RUB = new com.gaodynasty.gdynworld.api.script.Signal<>("lordera:body_rub");

    /**
     * 活的东西（NPC、玩家、生物）狠狠撞了一下：被动着的刚体撞上，或者被甩出去撞墙、撞栏杆。推开是核心做的，掉不掉血、飞多远归规则脚本。
     * 被顶着走时每刻都发。站在上面、坐在里面跟着走的不算；鞘翅撞墙、摔落归原版。
     *
     * @param body   撞它的刚体；自己飞出去撞上真世界的方块是 null
     * @param point  碰到的位置
     * @param push   把它推开的方向，长 1
     * @param speed  迎着接触面的速度，格/秒，斜着擦过去就小，两边的移动都算进去了
     * @param hard   碰到的东西多硬，石头是 1，羊毛、干草小一半以上，黏液块几乎是 0
     * @param pinned 另一边也顶着东西，被夹住了。慢慢夹的也发，速度可能很小
     */
    public record Blow(@org.jetbrains.annotations.Nullable RigidBody body, net.minecraft.world.entity.LivingEntity victim, Vec3 point, Vec3 push, double speed, double hard,
                       boolean pinned) {}

    public static final com.gaodynasty.gdynworld.api.script.Signal<Blow> BLOW = new com.gaodynasty.gdynworld.api.script.Signal<>("lordera:body_blow");

    /** 空气、水给每个物体算出来的力，加上去之前问一遍，可以改可以取消，见 {@link Forcing}。没人订阅时不花时间。 */
    public static final com.gaodynasty.gdynworld.api.script.Signal<Forcing> AIR_FORCE = new com.gaodynasty.gdynworld.api.script.Signal<>("lordera:body_air"),
            WATER_FORCE = new com.gaodynasty.gdynworld.api.script.Signal<>("lordera:body_water");

    /** 连接、零件、方块要断了，断之前问一遍，可以拦下来，见 {@link Breaking}。 */
    public static final com.gaodynasty.gdynworld.api.script.Signal<Breaking> BREAKING = new com.gaodynasty.gdynworld.api.script.Signal<>("lordera:body_breaking");

    /** 引擎用：问一遍，拦下来了是 true。 */
    public static boolean denied(Breaking b) {
        if (BREAKING.listened()) BREAKING.emit(b);
        return b.denied();
    }

    /**
     * 把世界里的这些方块拿起来，变成会动的物体，箱子里的东西、熔炉的进度都带着。不挨着的几堆各成一个。
     * 空气、液体、基岩这种挖不动的、登记成建筑的跳过，一格都没剩就返回空的。{@code setup} 里至少写 {@link Builder#keep}，
     * 位置和方块已经填好了。只动列出来的这些格子，旁边的方块按原版规矩更新。
     */
    public static List<RigidBody> lift(ScriptBase owner, ServerLevel level, java.util.Collection<net.minecraft.core.BlockPos> cells, java.util.function.Consumer<Builder> setup) {
        return com.gaodynasty.gdynworld.internal.physics.space.Moving.lift(owner, level, cells, setup);
    }

    /** {@link #land} 的结果。 */
    /** Server-thread interception after vanilla has established that a block will fall. */
    public static final com.gaodynasty.gdynworld.api.script.Signal<Fall> FALL =
            new com.gaodynasty.gdynworld.api.script.Signal<>("lordera:fall");
    public record Fall(ServerLevel level, net.minecraft.core.BlockPos pos, BlockState state) {}

    /** Server thread. Release one physical cell with its point velocity, never its neighbours. */
    public static @Nullable RigidBody release(ScriptBase owner, BlockPiece piece, net.minecraft.core.BlockPos cell, String tag) {
        if (!(piece instanceof com.gaodynasty.gdynworld.internal.physics.space.Piece source)
                || !piece.body().active() || !backend(piece.body().level()).equals("builtin")) return null;
        return source.release(cell,create(owner,piece.body().level()).keep(tag));
    }

    /** Candidate for a loose full cube. Positions are in the destination piece frame. */
    public record LandingSite(BlockPiece piece, net.minecraft.core.BlockPos cell) {}

    /** Server thread. Returns null for misalignment, moving contacts, or ambiguous supports. */
    public static @Nullable LandingSite landingSite(RigidBody loose) {
        return com.gaodynasty.gdynworld.internal.physics.space.Moving.site(loose);
    }

    /** Revalidates a candidate and transfers a single ordinary solid cell, without copying inventories. */
    public static Landing landOn(RigidBody loose, LandingSite site) {
        return com.gaodynasty.gdynworld.internal.physics.space.Moving.dock(loose,site);
    }

    public enum Landing {
        DONE,
        /** 歪得太厉害，先扶正。 */
        TILTED,
        /** 落点被别的方块占着，或者超出了世界高度。 */
        BLOCKED,
        /** 身上有模型零件，变不成方块。 */
        MODEL
    }

    /** 把全是方块的物体放回世界：对齐到最近的格子和四个方向，里面的东西带着，物体没了。放不下就什么都不变。 */
    public static Landing land(RigidBody body) {
        return com.gaodynasty.gdynworld.internal.physics.space.Moving.land(body);
    }

    /** Single cell only, no adjacent fallback. Caller checks support and ownership. */
    public static Landing landExactly(RigidBody body, net.minecraft.core.BlockPos target) {
        return com.gaodynasty.gdynworld.internal.physics.space.Moving.land(body, Objects.requireNonNull(target));
    }

    /**
     * 身上的方块断开，分成了两个物体。脚本、连接、座位留在 {@code from} 上，要搬过去的自己搬；声音和碎屑由规则脚本决定，内置的是 {@code core:BasicImpacts}。
     *
     * @param from       原来的，留下的那一块
     * @param to         掉下来的，标签是「原来的标签#piece」
     * @param at         断在哪
     * @param overloaded true 是受力太大断的，false 是中间被挖掉、炸掉了
     */
    public record Split(RigidBody from, RigidBody to, Vec3 at, boolean overloaded) {}

    /** Server thread, after an actual cell transfer. Coordinates are local, never hidden-world positions.
     * Inspect during dispatch only. The old piece may be empty. Do not mutate either layout here. */
    public record PieceTransfer(BlockPiece from, BlockPiece to, net.minecraft.core.BlockPos offset,
                                java.util.function.Predicate<net.minecraft.core.BlockPos> moved) {
        public net.minecraft.core.BlockPos map(net.minecraft.core.BlockPos cell) { return cell.offset(offset); }
    }
    public static final com.gaodynasty.gdynworld.api.script.Signal<PieceTransfer> PIECE_TRANSFER =
            new com.gaodynasty.gdynworld.api.script.Signal<>("lordera:piece_transfer");

    public static final com.gaodynasty.gdynworld.api.script.Signal<Split> SPLIT = new com.gaodynasty.gdynworld.api.script.Signal<>("lordera:body_split");

    /**
     * 原来密封的房间破了、门开了。{@code gas} 是里面装的气，没装是 null。
     *
     * @param temperature 刚才里面多少度 @param over 比外面高几个大气压 @param oxygen 氧气剩几成 @param fuel 攒了多少可燃的烟，见 {@link AirRoom#fuel}
     */
    public record Leak(RigidBody body, Vec3 at, double volume, @org.jetbrains.annotations.Nullable Gas gas, double amount, double temperature, double over, double oxygen, double fuel) {}

    /** 密封的房间压力太大，从 {@code at} 那格炸开了。{@code over} 是比外面高几个大气压。 */
    public record Burst(RigidBody body, Vec3 at, double volume, double over, double temperature) {}

    public static final com.gaodynasty.gdynworld.api.script.Signal<Burst> ROOM_BURST = new com.gaodynasty.gdynworld.api.script.Signal<>("lordera:room_burst");

    public static final com.gaodynasty.gdynworld.api.script.Signal<Leak> ROOM_OPENED = new com.gaodynasty.gdynworld.api.script.Signal<>("lordera:room_opened");

    /** 这个形状摆在这里会不会插进方块或者别的刚体里。贴着、差几厘米不算。 */
    public static boolean free(ServerLevel level, Colliders.Shape shape, Colliders.Pose at) {
        return com.gaodynasty.gdynworld.internal.physics.backend.Room.free(level, shape.boxes(), at);
    }

    /**
     * 放一个方块，角在 {@code corner}，按 1/16 格取整。没错开的就是世界自己的方块；错开的归进错开得一样的那一层，
     * 层里红石、箱子照原版跑。返回它所在的那一片，放进世界的是 null。
     */
    public static @Nullable BlockPiece place(ServerLevel level, Vec3 corner, BlockState state) {
        return com.gaodynasty.gdynworld.internal.physics.space.Layers.set(level, com.gaodynasty.gdynworld.internal.physics.space.Layers.spot(corner), state);
    }

    /** 质心在这个半径里的刚体。 */
    public static List<RigidBody> near(ServerLevel level, Vec3 center, double radius) {
        List<RigidBody> out = new ArrayList<>();
        var area = new net.minecraft.world.phys.AABB(center,center).inflate(Math.abs(radius));
        for (var b : Backends.of(level).candidates(level,area))
            if (b.center().distanceToSqr(center) <= radius * radius) out.add(b);
        return out;
    }

    /** 这个标签的存档刚体，包括区块没加载的。 */
    public static List<RigidBody> kept(ServerLevel level, String tag) {
        List<RigidBody> out = new ArrayList<>();
        for (var b : Backends.of(level).all(level)) if (!tag.isEmpty() && b.tag().equals(tag)) out.add(b);
        return out;
    }

    /** 这个维度会动的全部收掉：刚体（没加载的也算）和软的东西。错开放的方块是建筑，不动。返回收了几个。 */
    public static int clear(ServerLevel level) {
        var list = new ArrayList<>(Backends.of(level).all(level));
        list.removeIf(b -> b.still());
        list.forEach(RigidBody::close);
        var soft = List.copyOf(Backends.of(level).softs(level));
        soft.forEach(SoftBody::close);
        return list.size() + soft.size();
    }

    /** 按 {@link RigidBody#id} 找，没有是 null。 */
    public static @Nullable RigidBody find(ServerLevel level, java.util.UUID id) {
        for (var b : Backends.of(level).all(level)) if (b.id().equals(id)) return b;
        return null;
    }

    /**
     * 刚体压在这种方块上时的摩擦（普通地面 0.6）和弹性（0～1），所有维度一起改，跟着 {@code owner} 撤掉。
     * 没改过的按原版滑度换算：冰 0.03，黏液块 0.3 而且会弹。
     */
    public static Handle surface(ScriptBase owner, net.minecraft.world.level.block.Block block, double friction, double bounce) {
        Backends.require(Backends.current(), Feature.SURFACE);
        return com.gaodynasty.gdynworld.internal.physics.backend.Surfaces.set(owner, block, friction, bounce);
    }

    /**
     * 内置后端整格地形承载。服务端主线程注册，所有维度生效，后注册者优先，关闭或脚本卸载时恢复。
     * force 是每格最大静支持力（质量单位·格/秒²，0.01～1e9），drag 是压入阻尼（质量单位/秒，0～1e6）。
     * 需打开 yieldingTerrain、IMPACT 和 TERRAIN。悬空时静支持力为 15%。
     */
    public static Handle bearing(ScriptBase owner, net.minecraft.world.level.block.Block block, double force, double drag) {
        return com.gaodynasty.gdynworld.internal.physics.backend.Materials.bearing(owner, block, force, drag);
    }

    /** Register on the server thread. Last active material rule wins, removed on script unload. */
    public static Handle penetration(ScriptBase owner, Block block, Penetration profile) {
        return com.gaodynasty.gdynworld.internal.physics.backend.Materials.penetration(owner,block,profile);
    }

    /** 这种方块放在物体身上一整格多重，石头是 1，所有维度一起改，跟着 {@code owner} 撤掉。没改过的按原版硬度算：硬度的平方根，泥土约 0.6，铁块约 1.8，黑曜石约 5.8。 */
    public static Handle blockWeight(ScriptBase owner, net.minecraft.world.level.block.Block block, double weight) {
        return com.gaodynasty.gdynworld.internal.physics.backend.Materials.weight(owner, block, weight);
    }

    /** 这种方块同样吃力时比石头多弯几倍，0 是不弯，最多 50。只管弯多少，不管会不会断。没改过的：黏液块、蜂蜜块 20，其余越硬越不弯，0.5～2。 */
    public static Handle blockBend(ScriptBase owner, net.minecraft.world.level.block.Block block, double times) {
        return com.gaodynasty.gdynworld.internal.physics.backend.Materials.bend(owner, block, times);
    }

    /**
     * 这种方块弯过头以后留下来多少：0 是全弹回来或者直接断，1 是铁那样，最多 10。没改过的：金属按硬度 0.1～2（金、铜比铁多），其余 0。
     * 越大也越耐撞：先瘪，再断。
     */
    public static Handle blockSet(ScriptBase owner, net.minecraft.world.level.block.Block block, double times) {
        return com.gaodynasty.gdynworld.internal.physics.backend.Materials.give(owner, block, times);
    }

    /** 射线碰到的第一个刚体，不看方块。 */
    public static @Nullable RayHit ray(ServerLevel level, Vec3 from, Vec3 to) {
        return BodyRay.nearest(Backends.of(level).candidates(level, new net.minecraft.world.phys.AABB(from,to).inflate(.001)), from, to);
    }

    /**
     * @param part  碰到的零件，规则同 {@link RigidBody.Touch}；碰到方块是空串
     * @param piece 碰到的方块属于哪一片，碰到模型零件是 null
     * @param cell  那一片里的哪一格，碰到模型零件是 null
     */
    public record RayHit(RigidBody body, Vec3 point, Vec3 normal, double distance, String part, @Nullable BlockPiece piece, net.minecraft.core.@Nullable BlockPos cell) {}

    // ---- 试探 ----

    /** 摆在这里会碰到哪些刚体，贴着不算。找生物用原版的 {@code level.getEntities}，看能不能放下用 {@link #free}。 */
    public static List<RigidBody> touching(ServerLevel level, Colliders.Shape shape, Colliders.Pose at) {
        return com.gaodynasty.gdynworld.internal.physics.backend.Probe.touching(level, shape, at);
    }

    /**
     * 拿一个形状沿直线推过去，最先碰到什么。比 {@link #ray} 粗的射线：炮弹、爪子、探地都用它。最远 128 格。
     *
     * @param bodies 哪些刚体算数，null 是都算；世界的方块一直算
     * @return 一路没碰到是 null
     */
    public static @Nullable SweepHit sweep(ServerLevel level, Colliders.Shape shape, Colliders.Pose from, Vec3 move, java.util.function.@Nullable Predicate<RigidBody> bodies) {
        return com.gaodynasty.gdynworld.internal.physics.backend.Probe.sweep(level, shape, from, move, bodies);
    }

    /**
     * @param body   碰到的刚体，碰到世界的方块是 null
     * @param time   走了几成，0 到 1；一开始就碰着是 0
     * @param at     停在哪
     * @param normal 从碰到的东西指向自己
     */
    public record SweepHit(@Nullable RigidBody body, double time, Colliders.Pose at, Vec3 point, Vec3 normal, String part) {}

    /** 感应区：只看谁进来、谁出去，不挡也不推。压力板、光电门、抓取范围都是它。跟着登记它的脚本撤掉。 */
    public interface Sensor extends Handle {
        /** true 是进来，false 是出去。每刻看一次。没了的刚体也算出去，这时它的 {@code active()} 是 false。 */
        Sensor onBody(java.util.function.BiConsumer<RigidBody, Boolean> action);

        /** 生物、玩家、掉落物、箭。 */
        Sensor onEntity(java.util.function.BiConsumer<net.minecraft.world.entity.Entity, Boolean> action);

        /** 上一次看的时候在里面的。 */
        List<RigidBody> bodies();

        List<net.minecraft.world.entity.Entity> entities();

        void moveTo(Colliders.Pose pose);
    }

    public static Sensor sensor(ScriptBase owner, ServerLevel level, Colliders.Shape shape, Colliders.Pose at) {
        return new com.gaodynasty.gdynworld.internal.physics.backend.Zone(owner, level, null, shape, at);
    }

    /** 跟着刚体走的，{@code local} 是在它上面的位置。不看它自己。 */
    public static Sensor sensor(ScriptBase owner, RigidBody on, Colliders.Shape shape, Colliders.Pose local) {
        return new com.gaodynasty.gdynworld.internal.physics.backend.Zone(owner, on.level(), on, shape, local);
    }

    /** 从一点往外炸：离得越近越猛，迎面越大受力越大，越重飞得越慢。原版爆炸会自动这样推刚体，不用另外调。 */
    public static void blast(ServerLevel level, Vec3 center, double radius, double strength) {
        com.gaodynasty.gdynworld.internal.physics.backend.BodyEvents.blast(level, center, radius, strength);
    }

    /** 用 {@link Bodies#create} 拿。 */
    public static class Builder {
        public final ScriptBase owner;
        public final ServerLevel level;
        public final Colliders.Shape shape;
        public Vec3 position = Vec3.ZERO, velocity = Vec3.ZERO, spin = Vec3.ZERO;
        public final Quaterniond orientation = new Quaterniond();
        public double mass, friction = 0.6, restitution, gravityScale = 1, strength = 1;
        public @Nullable BlockState block;
        public @Nullable ScriptModel model;
        public String tag = "";
        public boolean material, still;
        /** 每个盒子各重多少，null 是按体积分。 */
        public double @Nullable [] masses;
        /** 每个盒子属于哪个零件，null 是都属于主体。 */
        public String @Nullable [] parts;
        public final java.util.Set<String> closed = new java.util.HashSet<>();
        /** 一片方块：on 是它长在哪个零件上，空串是物体本身。 */
        public record Blocks(String on, Colliders.Pose local, java.util.Map<net.minecraft.core.BlockPos, BlockState> cells) {}

        public final List<Blocks> blocks = new ArrayList<>(0);
        public final java.util.Set<String> groups = new java.util.HashSet<>(), ignores = new java.util.HashSet<>();
        final List<String> scripts = new ArrayList<>(0);

        /** 引擎用。 */
        protected Builder(ScriptBase owner, ServerLevel level, Colliders.Shape shape) {
            this.owner = owner;
            this.level = level;
            this.shape = com.gaodynasty.gdynworld.internal.physics.Forms.solid(shape);
            for (var b : this.shape.boxes()) mass += b.volume();   // 默认一格方块重 1
        }

        /** 带一片方块。格子坐标的原点（第 (0,0,0) 格的角）放在物体上的 {@code local}。整格石头重 1，木头 0.5，铁 2.5。 */
        public Builder blocks(Colliders.Pose local, java.util.Map<net.minecraft.core.BlockPos, BlockState> cells) {
            blocks.add(new Blocks("", local, java.util.Map.copyOf(cells)));
            return this;
        }

        public java.util.Set<Block> decorative = java.util.Set.of();

        /** 内置刚体的初始方块片中，这些方块类型不贡献质量、结构强度或刚体碰撞。
         * 仍保留原版方块数据和渲染，后续同片新放的同类方块也生效。至少保留一个承重形状。 */
        public Builder decorative(java.util.Set<Block> blocks) {
            decorative = java.util.Set.copyOf(blocks);
            return this;
        }

        public Builder at(Vec3 position) {
            this.position = position;
            return this;
        }

        public Builder rotation(Quaterniondc q) {
            orientation.set(q).normalize();
            return this;
        }

        /** 总质量，按体积分给各个盒子。不写是一立方格 1，玩家也是 1。 */
        public Builder mass(double mass) {
            this.mass = mass;
            masses = null;
            return this;
        }

        /** 摩擦（默认 0.6，冰约 0.05，橡胶约 1）和弹性（0 不弹，1 弹回原高）。 */
        public Builder material(double friction, double restitution) {
            this.friction = friction;
            this.restitution = restitution;
            material = true;
            return this;
        }

        public Builder gravityScale(double scale) {
            gravityScale = scale;
            material = true;
            return this;
        }

        public Builder velocity(Vec3 linear, Vec3 spin) {
            velocity = linear;
            this.spin = spin;
            return this;
        }

        public Builder look(BlockState block) {
            this.block = block;
            return this;
        }

        public Builder look(ScriptModel model) {
            this.model = model;
            return this;
        }

        /** 身上的方块有多结实，见 {@link RigidBody#strength(double)}。 */
        public Builder strength(double times) {
            strength = times;
            return this;
        }

        /** 钉在原地：不掉、推不动、不断，别的东西照样撞得上、站得住。身上的方块照常跑，挖光了就没了。 */
        public Builder still() {
            still = true;
            return this;
        }

        /** 像方块一样挖得掉，见 {@link BodyPlan#breakable}。 */
        public Builder breakable(BlockState like, net.minecraft.world.item.ItemStack drop) {
            com.gaodynasty.gdynworld.internal.physics.backend.BodySpec.of(this).digs.put("", new com.gaodynasty.gdynworld.internal.physics.backend.PartDig(like, drop.copy()));
            return this;
        }

        /**
         * 碰撞分组：名字随便起，带上包名。A 不碰 B 所在的组，它俩就互相穿过去，写在哪一边都行。
         * {@link Bodies#WORLD} 和 {@link Bodies#LIVING} 是固定的，只能写在 {@link #ignore} 里。每个世界最多 29 组。
         */
        public Builder group(java.util.Collection<String> names) {
            groups.addAll(names);
            return this;
        }

        public Builder group(String... names) {
            return group(List.of(names));
        }

        public Builder ignore(java.util.Collection<String> names) {
            ignores.addAll(names);
            return this;
        }

        public Builder ignore(String... names) {
            return ignore(List.of(names));
        }

        /** 归世界：写进存档，脚本重载和重启后都在。标签带上包名，用 {@link Bodies#kept} 找。 */
        public Builder keep(String tag) {
            if (tag.isBlank()) throw new IllegalArgumentException("Empty tag");
            this.tag = tag;
            return this;
        }

        /** 挂上刚体脚本（脚本 ID），要先 {@link #keep}。{@link Bodies#assemble} 已经挂好了。 */
        public Builder script(String id) {
            scripts.add(id);
            return this;
        }

        public RigidBody spawn() {
            if (!level.getServer().isSameThread()) throw new IllegalStateException("Rigid bodies require the server thread");
            if (shape.boxes().isEmpty() && blocks.isEmpty() && !still) throw new IllegalArgumentException("A body needs boxes or blocks");
            if (!((mass > 1e-6 || shape.boxes().isEmpty()) && mass < 1e9) || !(friction >= 0 && restitution >= 0 && restitution <= 1) || !Double.isFinite(friction + gravityScale)
                    || !(position.lengthSqr() < 4e15) || !Double.isFinite(velocity.lengthSqr() + spin.lengthSqr()) || !orientation.isFinite())
                throw new IllegalArgumentException("Invalid rigid body");
            var backend = Backends.of(level);
            if (!backend.ready(level)) throw new IllegalStateException("Physics backend " + backend.id() + " is not available here");
            if (shape.boxes().size() > 1) Backends.require(backend, Feature.COMPOUND);
            if (!blocks.isEmpty()) Backends.require(backend, Feature.BLOCKS);
            for (var b : shape.boxes()) if (com.gaodynasty.gdynworld.internal.physics.Forms.form(b) != null) Backends.require(backend, Feature.SHAPES);
            if (material) Backends.require(backend, Feature.MATERIAL);
            if (!tag.isEmpty()) Backends.require(backend, Feature.KEEP);
            if (!scripts.isEmpty() && tag.isEmpty()) throw new IllegalArgumentException("A body with scripts must be kept");
            var body = backend.create(this);
            if (!scripts.isEmpty()) com.gaodynasty.gdynworld.internal.script.ScriptRuntime.bodyScripts((com.gaodynasty.gdynworld.internal.physics.backend.BodyBase) body, scripts);
            return body;
        }
    }
}
