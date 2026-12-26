package physics.parts;

import com.gaodynasty.gdynworld.api.physics.BodyPart;
import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.function.DoubleUnaryOperator;

/** 一个带悬挂的车轮。{@code hub} 是轮子垂到底时轮心的位置。怎么转由车的脚本每刻告诉它。 */
public class WheelPart extends BodyPart {
    /** 普通轮胎：滑到一成时抓得最牢，全滑只剩七成，所以能漂移也能救回来。 */
    public static final DoubleUnaryOperator ROAD = slip -> slip < 0.12 ? 1 : Math.max(0.7, 1 - (slip - 0.12) * 0.8);

    final Vec3 hub;
    final double radius, width;
    public final boolean steers, drives;
    public double grip = 1.05;
    public DoubleUnaryOperator curve = ROAD;
    public BlockState look = Blocks.BLACK_CONCRETE.defaultBlockState();
    public ScriptModel model;
    /** 轴能扛多大的力，见 {@link BodyPlan#hold}；0 是永远不掉。 */
    public double strength = 260;
    /** 轮子多重，撞的时候靠它自己的惯性甩下来。 */
    public double mass = 0.6;
    /** 滚动阻力占压在轮子上的力几成：轮胎一路被压扁又弹回来，要费劲。沙地、泥地在 {@link #push} 里另加。 */
    public double rolling = 0.02;
    private Joints.Wheel wheel;

    public WheelPart(Vec3 hub, double radius, double width, boolean steers, boolean drives) {
        this.hub = hub;
        this.radius = radius;
        this.width = width;
        this.steers = steers;
        this.drives = drives;
    }

    @Override public void plan(BodyPlan plan) {
        if (strength > 0) plan.tack(hub, mass).hold(hub, strength);
    }

    @Override public void loosened(RigidBody.Loose l) {
        if (l.left() == 0) off();
    }

    @Override public void attach(RigidBody body) {
        if (body.data().getBoolean(name() + ".lost")) return;
        wheel = Joints.wheel(script(), body, hub, radius, width).tyre(grip, curve);
        if (model != null) wheel.look(model);
        else wheel.look(look);
    }

    /** 掉下来，滚到一边去。 */
    public void off() {
        if (wheel == null) return;
        RigidBody car = body();
        Vec3 at = wheel.hub(), side = car.pose().rotate(new Vec3(Math.signum(hub.x), 0, 0));
        wheel.close();
        wheel = null;
        car.data().putBoolean(name() + ".lost", true);
        var loose = Bodies.create(script(), car.level(), Colliders.box(width, radius * 1.5, radius * 1.5)).at(at.add(side.scale(width + 0.1)))
                .rotation(car.orientation(new org.joml.Quaterniond())).velocity(car.velocityAt(at).scale(0.7).add(side.scale(3)).add(0, 3, 0), car.spin()).mass(mass).keep("wheel");
        if (model != null) loose.look(model);
        else loose.look(look);
        loose.spawn();
        car.level().playSound(null, at.x, at.y, at.z, net.minecraft.sounds.SoundEvents.ITEM_BREAK, net.minecraft.sounds.SoundSource.BLOCKS, 1, 0.6F);
    }

    /**
     * 发动机往胎面上给多大的力（负的倒车），{@code brake} 是刹车。没有最高速度：滚动阻力、空气阻力和它抵消时自然不再加速。
     * 每刻都要调，不给力时传 0，轮子靠阻力慢下来。
     */
    public void push(double force, double brake) {
        if (wheel == null) return;
        double soft = 0;
        if (wheel.ground() != null) {   // 踩得动的地面陷轮子
            var ground = body().level().getBlockState(wheel.ground());
            soft = ground.is(net.minecraft.tags.BlockTags.SAND) || ground.is(net.minecraft.tags.BlockTags.SNOW) || ground.is(Blocks.MUD) ? 0.12
                    : ground.is(Blocks.SOUL_SAND) ? 0.25 : ground.is(net.minecraft.tags.BlockTags.DIRT) ? 0.02 : 0;
        }
        double resist = (rolling + soft) * wheel.load(), left = Math.abs(force) - resist;
        if (brake <= 0 && left > 0) {
            wheel.drive(Math.signum(force) * 300, left);
            wheel.brake(0);
        } else {
            wheel.drive(0, 0);
            wheel.brake(Math.max(brake, -left));
        }
    }

    /** 掉了是 null。 */
    public Joints.Wheel wheel() {
        return wheel;
    }
}
