package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

/** 气球：点哪就系在哪。 */
public final class BalloonItem extends KitItem {
    @Override public String id() {
        return NS + "physics_balloon";
    }

    @Override public void configure(ScriptItem def) {
        def.texture("lordera_creation:item/physics_balloon").stackSize(1);
    }

    @Override protected void use(ServerPlayer p, boolean sneak) {
        Spot at = look(p, 24);
        if (at == null) say(p, "nothing");
        else {
            place(p.serverLevel(), at);
            say(p, "balloon");
        }
    }

    public RigidBody place(net.minecraft.server.level.ServerLevel level, Spot at) {
        double length = 4;
        Vec3 from = at.world(), knot = from.add(at.normal().scale(0.3)).add(0, 1.5, 0);
        RigidBody b = Bodies.assemble(level, NS + "physics/Balloon", knot.subtract(Balloon.KNOT), new Quaterniond());
        var j = Links.mark(Joints.rope(this, b, knot, at.body(), from), "rope");
        j.data().putDouble("length", length);
        Links.apply(j);
        return b;
    }
}
