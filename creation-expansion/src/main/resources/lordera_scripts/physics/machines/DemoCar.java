package creation.physics.machines;

import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import physics.parts.DoorPart;
import physics.parts.HullPart;
import physics.parts.HumPart;
import physics.parts.PanelPart;
import physics.parts.SeatPart;
import physics.parts.WheelPart;

/**
 * 小轿车：后驱，W 油门、S 刹车和倒车、A D 转向、空格手刹（甩尾）、潜行下车。右键车身上车，右键车门开关门。
 * 引擎盖、后备箱、车门打得掉也撞得掉；潜行拿着方块能往车上放。
 * 全是组件拼的，核心不知道什么是车。原点在底盘中间，+Z 是车头，+X 是左边。
 */
public class DemoCar extends BodyScript {
    /** 发动机功率、最大牵引力、刹车力。没有最高速度：功率 = 阻力 × 速度时就到头了，所以更重、更方、路更软都会更慢。 */
    static final Param.Dbl POWER = Param.decimal("power", 900).range(50, 5000);
    static final Param.Dbl PULL = Param.decimal("pull", 70).range(10, 500);
    static final Param.Dbl BRAKE = Param.decimal("brake", 110).range(10, 800);

    final HullPart floor = new HullPart(new Vec3(0, 0, 0), new Vec3(1.4, 0.2, 3.9), 4.5);
    final PanelPart hood = new PanelPart(new Vec3(0, 0.4, 1.4), new Vec3(1.6, 0.5, 1.1), 1.2, 300, Blocks.LIGHT_BLUE_CONCRETE.defaultBlockState());
    final PanelPart trunk = new PanelPart(new Vec3(0, 0.4, -1.5), new Vec3(1.6, 0.5, 0.9), 0.6, 220, Blocks.LIGHT_BLUE_CONCRETE.defaultBlockState());
    /** 车顶和四根立柱是一整块。 */
    final PanelPart roof = new PanelPart(new Vec3(0, 1.8, -0.25), new Vec3(1.6, 0.08, 1.7), 0.2, 160, Blocks.WHITE_CONCRETE.defaultBlockState())
            .<PanelPart>with(new Vec3(0.76, 1.2, 0.56), new Vec3(0.07, 1.12, 0.07), 0.03).<PanelPart>with(new Vec3(-0.76, 1.2, 0.56), new Vec3(0.07, 1.12, 0.07), 0.03)
            .<PanelPart>with(new Vec3(0.76, 1.2, -1.06), new Vec3(0.07, 1.12, 0.07), 0.03).<PanelPart>with(new Vec3(-0.76, 1.2, -1.06), new Vec3(0.07, 1.12, 0.07), 0.03)
            .bolts(new Vec3(0.76, 0.64, 0.56), new Vec3(-0.76, 0.64, 0.56), new Vec3(0.76, 0.64, -1.06), new Vec3(-0.76, 0.64, -1.06));

    final HumPart engine = new HumPart("lordera_creation.builtin:sounds/engine", 1.1);

    final SeatPart driver = new SeatPart(new Vec3(0.38, 0.32, -0.3));
    final SeatPart mate = new SeatPart(new Vec3(-0.38, 0.32, -0.3));

    final WheelPart wheelFrontLeft = new WheelPart(new Vec3(0.86, -0.38, 1.3), 0.4, 0.26, true, false);
    final WheelPart wheelFrontRight = new WheelPart(new Vec3(-0.86, -0.38, 1.3), 0.4, 0.26, true, false);
    final WheelPart wheelBackLeft = new WheelPart(new Vec3(0.86, -0.38, -1.3), 0.4, 0.26, false, true);
    final WheelPart wheelBackRight = new WheelPart(new Vec3(-0.86, -0.38, -1.3), 0.4, 0.26, false, true);

    final DoorPart doorLeft = new DoorPart(new Vec3(0.8, 0.44, -0.24), new Vec3(0.07, 0.62, 1.42), new Vec3(0.8, 0.44, 0.48), -68, 0.35,
            Blocks.LIGHT_BLUE_CONCRETE.defaultBlockState());
    final DoorPart doorRight = new DoorPart(new Vec3(-0.8, 0.44, -0.24), new Vec3(0.07, 0.62, 1.42), new Vec3(-0.8, 0.44, 0.48), 68, 0.35,
            Blocks.LIGHT_BLUE_CONCRETE.defaultBlockState());

    private double steer;

    public WheelPart[] wheels() {
        return new WheelPart[]{wheelFrontLeft, wheelFrontRight, wheelBackLeft, wheelBackRight};
    }

    @Override public void plan(BodyPlan plan) {
        plan.look(Blocks.WHITE_CONCRETE.defaultBlockState()).material(0.4, 0.05);
    }

    @Override public void onAttach(RigidBody car) {
        car.onTouch(this, t -> {
            if (t.attack() || Seats.of(t.player()) != null) return;
            // 从哪边上就坐哪边，占了坐另一边
            boolean left = car.pose().local(t.player().position()).x >= 0;
            if (!(left ? driver : mate).sit(t.player())) (left ? mate : driver).sit(t.player());
        });
        car.onHit(this, 12, h -> {
            if (h.other() != null && h.other().tag().equals(car.tag())) return;
            car.level().playSound(null, h.point().x, h.point().y, h.point().z, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS,
                    (float) Math.min(1, h.impulse() / 80), 0.7F);
        });
    }

    @Update(interval = 1)
    public void drive(RigidBody car) {
        boolean manned = driver.rider() != null;
        hum(car, manned);
        if (!manned && car.asleep()) return;   // 停着的车不用管
        control(car, manned ? driver.input() : null);
        if (driver.rider() instanceof ServerPlayer p && p.tickCount % 4 == 0)
            p.displayClientMessage(Component.translatable("message.demo.car.speed", Math.round(car.velocity().length() * 3.6)), true);
        tracks(car);
        if (!hood.fitted() && manned && car.level().getGameTime() % 3 == 0) {   // 引擎盖没了，冒烟
            Vec3 at = car.pose().world(new Vec3(0, 0.4, 1.4));
            car.level().sendParticles(ParticleTypes.LARGE_SMOKE, at.x, at.y, at.z, 2, 0.3, 0.1, 0.3, 0.01);
        }
    }

    /** 发动机转多快：五个挡，每挡从低转拉到高转；没挂上力的时候跟着油门空转。 */
    private void hum(RigidBody car, boolean manned) {
        double v = Math.abs(car.velocity().dot(car.pose().rotate(new Vec3(0, 0, 1)))), go = manned ? Math.abs(driver.input().forward()) : 0;
        double top = 9, low = 0;
        while (v > top && top < 60) {
            low = top;
            top *= 1.6;
        }
        double turn = low == 0 ? v / top : 0.45 + 0.55 * (v - low) / (top - low);
        engine.run(manned && hood.fitted(), Math.max(turn, go * 0.25), go);
    }

    /** 一刻的操作；null 是没人开：带着惯性溜，快停了才拉手刹。测试也直接调它。 */
    public void control(RigidBody car, Seats.Input in) {
        double v = car.velocity().dot(car.pose().rotate(new Vec3(0, 0, 1)));
        double go = in == null ? 0 : in.forward();
        boolean hand = in == null ? Math.abs(v) < 1.2 : in.jump();
        // 车越快打得越少，方向盘每刻最多转 4 度
        double want = in == null ? steer : in.left() * 34 / (1 + Math.max(0, Math.abs(v) - 4) / 9);
        steer += Math.max(-4, Math.min(4, want - steer));
        // 功率 = 力 × 速度：越快能给的力越小。倒挡只用得上一小半功率
        double power = POWER.get(this) * (go < 0 ? 0.12 : 1), pull = Math.min(PULL.get(this), power / Math.max(1, Math.abs(v)));
        boolean braking = go * v < 0 && Math.abs(v) > 1;
        for (WheelPart w : wheels()) {
            var wheel = w.wheel();
            if (wheel == null) continue;   // 撞掉了
            if (w.steers) wheel.steer(steer);
            double b = braking ? BRAKE.get(this) / 4 : in == null ? 8 : 0;
            if (w.drives && go == 0) b += 1.5;   // 松油门，发动机拖着
            if (hand && w.drives) b = 200;
            w.push(w.drives && !braking ? pull / 2 * go : 0, b);
        }
    }

    /** 打滑的轮子扬起脚下那种方块的碎屑。 */
    private void tracks(RigidBody car) {
        if (car.asleep()) return;
        for (WheelPart w : wheels()) {
            var wheel = w.wheel();
            if (wheel == null || wheel.slip() < 0.35 || wheel.ground() == null || car.velocity().lengthSqr() < 4 && Math.abs(wheel.speed()) < 2) continue;
            var state = car.level().getBlockState(wheel.ground());
            Vec3 at = wheel.hub().add(0, -0.35, 0);
            car.level().sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state), at.x, at.y, at.z, 3, 0.1, 0.05, 0.1, 0.1);
        }
    }
}
