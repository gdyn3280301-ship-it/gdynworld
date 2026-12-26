package physics.parts;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.BodyPart;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

/**
 * 车门：竖着的铰链、锁扣、会被撞掉。开锁以后没有马达拉着，靠惯性自己甩；甩回来撞上就锁住。
 */
public class DoorPart extends BodyPart {
    final Vec3 center, size, hinge;
    /** 开到多少度，正负就是往哪边开。 */
    final double open, mass;
    final BlockState look;
    /** 超过就掉：铰链受的力，和把门硬掰过头的力矩（正常开到头约 40）。 */
    public double breakForce = 150, breakTorque = 80;
    /** 能挨多少原版伤害。 */
    public double health = 20;
    private Joints.Hinge joint;
    private RigidBody leaf;
    private int pushing;
    /** 开过这么多才会再锁上，不然一开锁就又扣住了。 */
    private boolean ajar;

    public DoorPart(Vec3 center, Vec3 size, Vec3 hinge, double open, double mass, BlockState look) {
        this.center = center;
        this.size = size;
        this.hinge = hinge;
        this.open = open;
        this.mass = mass;
        this.look = look;
    }

    @Override public void attach(RigidBody body) {
        leaf = child(() -> Bodies.create(script(), body.level(), Colliders.box(size.x, size.y, size.z)).at(body.pose().world(center))
                .rotation(body.orientation(new Quaterniond())).velocity(body.velocity(), body.spin()).mass(mass).look(look).keep(body.tag()).spawn());
        if (leaf == null) return;
        if (Joints.between(body, leaf) instanceof Joints.Hinge h) joint = h;
        else {
            joint = Joints.hinge(script(), body, leaf, body.pose().world(hinge), body.pose().rotate(new Vec3(0, 1, 0)));
            latch(true);
        }
        joint.breakAt(breakForce, breakTorque).onBreak(this::off);
        ajar = !latched();
        leaf.onTouch(script(), t -> {
            if (!t.attack()) toggle();
        });
        leaf.onDamage(script(), d -> {
            health -= d.amount();
            if (health > 0 || joint == null) return;
            joint.close();
            off();
        });
    }

    /** 连不住了没有。别的脚本把连接拆了也算掉了。 */
    private boolean gone() {
        if (joint != null && !joint.active()) off();
        return joint == null;
    }

    public boolean latched() {
        return !gone() && body().data().getBoolean(name() + ".latched");
    }

    /** 还在车上没有。 */
    public boolean on() {
        return !gone();
    }

    public RigidBody leaf() {
        return leaf;
    }

    public double angle() {
        return gone() ? 0 : joint.angle();
    }

    private void latch(boolean shut) {
        body().data().putBoolean(name() + ".latched", shut);
        joint.release();
        if (shut) joint.limits(0, 0);
        else joint.limits(Math.min(0, open), Math.max(0, open));
    }

    /** 只开锁，不推。 */
    public void unlatch() {
        if (!latched()) return;
        latch(false);
        ajar = false;
    }

    public void toggle() {
        if (gone()) return;
        boolean opening = Math.abs(joint.angle()) < Math.abs(open) * 0.4;
        unlatch();
        joint.servo(opening ? open : 0, 6 * mass, 1.5 * mass, 12 * mass);
        ajar |= !opening;
        pushing = 25;   // 手推一秒多，然后松手随它甩
        sound(opening ? SoundEvents.IRON_DOOR_OPEN : SoundEvents.IRON_DOOR_CLOSE, 0.6F);
    }

    @Update(interval = 1)
    public void tick(RigidBody car) {
        if (gone() || latched()) return;
        double a = Math.abs(joint.angle());
        if (a > 8) ajar = true;
        if (ajar && a < 2) {
            latch(true);
            sound(SoundEvents.IRON_TRAPDOOR_CLOSE, 0.8F);
        } else if (pushing > 0 && --pushing == 0) joint.release();
    }

    private void off() {
        sound(SoundEvents.ITEM_BREAK, 1);
        joint = null;
        abandon();   // 掉下来的门留在地上，带着当时的速度飞
    }

    private void sound(net.minecraft.sounds.SoundEvent s, float volume) {
        Vec3 at = leaf.position();
        leaf.level().playSound(null, at.x, at.y, at.z, s, SoundSource.BLOCKS, volume, 1.2F);
    }
}
