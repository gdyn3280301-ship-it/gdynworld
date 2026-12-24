package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.internal.physics.DecorSync;
import com.gaodynasty.gdynworld.internal.physics.Forms;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 只有样子的物理物体：碎块、弹壳、木屑、断肢。会掉、会滚、落在地上和船上，但不挡人、不推东西、点不到、不存档。
 * 全在每个玩家自己的电脑上算，服务端只说一声哪里掉了一块，所以各人看到的落点会差一点，玩法不要靠它。
 * <pre>{@code
 * Decor.block(Blocks.BRICKS.defaultBlockState()).size(0.3).life(200)
 *         .velocity(new Vec3(0, 6, 2), new Vec3(5, 0, 3)).spawn(level, pos);
 * }</pre>
 * 每个客户端最多同时有多少块由玩家自己设，满了先去掉最旧的。客户端脚本要自己画、要连起来，用 {@code ClientDecor}。
 */
public final class Decor {
    /** 离这么远的玩家收不到。 */
    public static final double SIGHT = 96;

    public final Colliders.Shape shape;
    public final @Nullable BlockState block;
    public final ItemStack item;
    public final @Nullable ScriptModel model;
    public double mass, friction = 0.6, bounce = 0.2, gravity = 1;
    public Vec3 velocity = Vec3.ZERO, spin = Vec3.ZERO;
    public int life = 200, shrink = 10;
    public boolean pile, through;

    private Decor(Colliders.Shape shape, @Nullable BlockState block, ItemStack item, @Nullable ScriptModel model) {
        this.shape = Forms.solid(shape);
        if (this.shape.boxes().isEmpty()) throw new IllegalArgumentException("Decor needs a shape");
        this.block = block;
        this.item = item;
        this.model = model;
        for (var b : this.shape.boxes()) mass += b.volume();
    }

    private Decor copy(Colliders.Shape shape) {
        Decor d = new Decor(shape, block, item, model);
        d.friction = friction;
        d.bounce = bounce;
        d.gravity = gravity;
        d.velocity = velocity;
        d.spin = spin;
        d.life = life;
        d.shrink = shrink;
        d.pile = pile;
        d.through = through;
        return d;
    }

    /** 一块方块外观的盒子，默认一整格。 */
    public static Decor block(BlockState block) {
        return new Decor(Colliders.box(1, 1, 1), block, ItemStack.EMPTY, null);
    }

    /** 一件物品，像掉落物那么大，捡不起来。 */
    public static Decor item(ItemStack item) {
        return new Decor(Colliders.box(0.35, 0.35, 0.06), null, item.copyWithCount(1), null);
    }

    public static Decor model(ScriptModel model, Colliders.Shape shape) {
        return new Decor(shape, null, ItemStack.EMPTY, model);
    }

    /** 只有形状，样子由客户端脚本自己画。 */
    public static Decor shape(Colliders.Shape shape) {
        return new Decor(shape, null, ItemStack.EMPTY, null);
    }

    /** 换成这个形状，重量按体积重算；球、圆柱也行。写在其他设置前后都可以，只有 {@link #mass} 要写在它后面。 */
    public Decor shaped(Colliders.Shape shape) {
        return copy(shape);
    }

    public Decor size(double all) {
        return shaped(Colliders.box(all, all, all));
    }

    public Decor size(double x, double y, double z) {
        return shaped(Colliders.box(x, y, z));
    }

    /** 比水轻的会浮：一立方格的水重 0.95。 */
    public Decor mass(double mass) {
        if (!(mass > 0)) throw new IllegalArgumentException("mass must be positive");
        this.mass = mass;
        return this;
    }

    public Decor material(double friction, double bounce) {
        this.friction = friction;
        this.bounce = bounce;
        return this;
    }

    public Decor gravity(double times) {
        gravity = times;
        return this;
    }

    /** 格/秒、弧度/秒。 */
    public Decor velocity(Vec3 linear, Vec3 spin) {
        velocity = linear;
        this.spin = spin;
        return this;
    }

    /** 留多少刻，默认 200，最多 12000；最后半秒缩小消失。 */
    public Decor life(int ticks) {
        life = Math.clamp(ticks, 1, 12000);
        shrink = Math.min(10, life);
        return this;
    }

    /** 同样写了 pile 的互相会碰，能堆起来；不写的互相穿过，便宜得多。 */
    public Decor pile() {
        pile = true;
        return this;
    }

    /** 连方块和船也穿过去。 */
    public Decor through() {
        through = true;
        return this;
    }

    public void spawn(ServerLevel level, Vec3 at) {
        spawn(level, new Colliders.Pose(at));
    }

    /** 这一刻结束时一起发给附近的玩家。之后再改这个对象不影响已经放出去的。 */
    public void spawn(ServerLevel level, Colliders.Pose at) {
        DecorSync.queue(level, copyWithMass(), at);
    }

    private Decor copyWithMass() {
        return copy(shape).mass(mass);
    }
}
