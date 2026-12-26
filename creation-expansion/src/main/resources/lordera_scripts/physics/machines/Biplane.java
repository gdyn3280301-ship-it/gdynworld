package creation.physics.machines;

import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import physics.parts.FlapPart;
import physics.parts.PropellerPart;
import physics.parts.SeatPart;
import physics.parts.WheelPart;

import java.util.HashMap;
import java.util.Map;

/**
 * 双翼飞机：机翼、尾翼就是一格厚的方块，升力是算出来的，打掉半边翅膀就会往那边翻。副翼、升降舵、方向舵是四块真的会转的板，撞掉哪块哪边就不听使唤。
 * 右键座位上去，W 加油门、S 收油门，收到底再按着是刹车，看哪往哪飞，空格是拉起来，A D 横滚转弯，在地上是转尾轮。
 * 油门推满，攒够速度自己就离地，离地八格以内不会往下扎（想降落就收油门），所以平视、低头看路都能起飞。
 */
public class Biplane extends BodyScript {
    private static final Vec3 UP = new Vec3(0, 1, 0), FORE = new Vec3(0, 0, 1);
    final SeatPart seat = new SeatPart(new Vec3(0, 0.75, 0.6));
    public final PropellerPart prop = new PropellerPart(new Vec3(0, 1, 5.3), FORE, 2.4, 3, 0.75, Blocks.DARK_OAK_PLANKS.defaultBlockState());
    public final FlapPart left = new FlapPart(new Vec3(6, 0, -3), UP, FORE, 4.5, 1, Blocks.YELLOW_WOOL.defaultBlockState());
    public final FlapPart right = new FlapPart(new Vec3(-6, 0, -3), UP, FORE, 4.5, 1, Blocks.YELLOW_WOOL.defaultBlockState());
    public final FlapPart tail = new FlapPart(new Vec3(0, 0, -8.1), UP, FORE, 6.5, 1.2, Blocks.YELLOW_WOOL.defaultBlockState());
    public final FlapPart rudder = new FlapPart(new Vec3(0, 1.5, -8.1), new Vec3(1, 0, 0), FORE, 2, 1.2, Blocks.YELLOW_WOOL.defaultBlockState());
    public final WheelPart wheelLeft = new WheelPart(new Vec3(2.4, -2.7, 1.3), 0.8, 0.35, false, false), wheelRight = new WheelPart(new Vec3(-2.4, -2.7, 1.3), 0.8, 0.35, false, false);
    public final WheelPart wheelTail = new WheelPart(new Vec3(0, -1.3, -6.5), 0.5, 0.25, true, false);

    {
        prop.torque = 1100;
        prop.breakTorque = 1400;
        for (FlapPart f : new FlapPart[]{left, right, tail, rudder}) {
            f.breakForce = 600;
            f.tough = 8;
        }
        for (WheelPart w : new WheelPart[]{wheelLeft, wheelRight}) w.strength = 900;
    }

    private double throttle, trim, lean, attack = 0.1;
    /** 别的脚本在调 {@link #control}，没人坐着也别收油门。 */
    public boolean auto;

    private static void row(Map<BlockPos, BlockState> m, int x0, int x1, int y, int z0, int z1, Block b) {
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) m.put(new BlockPos(x, y, z), b.defaultBlockState());
    }

    static Map<BlockPos, BlockState> cells() {
        Map<BlockPos, BlockState> m = new HashMap<>();
        row(m, 0, 0, 0, -7, 3, Blocks.SPRUCE_PLANKS);
        row(m, 0, 0, 0, 4, 4, Blocks.IRON_BLOCK);
        row(m, 0, 0, 1, 2, 4, Blocks.IRON_BLOCK);   // 发动机压在前面，重心才在机翼前面一点；也和重心一样高，不然推力会把机头掀起来
        row(m, -8, -1, 0, -2, 0, Blocks.WHITE_WOOL);
        row(m, 1, 8, 0, -2, 0, Blocks.WHITE_WOOL);
        row(m, -2, 2, 0, -2, 0, Blocks.SPRUCE_PLANKS);   // 翅膀根部是木头的，起落架装在这
        // 上面那层翅膀，用柱子和下面的连成一个框，又结实、升力又多一倍
        row(m, -8, 8, 3, -2, 0, Blocks.WHITE_WOOL);
        row(m, -2, 2, 3, -2, 0, Blocks.SPRUCE_PLANKS);
        for (int x : new int[]{-6, -2, 2, 6}) for (int y = 1; y <= 2; y++) {
            row(m, x, x, y, -2, -2, Blocks.SPRUCE_FENCE);
            row(m, x, x, y, 0, 0, Blocks.SPRUCE_FENCE);
        }
        row(m, -3, -1, 0, -7, -6, Blocks.RED_WOOL);
        row(m, 1, 3, 0, -7, -6, Blocks.RED_WOOL);
        for (int y = 1; y <= 2; y++) row(m, 0, 0, y, -7, -6, Blocks.RED_WOOL);
        return m;
    }

    @Override public void plan(BodyPlan plan) {
        // 羊毛是蒙布，里面有骨架，比光堆羊毛结实
        plan.look(Blocks.IRON_BLOCK.defaultBlockState()).material(0.05, 0).strength(5).blocks(new Colliders.Pose(new Vec3(-0.5, -0.5, -0.5)), cells());
        // 起落架的腿，顶着机翼底面，不挨着就等于没装上
        for (int k = -1; k <= 1; k += 2) plan.box(new Vec3(k * 2.1, -1.3, 0.5), new Vec3(0.3, 1.8, 1.8), 0.3);
        plan.box(new Vec3(0, -0.8, -6.5), new Vec3(0.3, 0.8, 0.5), 0.2);
    }

    @Override public void onAttach(RigidBody body) {
        for (WheelPart w : new WheelPart[]{wheelLeft, wheelRight}) if (w.wheel() != null) w.wheel().suspension(0.6, 2600, 260);
        if (wheelTail.wheel() != null) wheelTail.wheel().suspension(0.4, 900, 80);
        body.onTouch(this, t -> {
            if (!t.attack() && t.part().equals(seat.name())) seat.sit(t.player());
        });
    }

    @Update(interval = 1)
    public void fly(RigidBody body) {
        if (auto) return;
        LivingEntity pilot = seat.rider();
        if (pilot == null) {
            prop.throttle(0);
            throttle = 0;
            left.deflect(0);
            right.deflect(0);
            tail.deflect(0);
            rudder.deflect(0);
            return;
        }
        control(body, seat.input(), -Math.toRadians(pilot.getXRot()));
    }

    /** 一刻的操作，{@code climb} 是想抬头多少弧度。舵面自己追，不直接改姿态。 */
    public void control(RigidBody body, Seats.Input in, double climb) {
        throttle = Math.clamp(throttle + in.forward() * 0.03, 0, 1);
        prop.throttle(throttle);
        for (WheelPart w : new WheelPart[]{wheelLeft, wheelRight}) if (w.wheel() != null) w.wheel().brake(in.forward() < 0 && throttle == 0 ? 120 : 0);
        Vec3 nose = body.pose().rotate(new Vec3(0, 0, 1)), wing = body.pose().rotate(new Vec3(1, 0, 0)), w = body.spin();
        double pitch = Math.asin(Math.clamp(nose.y, -1, 1)), roll = Math.asin(Math.clamp(wing.y, -1, 1));
        // 绕机翼那根轴转是低头，绕机身那根轴转是右翼（-x）……按自己的方向量转得多快
        double pitching = -w.dot(wing), rolling = w.dot(nose);
        Vec3 v = body.velocity();
        double path = v.length() > 5 ? Math.asin(Math.clamp(v.y / v.length(), -1, 1)) : 0;   // 真的在往多高飞
        // 差一点一直补不上就慢慢多压一点（配平），不然总比想要的低一截
        // 轮子还压在地上时机头抬不抬不由舵说了算，这时候攒配平，离地那一下就全用反了
        boolean grounded = false;
        for (WheelPart g : new WheelPart[]{wheelLeft, wheelRight}) grounded |= g.wheel() != null && g.wheel().load() > 0;
        if (in.jump()) climb = Math.max(climb, 0.35);
        // 推着油门就是要飞：离地不到八格慢慢不听低头的，不然桨先磕到地。想降落就收油门
        boolean leaving = throttle > 0.5;
        if (leaving) climb = Math.max(climb, Math.min(0.2, (8 - above(body)) * 0.05));
        climb = Math.min(climb, Math.clamp((v.length() - 13) * 0.05, 0, 0.4));   // 太慢就先别爬，攒够速度再说
        // 想往哪飞就是往哪飞：翅膀得比飞的方向再抬高一点才有升力，差多少慢慢找；抬过头会失速，拦住
        attack = grounded ? 0.1 : Math.clamp(attack + (climb - path) * 0.03, -0.05, 0.22);
        double want = Math.clamp(climb + attack + Math.abs(roll) * 0.2, -0.5, 0.5);
        if (!grounded && v.length() > 5) want = Math.min(want, path + 0.26);
        if (leaving && grounded) want = Math.max(want, 0.06);
        trim = grounded ? trim * 0.9 : Math.clamp(trim + (want - pitch) * 0.04, -0.25, 0.25);
        tail.deflect(Math.clamp(-(want - pitch) * 2 - trim + pitching * 0.4, -0.45, 0.45));
        double bank = -in.left() * 0.7;
        lean = grounded ? 0 : Math.clamp(lean + (bank - roll) * 0.02, -0.15, 0.15);   // 桨的反扭一直在把机身往一边拧，慢慢找平
        double d = Math.clamp((bank - roll) * 0.35 + lean + rollRate(rolling), -0.3, 0.3);
        left.deflect(d);
        right.deflect(-d);
        if (wheelTail.wheel() != null) wheelTail.wheel().steer(-in.left() * 20);
        rudder.deflect(Math.clamp(-in.left() * 0.06, -0.2, 0.2));
    }

    /** 轮子离下面和前面一点的地多高。查高度图，不拉射线：射线会先打到自己。 */
    private static double above(RigidBody body) {
        Vec3 from = body.center();
        double top = body.level().getMinBuildHeight();
        for (double ahead = 0; ahead <= 1; ahead += 0.5)
            top = Math.max(top, body.level().getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(from.x + body.velocity().x * ahead), (int) Math.floor(from.z + body.velocity().z * ahead)));
        return from.y - 3.5 - top;
    }

    private static double rollRate(double rolling) {
        return -rolling * 0.12;
    }

    public double throttle() {
        return throttle;
    }
}
