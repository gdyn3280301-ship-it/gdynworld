package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3d;
import org.joml.Quaterniond;

/** 过山车：点轨道放一辆。旁边已经有车就挂在它后面，连成一列。 */
public final class CartItem extends KitItem {
    /** 两辆车中心隔多远。 */
    private static final double GAP = 2.2;

    @Override public String id() {
        return NS + "coaster_cart";
    }

    @Override public void configure(ScriptItem def) {
        def.texture("lordera_creation:item/coaster_cart").stackSize(1);
    }

    @Override protected void use(ServerPlayer p, boolean sneak) {
        var n = Tracks.look(p.serverLevel(), p.getEyePosition(), p.getLookAngle(), 32);
        if (n == null) say(p, "no_track");
        else say(p, place(p.serverLevel(), n.run(), n.at()) == null ? "track_short" : "cart");
    }

    /** 放在轨道的 {@code s} 处，挨着车就挂上去。放不下是 null。 */
    public RigidBody place(ServerLevel level, Tracks.Run run, double s) {
        RigidBody mate = null;
        double near = 3.5;
        for (RigidBody b : Bodies.kept(level, CoasterCart.TAG)) {
            double d = b.position().distanceTo(run.world(s));
            if (d >= near) continue;
            near = d;
            mate = b;
        }
        boolean behind = true;
        if (mate != null) {
            double m = run.curve.nearest(run.local(mate.position()));
            behind = !(run.curve.loop() ? run.curve.wrap(s - m) < run.curve.length() / 2 : s > m);
            s = run.curve.wrap(m + (behind ? -GAP : GAP));
        }
        if (!run.curve.loop() && (s < 0.7 || s > run.curve.length() - 0.7)) return null;
        // 车是直的，按前后两处的连线摆
        Vec3 a = run.world(run.curve.wrap(s - 0.6)), b = run.world(run.curve.wrap(s + 0.6)), f = b.subtract(a).normalize(), u = run.up(s);
        u = u.subtract(f.scale(u.dot(f))).normalize();
        Vec3 x = u.cross(f);
        RigidBody cart = Bodies.assemble(level, CoasterCart.TAG, a.lerp(b, 0.5).add(u.scale(0.3)), new Quaterniond().setFromNormalized(new Matrix3d(x.x, x.y, x.z, u.x, u.y, u.z, f.x, f.y, f.z)));
        if (mate != null) {
            cart.velocity(mate.velocity(), mate.spin());
            Vec3 on = cart.pose().world(behind ? CoasterCart.FRONT : CoasterCart.REAR), to = mate.pose().world(behind ? CoasterCart.REAR : CoasterCart.FRONT);
            double l = on.distanceTo(to);
            var rod = Links.mark(Joints.rope(this, cart, on, mate, to), "coupler");
            rod.range(l, l);
        }
        return cart;
    }
}
