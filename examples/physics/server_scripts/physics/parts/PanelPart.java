package physics.parts;

import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 用螺栓装上去的板：引擎盖、护板、机翼。只说装在谁身上、螺栓在哪、多结实，掉不掉由力算：
 * 撞、挂东西、甩、挨打都一样，一颗扛不住就断一颗，全断了才掉，装在它上面的跟着一起走。
 */
public class PanelPart extends HullPart {
    final BlockState look;
    /** 每颗螺栓能扛多大的力，见 {@link BodyPlan#hold}。 */
    public double strength;
    /** 断一颗，那个角翘起多少弧度。 */
    private static final double LIFT = 0.1;

    private final List<Vec3> bolts = new ArrayList<>(4);
    private java.util.function.Supplier<String> on;

    /** 默认底面四个角各一颗，装在主体上。 */
    public PanelPart(Vec3 center, Vec3 size, double mass, double strength, BlockState look) {
        super(center, size, mass);
        this.strength = strength;
        this.look = look;
    }

    /** 螺栓换成这几颗。 */
    public PanelPart bolts(Vec3... at) {
        bolts.clear();
        bolts.addAll(List.of(at));
        return this;
    }

    /** 装在另一块上，那一块掉了它也跟着。 */
    public PanelPart on(HullPart other) {
        on = other::name;   // 名字造的时候才有
        return this;
    }

    @Override public void plan(BodyPlan plan) {
        super.plan(plan);
        plan.look(look);
        if (on != null) plan.on(on.get());
        for (Vec3 b : bolts()) plan.hold(b, strength);
    }

    private List<Vec3> bolts() {
        if (bolts.isEmpty()) {
            Vec3 h = size.scale(0.5);
            for (int x = -1; x <= 1; x += 2) for (int z = -1; z <= 1; z += 2) bolts.add(center.add(x * h.x * 0.8, -h.y, z * h.z * 0.8));
        }
        return bolts;
    }

    @Override public void loosened(RigidBody.Loose l) {
        Vec3 at = l.at();
        if (l.left() > 0) {   // 松了的那个角翘起来
            Vec3 foot = Vec3.ZERO;
            for (Vec3 b : bolts()) foot = foot.add(b.scale(1.0 / bolts.size()));
            Vec3 r = body().pose().local(at).subtract(center), out = center.subtract(foot).normalize();
            r = r.subtract(out.scale(r.dot(out)));
            if (r.lengthSqr() > 1e-4) {
                Vec3 pivot = center.subtract(r), turn = r.cross(out).normalize().scale(Math.sin(LIFT / 2));
                var q = new org.joml.Quaterniond(turn.x, turn.y, turn.z, Math.cos(LIFT / 2));
                var v = q.transform(new org.joml.Vector3d(pivot.x, pivot.y, pivot.z));
                body().shift(name(), new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(pivot.subtract(v.x, v.y, v.z), q));
            }
        }
        body().level().playSound(null, at.x, at.y, at.z, l.left() == 0 ? SoundEvents.ITEM_BREAK : SoundEvents.CHAIN_BREAK, SoundSource.BLOCKS, 1, l.left() == 0 ? 0.8F : 1.4F);
    }

    @Override public void damaged(RigidBody.Damage d) {
        if (fitted()) body().level().playSound(null, d.point().x, d.point().y, d.point().z, SoundEvents.IRON_GOLEM_HURT, SoundSource.BLOCKS, 0.6F, 1.3F);
    }
}
