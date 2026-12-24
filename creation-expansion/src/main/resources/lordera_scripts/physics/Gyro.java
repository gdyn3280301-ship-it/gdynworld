package creation.physics;

import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.Physics;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * 陀螺仪：焊在谁身上就稳住谁。{@code hold} 是最多出多大的力矩，{@code level} 是多想站正，0 就只拦着不让乱转。
 * 力矩按那个物体的转动惯量给，轻的不会抖，重的力气不够就只是慢一点。空手右键开关。
 */
public class Gyro extends BodyScript {
    private RigidBody host;

    @Override public void plan(BodyPlan plan) {
        plan.look(Blocks.LODESTONE.defaultBlockState());
        plan.shape(new Vec3(0, 0.2, 0), Colliders.cylinder(0.3, 0.4), 0.4);
    }

    @Override public void onAttach(RigidBody body) {
        // 登记在自己身上，力矩也加在自己身上，由焊点传过去：焊点断了就只转它自己
        own(Physics.attach(body, (b, out) -> {
            if (off(body)) return;
            RigidBody it = host != null && host.active() ? host : body;
            double most = Props.get(body, "hold");
            Vec3 lean = it.pose().rotate(new Vec3(0, 1, 0)).cross(new Vec3(0, 1, 0)), want = lean.scale(3 * Props.get(body, "level")).subtract(it.spin());
            // 差多少转速，0.25 秒里补上
            var turn = it.pose().rotation();
            var d = turn.transformInverse(new org.joml.Vector3d(want.x, want.y, want.z));
            double[] in = it.inertia();
            turn.transform(d.mul(in[0] * 4, in[1] * 4, in[2] * 4));
            double big = d.length();
            if (big < 1e-4) return;
            if (big > most) d.mul(most / big);
            out.torque(new Vec3(d.x, d.y, d.z));
        }));
        body.onTouch(this, t -> {
            if (t.attack()) return;
            body.data().putBoolean("off", !off(body));
            body.push(new Vec3(0, 1e-3, 0));
            body.level().playSound(null, t.point().x, t.point().y, t.point().z, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4F, off(body) ? 0.5F : 0.7F);
        });
    }

    public static boolean off(RigidBody body) {
        return body.data().getBoolean("off");
    }

    /** 焊着谁。 */
    @Update(interval = 5)
    public void find(RigidBody body) {
        host = null;
        for (var j : Joints.of(body)) if (Links.kind(j).equals("weld")) host = j.first() == body ? j.second() : j.first();
    }
}
