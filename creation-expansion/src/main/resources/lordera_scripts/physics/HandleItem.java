package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Action;
import com.gaodynasty.gdynworld.api.script.Parts;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 抓取手柄：右键抓住、再点放下。抓着时左键把它定在原地，完全不动；对着定住的左键点一下或者再抓就松开。
 * 按住 Tab 视角不动，鼠标直接转物体。滚轮拉远拉近，潜行滚轮左右转，疾跑键加滚轮前后转。潜行左键扔出去。
 * 抓着的物体照样有碰撞、照样拽着绳子，不会穿墙。
 */
public final class HandleItem extends KitItem {
    /** 每刻最多改这么多速度（格/秒），太大会把连着的东西扯断。 */
    private static final double PULL = 6;

    private static final class Grab {
        RigidBody body;
        /** 抓着哪一点，物体自己的坐标。 */
        Vec3 at;
        double far;
        /** 相对玩家朝向转了多少。 */
        final Quaterniond turn = new Quaterniond();
    }

    private final Map<UUID, Grab> grabs = new HashMap<>();

    @Override public String id() {
        return NS + "physics_handle";
    }

    @Override public void configure(ScriptItem def) {
        def.texture("lordera_creation:item/physics_handle").stackSize(1);
    }

    private static Quaterniond facing(ServerPlayer p) {
        return new Quaterniond().rotationY(-Math.toRadians(p.getYRot()));
    }

    @Override protected void use(ServerPlayer p, boolean sneak) {
        Grab g = grabs.remove(p.getUUID());
        if (g != null && !sneak) {
            tell(p, null);
            return;
        }
        Spot at = g != null && g.body.active() ? new Spot(g.body, g.at, Vec3.ZERO) : look(p, 48);
        if (at == null || at.body() == null) {
            say(p, "no_body");
            tell(p, null);
            return;
        }
        RigidBody b = at.body();
        var ice = Links.frozen(b);
        if (sneak) {
            tell(p, null);
            still(p, b);
            return;
        }
        if (ice != null) ice.close();
        hold(p, b, at.at());
    }

    /** 定住，已经定住的松开。 */
    private void still(ServerPlayer p, RigidBody b) {
        var ice = Links.frozen(b);
        if (ice != null) ice.close();
        else {
            b.velocity(Vec3.ZERO, Vec3.ZERO);
            Links.apply(Links.mark(Joints.fix(this, b, null), "freeze"));
        }
        say(p, ice != null ? "thawed" : "frozen");
    }

    @Action("lock") public void lock(ServerPlayer p, ItemStack s) {
        if (!p.isCreative()) return;
        Grab g = grabs.remove(p.getUUID());
        if (g != null) tell(p, null);
        Spot at = g != null && g.body.active() ? new Spot(g.body, g.at, Vec3.ZERO) : look(p, 48);
        if (at != null && at.body() != null) still(p, at.body());
    }

    /** 按住 Tab 拖鼠标：横着绕竖轴转，竖着绕画面的横轴转。 */
    void turn(ServerPlayer p, double yaw, double pitch) {
        if (Double.isFinite(yaw) && Double.isFinite(pitch)) scroll(p, 1, Math.clamp(yaw, -3, 3), Math.clamp(pitch, -3, 3));
    }

    static {
        ScriptEvents.client("lordera_creation:physics_turn").on(e -> {
            if (Parts.script(e.player().getMainHandItem()) instanceof HandleItem h) h.turn(e.player(), e.data().num("yaw"), e.data().num("pitch"));
        });
    }

    public void hold(ServerPlayer p, RigidBody b, Vec3 at) {
        Grab g = new Grab();
        g.body = b;
        g.at = at;
        g.far = Math.clamp(b.pose().world(at).distanceTo(p.getEyePosition()), 1.5, 48);
        g.turn.set(facing(p).conjugate().mul(b.orientation(new Quaterniond())));
        grabs.put(p.getUUID(), g);
        tell(p, g);
    }

    private void scroll(ServerPlayer p, double far, double yaw, double pitch) {
        Grab g = grabs.get(p.getUUID());
        if (g == null) return;
        g.far = Math.clamp(g.far * far, 1.5, 48);
        g.turn.premul(new Quaterniond().rotationY(yaw).rotateX(pitch));
    }

    private static final double NOTCH = Math.PI / 12;

    @Action("up") public void up(ServerPlayer p, ItemStack s) { scroll(p, 1.12, 0, 0); }
    @Action("down") public void down(ServerPlayer p, ItemStack s) { scroll(p, 1 / 1.12, 0, 0); }
    @Action("yaw_up") public void yawUp(ServerPlayer p, ItemStack s) { scroll(p, 1, NOTCH, 0); }
    @Action("yaw_down") public void yawDown(ServerPlayer p, ItemStack s) { scroll(p, 1, -NOTCH, 0); }
    @Action("pitch_up") public void pitchUp(ServerPlayer p, ItemStack s) { scroll(p, 1, 0, NOTCH); }
    @Action("pitch_down") public void pitchDown(ServerPlayer p, ItemStack s) { scroll(p, 1, 0, -NOTCH); }

    /** 朝看的方向扔出去。 */
    @Action("toss") public void toss(ServerPlayer p, ItemStack s) {
        Grab g = grabs.remove(p.getUUID());
        if (g == null) return;
        tell(p, null);
        if (g.body.active()) g.body.velocity(g.body.velocity().add(p.getLookAngle().scale(24)), g.body.spin());
    }

    @Override public void onTick(ItemStack stack, Level level, Entity holder, int slot, boolean selected) {
        if (grabs.isEmpty() || !(holder instanceof ServerPlayer p)) return;
        Grab g = grabs.get(p.getUUID());
        if (g == null) return;
        if (!is(p.getMainHandItem()) || !g.body.active() || !g.body.simulated() || g.body.level() != level) {
            grabs.remove(p.getUUID());
            tell(p, null);
            return;
        }
        if (!selected) return;
        RigidBody b = g.body;
        Quaterniond want = facing(p).mul(g.turn), d = want.mul(b.orientation(new Quaterniond()).conjugate(), new Quaterniond());
        if (d.w < 0) d.set(-d.x, -d.y, -d.z, -d.w);
        Vector3d axis = new Vector3d(d.x, d.y, d.z);
        double angle = 2 * Math.atan2(axis.length(), d.w);
        Vec3 spin = axis.length() < 1e-6 ? Vec3.ZERO : new Vec3(axis.x, axis.y, axis.z).normalize().scale(Math.min(8, angle * 5));
        Vec3 err = p.getEyePosition().add(p.getLookAngle().scale(g.far)).subtract(b.pose().world(g.at));
        Vec3 go = cap(err.scale(5), 40).add(p.getDeltaMovement().multiply(20, 0, 20)).subtract(spin.cross(b.pose().world(g.at).subtract(b.center())));
        b.velocity(b.velocity().add(cap(go.subtract(b.velocity()), PULL)).add(0, b.gravity() * 0.05, 0), b.spin().lerp(spin, 0.6));
    }

    private static Vec3 cap(Vec3 v, double most) {
        double l = v.length();
        return l > most ? v.scale(most / l) : v;
    }

    private static void tell(ServerPlayer p, Grab g) {
        var d = ScriptEvents.of("lordera_creation:physics_grab").bool("on", g != null);
        if (g != null) d.integer("body", g.body.syncId()).vec("at", g.at);
        d.to(p);
    }
}
