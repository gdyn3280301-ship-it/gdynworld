package creation.industry;

import core.kit.States;

import com.gaodynasty.gdynworld.api.script.DeltaSync;
import com.gaodynasty.gdynworld.api.script.Async;
import com.gaodynasty.gdynworld.api.script.BlockSnapshot;
import net.minecraft.world.level.BlockGetter;
import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.Update;
import creation.energy.Energy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import com.gaodynasty.gdynworld.api.script.WorldCache;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 第三批：1D 机械旋转传动网公共底座（支持静态世界与物理船体 {@code SpaceLevel}，严格同轴直连 + 平行齿轮啮合反向，由 {@code KineticRenderer} 用 BakedModel 旋转绘制）。
 */
@Script(defaultOn = true)
public final class KineticNetwork extends RuleScript {
    public static final ResourceLocation SHAFT_ID = ResourceLocation.parse("lordera_creation:kinetic_shaft");
    public static final ResourceLocation COGWHEEL_ID = ResourceLocation.parse("lordera_creation:cogwheel");
    public static final ResourceLocation LARGE_COGWHEEL_ID = ResourceLocation.parse("lordera_creation:large_cogwheel");
    public static final ResourceLocation GEARBOX_ID = ResourceLocation.parse("lordera_creation:gearbox");
    public static final ResourceLocation GEARSHIFT_ID = ResourceLocation.parse("lordera_creation:gearshift");
    public static final ResourceLocation CHAIN_DRIVE_ID = ResourceLocation.parse("lordera_creation:encased_chain_drive");
    public static final ResourceLocation CLUTCH_ID = ResourceLocation.parse("lordera_creation:kinetic_clutch");
    public static final ResourceLocation HAND_CRANK_ID = ResourceLocation.parse("lordera_creation:hand_crank");
    public static final ResourceLocation MOTOR_ID = ResourceLocation.parse("lordera_creation:electric_motor");
    public static final ResourceLocation CREATIVE_MOTOR_ID = ResourceLocation.parse("lordera_creation:creative_motor");
    public static final double[] CREATIVE_RPM = {30.0, 120.0, 240.0, 480.0};
    private static final String SPIN_SYNC_CHANNEL = "lordera_creation:kinetic_spin";

    private static Block shaftB, cogB, largeCogB, gearboxB, gearshiftB, chainB, clutchB, crankB, waterB, windB, engineB, motorB, creativeMotorB;

    private static final Map<ServerLevel, Set<BlockPos>> KNOWN_SOURCES =
            Collections.synchronizedMap(PerLevel.map());

    @Override
    public void onDetach(MinecraftServer server) {
        KNOWN_SOURCES.clear();
        routes.clear();
        for (ServerPlayer p : bodyViewers.keySet()) if (Boolean.TRUE.equals(bodyViewers.get(p)))
            ScriptEvents.of(SPIN_SYNC_CHANNEL).integer("n",0).to(p);
        bodyViewers.clear();
    }

    public static void trackSource(ServerLevel level, BlockPos pos) {
        synchronized (KNOWN_SOURCES) {
            KNOWN_SOURCES.computeIfAbsent(level, k -> new HashSet<>()).add(pos.immutable());
        }
    }

    private static void resolve() {
        if (shaftB == null || shaftB == Blocks.AIR) {
            shaftB = BuiltInRegistries.BLOCK.get(SHAFT_ID);
            cogB = BuiltInRegistries.BLOCK.get(COGWHEEL_ID);
            largeCogB = BuiltInRegistries.BLOCK.get(LARGE_COGWHEEL_ID);
            gearboxB = BuiltInRegistries.BLOCK.get(GEARBOX_ID);
            gearshiftB = BuiltInRegistries.BLOCK.get(GEARSHIFT_ID);
            chainB = BuiltInRegistries.BLOCK.get(CHAIN_DRIVE_ID);
            clutchB = BuiltInRegistries.BLOCK.get(CLUTCH_ID);
            crankB = BuiltInRegistries.BLOCK.get(HAND_CRANK_ID);
            waterB = BuiltInRegistries.BLOCK.get(IndustryRuntime.WATER_WHEEL_ID);
            windB = BuiltInRegistries.BLOCK.get(IndustryRuntime.WIND_ROTOR_ID);
            engineB = BuiltInRegistries.BLOCK.get(IndustryRuntime.ENGINE_ID);
            motorB = BuiltInRegistries.BLOCK.get(MOTOR_ID);
            creativeMotorB = BuiltInRegistries.BLOCK.get(CREATIVE_MOTOR_ID);
        }
    }

    public record KineticRead(double speedRad, double torqueNm, double powerW, int sign) {
        public static final KineticRead ZERO = new KineticRead(0, 0, 0, 1);
        public boolean powered() { return powerW > 1.0 && speedRad > 0.05; }
    }

    public static KineticRead sample(ServerLevel level, BlockPos origin) {
        resolve();
        if (shaftB == Blocks.AIR) return KineticRead.ZERO;

        final int maxNodes = 96;
        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        ArrayDeque<Integer> signs = new ArrayDeque<>();

        visited.add(origin.immutable());
        queue.add(origin.immutable());
        signs.add(1);

        double maxSpeed = 0.0;
        double totalTorque = 0.0;
        double totalPower = 0.0;
        int outSign = 1;

        while (!queue.isEmpty() && visited.size() < maxNodes) {
            BlockPos cur = queue.poll();
            int curSign = signs.poll();
            BlockState curSt = level.getBlockState(cur);
            Block curB = curSt.getBlock();

            for (Direction d : Direction.values()) {
                BlockPos nb = cur.relative(d);
                if (!level.isLoaded(nb) || visited.contains(nb)) continue;
                BlockState ns = level.getBlockState(nb);
                Block nbB = ns.getBlock();

                if (nbB == creativeMotorB) {
                    if (facingOf(ns) != d.getOpposite()) continue;
                    trackSource(level, nb);
                    int mode = States.intProp(ns, "mode", 1);
                    double rpm = CREATIVE_RPM[Math.clamp(mode, 0, 3)];
                    double rad = rpm * Math.PI / 30.0;
                    maxSpeed = Math.max(maxSpeed, rad);
                    totalTorque += 5000.0;
                    totalPower += rad * 5000.0;
                    outSign = curSign;
                    visited.add(nb.immutable());
                    continue;
                }

                if (nbB == waterB || nbB == windB || nbB == engineB || nbB == motorB) {
                    trackSource(level, nb);
                    Energy.Source src = IndustryRuntime.findAdjacentMechanical(level, cur);
                    if (src instanceof Energy.Shaft sh && sh.shaftPower() > 1.0) {
                        maxSpeed = Math.max(maxSpeed, sh.speed());
                        totalTorque += sh.torque();
                        totalPower += sh.shaftPower();
                        outSign = curSign;
                    }
                    visited.add(nb.immutable());
                    continue;
                }

                if (!canConnect(curB, curSt, nbB, ns, d)) continue;
                boolean parallelMeshing = (isCog(curB) && isCog(nbB) && axisOf(curSt) == axisOf(ns) && axisOf(curSt) != d.getAxis());
                boolean revShift = (nbB == gearshiftB && ns.hasProperty(BlockStateProperties.POWERED) && ns.getValue(BlockStateProperties.POWERED));
                int nextSign = (parallelMeshing ^ revShift) ? -curSign : curSign;
                visited.add(nb.immutable());
                queue.add(nb.immutable());
                signs.add(nextSign);
            }
        }
        return totalPower > 1.0 ? new KineticRead(maxSpeed, totalTorque, totalPower, outSign) : KineticRead.ZERO;
    }

    // Direction, gear ratio and clutch state depend on blocks. Source power and ship poses remain live.
    private record Part(BlockPos pos,int direction,int kind,double ratio) {}
    private record Route(List<Part> parts,WorldCache.Stamp[] stamps) {
        boolean valid() {
            for (var stamp : stamps) if (!stamp.valid()) return false;
            return true;
        }
    }
    private final Map<ServerLevel,Map<BlockPos,Route>> routes = PerLevel.map();

    private record PathData(List<Part> parts, Set<Long> touched) {
        Route install(ServerLevel level) {
            WorldCache.Stamp[] stamps = new WorldCache.Stamp[touched.size()];
            int index = 0;
            for (long key : touched) stamps[index++] = WorldCache.section(level, SectionPos.of(key));
            return new Route(parts, stamps);
        }
    }

    // Snapshot and live fallback share the same traversal, gear ratios and node limit.
    private static PathData trace(BlockGetter level, java.util.function.Predicate<BlockPos> loaded,
                                  BlockPos srcPos, BlockSnapshot bounds) {
        List<Part> parts = new ArrayList<>();
        Set<Long> touched = new HashSet<>();
        touched.add(SectionPos.asLong(srcPos));
        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> q = new ArrayDeque<>();
        ArrayDeque<Double> spdQ = new ArrayDeque<>();
        visited.add(srcPos);
        q.add(srcPos);
        spdQ.add(1.0);

        while (!q.isEmpty() && visited.size() < 96) {
            BlockPos cur = q.poll();
            double curSigned = spdQ.poll();
            BlockState curSt = level.getBlockState(cur);
            Block curB = curSt.getBlock();

            for (Direction d : Direction.values()) {
                BlockPos nb = cur.relative(d);
                if (visited.contains(nb)) continue;
                if (bounds != null) {
                    if (!bounds.box().isInside(nb)) return null;
                } else if (level.isOutsideBuildHeight(nb)) continue;
                touched.add(SectionPos.asLong(nb));
                if (!loaded.test(nb)) continue;
                BlockState ns = level.getBlockState(nb);
                Block nbB = ns.getBlock();
                if (!canConnect(curB, curSt, nbB, ns, d)) continue;

                boolean parallelMeshing = (isCog(curB) && isCog(nbB) && axisOf(curSt) == axisOf(ns) && axisOf(curSt) != d.getAxis());
                boolean revShift = (nbB == gearshiftB && ns.hasProperty(BlockStateProperties.POWERED) && ns.getValue(BlockStateProperties.POWERED));
                double ratio = 1.0;
                if (parallelMeshing) {
                    if (curB == largeCogB && nbB == cogB) ratio = 2.0;      // 大齿轮带小齿轮：2 倍提速
                    else if (curB == cogB && nbB == largeCogB) ratio = 0.5; // 小齿轮带大齿轮：降速增扭
                }
                double nextSigned = curSigned * ratio * ((parallelMeshing ^ revShift) ? -1.0 : 1.0);
                visited.add(nb.immutable());
                q.add(nb.immutable());
                spdQ.add(nextSigned);

                if (nbB == shaftB || nbB == cogB || nbB == largeCogB) {
                    int kind = (nbB == largeCogB) ? 3 : ((nbB == cogB) ? 1 : 0);
                    parts.add(new Part(nb,facingOf(ns).get3DDataValue(),kind,nextSigned));
                }
            }
        }
        return new PathData(parts, touched);
    }

    private record Drive(BlockPos pos, double speed, int creativeFacing) {}
    private record TraceInput(BlockSnapshot view, BlockPos start) {
        PathData solve() { return trace(view, view::loaded, start, view); }
    }

    private static void rebuild(ServerLevel level, Map<BlockPos,Route> cache, List<BlockPos> missing, boolean onBody) {
        if (missing.isEmpty()) return;
        if (!onBody && missing.size() >= 16) {
            // Share a section halo between nearby motors. Sparse sources stay on the live path.
            Map<SectionPos,List<BlockPos>> groups = new HashMap<>();
            for (BlockPos pos : missing)
                groups.computeIfAbsent(SectionPos.of(pos), ignored -> new ArrayList<>()).add(pos);
            List<TraceInput> inputs = new ArrayList<>();
            for (var entry : groups.entrySet()) {
                if (entry.getValue().size() < 4) continue;
                SectionPos section = entry.getKey();
                var box = new net.minecraft.world.level.levelgen.structure.BoundingBox(
                        section.minBlockX()-16, Math.max(level.getMinBuildHeight(), section.minBlockY()-16),
                        section.minBlockZ()-16, section.maxBlockX()+16,
                        Math.min(level.getMaxBuildHeight()-1, section.maxBlockY()+16), section.maxBlockZ()+16);
                BlockSnapshot view = Async.snapshot(level, box);
                for (BlockPos pos : entry.getValue()) inputs.add(new TraceInput(view, pos));
            }
            if (!inputs.isEmpty()) {
                List<PathData> paths = Async.mapAll(inputs, 4, TraceInput::solve);
                for (int i = 0; i < inputs.size(); i++) {
                    PathData path = paths.get(i);
                    if (path != null) cache.put(inputs.get(i).start, path.install(level));
                }
            }
        }
        // A long route escaping the snapshot is never cached as a truncated shaft.
        for (BlockPos pos : missing) if (!cache.containsKey(pos))
            cache.put(pos, trace(level, level::isLoaded, pos, null).install(level));
    }

    private final Map<ServerLevel,DeltaSync> speeds = PerLevel.map();
    private final Map<ServerLevel,Set<BlockPos>> previous = PerLevel.map();
    private final Map<ServerPlayer,Boolean> bodyViewers = new WeakHashMap<>();

    @Update(interval = 8)
    public void tickKineticVisuals(MinecraftServer server) {
        resolve();
        if (shaftB == Blocks.AIR) return;

        record SpinEntry(Vec3 center, int dir3d, int kind, double signedRad, boolean onBody) {}
        Map<ServerLevel, List<SpinEntry>> spinningByReal = new HashMap<>();

        List<Map.Entry<ServerLevel, Set<BlockPos>>> snap;
        synchronized (KNOWN_SOURCES) {
            snap = new ArrayList<>();
            for (var e : KNOWN_SOURCES.entrySet()) {
                snap.add(Map.entry(e.getKey(), new HashSet<>(e.getValue())));
            }
        }

        for (var e : snap) {
            ServerLevel level = e.getKey();
            if (!(BlockPiece.realLevel(level) instanceof ServerLevel realLv)) continue;
            boolean onBody = (level != realLv);
            List<SpinEntry> out = spinningByReal.computeIfAbsent(realLv, k -> new ArrayList<>());

            Map<BlockPos,Route> bySource = routes.computeIfAbsent(level, ignored -> new HashMap<>());
            bySource.keySet().retainAll(e.getValue());
            List<Drive> drives = new ArrayList<>();
            List<BlockPos> missing = new ArrayList<>();
            for (BlockPos srcPos : e.getValue()) {
                if (!level.isLoaded(srcPos)) { bySource.remove(srcPos); continue; }
                BlockState st = level.getBlockState(srcPos);
                Block b = st.getBlock();
                double speedRad = sourceSpeedRad(level, srcPos, b, st);
                if (Math.abs(speedRad) < 0.05) {
                    bySource.remove(srcPos);
                    if (b != creativeMotorB && b != waterB && b != windB && b != engineB && b != motorB) {
                        synchronized (KNOWN_SOURCES) {
                            Set<BlockPos> set = KNOWN_SOURCES.get(level);
                            if (set != null) set.remove(srcPos);
                        }
                    }
                    continue;
                }

                drives.add(new Drive(srcPos, speedRad, b == creativeMotorB ? facingOf(st).get3DDataValue() : -1));
                Route cached = bySource.get(srcPos);
                if (cached == null || !cached.valid()) {
                    bySource.remove(srcPos);
                    missing.add(srcPos);
                }
            }
            rebuild(level, bySource, missing, onBody);
            for (Drive drive : drives) {
                double speedRad = drive.speed;
                if (drive.creativeFacing >= 0)
                    out.add(new SpinEntry(BlockPiece.real(level, drive.pos), drive.creativeFacing, 2, speedRad, onBody));
                Route route = bySource.get(drive.pos);
                for (Part part : route.parts) {
                    out.add(new SpinEntry(BlockPiece.real(level,part.pos),part.direction,part.kind,
                            speedRad * part.ratio,onBody));
                }
            }
        }

        // World rows have stable block keys. Moving rows must follow their projected centers.
        for (ServerLevel real : server.getAllLevels()) {
            List<SpinEntry> entries = spinningByReal.get(real);
            if (entries == null && !previous.containsKey(real)) continue;
            Set<BlockPos> now = new HashSet<>();
            if (entries != null) {
                for (SpinEntry se : entries) if (!se.onBody) {
                    BlockPos pos = BlockPos.containing(se.center);
                    now.add(pos);
                    speeds.computeIfAbsent(real, lv -> own(new DeltaSync(lv,"lordera_creation:shaft_speed",1)))
                            .put(pos,(float)se.signedRad);
                }
                entries.removeIf(se -> !se.onBody);
            }
            Set<BlockPos> old = now.isEmpty() ? previous.remove(real) : previous.put(real,now);
            if (old != null) for (BlockPos pos : old) if (!now.contains(pos)) speeds.get(real).remove(pos);
        }

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            List<SpinEntry> list = spinningByReal.get(player.serverLevel());
            Vec3 pPos = player.position();
            List<SpinEntry> near = new ArrayList<>();
            if (list != null) for (SpinEntry se : list) {
                if (se.center.distanceToSqr(pPos) <= 64.0 * 64.0) near.add(se);
            }
            if (near.isEmpty()) {
                if (bodyViewers.put(player,false) != Boolean.FALSE) ScriptEvents.of(SPIN_SYNC_CHANNEL).integer("n",0).to(player);
                continue;
            }
            bodyViewers.put(player,true);
            ScriptEvents.Data data = ScriptEvents.of(SPIN_SYNC_CHANNEL).integer("n", near.size());
            int[] packed = new int[near.size() * 5];
            for (int i = 0; i < near.size(); i++) {
                SpinEntry se = near.get(i);
                int base = i * 5;
                packed[base] = (int) Math.round(se.center.x * 100.0);
                packed[base + 1] = (int) Math.round(se.center.y * 100.0);
                packed[base + 2] = (int) Math.round(se.center.z * 100.0);
                packed[base + 3] = (se.onBody ? 0x100 : 0) | (se.kind << 4) | (se.dir3d & 0xF);
                packed[base + 4] = (int) Math.round(se.signedRad * 1000.0);
            }
            data.tag().putIntArray("nodes", packed);
            data.to(player);
        }
    }

    private static boolean isCog(Block b) {
        return b == cogB || b == largeCogB;
    }

    private static boolean isTransmitter(Block b) {
        return b == shaftB || b == cogB || b == largeCogB || b == clutchB || b == gearshiftB || b == chainB;
    }

    private static double sourceSpeedRad(ServerLevel level, BlockPos pos, Block b, BlockState st) {
        if (b == creativeMotorB) {
            int mode = States.intProp(st, "mode", 1);
            return CREATIVE_RPM[Math.clamp(mode, 0, 3)] * Math.PI / 30.0;
        }
        if (b == crankB) {
            boolean active = st.hasProperty(BlockStateProperties.POWERED) && st.getValue(BlockStateProperties.POWERED);
            return active ? (32.0 * Math.PI / 30.0) : 0.0;
        }
        if (b == waterB || b == windB || b == engineB || b == motorB) {
            Energy.Source src = Energy.sourceAt(level, pos);
            if (src == null && (b == waterB || b == windB || b == engineB)) {
                src = IndustryRuntime.findAdjacentMechanical(level, pos.above());
                if (src == null) src = Energy.sourceAt(level, pos);
            }
            if (src instanceof Energy.Shaft sh && sh.shaftPower() > 1.0) {
                return sh.speed();
            }
        }
        return 0.0;
    }

    /**
     * 严格物理传动连接规则：
     * 1. 同轴直连：相邻两块轴向必须都等于连接方向 step.getAxis()；
     * 2. 平行大小齿轮啮合：两个齿轮并排且轴向相同（且垂直于 step），啮合后反向旋转并按大/小齿轮 2:1 变速；
     * 3. 十字齿轮箱：90° 换向传递；链式传动箱：同向侧传；反转齿轮箱：通红石反向。
     */
    private static boolean canConnect(Block a, BlockState sa, Block b, BlockState sb, Direction step) {
        Direction.Axis stepAxis = step.getAxis();
        if (b == clutchB) {
            boolean engaged = sb.hasProperty(BlockStateProperties.POWERED) && sb.getValue(BlockStateProperties.POWERED);
            if (!engaged) return false;
        }
        boolean aIsSource = (a == waterB || a == windB || a == engineB || a == motorB || a == creativeMotorB || a == crankB);
        if (a == gearboxB) {
            if (b == gearboxB) return true;
            return isTransmitter(b) && axisOf(sb) == stepAxis;
        }
        if (b == gearboxB) {
            if (a == creativeMotorB) return facingOf(sa) == step;
            return aIsSource || axisOf(sa) == stepAxis;
        }
        // 链式传动箱彼此相邻即可横向同向传动
        if (a == chainB && b == chainB) return true;
        if (aIsSource) {
            if (a == creativeMotorB && facingOf(sa) != step) return false;
            return isTransmitter(b) && axisOf(sb) == stepAxis;
        }
        if (!isTransmitter(a)) {
            return isTransmitter(b) && axisOf(sb) == stepAxis;
        }
        Direction.Axis axisA = axisOf(sa);
        Direction.Axis axisB = axisOf(sb);
        // 1. 同轴直连
        if (axisA == stepAxis && axisB == stepAxis) {
            return isTransmitter(b);
        }
        // 2. 平行大小齿轮侧面啮合
        if (isCog(a) && isCog(b) && axisA == axisB && axisA != stepAxis) {
            return true;
        }
        return false;
    }

    private static Direction facingOf(BlockState st) {
        if (st.hasProperty(BlockStateProperties.FACING)) return st.getValue(BlockStateProperties.FACING);
        return Direction.UP;
    }

    private static Direction.Axis axisOf(BlockState st) {
        return facingOf(st).getAxis();
    }
}
