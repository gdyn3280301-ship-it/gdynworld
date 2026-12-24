package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Action;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 调节器：右键点一个连接或者物体选中它，再点一次换下一项，滚轮调大调小，潜行右键拆掉。
 * 拿在手上时，附近物体受的每一份力都画成箭头：地面撑的、连接拉的、翅膀的升力。翅膀失速了是红的。
 */
public final class AdjusterItem extends KitItem {
    private static final class Pick {
        Joints.Joint joint;
        RigidBody body;
        int row;

        boolean live() {
            return joint != null ? joint.active() : body.active();
        }

        List<Links.Prop> props() {
            return joint != null ? Links.KINDS.get(Links.kind(joint)) : Props.of(body);
        }

        double get(Links.Prop p) {
            return joint != null ? Links.get(joint.data(), p) : Props.get(body, p.key());
        }

        void set(Links.Prop p, double v) {
            if (joint == null) {
                Props.set(body, p.key(), v);
                return;
            }
            // 绳子慢慢收放，得记住现在放了多长
            if (Links.kind(joint).equals("rope") && !joint.data().contains("out")) joint.data().putDouble("out", Links.out(joint));
            joint.data().putDouble(p.key(), v);
            Links.apply(joint);
        }
    }

    private final Map<UUID, Pick> picks = new HashMap<>();

    @Override public String id() {
        return NS + "physics_adjuster";
    }

    @Override public void configure(ScriptItem def) {
        def.texture("lordera_creation:item/physics_adjuster").stackSize(1);
    }

    /** 视线从旁边 0.35 格内擦过的、最近的连接。比 {@code most} 远的不算。 */
    public static Joints.Joint joint(ServerLevel level, Vec3 eye, Vec3 way, double most) {
        Joints.Joint best = null;
        double far = most;
        for (Joints.Joint j : Joints.all(level)) {
            if (!Links.KINDS.containsKey(Links.kind(j)) || j.first().tag().equals(TrackAnchor.TAG)) continue;
            Vec3 a = j.at(), d = j.atSecond().subtract(a);
            int n = Math.clamp((int) (d.length() * 4), 1, 200);
            for (int i = 0; i <= n; i++) {
                Vec3 p = a.add(d.scale((double) i / n)).subtract(eye);
                double s = p.dot(way);
                if (s < 0 || s > far || p.subtract(way.scale(s)).lengthSqr() > 0.12) continue;
                far = s;
                best = j;
            }
        }
        return best;
    }

    @Override protected void use(ServerPlayer p, boolean sneak) {
        Spot at = look(p, 32);
        Vec3 eye = p.getEyePosition();
        Joints.Joint j = joint(p.serverLevel(), eye, p.getLookAngle(), at == null ? 32 : at.world().distanceTo(eye) + 0.6);
        RigidBody b = j != null || at == null ? null : at.body();
        if (sneak) {
            Pick was = picks.get(p.getUUID());
            if (j != null) j.close();
            else if (b != null && b.tag().startsWith(NS)) b.close();
            else {
                say(p, b != null ? "not_mine" : "nothing");
                return;
            }
            if (was != null && !was.live()) picks.remove(p.getUUID());
            say(p, "removed");
            return;
        }
        if (j == null && b == null) {
            picks.remove(p.getUUID());
            show(p, null);
            return;
        }
        Pick was = picks.get(p.getUUID());
        if (was != null && was.joint == j && was.body == b) was.row = (was.row + 1) % Math.max(1, was.props().size());
        else {
            Pick now = new Pick();
            now.joint = j;
            now.body = b;
            picks.put(p.getUUID(), now);
        }
    }

    private void turn(ServerPlayer p, int notches) {
        Pick k = picks.get(p.getUUID());
        if (k == null || !k.live() || k.props().isEmpty()) return;
        Links.Prop prop = k.props().get(k.row % k.props().size());
        k.set(prop, prop.turn(k.get(prop), notches));
        show(p, k);
    }

    @Action("up") public void up(ServerPlayer p, ItemStack s) { turn(p, 1); }
    @Action("down") public void down(ServerPlayer p, ItemStack s) { turn(p, -1); }
    @Action("fast_up") public void fastUp(ServerPlayer p, ItemStack s) { turn(p, 5); }
    @Action("fast_down") public void fastDown(ServerPlayer p, ItemStack s) { turn(p, -5); }

    @Override public void onTick(ItemStack stack, Level level, Entity holder, int slot, boolean selected) {
        if (!(holder instanceof ServerPlayer p) || !p.isCreative()) return;
        if (!selected) {
            if (!is(p.getMainHandItem()) && picks.remove(p.getUUID()) != null) show(p, null);
            return;
        }
        if (p.tickCount % 2 == 0) arrows(p);
        if (p.tickCount % 4 != 0) return;
        Pick k = picks.get(p.getUUID());
        if (k != null && !k.live()) {
            picks.remove(p.getUUID());
            k = null;
        }
        show(p, k);
    }

    private static void show(ServerPlayer p, Pick k) {
        var d = ScriptEvents.of("lordera_creation:physics_panel").bool("on", k != null);
        if (k != null) {
            var rows = new ListTag();
            for (Links.Prop prop : k.props()) {
                var t = new CompoundTag();
                t.putString("key", prop.key());
                t.putDouble("value", k.get(prop));
                rows.add(t);
            }
            d.tag().put("rows", rows);
            d.integer("row", k.props().isEmpty() ? 0 : k.row % k.props().size());
            if (k.joint != null) {
                d.str("title", Links.kind(k.joint)).num("force", k.joint.force()).num("torque", k.joint.torque());
                switch (k.joint) {
                    case Joints.Hinge h -> d.num("now", h.angle()).str("unit", "angle");
                    case Joints.Rope r -> d.num("now", r.length()).str("unit", "length");
                    case Joints.Custom c when Links.kind(c).equals("slider") -> d.num("now", c.value(Joints.Axis.MOVE_X)).str("unit", "place");
                    default -> {}
                }
            } else {
                d.str("title", Props.is(k.body, Thruster.class) ? "thruster" : Props.is(k.body, Gyro.class) ? "gyro" : Props.is(k.body, Balloon.class) ? "balloon" : Props.is(k.body, TrackAnchor.class) ? "track" : "body");
                d.num("mass", k.body.mass()).num("now", k.body.velocity().length()).str("unit", "moving").num("stress", k.body.stress());
            }
        }
        d.to(p);
    }

    /** 附近的力，每份 7 个数：在哪、多大、哪一种（0 普通，1 翅膀，2 失速的翅膀）。 */
    private static void arrows(ServerPlayer p) {
        List<double[]> out = new ArrayList<>();
        for (RigidBody b : Bodies.near(p.serverLevel(), p.position(), 32)) {
            if (!b.simulated()) continue;
            var lifts = b.lifts();
            for (var l : lifts) out.add(new double[]{l.at().x, l.at().y, l.at().z, l.force().x, l.force().y, l.force().z, l.stalled() ? 2 : 1});
            // 翅膀的力也在 loads 里，已经画过的不再画一遍
            for (var l : b.loads()) if (lifts.stream().noneMatch(w -> w.at().closerThan(l.at(), 1.6)))
                out.add(new double[]{l.at().x, l.at().y, l.at().z, l.force().x, l.force().y, l.force().z, 0});
        }
        out.removeIf(a -> a[3] * a[3] + a[4] * a[4] + a[5] * a[5] < 1);
        out.sort((a, b) -> Double.compare(b[3] * b[3] + b[4] * b[4] + b[5] * b[5], a[3] * a[3] + a[4] * a[4] + a[5] * a[5]));
        int n = Math.min(out.size(), 150);
        int[] raw = new int[n * 7];
        Vec3 o = p.position();
        for (int i = 0; i < n; i++) {
            double[] a = out.get(i);
            for (int k = 0; k < 7; k++) raw[i * 7 + k] = Float.floatToRawIntBits((float) (a[k] - (k == 0 ? o.x : k == 1 ? o.y : k == 2 ? o.z : 0)));
        }
        var d = ScriptEvents.of("lordera_creation:physics_forces").vec("from", o);
        d.tag().putIntArray("list", raw);
        d.to(p);
    }
}
