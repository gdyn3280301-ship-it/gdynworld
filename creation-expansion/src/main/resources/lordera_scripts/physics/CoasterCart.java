package creation.physics;

import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

/**
 * 过山车：前后各一处扣在轨道上，自己不带动力，靠重力、链条、弹射。+Z 是前面。
 * 轨道断了就真的飞出去，落到下一段轨道上、方向差不多就重新扣上；弯太急、太快会脱轨。
 */
public class CoasterCart extends BodyScript {
    public static final String TAG = KitItem.NS + "physics/CoasterCart";
    static final Vec3 SEAT = new Vec3(0, 0.15, -0.1);
    /** 车钩。 */
    static final Vec3 FRONT = new Vec3(0, -0.1, 0.95), REAR = new Vec3(0, -0.1, -0.95);
    private static final Vec3[] HOOKS = {new Vec3(0, -0.3, 0.6), new Vec3(0, -0.3, -0.6)};
    /** 一处轨道扣能扛多大力，超过就脱轨。 */
    public double grip = 2500;

    private final Joints.Rail[] rails = new Joints.Rail[2];
    private final Tracks.Run[] runs = new Tracks.Run[2];
    private final int[] rest = new int[2];

    @Override public void plan(BodyPlan plan) {
        plan.look(Blocks.RED_CONCRETE.defaultBlockState()).material(0.2, 0).ignore(TrackAnchor.GROUP);
        plan.box(new Vec3(0, -0.05, 0), new Vec3(1, 0.15, 1.7), 1.5);
        plan.box(new Vec3(0.45, 0.2, 0), new Vec3(0.1, 0.35, 1.7), 0.3);
        plan.box(new Vec3(-0.45, 0.2, 0), new Vec3(0.1, 0.35, 1.7), 0.3);
        plan.box(new Vec3(0, 0.3, 0.8), new Vec3(0.8, 0.55, 0.1), 0.3);
        plan.box(new Vec3(0, 0.45, -0.75), new Vec3(0.8, 0.85, 0.15), 0.3);
    }

    @Override public void onAttach(RigidBody body) {
        // 存档带回来的扣子不知道属于哪条轨道，重新扣
        for (var j : Joints.of(body)) if (j instanceof Joints.Rail) j.close();
        body.onTouch(this, t -> {
            if (!t.attack() && Seats.rider(body, SEAT) == null) Seats.sit(t.player(), body, SEAT);
        });
    }

    public boolean railed() {
        return on(0) || on(1);
    }

    private boolean on(int i) {
        return rails[i] != null && rails[i].active();
    }

    /** 沿着轨道的速度，没扣着是 0。 */
    public double speed() {
        return on(0) ? rails[0].speed() : on(1) ? rails[1].speed() : 0;
    }

    @Update(interval = 1)
    public void ride(RigidBody body) {
        if (!body.simulated()) return;
        for (int i = 0; i < 2; i++) {
            if (rails[i] != null && runs[i].stale()) {
                rails[i].close();
                rails[i] = null;
            }
            if (!on(i)) hook(body, i);
        }
        boolean led = false;
        for (int i = 0; i < 2; i++) {
            if (!on(i)) continue;
            if (led) rails[i].release();   // 一处出力就够了
            else drive(body, rails[i], runs[i].zone(rails[i].position()));
            led = true;
        }
    }

    private static void drive(RigidBody body, Joints.Rail r, Tracks.Zone z) {
        double v = r.speed();
        if (z == null) r.release();
        else if (z.kind() == Tracks.Zone.BRAKE) {
            if (v > z.speed()) r.motor(z.speed(), z.power());
            else if (z.speed() == 0) r.motor(0, z.power());
            else r.release();
        } else if (v < z.speed()) {
            if (body.asleep()) body.push(new Vec3(0, 0.01, 0));
            r.motor(z.speed(), z.power());
        } else r.release();   // 链条只会往前拽，车比它快就脱开
    }

    /** 离轨道够近、方向差不多就扣上。 */
    private void hook(RigidBody body, int i) {
        if (rest[i] > 0) {
            rest[i]--;
            return;
        }
        Vec3 p = body.pose().world(HOOKS[i]);
        var n = Tracks.near(body.level(), p, on(1 - i) ? 0.9 : 0.6);
        if (n == null) return;
        var run = n.run();
        Vec3 way = run.way(n.at()), fore = body.pose().rotate(new Vec3(0, 0, 1)), up = body.pose().rotate(new Vec3(0, 1, 0));
        if (Math.abs(way.dot(fore)) < 0.6 || run.up(n.at()).dot(up) < 0.3) return;
        double over = p.subtract(run.world(n.at())).dot(way);
        if (!run.curve.loop() && (n.at() < 0.05 && over < 0.01 || n.at() > run.curve.length() - 0.05 && over > -0.01)) return;   // 还没进来，或者刚出去
        // 倒着放的车，扣子转半圈
        var facing = body.orientation(new Quaterniond()).mul(new Quaterniond().rotationY(way.dot(fore) > 0 ? -Math.PI / 2 : Math.PI / 2));
        runs[i] = run;
        rails[i] = Joints.rail(this, body, p, facing, run.on, run.now()).grip(Joints.Grip.ROLL);
        rails[i].breakAt(grip, 0).onBreak(() -> {
            rest[i] = 20;
            body.level().playSound(null, p.x, p.y, p.z, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.7F, 1.3F);
        });
        rails[i].onLeave(end -> rest[i] = 2);
    }

    @Update(interval = 6)
    public void rattle(RigidBody body) {
        if (!on(0) && !on(1)) return;
        double v = Math.abs(speed());
        if (v < 2 || body.asleep()) return;
        Vec3 p = body.position();
        body.level().playSound(null, p.x, p.y, p.z, SoundEvents.MINECART_RIDING, SoundSource.BLOCKS, (float) Math.min(0.5, v / 40), (float) Math.min(2, 0.6 + v / 25));
    }
}
