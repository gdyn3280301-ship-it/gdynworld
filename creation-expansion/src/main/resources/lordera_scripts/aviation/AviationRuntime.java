package creation.aviation;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.physics.Wing;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import creation.energy.Energy;
import creation.energy.EnergyBankPart;
import creation.energy.FuelEnginePart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 第二批航空与载具方块热重载物理运行时（零动态槽，与 {@code creation.energy} 及 {@code Heat} 深度耦合）。
 * <p>
 * 驱动 6 种正牌真方块：
 * <ul>
 *   <li>{@code aviation_seat}：读取驾驶员 WASD + 空格操控并共享给整艘载具；</li>
 *   <li>{@code turbine_core}：自带 {@link EnergyBankPart} + {@link FuelEnginePart}，向船体供能并释放真实废热；</li>
 *   <li>{@code rotor_hub} + {@code aero_blade}：6 向通用转子 + 相连翼片通过 {@link Wing#foil} 自然涌现旋翼/螺旋桨升力与直升机悬停操控；</li>
 *   <li>{@code vector_thruster}：6 向矢量推进喷口；</li>
 *   <li>{@code gyro_stabilizer}：自动回正与姿态阻尼，手搓直升机松手稳悬停。</li>
 * </ul>
 */
@Script(defaultOn = true)
public final class AviationRuntime extends RuleScript {
    private static final ResourceLocation SEAT_ID = ResourceLocation.parse("lordera_creation:aviation_seat");
    private static final ResourceLocation ROTOR_ID = ResourceLocation.parse("lordera_creation:rotor_hub");
    private static final ResourceLocation BLADE_ID = ResourceLocation.parse("lordera_creation:aero_blade");
    private static final ResourceLocation THRUSTER_ID = ResourceLocation.parse("lordera_creation:vector_thruster");
    private static final ResourceLocation GYRO_ID = ResourceLocation.parse("lordera_creation:gyro_stabilizer");
    private static final ResourceLocation TURBINE_ID = ResourceLocation.parse("lordera_creation:turbine_core");

    private static final double DT = 0.05;

    private static final class VesselPower {
        final EnergyBankPart fuel = EnergyBankPart.fuelTank(500_000.0);
        final FuelEnginePart engine = FuelEnginePart.combustion(fuel, 80_000.0);
        double throttle;
    }

    private record CellEntry(BlockPiece piece, BlockPos cell, BlockState state) {}

    private static final Map<RigidBody, VesselPower> VESSELS = Collections.synchronizedMap(new WeakHashMap<>());

    @Override
    public void onDetach(MinecraftServer server) {
        VESSELS.clear();
    }

    @Update(interval = 1)
    public void tickAviation(MinecraftServer server) {
        Block seatB = BuiltInRegistries.BLOCK.get(SEAT_ID);
        Block rotorB = BuiltInRegistries.BLOCK.get(ROTOR_ID);
        Block bladeB = BuiltInRegistries.BLOCK.get(BLADE_ID);
        Block thrusterB = BuiltInRegistries.BLOCK.get(THRUSTER_ID);
        Block gyroB = BuiltInRegistries.BLOCK.get(GYRO_ID);
        Block turbineB = BuiltInRegistries.BLOCK.get(TURBINE_ID);

        Set<RigidBody> seen = new HashSet<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerLevel level = player.serverLevel();
            for (RigidBody body : Bodies.near(level, player.position(), 64.0)) {
                if (!seen.add(body)) continue;
                var pieces = body.pieces();
                if (pieces == null || pieces.isEmpty()) continue;
                tickBody(level, body, pieces, seatB, rotorB, bladeB, thrusterB, gyroB, turbineB);
            }
        }
    }

    private static void tickBody(ServerLevel world, RigidBody body, List<? extends BlockPiece> pieces,
                                 Block seatB, Block rotorB, Block bladeB, Block thrusterB, Block gyroB, Block turbineB) {
        double[] ctrl = {0, 0}; // fwd, left
        boolean[] flags = {false, false}; // jump, hasPilot
        int[] counts = {0, 0}; // gyros, turbines
        List<CellEntry> rotors = new ArrayList<>();
        List<CellEntry> blades = new ArrayList<>();
        List<CellEntry> thrusters = new ArrayList<>();
        List<CellEntry> turbineCells = new ArrayList<>();

        // 1. 一次扫描全部航空方块
        for (BlockPiece piece : pieces) {
            piece.each((cell, st) -> {
                Block b = st.getBlock();
                if (b == seatB && !flags[1]) {
                    Vec3 ws = piece.world(cell).add(piece.direction(Direction.UP).scale(0.25));
                    LivingEntity rider = Seats.rider(body, body.pose().local(ws));
                    if (rider != null) {
                        Seats.Input in = Seats.input(rider);
                        ctrl[0] = in.forward();
                        ctrl[1] = in.left();
                        flags[0] = in.jump();
                        flags[1] = true;
                    }
                } else if (b == gyroB) {
                    counts[0]++;
                } else if (b == turbineB) {
                    counts[1]++;
                    turbineCells.add(new CellEntry(piece, cell, st));
                } else if (b == rotorB) {
                    rotors.add(new CellEntry(piece, cell, st));
                } else if (b == bladeB) {
                    blades.add(new CellEntry(piece, cell, st));
                } else if (b == thrusterB) {
                    thrusters.add(new CellEntry(piece, cell, st));
                }
            });
        }

        if (counts[0] == 0 && counts[1] == 0 && rotors.isEmpty() && thrusters.isEmpty()) return;

        double fwd = ctrl[0], left = ctrl[1];
        boolean jump = flags[0], hasPilot = flags[1];
        int gyros = counts[0], turbines = counts[1];

        // 涡轮核心接入 creation.energy 标准 + 释放真实废热
        double powerScale = 1.0;
        if (turbines > 0) {
            VesselPower vp = VESSELS.computeIfAbsent(body, k -> {
                VesselPower n = new VesselPower();
                Energy.register(k, n.fuel);
                return n;
            });
            double targetThrottle = hasPilot ? (jump ? 1.0 : (Math.abs(fwd) > 0.05 ? 0.85 : 0.35)) : 0.0;
            vp.throttle += (targetThrottle - vp.throttle) * 0.2;
            vp.engine.maxOutputW = 60_000.0 * turbines;
            vp.engine.throttle(vp.throttle);
            double suppliedJ = vp.engine.supply(20_000.0 * turbines * vp.throttle, DT);
            powerScale = vp.throttle > 0.01
                    ? Math.clamp(suppliedJ / Math.max(1.0, 15_000.0 * turbines * vp.throttle * DT), 0.35, 1.35) : 0.0;
            if (vp.throttle > 0.05) {
                for (CellEntry tc : turbineCells) {
                    Heat.add(tc.piece.level(), tc.piece.at(tc.cell), 3.5 * vp.throttle);
                }
            }
        }

        // 2. 陀螺稳定仪：自动姿态回正 + 平滑角速度阻尼
        if (gyros > 0) {
            Vec3 up = body.pose().rotate(new Vec3(0, 1, 0));
            Vec3 tiltErr = up.cross(new Vec3(0, 1, 0));
            double gain = Math.min(3, gyros) * 0.14;
            double damp = Math.pow(0.84, Math.min(3, gyros));
            Vec3 newSpin = body.spin().scale(damp).add(tiltErr.scale(gain));
            body.velocity(body.velocity(), newSpin);
        }

        if (!hasPilot) return;

        // 3. 通用转子座 + 翼片涌现升力 + 矢量推进喷口
        long tick = world.getGameTime();
        for (CellEntry r : rotors) {
            applyRotor(world, body, r, blades, fwd, left, jump, powerScale, tick);
        }
        for (CellEntry t : thrusters) {
            applyThruster(world, body, t, fwd, jump, powerScale, tick);
        }
    }

    private static void applyRotor(ServerLevel world, RigidBody body, CellEntry rotor, List<CellEntry> blades,
                                   double fwd, double left, boolean jump, double powerScale, long tick) {
        Direction facing = rotor.state.hasProperty(BlockStateProperties.FACING)
                ? rotor.state.getValue(BlockStateProperties.FACING) : Direction.UP;
        Vec3 axis = rotor.piece.direction(facing);
        Vec3 hubWorld = rotor.piece.world(rotor.cell);

        double rho = Wing.air(world, hubWorld.y);
        double omega = (jump ? 26.0 : (Math.abs(fwd) > 0.05 ? 20.0 : 14.0)) * Math.max(0.5, powerScale);
        double totalLift = 0.0;
        int bladeCount = 0;

        for (CellEntry bl : blades) {
            if (bl.piece != rotor.piece) continue;
            Vec3 rel = bl.piece.world(bl.cell).subtract(hubWorld);
            double axial = Math.abs(rel.dot(axis));
            if (axial > 0.75) continue;
            double radius = rel.subtract(axis.scale(rel.dot(axis))).length();
            if (radius < 0.4 || radius > 6.5) continue;

            IntegerProperty prop = AeroBladeScript.pitchProperty(bl.state);
            int pIdx = prop != null ? bl.state.getValue(prop) : 1;
            double pitchRad = Math.toRadians(AeroBladeScript.PITCH_DEG[Math.clamp(pIdx, 0, 3)]);
            double tipSpeed = Math.min(45.0, omega * radius);
            Wing.Foil foil = Wing.foil(Math.abs(pitchRad) < 0.02 ? 0.22 : pitchRad, 0.28);
            double area = 0.35;
            totalLift += 0.5 * rho * tipSpeed * tipSpeed * area * Math.max(0.0, foil.lift());
            bladeCount++;
        }

        if (bladeCount == 0 || !Double.isFinite(totalLift)) return;

        // 物理安全限幅：最大升力不超过刚体自重的 1.85 倍（稳健爬升/悬停，杜绝超音速飞天炸服）
        double weight = Math.max(10.0, body.mass()) * 16.0;
        double maxForce = weight * 1.85;
        double clampedLift = Math.min(totalLift, maxForce);

        if (facing == Direction.UP || facing == Direction.DOWN) {
            double throttle = jump ? 1.0 : 0.62;
            double forceMag = clampedLift * throttle;
            if (body.velocity().y < 14.0) {
                body.pushAt(hubWorld, axis.scale(forceMag * DT));
            }

            Vec3 forwardDir = rotor.piece.direction(Direction.NORTH);
            Vec3 rightDir = rotor.piece.direction(Direction.EAST);
            Vec3 spinDelta = Vec3.ZERO;
            if (Math.abs(fwd) > 0.05) {
                spinDelta = spinDelta.add(rightDir.scale(-fwd * 0.05));
                if (body.velocity().horizontalDistance() < 22.0) {
                    body.pushAt(hubWorld, forwardDir.scale(fwd * forceMag * 0.22 * DT));
                }
            }
            if (Math.abs(left) > 0.05) {
                spinDelta = spinDelta.add(axis.scale(left * 0.09));
            }
            if (spinDelta.lengthSqr() > 1e-8) {
                Vec3 nextSpin = body.spin().add(spinDelta);
                if (nextSpin.length() > 3.0) nextSpin = nextSpin.normalize().scale(3.0);
                body.velocity(body.velocity(), nextSpin);
            }
        } else {
            double throttle = Math.abs(fwd) > 0.05 ? fwd : (jump ? 0.6 : 0.0);
            if (Math.abs(throttle) > 0.02 && body.velocity().length() < 26.0) {
                body.pushAt(hubWorld, axis.scale(clampedLift * throttle * 0.55 * DT));
            }
        }

        if (tick % 3 == 0 && (jump || Math.abs(fwd) > 0.05)) {
            world.sendParticles(ParticleTypes.CLOUD,
                    hubWorld.x, hubWorld.y - axis.y * 0.4, hubWorld.z,
                    1, 0.35, 0.05, 0.35, 0.02);
        }
    }

    private static void applyThruster(ServerLevel world, RigidBody body, CellEntry thruster,
                                      double fwd, boolean jump, double powerScale, long tick) {
        Direction exhaust = thruster.state.hasProperty(BlockStateProperties.FACING)
                ? thruster.state.getValue(BlockStateProperties.FACING) : Direction.SOUTH;
        double throttle = jump ? 1.0 : Math.max(0.0, fwd);
        if (throttle <= 0.02) return;

        Vec3 exhaustDir = thruster.piece.direction(exhaust);
        Vec3 thrustDir = exhaustDir.scale(-1.0);
        Vec3 pos = thruster.piece.world(thruster.cell);
        double maxThrust = Math.max(10.0, body.mass()) * 22.0;
        double thrustN = Math.min(maxThrust, 320.0 * throttle * Math.max(0.6, powerScale));
        if (body.velocity().length() < 30.0) {
            body.pushAt(pos, thrustDir.scale(thrustN * DT));
        }

        if (tick % 2 == 0) {
            Vec3 nozzle = pos.add(exhaustDir.scale(0.6));
            world.sendParticles(ParticleTypes.FLAME, nozzle.x, nozzle.y, nozzle.z,
                    1, exhaustDir.x * 0.2, exhaustDir.y * 0.2, exhaustDir.z * 0.2, 0.05);
            world.sendParticles(ParticleTypes.SMOKE, nozzle.x, nozzle.y, nozzle.z,
                    1, exhaustDir.x * 0.15, exhaustDir.y * 0.15, exhaustDir.z * 0.15, 0.02);
        }
    }
}
