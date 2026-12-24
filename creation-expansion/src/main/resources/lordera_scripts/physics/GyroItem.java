package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

/** 陀螺仪：点物体的一面，粘上去，让整个物体转得慢、站得正。 */
public final class GyroItem extends KitItem {
    @Override public String id() {
        return NS + "physics_gyro";
    }

    @Override public void configure(ScriptItem def) {
        def.texture("minecraft:item/recovery_compass_00").stackSize(1);
    }

    @Override protected void use(ServerPlayer p, boolean sneak) {
        Spot at = look(p, 24);
        if (at == null || at.body() == null) say(p, at == null ? "nothing" : "gyro_body");
        else {
            place(p.serverLevel(), at);
            say(p, "gyro");
        }
    }

    public RigidBody place(net.minecraft.server.level.ServerLevel level, Spot at) {
        Vec3 n = at.normal();
        RigidBody b = Bodies.assemble(level, NS + "physics/Gyro", at.world().add(n.scale(0.01)), new Quaterniond().rotationTo(0, 1, 0, n.x, n.y, n.z));
        Links.apply(Links.mark(Joints.fix(this, b, at.body()), "weld"));
        return b;
    }
}
