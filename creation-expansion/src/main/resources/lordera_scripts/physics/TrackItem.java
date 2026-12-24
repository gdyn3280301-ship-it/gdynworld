package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Action;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3d;
import org.joml.Quaterniond;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 轨道：点一处放一个控制点，自动从上一个接过来，朝你看的方向。点已有的控制点就接到它上面，能接成圈。潜行右键断开，从头开始。
 * 刚放的（或点中的）那个用滚轮升降，潜行滚轮左右倾斜，疾跑键加滚轮抬头低头。
 */
public final class TrackItem extends KitItem {
    private final Map<UUID, UUID> last = new HashMap<>();

    @Override public String id() {
        return NS + "coaster_track";
    }

    @Override public void configure(ScriptItem def) {
        def.texture("lordera_creation:item/coaster_track").stackSize(1);
    }

    @Override protected void use(ServerPlayer p, boolean sneak) {
        if (sneak) {
            last.remove(p.getUUID());
            say(p, "track_end");
            return;
        }
        Spot at = look(p, 32);
        if (at == null) {
            say(p, "nothing");
            return;
        }
        RigidBody from = chosen(p);
        if (at.body() != null && at.body().tag().equals(TrackAnchor.TAG)) {
            RigidBody to = at.body();
            boolean join = from != null && from != to && Tracks.base(from) == Tracks.base(to);
            if (join) from.data().putUUID("next", to.id());
            last.put(p.getUUID(), to.id());
            say(p, join ? "track_joined" : "track_chosen");
            return;
        }
        Vec3 up = at.normal(), way = p.getLookAngle();
        RigidBody a = place(p.serverLevel(), at.body(), at.world().add(up.scale(0.6)), way.subtract(up.scale(way.dot(up))), up);
        if (from != null && Tracks.base(from) == at.body()) from.data().putUUID("next", a.id());
        last.put(p.getUUID(), a.id());
        say(p, "track_placed");
    }

    private RigidBody chosen(ServerPlayer p) {
        UUID id = last.get(p.getUUID());
        return id == null ? null : Bodies.find(p.serverLevel(), id);
    }

    /** 放一个控制点，{@code on} 是 null 就固定在世界上。 */
    public RigidBody place(ServerLevel level, RigidBody on, Vec3 at, Vec3 way, Vec3 up) {
        RigidBody a = Bodies.assemble(level, TrackAnchor.TAG, at, frame(way, up));
        fix(a, on);
        return a;
    }

    private static Quaterniond frame(Vec3 way, Vec3 up) {
        Vec3 f = way.normalize(), u = up.subtract(f.scale(up.dot(f))).normalize(), r = f.cross(u);
        return new Quaterniond().setFromNormalized(new Matrix3d(f.x, f.y, f.z, u.x, u.y, u.z, r.x, r.y, r.z));
    }

    private void fix(RigidBody a, RigidBody on) {
        Links.apply(Links.mark(Joints.fix(this, a, on), on == null ? "freeze" : "weld"));
    }

    private void move(ServerPlayer p, double lift, double bank, double pitch) {
        RigidBody a = chosen(p);
        if (a == null) return;
        RigidBody on = Tracks.base(a);
        for (var j : Joints.of(a)) j.close();
        a.velocity(on == null ? Vec3.ZERO : on.velocity(), on == null ? Vec3.ZERO : on.spin());
        a.teleport(a.position().add(0, lift, 0), a.orientation(new Quaterniond()).rotateX(bank).rotateZ(pitch));
        fix(a, on);
    }

    private static final double NOTCH = Math.PI / 24;

    @Action("up") public void up(ServerPlayer p, ItemStack s) { move(p, 0.5, 0, 0); }
    @Action("down") public void down(ServerPlayer p, ItemStack s) { move(p, -0.5, 0, 0); }
    @Action("yaw_up") public void bankUp(ServerPlayer p, ItemStack s) { move(p, 0, NOTCH, 0); }
    @Action("yaw_down") public void bankDown(ServerPlayer p, ItemStack s) { move(p, 0, -NOTCH, 0); }
    @Action("pitch_up") public void pitchUp(ServerPlayer p, ItemStack s) { move(p, 0, 0, NOTCH); }
    @Action("pitch_down") public void pitchDown(ServerPlayer p, ItemStack s) { move(p, 0, 0, -NOTCH); }
}
