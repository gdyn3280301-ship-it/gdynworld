package creation.physics;

import com.gaodynasty.gdynworld.api.physics.AirRoom;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.physics.Magnets;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.physics.Wing;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import core.electric.ElectricGrid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * 第一批「方块优先（Block-First）」物理机械与环境检测方块。
 * <p>
 * 遵循 {@code AGENTS.md} 设计原则：座位、通用转子、翼片、推进器、陀螺仪、发动机、环境检测器全部以方块形态拼进物理方块空间 {@link BlockPiece}；
 * 螺旋桨由「通用转子方块 + 周围翼片方块」通过气动公式 {@link Wing#foil} 自然涌现，无需特判螺旋桨零件。
 */
@Script(defaultOn = true)
public final class BuiltinParts extends RuleScript {
    public static final String NS = KitItem.NS;

    /** 同一个物理刚体上共享的驾驶座输入快照（WASD + 空格）。 */
    public record Control(double forward, double left, boolean jump, long tick) {
        public static final Control NONE = new Control(0, 0, false, -100);
    }

    private static final Map<RigidBody, Control> CONTROLS = new WeakHashMap<>();

    public static Control control(RigidBody body, long tick) {
        Control c = CONTROLS.get(body);
        return c != null && tick - c.tick <= 4 ? c : Control.NONE;
    }

    /** 1. 驾驶座方块：拼在物理船体/载具上右键即可坐下驾驶，自动广播操控给同刚体全部机械方块。 */
    public static final ScriptBlock SEAT = ScriptBlock.define(NS + "seat_block")
            .cube("minecraft:block/oak_planks", "minecraft:block/red_wool", "minecraft:block/dark_oak_planks")
            .shape(2, 0, 2, 14, 7, 14)
            .hardness(1.2F).sound("wood")
            .onUse((state, level, pos, player, hit) -> {
                if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
                BlockPiece piece = BlockPiece.of(sl, pos);
                if (piece == null) {
                    sp.displayClientMessage(Component.translatable("message.lordera_creation.parts.seat_need_body"), true);
                    return InteractionResult.SUCCESS;
                }
                BlockPos cell = piece.cell(pos);
                Vec3 worldSeat = piece.world(cell).add(piece.direction(Direction.UP).scale(0.15));
                Vec3 localSeat = piece.body().pose().local(worldSeat);
                boolean ok = BlockPiece.outside(sp, () -> Seats.sit(sp, piece.body(), localSeat));
                if (ok) sp.displayClientMessage(Component.translatable("message.lordera_creation.parts.seat_ok"), true);
                return InteractionResult.SUCCESS;
            })
            .onTick(1, (state, level, pos, data) -> {
                BlockPiece piece = BlockPiece.of(level, pos);
                if (piece == null) return;
                BlockPos cell = piece.cell(pos);
                Vec3 localSeat = piece.body().pose().local(piece.world(cell).add(piece.direction(Direction.UP).scale(0.15)));
                LivingEntity rider = Seats.rider(piece.body(), localSeat);
                if (rider == null) return;
                Seats.Input in = Seats.input(rider);
                CONTROLS.put(piece.body(), new Control(in.forward(), in.left(), in.jump(), level.getGameTime()));
            });

    /** 2. 翼片 / 桨叶方块：stage 0=0°机翼, 1=+15°正桨/升力, 2=-15°反桨, 3=+30°大迎角。 */
    private static final double[] BLADE_PITCH_DEG = {0.0, 15.0, -15.0, 30.0};
    public static final ScriptBlock BLADE = blade();

    private static ScriptBlock blade() {
        var b = ScriptBlock.define(NS + "blade_block")
                .cube("minecraft:block/white_concrete")
                .shape(0, 6, 0, 16, 10, 16)
                .hardness(0.8F).sound("wood")
                .onUse((state, level, pos, player, hit) -> {
                    if (level instanceof ServerLevel sl) {
                        int next = (ScriptBlock.stageOf(state) + 1) % BLADE_PITCH_DEG.length;
                        ScriptBlock.setStage(sl, pos, next);
                        player.displayClientMessage(Component.translatable("message.lordera_creation.parts.blade_pitch",
                                String.format("%.0f", BLADE_PITCH_DEG[next])), true);
                        sl.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4F, 1.0F + next * 0.1F);
                    }
                    return InteractionResult.SUCCESS;
                })
                .onTick(2, (state, level, pos, data) -> {
                    BlockPiece piece = BlockPiece.of(level, pos);
                    if (piece == null) return;
                    ServerLevel real = (ServerLevel) BlockPiece.realLevel(level);
                    BlockPos cell = piece.cell(pos);
                    Vec3 wp = piece.world(cell);
                    double air = Wing.air(real, wp.y);
                    if (air <= 0) return;
                    Vec3 v = piece.velocity(cell);
                    double speed2 = v.lengthSqr();
                    if (speed2 < 1.0) return;
                    double speed = Math.sqrt(speed2);
                    Vec3 flow = v.scale(-1.0 / speed);
                    Vec3 up = piece.direction(Direction.UP);
                    double pitch = Math.toRadians(BLADE_PITCH_DEG[ScriptBlock.stageOf(state)]);
                    double aoa = Math.asin(Math.clamp(-flow.dot(up), -1.0, 1.0)) + pitch;
                    Wing.Foil foil = Wing.foil(aoa, 4.0);
                    double q = 0.5 * air * speed2 * 0.85;
                    Vec3 liftDir = up.subtract(flow.scale(up.dot(flow)));
                    if (liftDir.lengthSqr() > 1e-4) liftDir = liftDir.normalize();
                    Vec3 force = liftDir.scale(foil.lift() * q).add(flow.scale(foil.drag() * q));
                    piece.body().pushAt(wp, force.scale(0.1)); // 2 ticks = 0.1s
                });
        b.stage(1, s -> s.cube("minecraft:block/light_blue_concrete"));
        b.stage(2, s -> s.cube("minecraft:block/orange_concrete"));
        b.stage(3, s -> s.cube("minecraft:block/yellow_concrete"));
        return b;
    }

    /**
     * 3. 通用转子方块（动力轴承）：stage 0=关, 1=低速, 2=中速, 3=高速, 4=反转。
     * 周围拼上 {@link #BLADE} 翼片方块时，按真实叶素气动 {@link Wing#foil} 自动涌现螺旋桨/旋翼推力！
     */
    private static final double[] ROTOR_RPM = {0.0, 8.0, 18.0, 32.0, -16.0};
    public static final ScriptBlock ROTOR = rotor();

    private static ScriptBlock rotor() {
        var b = ScriptBlock.define(NS + "rotor_block")
                .cube("minecraft:block/copper_block", "minecraft:block/observer_front", "minecraft:block/iron_block")
                .hardness(2.5F).sound("metal")
                .onUse((state, level, pos, player, hit) -> {
                    if (level instanceof ServerLevel sl) {
                        int next = (ScriptBlock.stageOf(state) + 1) % ROTOR_RPM.length;
                        ScriptBlock.setStage(sl, pos, next);
                        player.displayClientMessage(Component.translatable("message.lordera_creation.parts.rotor_mode",
                                String.format("%.0f", ROTOR_RPM[next])), true);
                        sl.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, 0.9F + next * 0.1F);
                    }
                    return InteractionResult.SUCCESS;
                })
                .onTick(1, (state, level, pos, data) -> {
                    BlockPiece piece = BlockPiece.of(level, pos);
                    if (piece == null) return;
                    RigidBody body = piece.body();
                    Control ctrl = control(body, level.getGameTime());
                    double omega = ROTOR_RPM[ScriptBlock.stageOf(state)];
                    if (Math.abs(ctrl.forward()) > 0.05) omega = ctrl.forward() * 32.0;
                    // 邻接发动机方块提供额外转速加成
                    for (Direction d : Direction.values()) {
                        BlockState ns = level.getBlockState(pos.relative(d));
                        if (ENGINE.is(ns) && ScriptBlock.stageOf(ns) > 0) {
                            omega += Math.signum(omega == 0 ? 1 : omega) * ScriptBlock.stageOf(ns) * 6.0;
                        }
                    }
                    if (Math.abs(omega) < 0.5) return;

                    // 统计周围 3 格内同片拼装的翼片方块，按叶素理论计算真实气动推力
                    int blades = 0;
                    double pitchSum = 0.0;
                    double radiusSum = 0.0;
                    for (Direction d : Direction.Plane.HORIZONTAL) {
                        for (int r = 1; r <= 3; r++) {
                            BlockState bs = level.getBlockState(pos.relative(d, r));
                            if (!BLADE.is(bs)) break;
                            blades++;
                            double pDeg = BLADE_PITCH_DEG[ScriptBlock.stageOf(bs)];
                            pitchSum += Math.toRadians(pDeg == 0 ? 15.0 : pDeg);
                            radiusSum += r;
                        }
                    }
                    if (blades == 0) return;

                    ServerLevel real = (ServerLevel) BlockPiece.realLevel(level);
                    BlockPos cell = piece.cell(pos);
                    Vec3 wp = piece.world(cell);
                    double air = Math.max(0.2, Wing.air(real, wp.y));
                    double avgPitch = pitchSum / blades;
                    double avgR = radiusSum / blades;
                    double vTip = Math.abs(omega) * avgR * 0.35;
                    Wing.Foil foil = Wing.foil(avgPitch, 5.0);
                    double thrust = Math.signum(omega) * blades * 0.5 * air * vTip * vTip * foil.lift() * 1.4;
                    Vec3 axis = piece.direction(Direction.UP);
                    body.pushAt(wp, axis.scale(thrust * 0.05));
                    if (level.getGameTime() % 2 == 0) {
                        real.sendParticles(ParticleTypes.CLOUD, wp.x, wp.y + 0.5, wp.z, 1, 0.3, 0.05, 0.3, 0.02);
                    }
                });
        for (int i = 1; i < ROTOR_RPM.length; i++) {
            b.stage(i, s -> s.cube("minecraft:block/copper_bulb_lit", "minecraft:block/observer_front", "minecraft:block/iron_block").light(7));
        }
        return b;
    }

    /** 4. 推进器方块：stage 0=关, 1=轻推(80N), 2=中推(180N), 3=强推(340N)，支持驾驶座 W/S 与红石联动。 */
    private static final double[] THRUST_LEVELS = {0.0, 80.0, 180.0, 340.0};
    public static final ScriptBlock THRUSTER = thruster();

    private static ScriptBlock thruster() {
        var b = ScriptBlock.define(NS + "thruster_block")
                .cube("minecraft:block/iron_block", "minecraft:block/furnace_front", "minecraft:block/copper_block")
                .hardness(2.0F).sound("metal")
                .onUse((state, level, pos, player, hit) -> {
                    if (level instanceof ServerLevel sl) {
                        int next = (ScriptBlock.stageOf(state) + 1) % THRUST_LEVELS.length;
                        ScriptBlock.setStage(sl, pos, next);
                        player.displayClientMessage(Component.translatable("message.lordera_creation.parts.thruster",
                                String.format("%.0f", THRUST_LEVELS[next])), true);
                        sl.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, 0.8F + next * 0.15F);
                    }
                    return InteractionResult.SUCCESS;
                })
                .onTick(1, (state, level, pos, data) -> {
                    BlockPiece piece = BlockPiece.of(level, pos);
                    if (piece == null) return;
                    RigidBody body = piece.body();
                    Control ctrl = control(body, level.getGameTime());
                    double force = THRUST_LEVELS[ScriptBlock.stageOf(state)];
                    if (Math.abs(ctrl.forward()) > 0.05) force = ctrl.forward() * 240.0;
                    else if (level.getBestNeighborSignal(pos) > 0) force = level.getBestNeighborSignal(pos) * 20.0;
                    if (Math.abs(force) < 1.0) return;

                    Vec3 wp = piece.world(piece.cell(pos));
                    Vec3 dir = piece.direction(Direction.NORTH);
                    body.pushAt(wp, dir.scale(force * 0.05));
                    if (level.getGameTime() % 2 == 0) {
                        ServerLevel real = (ServerLevel) BlockPiece.realLevel(level);
                        Vec3 out = dir.scale(-Math.signum(force));
                        real.sendParticles(ParticleTypes.FLAME, wp.x + out.x * 0.6, wp.y + out.y * 0.6, wp.z + out.z * 0.6,
                                1, out.x * 0.25, out.y * 0.25, out.z * 0.25, 0.04);
                    }
                });
        for (int i = 1; i < THRUST_LEVELS.length; i++) {
            int k = i;
            b.stage(i, s -> s.cube("minecraft:block/iron_block", "minecraft:block/furnace_front_on", "minecraft:block/copper_block").light(k * 4));
        }
        return b;
    }

    /** 5. 陀螺仪稳定方块：stage 0=关, 1=角速度阻尼, 2=阻尼+自动扶正；同步响应驾驶座 A/D 转向力矩。 */
    public static final ScriptBlock GYRO = gyro();

    private static ScriptBlock gyro() {
        var b = ScriptBlock.define(NS + "gyro_block")
                .cube("minecraft:block/lodestone_top", "minecraft:block/lodestone_side", "minecraft:block/lodestone_top")
                .hardness(2.5F).sound("metal")
                .onUse((state, level, pos, player, hit) -> {
                    if (level instanceof ServerLevel sl) {
                        int next = (ScriptBlock.stageOf(state) + 1) % 3;
                        ScriptBlock.setStage(sl, pos, next);
                        player.displayClientMessage(Component.translatable("message.lordera_creation.parts.gyro_" + next), true);
                        sl.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, 1.0F + next * 0.15F);
                    }
                    return InteractionResult.SUCCESS;
                })
                .onTick(1, (state, level, pos, data) -> {
                    int mode = ScriptBlock.stageOf(state);
                    BlockPiece piece = BlockPiece.of(level, pos);
                    if (piece == null) return;
                    RigidBody body = piece.body();
                    Control ctrl = control(body, level.getGameTime());
                    if (mode == 0 && Math.abs(ctrl.left()) < 0.05) return;

                    Vec3 spin = body.spin();
                    Vec3 nextSpin = spin;
                    if (mode >= 1) {
                        nextSpin = nextSpin.scale(0.84);
                    }
                    if (mode >= 2) {
                        Vec3 up = body.pose().rotate(new Vec3(0, 1, 0));
                        Vec3 tilt = up.cross(new Vec3(0, 1, 0));
                        nextSpin = nextSpin.add(tilt.scale(0.35));
                    }
                    if (Math.abs(ctrl.left()) > 0.05) {
                        nextSpin = nextSpin.add(0, ctrl.left() * 0.22, 0);
                    }
                    body.velocity(body.velocity(), nextSpin);
                });
        b.stage(1, s -> s.cube("minecraft:block/lodestone_top", "minecraft:block/cyan_glazed_terracotta", "minecraft:block/lodestone_top").light(6));
        b.stage(2, s -> s.cube("minecraft:block/lodestone_top", "minecraft:block/beacon", "minecraft:block/lodestone_top").emissive().light(11));
        return b;
    }

    /** 6. 发动机方块：stage 0=关, 1=怠速, 2=半油门, 3=满油门；向周围转子输出动力并真实发热。 */
    public static final ScriptBlock ENGINE = engine();

    private static ScriptBlock engine() {
        var b = ScriptBlock.define(NS + "engine_block")
                .cube("minecraft:block/smoker_top", "minecraft:block/blast_furnace_front", "minecraft:block/iron_block")
                .hardness(3.0F).sound("metal")
                .onUse((state, level, pos, player, hit) -> {
                    if (level instanceof ServerLevel sl) {
                        int next = (ScriptBlock.stageOf(state) + 1) % 4;
                        ScriptBlock.setStage(sl, pos, next);
                        player.displayClientMessage(Component.translatable("message.lordera_creation.parts.engine_" + next), true);
                        sl.playSound(null, pos, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 0.45F, 0.7F + next * 0.2F);
                    }
                    return InteractionResult.SUCCESS;
                })
                .onTick(4, (state, level, pos, data) -> {
                    int mode = ScriptBlock.stageOf(state);
                    if (mode <= 0) return;
                    if (PhysicsRule.HEAT.on()) {
                        Heat.add(level, pos, mode * 10.0);
                    }
                    ServerLevel real = (ServerLevel) BlockPiece.realLevel(level);
                    Vec3 wp = BlockPiece.real(level, pos);
                    if (real.getNearestPlayer(wp.x, wp.y, wp.z, 24, false) != null) {
                        real.sendParticles(ParticleTypes.SMOKE, wp.x, wp.y + 0.7, wp.z, 1, 0.15, 0.1, 0.15, 0.02);
                    }
                });
        for (int i = 1; i <= 3; i++) {
            int k = i;
            b.stage(i, s -> s.cube("minecraft:block/smoker_top", "minecraft:block/blast_furnace_front_on", "minecraft:block/iron_block").light(k * 3));
        }
        return b;
    }

    /** 7. 环境综合检测器方块：右键读取温度/气压/含氧/磁场/电压/电流，并按主要读数输出红石信号。 */
    public static final ScriptBlock ENV_DETECTOR = envDetector();

    private static ScriptBlock envDetector() {
        var b = ScriptBlock.define(NS + "env_detector")
                .cube("minecraft:block/observer_top", "minecraft:block/observer_side", "minecraft:block/observer_bottom")
                .hardness(1.5F).sound("copper")
                .onUse((state, level, pos, player, hit) -> {
                    if (!(level instanceof ServerLevel sl)) return InteractionResult.SUCCESS;
                    double temp = Heat.get(sl, pos);
                    Vec3 wp = BlockPiece.real(sl, pos);
                    ServerLevel real = (ServerLevel) BlockPiece.realLevel(sl);
                    double bMag = Magnets.at(real, wp).length();
                    double air = Wing.air(real, wp.y);
                    ElectricGrid.Reading er = ElectricGrid.reading(sl, pos);
                    AirRoom room = findRoom(sl, pos);
                    if (room != null) {
                        player.displayClientMessage(Component.translatable("message.lordera_creation.parts.detector_room",
                                String.format("%.1f", temp), String.format("%.2f", room.pressure()),
                                Math.round(room.oxygen() * 100), String.format("%.2f", bMag),
                                String.format("%.1f", er.voltage), String.format("%.1f", er.current)), true);
                    } else {
                        player.displayClientMessage(Component.translatable("message.lordera_creation.parts.detector",
                                String.format("%.1f", temp), String.format("%.2f", air),
                                String.format("%.2f", bMag), String.format("%.1f", er.voltage),
                                String.format("%.1f", er.current)), true);
                    }
                    return InteractionResult.SUCCESS;
                })
                .onTick(10, (state, level, pos, data) -> {
                    double temp = Heat.get(level, pos);
                    ElectricGrid.Reading er = ElectricGrid.reading(level, pos);
                    int sig = (int) Math.clamp(Math.max(Math.round(temp / 40.0), Math.round(Math.abs(er.voltage) / 8.0)), 0, 15);
                    if (ScriptBlock.stageOf(state) != sig) ScriptBlock.setStage(level, pos, sig);
                });
        for (int i = 1; i < 16; i++) {
            int k = i;
            b.stage(i, s -> s.cube("minecraft:block/observer_top", "minecraft:block/observer_side", "minecraft:block/observer_bottom").signal(k));
        }
        return b;
    }

    private static AirRoom findRoom(ServerLevel level, BlockPos pos) {
        BlockPiece piece = BlockPiece.of(level, pos);
        if (piece == null) return null;
        for (AirRoom r : piece.body().rooms()) return r;
        return null;
    }
}
