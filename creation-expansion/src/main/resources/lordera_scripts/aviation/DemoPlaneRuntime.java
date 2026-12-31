package creation.aviation;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 一键召唤的真物理方块螺旋桨飞机运行时：
 * <ul>
 *   <li>由完整方块拼装的 3D 物理刚体机身 + 铰链连接的独立旋转螺旋桨刚体；</li>
 *   <li>真实升力、推力、侧滑回正、压坡滚转/偏航联动、自动上反角水平稳定；</li>
 *   <li>W 加速增油门 / S 减速刹车 / A·D 压坡转向 / 空格拉起爬升 / 低头俯冲。</li>
 * </ul>
 */
@Script(defaultOn = true)
public final class DemoPlaneRuntime extends RuleScript {
    private static final double DT = 0.05;
    private static final ResourceLocation SEAT_ID = ResourceLocation.parse("lordera_creation:aviation_seat");

    public static volatile DemoPlaneRuntime active;

    private static final class PlaneInstance {
        final ServerLevel level;
        final RigidBody fuselage;
        final RigidBody propeller;
        final Joints.Hinge propHinge;
        final Vec3 seatLocal;
        double throttle; // 0.0 .. 1.0
        int soundTick;

        PlaneInstance(ServerLevel level, RigidBody fuselage, RigidBody propeller, Joints.Hinge propHinge, Vec3 seatLocal) {
            this.level = level;
            this.fuselage = fuselage;
            this.propeller = propeller;
            this.propHinge = propHinge;
            this.seatLocal = seatLocal;
        }
    }

    private static final List<PlaneInstance> PLANES = new CopyOnWriteArrayList<>();

    @Override
    public void onAttach(MinecraftServer server) {
        active = this;
    }

    @Override
    public void onDetach(MinecraftServer server) {
        if (active == this) active = null;
        for (PlaneInstance p : PLANES) {
            safeClose(p.propHinge);
        }
        PLANES.clear();
    }

    /** 在指定坐标按玩家水平朝向召唤一架完整可飞的真物理螺旋桨飞机。 */
    public static boolean spawnPlane(ServerLevel level, Vec3 origin, float yawDeg) {
        DemoPlaneRuntime rt = active;
        if (rt == null) return false;

        Block seatBlock = BuiltInRegistries.BLOCK.get(SEAT_ID);
        BlockState seatState = seatBlock != Blocks.AIR
                ? (seatBlock.defaultBlockState().hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                    ? seatBlock.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
                    : seatBlock.defaultBlockState())
                : Blocks.OAK_STAIRS.defaultBlockState();

        BlockState red = Blocks.RED_CONCRETE.defaultBlockState();
        BlockState white = Blocks.WHITE_CONCRETE.defaultBlockState();
        BlockState copper = Blocks.WAXED_CUT_COPPER.defaultBlockState();
        BlockState brass = Blocks.GOLD_BLOCK.defaultBlockState();
        BlockState glass = Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState();
        BlockState slab = Blocks.SMOOTH_QUARTZ_SLAB.defaultBlockState();
        BlockState wheel = Blocks.COAL_BLOCK.defaultBlockState();
        BlockState portLight = Blocks.RED_STAINED_GLASS.defaultBlockState();
        BlockState starLight = Blocks.LIME_STAINED_GLASS.defaultBlockState();

        // 本地坐标：-Z 为机头前方，+Z 为机尾，+Y 为上方，+X 为右翼
        Map<BlockPos, BlockState> hull = new HashMap<>();

        // 1. 机头引擎罩 + 机身中轴 (z = -4 .. +3)
        hull.put(new BlockPos(0, 0, -4), copper);
        hull.put(new BlockPos(0, 0, -3), copper);
        hull.put(new BlockPos(0, 0, -2), red);
        hull.put(new BlockPos(0, 0, -1), red);
        hull.put(new BlockPos(0, 0, 0), red);
        hull.put(new BlockPos(0, 0, 1), white);
        hull.put(new BlockPos(0, 0, 2), red);
        hull.put(new BlockPos(0, 0, 3), red);

        // 2. 驾驶舱挡风玻璃 + 航空座椅
        hull.put(new BlockPos(0, 1, -3), brass);
        hull.put(new BlockPos(0, 1, -2), glass);
        hull.put(new BlockPos(0, 1, -1), seatState);
        hull.put(new BlockPos(0, 1, 0), red);

        // 3. 主翼（9 格翼展 x = -4..+4，z = -2..-1）
        for (int x = -4; x <= 4; x++) {
            if (x == 0) continue;
            hull.put(new BlockPos(x, 0, -2), (Math.abs(x) == 2) ? white : red);
            if (Math.abs(x) <= 3) {
                hull.put(new BlockPos(x, 0, -1), slab);
            }
        }
        // 左右翼尖航行灯（左红右绿）
        hull.put(new BlockPos(-4, 0, -1), portLight);
        hull.put(new BlockPos(4, 0, -1), starLight);

        // 4. 尾翼（水平尾翼 + 垂直尾舵）
        hull.put(new BlockPos(-2, 0, 3), slab);
        hull.put(new BlockPos(-1, 0, 3), red);
        hull.put(new BlockPos(1, 0, 3), red);
        hull.put(new BlockPos(2, 0, 3), slab);
        hull.put(new BlockPos(0, 1, 3), red);
        hull.put(new BlockPos(0, 2, 3), white);

        // 5. 三点式起落架（左右主轮 + 尾轮）
        hull.put(new BlockPos(-2, -1, -2), wheel);
        hull.put(new BlockPos(2, -1, -2), wheel);
        hull.put(new BlockPos(0, -1, 3), wheel);

        // 机身朝向：本地 -Z 对准玩家水平朝向 (yawDeg: MC south=0, west=90, north=180, east=-90)
        double radYaw = Math.toRadians(180.0 - yawDeg);
        Quaterniond rot = new Quaterniond().rotateY(radYaw);

        RigidBody fuselage = Bodies.create(rt, level)
                .blocks(new Colliders.Pose(Vec3.ZERO), hull)
                .at(origin)
                .rotation(rot)
                .keep("lordera_creation:demo_plane")
                .spawn();
        if (fuselage == null || !fuselage.active()) return false;

        // 6. 独立旋转机头螺旋桨（按刚体质心修正后的机头方块真实世界坐标对齐！）
        Map<BlockPos, BlockState> propBlocks = new HashMap<>();
        propBlocks.put(new BlockPos(0, 0, 0), brass);
        propBlocks.put(new BlockPos(-1, 0, 0), Blocks.DARK_OAK_SLAB.defaultBlockState());
        propBlocks.put(new BlockPos(1, 0, 0), Blocks.DARK_OAK_SLAB.defaultBlockState());

        Vec3 fwdWorld = toVec3(rot.transform(new Vector3d(0, 0, -1))).normalize();
        Vec3 noseWorld = origin.add(fwdWorld.scale(4.0));
        var pieces = fuselage.pieces();
        if (pieces != null && !pieces.isEmpty()) {
            BlockPiece fp = pieces.get(0);
            noseWorld = fp.world(new BlockPos(0, 0, -4));
        }
        Vec3 propCenter = noseWorld.add(fwdWorld.scale(1.05));

        RigidBody propeller = Bodies.create(rt, level)
                .blocks(new Colliders.Pose(Vec3.ZERO), propBlocks)
                .at(propCenter)
                .rotation(rot)
                .mass(Math.max(10.0, fuselage.mass() * 0.025))
                .keep("lordera_creation:demo_plane_prop")
                .spawn();

        Joints.Hinge hinge = null;
        if (propeller != null && propeller.active()) {
            Vec3 pivot = noseWorld.add(fwdWorld.scale(0.55));
            hinge = Joints.hinge(rt, fuselage, propeller, pivot, fwdWorld);
        }

        PLANES.add(new PlaneInstance(level, fuselage, propeller, hinge, Vec3.ZERO));
        return true;
    }

    /** 清理玩家周围 16 格内召唤出的演示飞机。 */
    public static int removeNear(ServerLevel level, Vec3 pos) {
        int removed = 0;
        for (PlaneInstance p : PLANES) {
            if (p.level == level && p.fuselage.active() && p.fuselage.pose().position().distanceTo(pos) <= 16.0) {
                safeClose(p.propHinge);
                if (p.propeller != null && p.propeller.active()) p.propeller.close();
                p.fuselage.close();
                PLANES.remove(p);
                removed++;
            }
        }
        return removed;
    }

    @Update(interval = 1)
    public void tickPlanes(MinecraftServer server) {
        for (Iterator<PlaneInstance> it = PLANES.iterator(); it.hasNext(); ) {
            PlaneInstance p = it.next();
            if (!p.fuselage.active()) {
                safeClose(p.propHinge);
                if (p.propeller != null && p.propeller.active()) p.propeller.close();
                PLANES.remove(p);
                continue;
            }
            tickOnePlane(p);
        }
    }

    private void tickOnePlane(PlaneInstance p) {
        RigidBody body = p.fuselage;
        var pose = body.pose();
        Quaterniond rot = new Quaterniond(pose.rotation());

        Vec3 fwd = toVec3(rot.transform(new Vector3d(0, 0, -1))).normalize();
        Vec3 right = toVec3(rot.transform(new Vector3d(1, 0, 0))).normalize();
        Vec3 up = toVec3(rot.transform(new Vector3d(0, 1, 0))).normalize();

        Vec3 vel = body.velocity();
        Vec3 angVel = body.spin();
        double mass = Math.max(80.0, body.mass());
        double g = body.gravity();

        // 直接用 Seats.of(sp) == body 找机上飞行员，彻底避免质心偏移导致座位坐标对不上
        LivingEntity rider = null;
        for (ServerPlayer sp : p.level.players()) {
            if (Seats.of(sp) == body) {
                rider = sp;
                break;
            }
        }
        double fwdIn = 0.0, leftIn = 0.0;
        boolean jumpIn = false;
        double lookPitchDeg = 0.0;
        if (rider != null) {
            Seats.Input in = Seats.input(rider);
            fwdIn = in.forward();
            leftIn = in.left();
            jumpIn = in.jump();
            lookPitchDeg = rider.getXRot(); // +向下看(俯冲), -向上看(爬升)
        }

        // 油门控制：W 增油门，S 减油门；无人驾驶时自动慢车收油门
        if (rider != null) {
            if (fwdIn > 0.1) p.throttle = Math.min(1.0, p.throttle + 0.025);
            else if (fwdIn < -0.1) p.throttle = Math.max(0.0, p.throttle - 0.035);
        } else {
            p.throttle = Math.max(0.0, p.throttle - 0.04);
        }

        double vFwd = vel.dot(fwd);
        double vSide = vel.dot(right);
        double vUp = vel.dot(up);

        // 1. 发动机推力（满油门巡航 ~28 m/s）
        double thrustN = p.throttle * mass * 28.0;
        Vec3 force = fwd.scale(thrustN);

        // S 键减速气动刹车
        if (rider != null && fwdIn < -0.1 && vFwd > 0.5) {
            force = force.add(fwd.scale(-Math.min(vFwd * mass * 2.5, mass * 18.0)));
        }

        // 2. 机翼真实气动升力（按刚体实际重力 g 匹配，空速 >= 8.5 m/s 时轻松克服重力起飞）
        double speedPos = Math.max(0.0, vFwd);
        double liftRatio = Math.clamp(Math.pow(speedPos / 8.5, 1.35), 0.0, 1.35);
        double aoaBoost = jumpIn ? 1.30 : (lookPitchDeg > 18.0 ? 0.78 : 1.0);
        double liftN = mass * g * liftRatio * aoaBoost;
        force = force.add(up.scale(liftN));

        // 3. 侧滑气动阻尼 + 垂向翼面阻尼 + 二次空气阻力
        force = force.add(right.scale(-vSide * mass * (1.2 + speedPos * 0.18)));
        force = force.add(up.scale(-vUp * mass * (0.45 + speedPos * 0.08)));
        double dragCoeff = 0.032;
        force = force.add(vel.scale(-vel.length() * mass * dragCoeff));

        // 4. 气动舵面与姿态稳定角加速度（直接叠加到角速度，手感丝滑稳定不发飘）
        double airAuthority = Math.clamp(0.45 + speedPos / 10.0, 0.45, 1.6);
        double pitchCmd = 0.0;
        if (rider != null) {
            if (jumpIn) {
                pitchCmd = 1.0;
            } else if (speedPos > 6.0 && Math.abs(lookPitchDeg) > 14.0) {
                pitchCmd = Math.clamp(-lookPitchDeg / 55.0, -0.75, 0.65);
            }
        }
        double rollCmd = -leftIn;

        double rollError = right.y;
        double pitchError = fwd.y;

        Vec3 angAccel = Vec3.ZERO;

        double pitchRate = angVel.dot(right);
        double pitchAcc = pitchCmd * 2.6 * airAuthority - pitchRate * 3.4 - (Math.abs(pitchCmd) < 0.05 ? pitchError * 1.4 : 0.0);
        angAccel = angAccel.add(right.scale(pitchAcc));

        double rollRate = angVel.dot(fwd);
        double rollAutoLevel = Math.abs(rollCmd) < 0.05 ? (-rollError * 2.8) : 0.0;
        double rollAcc = rollCmd * 2.8 * airAuthority + rollAutoLevel - rollRate * 3.6;
        angAccel = angAccel.add(fwd.scale(rollAcc));

        double yawRate = angVel.dot(up);
        double bankYaw = rollError * 2.2 * Math.clamp(speedPos / 8.0, 0.0, 1.4);
        double rudderYaw = leftIn * 2.2;
        double yawAcc = rudderYaw + bankYaw - yawRate * 3.2;
        angAccel = angAccel.add(up.scale(yawAcc));

        Vec3 nextVel = vel.add(force.scale(DT / mass));
        Vec3 nextSpin = angVel.add(angAccel.scale(DT));
        body.velocity(nextVel, nextSpin);

        // 5. 机头物理螺旋桨高速旋转
        if (p.propHinge != null && p.propHinge.active()) {
            double propDegPerSec = (p.throttle > 0.02 || rider != null)
                    ? (180.0 + p.throttle * 1500.0)
                    : 0.0;
            if (propDegPerSec > 1.0) p.propHinge.motor(propDegPerSec, 160.0);
            else p.propHinge.release();
        }

        // 6. 引擎排气尾迹 + 声音 + 飞行仪表 HUD
        Vec3 pos = pose.position();
        if (p.throttle > 0.05) {
            if (++p.soundTick >= Math.max(3, (int) (10 - p.throttle * 6))) {
                p.soundTick = 0;
                p.level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.MINECART_RIDING, SoundSource.NEUTRAL,
                        (float) (0.18 + p.throttle * 0.25), (float) (0.75 + p.throttle * 0.95));
            }
            Vec3 exhaust = pos.add(fwd.scale(2.5)).add(up.scale(0.2));
            p.level.sendParticles(ParticleTypes.SMOKE, exhaust.x, exhaust.y, exhaust.z, 1, 0.08, 0.08, 0.08, 0.01);
            if (speedPos > 16.0) {
                Vec3 leftTip = pos.add(right.scale(-4.0)).add(fwd.scale(1.5));
                Vec3 rightTip = pos.add(right.scale(4.0)).add(fwd.scale(1.5));
                p.level.sendParticles(ParticleTypes.CLOUD, leftTip.x, leftTip.y, leftTip.z, 1, 0.02, 0.02, 0.02, 0.0);
                p.level.sendParticles(ParticleTypes.CLOUD, rightTip.x, rightTip.y, rightTip.z, 1, 0.02, 0.02, 0.02, 0.0);
            }
        }

        if (rider instanceof ServerPlayer sp) {
            sp.displayClientMessage(Component.translatable(
                    "message.lordera_creation.plane.hud",
                    (int) Math.round(p.throttle * 100.0),
                    String.format("%.1f", speedPos),
                    (int) Math.round(pos.y),
                    String.format("%+.1f", vel.y)), true);
        }
    }

    private static Vec3 toVec3(Vector3d v) {
        return new Vec3(v.x, v.y, v.z);
    }

    private static void safeClose(AutoCloseable c) {
        if (c == null) return;
        try { c.close(); } catch (Throwable ignored) {}
    }
}
