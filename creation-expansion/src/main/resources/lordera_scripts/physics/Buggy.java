package creation.physics;

import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * 四轮独立悬挂越野车（纯内置物理引擎 {@link Joints.Wheel} + {@link Seats} 驱动）：
 * <ul>
 *   <li>四轮独立弹簧阻尼悬挂 + 全轮驱动 + 随车速自适应前轮转向；</li>
 *   <li>支持主驾 + 副驾双座；右键车身直接上车，潜行键下车；</li>
 *   <li>WASD 驾驶，空格手刹漂移；翻车时按空格自动扶正。</li>
 * </ul>
 */
public class Buggy extends BodyScript {
    public static final String TAG = KitItem.NS + "physics/Buggy";

    static final Vec3 DRIVER_SEAT = new Vec3(0.42, 0.28, -0.15);
    static final Vec3 PASSENGER_SEAT = new Vec3(-0.42, 0.28, -0.15);

    // 轮心相对车身坐标：+Y 向上，+Z 向前，+X 向左
    private static final Vec3[] HUBS = {
            new Vec3(1.05, -0.22, 1.40),   // 0: 前左
            new Vec3(-1.05, -0.22, 1.40),  // 1: 前右
            new Vec3(1.05, -0.22, -1.30),  // 2: 后左
            new Vec3(-1.05, -0.22, -1.30)  // 3: 后右
    };

    private final Joints.Wheel[] wheels = new Joints.Wheel[4];
    private double steerDeg = 0.0;
    private int flipCooldown = 0;

    @Override public void plan(BodyPlan plan) {
        plan.material(0.55, 0.05);
        // 低重心重型底盘（防止高速过弯翻车）
        plan.part("chassis").look(Blocks.GRAY_CONCRETE.defaultBlockState());
        plan.box(new Vec3(0, -0.08, 0.05), new Vec3(1.75, 0.28, 3.45), 7.5);
        // 橙色越野车头机盖 + 尾翼
        plan.part("body").look(Blocks.ORANGE_CONCRETE.defaultBlockState());
        plan.box(new Vec3(0, 0.28, 1.12), new Vec3(1.58, 0.36, 1.25), 0.9);
        plan.box(new Vec3(0, 0.32, -1.25), new Vec3(1.62, 0.42, 0.85), 0.9);
        plan.box(new Vec3(0, 0.92, -1.52), new Vec3(1.65, 0.10, 0.32), 0.2);
        // 侧门槛与防滚架
        plan.part("cage").look(Blocks.POLISHED_DEEPSLATE.defaultBlockState());
        plan.box(new Vec3(0.84, 0.26, -0.05), new Vec3(0.14, 0.34, 1.55), 0.35);
        plan.box(new Vec3(-0.84, 0.26, -0.05), new Vec3(0.14, 0.34, 1.55), 0.35);
        plan.box(new Vec3(0, 0.02, 1.80), new Vec3(1.65, 0.22, 0.16), 0.4);
        plan.box(new Vec3(0, 0.02, -1.72), new Vec3(1.65, 0.22, 0.16), 0.4);
        // 车灯（前海晶灯 / 后红石尾灯）
        plan.part("headlights").look(Blocks.SEA_LANTERN.defaultBlockState());
        plan.box(new Vec3(0.56, 0.26, 1.78), new Vec3(0.28, 0.16, 0.08), 0.05);
        plan.box(new Vec3(-0.56, 0.26, 1.78), new Vec3(0.28, 0.16, 0.08), 0.05);
        plan.part("taillights").look(Blocks.REDSTONE_BLOCK.defaultBlockState());
        plan.box(new Vec3(0.56, 0.34, -1.69), new Vec3(0.28, 0.14, 0.08), 0.05);
        plan.box(new Vec3(-0.56, 0.34, -1.69), new Vec3(0.28, 0.14, 0.08), 0.05);
    }

    @Override public void onAttach(RigidBody body) {
        for (int i = 0; i < 4; i++) {
            wheels[i] = Joints.wheel(this, body, HUBS[i], 0.52, 0.38)
                    .suspension(0.48, 240.0, 28.0)
                    .tyre(1.45, slip -> Math.max(0.45, 1.0 - 0.45 * slip))
                    .inertia(0.85)
                    .look(Blocks.BLACK_CONCRETE.defaultBlockState());
        }
        body.onTouch(this, t -> {
            if (t.attack()) return;
            ServerPlayer p = t.player();
            if (Seats.rider(body, DRIVER_SEAT) == null) {
                if (Seats.sit(p, body, DRIVER_SEAT)) {
                    p.displayClientMessage(Component.translatable("message.lordera_creation.buggy.drive_hint"), true);
                }
            } else if (Seats.rider(body, PASSENGER_SEAT) == null) {
                Seats.sit(p, body, PASSENGER_SEAT);
            }
        });
    }

    @Update(interval = 1)
    public void drive(RigidBody body) {
        if (!body.simulated() || wheels[0] == null) return;
        if (flipCooldown > 0) flipCooldown--;

        LivingEntity driver = Seats.rider(body, DRIVER_SEAT);
        Seats.Input in = Seats.input(driver);

        // 车体当前前向速度（格/秒）
        Vec3 fwd = body.pose().rotate(new Vec3(0, 0, 1));
        Vec3 up = body.pose().rotate(new Vec3(0, 1, 0));
        double speed = body.velocity().dot(fwd);
        double absSpeed = Math.abs(speed);

        // 翻车自扶正：车身倒扣且按下空格
        if (driver != null && in.jump() && up.y < 0.25 && flipCooldown == 0) {
            flipCooldown = 30;
            body.velocity(body.velocity().add(0, 4.8, 0), fwd.scale(4.8));
            Vec3 pos = body.position();
            body.level().playSound(null, pos.x, pos.y, pos.z, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 0.9f, 0.9f);
            return;
        }

        // 随车速平滑限幅前轮转向角（低速灵活 32°，高速稳定 14°）
        double maxSteer = Math.max(14.0, 32.0 - absSpeed * 0.75);
        double targetSteer = in.left() * maxSteer;
        steerDeg += (targetSteer - steerDeg) * 0.35;
        wheels[0].steer(steerDeg);
        wheels[1].steer(steerDeg);

        if (driver == null) {
            // 无人驾驶时轻拉驻车制动
            for (var w : wheels) {
                w.drive(0, 0);
                w.brake(95.0);
            }
            return;
        }

        // 唤醒可能休眠的车身
        if (body.asleep() && (Math.abs(in.forward()) > 0.05 || Math.abs(in.left()) > 0.05)) {
            body.push(new Vec3(0, 0.02, 0));
        }

        if (in.jump()) {
            // 空格手刹漂移：锁死后轮，前轮保持滚动可甩尾
            wheels[0].drive(0, 0);
            wheels[1].drive(0, 0);
            wheels[0].brake(25.0);
            wheels[1].brake(25.0);
            wheels[2].drive(0, 0);
            wheels[3].drive(0, 0);
            wheels[2].brake(320.0);
            wheels[3].brake(320.0);
        } else if (Math.abs(in.forward()) > 0.05) {
            boolean braking = (in.forward() > 0 && speed < -1.2) || (in.forward() < 0 && speed > 1.2);
            if (braking) {
                for (var w : wheels) {
                    w.drive(0, 0);
                    w.brake(280.0);
                }
            } else {
                double targetSpeed = in.forward() > 0 ? 22.0 * in.forward() : 10.0 * in.forward();
                double torque = in.forward() > 0 ? 155.0 : 110.0;
                for (var w : wheels) {
                    w.brake(0);
                    w.drive(targetSpeed, torque);
                }
            }
        } else {
            // 松油门自然滑行 + 轻阻尼
            for (var w : wheels) {
                w.drive(0, 0);
                w.brake(18.0);
            }
        }

        // 行驶尾气 / 漂移尘土粒子与引擎声
        if (absSpeed > 4.0 && (body.level().getGameTime() % 3 == 0)) {
            Vec3 exhaust = body.pose().world(new Vec3(0, 0.1, -1.75));
            body.level().sendParticles(in.jump() ? ParticleTypes.CLOUD : ParticleTypes.SMOKE,
                    exhaust.x, exhaust.y, exhaust.z, in.jump() ? 3 : 1, 0.15, 0.05, 0.15, 0.02);
        }
        if (absSpeed > 2.5 && (body.level().getGameTime() % 6 == 0)) {
            Vec3 pos = body.position();
            float pitch = (float) Math.clamp(0.65 + absSpeed / 20.0, 0.65, 1.85);
            body.level().playSound(null, pos.x, pos.y, pos.z, SoundEvents.MINECART_RIDING, SoundSource.BLOCKS, 0.25f, pitch);
        }
    }
}
