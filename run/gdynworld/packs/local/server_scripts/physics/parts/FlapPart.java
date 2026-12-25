package physics.parts;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.BodyPart;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Wing;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

/**
 * 舵面：副翼、升降舵、方向舵。是一块真的板，前边用铰链挂在机体上，舵机把它转到想要的角度。
 * 力按板子现在真正转到的角度算，不按想要的算：被撞掉了、后面那块翅膀断了，这个舵就没用了。
 */
public class FlapPart extends BodyPart {
    final Vec3 at, up, forward;
    final double span, chord;
    final BlockState look;
    /** 舵机多大劲，挨多大力会掉，一下撞多重会掉。 */
    public double torque = 60, breakForce = 200, tough = 3;
    private Joints.Hinge joint;
    private RigidBody leaf;
    private Wing wing;

    /** @param at 板子中心；{@code up} 是板面朝上的方向，{@code forward} 朝前，铰链在前边 */
    public FlapPart(Vec3 at, Vec3 up, Vec3 forward, double span, double chord, BlockState look) {
        this.at = at;
        this.up = up;
        this.forward = forward;
        this.span = span;
        this.chord = chord;
        this.look = look;
    }

    private Vec3 pivot() {
        return at.add(forward.scale(chord / 2));
    }

    @Override public void attach(RigidBody body) {
        Vec3 side = forward.cross(up), size = side.scale(span - 0.06).add(up.scale(0.14)).add(forward.scale(chord - 0.04));
        leaf = child(() -> Bodies.create(script(), body.level(), Colliders.box(Math.abs(size.x), Math.abs(size.y), Math.abs(size.z))).at(body.pose().world(at))
                .rotation(body.orientation(new Quaterniond())).velocity(body.velocityAt(body.pose().world(at)), body.spin()).mass(0.06 * span * chord + 0.1).look(look).keep(body.tag()).spawn());
        if (leaf == null) return;
        leaf.drag(0);   // 空气的力由机体上那片翼面算
        joint = Joints.between(body, leaf) instanceof Joints.Hinge h ? h : Joints.hinge(script(), body, leaf, body.pose().world(pivot()), body.pose().rotate(side));
        joint.breakAt(breakForce, 0).onBreak(this::off);
        wing = Wing.add(script(), body, at, up, forward, span, chord);
        deflect(0);
        leaf.onDamage(script(), d -> {
            if (d.amount() > tough) drop();
        });
    }

    /** 连不住了没有。别的脚本把连接拆了也算掉了。 */
    private boolean gone() {
        if (joint != null && !joint.active()) off();
        return joint == null;
    }

    /** 想转到多少弧度，正的是后边往下，升力变大。 */
    public void deflect(double angle) {
        if (!gone()) joint.servo(Math.toDegrees(angle), torque * 12, torque * 0.8, torque);
    }

    /** 现在真的转到了多少弧度。 */
    public double angle() {
        return gone() ? 0 : Math.toRadians(joint.angle());
    }

    public boolean on() {
        return !gone();
    }

    public RigidBody leaf() {
        return leaf;
    }

    @Update(interval = 1)
    public void follow(RigidBody body) {
        if (gone()) return;
        wing.deflect(angle());
        if (body.level().getGameTime() % 5 == 0 && !held(body)) drop();
    }

    /** 铰链前面还有没有方块。机体全是模型的一直算有。 */
    private boolean held(RigidBody body) {
        if (body.pieces().isEmpty()) return true;
        for (var piece : body.pieces()) if (!piece.get(BlockPos.containing(piece.local().local(pivot().add(forward.scale(0.5))))).isAir()) return true;
        return false;
    }

    public void drop() {
        if (gone()) return;
        joint.close();
        off();
    }

    private void off() {
        joint = null;
        wing.close();
        leaf.drag(1);
        Vec3 p = leaf.position();
        leaf.level().playSound(null, p.x, p.y, p.z, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 1, 0.8F);
        abandon();
    }
}
