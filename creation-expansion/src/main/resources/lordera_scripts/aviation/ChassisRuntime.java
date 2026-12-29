package creation.aviation;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import creation.energy.Energy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 第一批物理关节与底盘底座热重载运行时（零动态槽，直接驱动核心 {@link Joints} 与 {@link Joints.Wheel}）：
 * <ul>
 *   <li>{@code physics_bearing}：物理传动轴承（自由 / 顺转马达 / 反转马达 / 锁止）</li>
 *   <li>{@code torsion_bearing}：舵面扭力轴承（A/D、W/S、空格回中伺服 / 锁角）</li>
 *   <li>{@code physics_piston}：物理伸缩活塞（0～2.5 格直线滑轨推拉）</li>
 *   <li>{@code wheel_mount}：悬挂车轮座（核心真物理悬挂 + 驱动 / 转向 / 手刹）</li>
 *   <li>{@code docking_anchor}：停泊锚 / 着陆锁（刚体对世界停泊锁死 或 双刚体对接焊死）</li>
 * </ul>
 */
@Script(defaultOn = true)
public final class ChassisRuntime extends RuleScript {
    private static final ResourceLocation SEAT_ID = ResourceLocation.parse("lordera_creation:aviation_seat");
    private static final ResourceLocation BEARING_ID = ResourceLocation.parse("lordera_creation:physics_bearing");
    private static final ResourceLocation TORSION_ID = ResourceLocation.parse("lordera_creation:torsion_bearing");
    private static final ResourceLocation PISTON_ID = ResourceLocation.parse("lordera_creation:physics_piston");
    private static final ResourceLocation WHEEL_ID = ResourceLocation.parse("lordera_creation:wheel_mount");
    private static final ResourceLocation ANCHOR_ID = ResourceLocation.parse("lordera_creation:docking_anchor");

    private static Block seatB, bearingB, torsionB, pistonB, wheelB, anchorB;

    private static void resolveBlocks() {
        if (bearingB == null || bearingB == Blocks.AIR) {
            seatB = BuiltInRegistries.BLOCK.get(SEAT_ID);
            bearingB = BuiltInRegistries.BLOCK.get(BEARING_ID);
            torsionB = BuiltInRegistries.BLOCK.get(TORSION_ID);
            pistonB = BuiltInRegistries.BLOCK.get(PISTON_ID);
            wheelB = BuiltInRegistries.BLOCK.get(WHEEL_ID);
            anchorB = BuiltInRegistries.BLOCK.get(ANCHOR_ID);
        }
    }

    private record CellRef(BlockPiece piece, BlockPos cell, BlockState state) {}

    private static final class BodyState {
        long lastScanTick = -100;
        boolean empty;
        final List<CellRef> seats = new ArrayList<>();
        final List<CellRef> bearings = new ArrayList<>();
        final List<CellRef> torsions = new ArrayList<>();
        final List<CellRef> pistons = new ArrayList<>();
        final List<CellRef> wheels = new ArrayList<>();
        final List<CellRef> anchors = new ArrayList<>();

        final Map<Long, Joints.Hinge> bearingJoints = new HashMap<>();
        final Map<Long, Double> bearingHoldAngle = new HashMap<>();
        final Map<Long, Joints.Hinge> torsionJoints = new HashMap<>();
        final Map<Long, Joints.Custom> pistonJoints = new HashMap<>();
        final Map<Long, Joints.Wheel> wheelHandles = new HashMap<>();
        final Map<Long, Joints.Joint> anchorJoints = new HashMap<>();

        void closeAll() {
            bearingJoints.values().forEach(ChassisRuntime::safeClose);
            torsionJoints.values().forEach(ChassisRuntime::safeClose);
            pistonJoints.values().forEach(ChassisRuntime::safeClose);
            wheelHandles.values().forEach(ChassisRuntime::safeClose);
            anchorJoints.values().forEach(ChassisRuntime::safeClose);
            bearingJoints.clear();
            bearingHoldAngle.clear();
            torsionJoints.clear();
            pistonJoints.clear();
            wheelHandles.clear();
            anchorJoints.clear();
        }
    }

    private static final Map<RigidBody, BodyState> STATES = Collections.synchronizedMap(new WeakHashMap<>());

    @Override
    public void onDetach(MinecraftServer server) {
        synchronized (STATES) {
            for (BodyState st : STATES.values()) st.closeAll();
            STATES.clear();
        }
        bearingB = null;
    }

    @Update(interval = 1)
    public void tickChassis(MinecraftServer server) {
        resolveBlocks();
        if (bearingB == Blocks.AIR) return;

        long now = server.getTickCount();
        Set<RigidBody> seen = new HashSet<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerLevel level = player.serverLevel();
            for (RigidBody body : Bodies.near(level, player.position(), 72.0)) {
                if (!body.active() || !seen.add(body)) continue;
                var pieces = body.pieces();
                if (pieces == null || pieces.isEmpty()) continue;

                BodyState bs = STATES.computeIfAbsent(body, k -> new BodyState());
                if (now - bs.lastScanTick >= 10) {
                    rescan(body, pieces, bs, now);
                }
                if (bs.empty) continue;

                tickBody(level, body, bs);
            }
        }
    }

    private static void rescan(RigidBody body, List<? extends BlockPiece> pieces, BodyState bs, long now) {
        bs.lastScanTick = now;
        bs.seats.clear();
        bs.bearings.clear();
        bs.torsions.clear();
        bs.pistons.clear();
        bs.wheels.clear();
        bs.anchors.clear();

        Set<Long> liveBearings = new HashSet<>();
        Set<Long> liveTorsions = new HashSet<>();
        Set<Long> livePistons = new HashSet<>();
        Set<Long> liveWheels = new HashSet<>();
        Set<Long> liveAnchors = new HashSet<>();

        for (BlockPiece piece : pieces) {
            piece.each((cell, st) -> {
                Block b = st.getBlock();
                long key = cell.asLong();
                if (b == seatB) {
                    bs.seats.add(new CellRef(piece, cell.immutable(), st));
                } else if (b == bearingB) {
                    bs.bearings.add(new CellRef(piece, cell.immutable(), st));
                    liveBearings.add(key);
                } else if (b == torsionB) {
                    bs.torsions.add(new CellRef(piece, cell.immutable(), st));
                    liveTorsions.add(key);
                } else if (b == pistonB) {
                    bs.pistons.add(new CellRef(piece, cell.immutable(), st));
                    livePistons.add(key);
                } else if (b == wheelB) {
                    bs.wheels.add(new CellRef(piece, cell.immutable(), st));
                    liveWheels.add(key);
                } else if (b == anchorB) {
                    bs.anchors.add(new CellRef(piece, cell.immutable(), st));
                    liveAnchors.add(key);
                }
            });
        }

        prune(bs.bearingJoints, liveBearings);
        bs.bearingHoldAngle.keySet().retainAll(liveBearings);
        prune(bs.torsionJoints, liveTorsions);
        prune(bs.pistonJoints, livePistons);
        prune(bs.wheelHandles, liveWheels);
        prune(bs.anchorJoints, liveAnchors);

        bs.empty = bs.bearings.isEmpty() && bs.torsions.isEmpty()
                && bs.pistons.isEmpty() && bs.wheels.isEmpty() && bs.anchors.isEmpty();
    }

    private void tickBody(ServerLevel level, RigidBody body, BodyState bs) {
        double fwd = 0, left = 0;
        boolean jump = false, hasPilot = false;

        for (CellRef s : bs.seats) {
            Vec3 ws = s.piece.world(s.cell).add(s.piece.direction(Direction.UP).scale(0.25));
            LivingEntity rider = Seats.rider(body, body.pose().local(ws));
            if (rider != null) {
                Seats.Input in = Seats.input(rider);
                fwd = in.forward();
                left = in.left();
                jump = in.jump();
                hasPilot = true;
                break;
            }
        }

        // 1. 物理传动轴承（Joints.hinge：自由 / 顺转驱动 / 反转驱动 / 锁止）
        for (CellRef ref : bs.bearings) {
            long key = ref.cell.asLong();
            BlockState st = ref.piece.level().getBlockState(ref.piece.at(ref.cell));
            if (st.getBlock() != bearingB) continue;
            Direction dir = st.hasProperty(BlockStateProperties.FACING) ? st.getValue(BlockStateProperties.FACING) : Direction.UP;
            int mode = intProp(st, "mode", 1);

            Joints.Hinge hinge = bs.bearingJoints.get(key);
            if (hinge != null && !hinge.active()) {
                bs.bearingJoints.remove(key);
                hinge = null;
            }
            if (hinge == null) {
                Vec3 worldAt = ref.piece.world(ref.cell);
                Vec3 axis = ref.piece.direction(dir);
                RigidBody child = findFrontBody(level, body, worldAt, axis, 1.9);
                if (child != null) {
                    hinge = Joints.hinge(this, body, child, worldAt.add(axis.scale(0.5)), axis);
                    bs.bearingJoints.put(key, hinge);
                }
            }
            if (hinge != null) {
                double powerBoost = hasEnergy(body) ? 1.5 : 1.0;
                double maxTorque = Math.max(220.0, body.mass() * 14.0) * powerBoost;
                if (mode == 0) {
                    hinge.release();
                    bs.bearingHoldAngle.remove(key);
                } else if (mode == 1) {
                    double spd = hasPilot ? (140.0 + 160.0 * Math.abs(fwd) + (jump ? 120.0 : 0.0)) : 140.0;
                    hinge.motor(spd, maxTorque);
                    bs.bearingHoldAngle.remove(key);
                } else if (mode == 2) {
                    double spd = hasPilot ? (140.0 + 160.0 * Math.abs(fwd) + (jump ? 120.0 : 0.0)) : 140.0;
                    hinge.motor(-spd, maxTorque);
                    bs.bearingHoldAngle.remove(key);
                } else {
                    Double cached = bs.bearingHoldAngle.get(key);
                    double hold = cached != null ? cached : hinge.angle();
                    if (cached == null) bs.bearingHoldAngle.put(key, hold);
                    hinge.servo(hold, 240.0, 28.0, maxTorque);
                }
            }
        }

        // 2. 舵面扭力轴承（Joints.hinge + limits + 自动回中 servo）
        for (CellRef ref : bs.torsions) {
            long key = ref.cell.asLong();
            BlockState st = ref.piece.level().getBlockState(ref.piece.at(ref.cell));
            if (st.getBlock() != torsionB) continue;
            Direction dir = st.hasProperty(BlockStateProperties.FACING) ? st.getValue(BlockStateProperties.FACING) : Direction.UP;
            int mode = intProp(st, "mode", 0);

            Joints.Hinge hinge = bs.torsionJoints.get(key);
            if (hinge != null && !hinge.active()) {
                bs.torsionJoints.remove(key);
                hinge = null;
            }
            if (hinge == null) {
                Vec3 worldAt = ref.piece.world(ref.cell);
                Vec3 axis = ref.piece.direction(dir);
                RigidBody child = findFrontBody(level, body, worldAt, axis, 1.9);
                if (child != null) {
                    hinge = Joints.hinge(this, body, child, worldAt.add(axis.scale(0.5)), axis).limits(-45.0, 45.0);
                    bs.torsionJoints.put(key, hinge);
                }
            }
            if (hinge != null) {
                double targetDeg = 0.0;
                if (hasPilot) {
                    if (mode == 0) targetDeg = left * 40.0;
                    else if (mode == 1) targetDeg = fwd * 35.0;
                    else if (mode == 2) targetDeg = jump ? 30.0 : 0.0;
                }
                double maxTorque = Math.max(180.0, body.mass() * 10.0);
                hinge.servo(targetDeg, 190.0, 24.0, maxTorque);
            }
        }

        // 3. 物理伸缩活塞（Joints.slider：0～2.5 格直线伸缩推拉）
        for (CellRef ref : bs.pistons) {
            long key = ref.cell.asLong();
            BlockState st = ref.piece.level().getBlockState(ref.piece.at(ref.cell));
            if (st.getBlock() != pistonB) continue;
            Direction dir = st.hasProperty(BlockStateProperties.FACING) ? st.getValue(BlockStateProperties.FACING) : Direction.UP;
            boolean extended = st.hasProperty(BlockStateProperties.EXTENDED) && st.getValue(BlockStateProperties.EXTENDED);

            Joints.Custom slider = bs.pistonJoints.get(key);
            if (slider != null && !slider.active()) {
                bs.pistonJoints.remove(key);
                slider = null;
            }
            if (slider == null) {
                Vec3 worldAt = ref.piece.world(ref.cell);
                Vec3 axis = ref.piece.direction(dir);
                RigidBody child = findFrontBody(level, body, worldAt, axis, 1.9);
                if (child != null) {
                    slider = Joints.slider(this, body, child, worldAt.add(axis.scale(0.5)), axis)
                            .limits(Joints.Axis.MOVE_X, 0.0, 2.5);
                    bs.pistonJoints.put(key, slider);
                }
            }
            if (slider != null) {
                double target = extended ? 2.5 : 0.0;
                double maxForce = Math.max(320.0, body.mass() * 26.0);
                slider.spring(Joints.Axis.MOVE_X, target, 170.0, 28.0, maxForce);
            }
        }

        // 4. 悬挂车轮座（核心真物理悬挂 Joints.wheel）
        int wheelCount = Math.max(1, bs.wheels.size());
        double perWheelLoad = Math.max(4.0, body.mass() / wheelCount);
        double stiffness = perWheelLoad * 24.0;
        double damping = Math.sqrt(stiffness * perWheelLoad) * 0.9;

        for (CellRef ref : bs.wheels) {
            long key = ref.cell.asLong();
            BlockState st = ref.piece.level().getBlockState(ref.piece.at(ref.cell));
            if (st.getBlock() != wheelB) continue;
            int mode = intProp(st, "mode", 0);

            Joints.Wheel wheel = bs.wheelHandles.get(key);
            if (wheel != null && !wheel.active()) {
                bs.wheelHandles.remove(key);
                wheel = null;
            }
            if (wheel == null) {
                Vec3 worldHub = ref.piece.world(ref.cell).subtract(ref.piece.direction(Direction.UP).scale(0.25));
                Vec3 localHub = body.pose().local(worldHub);
                wheel = Joints.wheel(this, body, localHub, 0.48, 0.36)
                        .suspension(0.45, stiffness, damping)
                        .tyre(1.35, slip -> Math.max(0.45, 1.0 - 0.45 * slip))
                        .inertia(1.2)
                        .look(Blocks.BLACK_CONCRETE.defaultBlockState());
                bs.wheelHandles.put(key, wheel);
            }

            double steerDeg = (hasPilot && (mode == 1 || mode == 2)) ? left * 28.0 : 0.0;
            wheel.steer(steerDeg);

            if (!hasPilot) {
                wheel.drive(0.0, 0.0);
                wheel.brake(perWheelLoad * 4.0); // 无人驾驶自动轻手刹防溜车
            } else if (jump) {
                wheel.drive(0.0, 0.0);
                wheel.brake(perWheelLoad * 22.0); // 空格急刹
            } else if ((mode == 0 || mode == 1) && Math.abs(fwd) > 0.02) {
                wheel.brake(0.0);
                double targetSpeed = fwd * 16.0;
                double driveForce = perWheelLoad * 18.0;
                wheel.drive(targetSpeed, driveForce);
            } else {
                wheel.drive(0.0, 0.0);
                wheel.brake(0.0);
            }
        }

        // 5. 停泊锚 / 着陆锁（POWERED=true 时优先对接邻近刚体，否则锚定世界）
        for (CellRef ref : bs.anchors) {
            long key = ref.cell.asLong();
            BlockState st = ref.piece.level().getBlockState(ref.piece.at(ref.cell));
            if (st.getBlock() != anchorB) continue;
            boolean locked = st.hasProperty(BlockStateProperties.POWERED) && st.getValue(BlockStateProperties.POWERED);
            Direction dir = st.hasProperty(BlockStateProperties.FACING) ? st.getValue(BlockStateProperties.FACING) : Direction.DOWN;

            Joints.Joint existing = bs.anchorJoints.get(key);
            if (!locked) {
                if (existing != null) {
                    safeClose(existing);
                    bs.anchorJoints.remove(key);
                }
            } else if (existing == null || !existing.active()) {
                Vec3 worldAt = ref.piece.world(ref.cell);
                Vec3 axis = ref.piece.direction(dir);
                RigidBody target = findFrontBody(level, body, worldAt, axis, 2.2);
                Joints.Joint lockJoint = Joints.fix(this, body, target);
                bs.anchorJoints.put(key, lockJoint);
            }
        }
    }

    /** 在方块的朝向前方寻找紧邻的另一个物理刚体（用于轴承/扭簧/活塞/对接锁自动建立连接）。 */
    public static RigidBody findFrontBody(ServerLevel level, RigidBody self, Vec3 origin, Vec3 dir, double maxDist) {
        Vec3 probe = origin.add(dir.scale(1.0));
        RigidBody best = null;
        double bestScore = Double.MAX_VALUE;
        for (RigidBody other : Bodies.near(level, probe, maxDist)) {
            if (other == self || !other.active()) continue;
            Vec3 delta = other.center().subtract(origin);
            double along = delta.dot(dir);
            if (along < -0.2) continue;
            double dist = other.position().distanceTo(probe);
            if (dist < bestScore) {
                bestScore = dist;
                best = other;
            }
        }
        return best;
    }

    private static boolean hasEnergy(RigidBody body) {
        return Energy.on(body) instanceof Energy.Store store && store.stored() > 10.0;
    }

    private static <T extends com.gaodynasty.gdynworld.api.physics.Handle> void prune(Map<Long, T> map, Set<Long> live) {
        Iterator<Map.Entry<Long, T>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            if (!live.contains(e.getKey()) || !e.getValue().active()) {
                safeClose(e.getValue());
                it.remove();
            }
        }
    }

    private static void safeClose(com.gaodynasty.gdynworld.api.physics.Handle handle) {
        try {
            if (handle != null && handle.active()) handle.close();
        } catch (Throwable ignored) {}
    }

    public static int intProp(BlockState st, String name, int fallback) {
        for (Property<?> p : st.getProperties()) {
            if (p instanceof IntegerProperty ip && name.equals(ip.getName())) return st.getValue(ip);
        }
        return fallback;
    }

    public static BlockState cycleIntProp(BlockState st, String name, int maxExclusive) {
        for (Property<?> p : st.getProperties()) {
            if (p instanceof IntegerProperty ip && name.equals(ip.getName())) {
                int next = (st.getValue(ip) + 1) % maxExclusive;
                return st.setValue(ip, next);
            }
        }
        return st;
    }
}
