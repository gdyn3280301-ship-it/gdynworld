package core.electric;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.physics.Magnets;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.IntToDoubleFunction;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/**
 * 主模组内置电力与电磁基础运行时（与 {@code BasicHeat} / {@code BasicImpacts} 同级底座）。
 * <p>
 * 零依赖任何附属：原版金属块（铜/金/铁/避雷针）自动按真实电阻率导电；
 * 创造附属或其他脚本包可通过 {@link #bind(ScriptBlock, Role, double, IntToDoubleFunction)} 登记具体电路方块。
 */
@Script(defaultOn = true)
public final class ElectricGrid extends RuleScript {
    private static final double DT = 0.2;
    private static final int MAX_ISLAND_NODES = 256;

    /** 方块在电路中的基础物理角色。 */
    public enum Role {
        WIRE, BATTERY, CAPACITOR, SWITCH, FUSE, TRANSFORMER, LAMP, HEATER, COIL, FAN, GROUND
    }

    private record Binding(ScriptBlock block, Predicate<BlockState> matcher, Role role, double param,
                           ToDoubleFunction<BlockState> stateValue) {}

    /** 软体导线连接（两端可位于不同世界/船体）。 */
    public static final class Cable {
        public final ServerLevel levelA, levelB;
        public final BlockPos posA, posB;
        public double resistivity;
        public double current;
        public double power;

        public Cable(ServerLevel levelA, BlockPos posA, ServerLevel levelB, BlockPos posB, double resistivity) {
            this.levelA = levelA;
            this.posA = posA.immutable();
            this.levelB = levelB;
            this.posB = posB.immutable();
            this.resistivity = Math.max(0.01, resistivity);
        }

        public double length() {
            Vec3 wa = BlockPiece.real(levelA, posA);
            Vec3 wb = BlockPiece.real(levelB, posB);
            return Math.max(0.5, wa.distanceTo(wb));
        }

        public double resistance() {
            return Math.max(0.02, resistivity * length());
        }
    }

    /** 单个格子的实时电气读数（供万能电表、环境检测器与其他脚本读取）。 */
    public static final class Reading {
        public double voltage;
        public double current;
        public double power;
        public double resistance;
        public double energy;
        public String role = "";
    }

    private record NodeKey(ServerLevel level, BlockPos pos) {}

    private static final Map<String, Binding> REGISTRY = new HashMap<>();
    private static final Map<ServerLevel, Set<BlockPos>> ACTIVE = new WeakHashMap<>();
    private static final Map<NodeKey, Reading> READINGS = new HashMap<>();
    private static final Map<NodeKey, Double> CAP_VOLTAGE = new HashMap<>();
    private static final Map<NodeKey, Double> BATTERY_ENERGY = new HashMap<>();
    private static final List<Cable> CABLES = new ArrayList<>();
    private static final CircuitSolver SOLVER = new CircuitSolver();

    /** 附属或外部脚本登记自己的脚本方块角色（支持热重载覆盖）。 */
    public static void bind(ScriptBlock block, Role role, double param, IntToDoubleFunction stageValue) {
        ToDoubleFunction<BlockState> fn = stageValue == null ? null : st -> stageValue.applyAsDouble(ScriptBlock.stageOf(st));
        REGISTRY.put(block.id(), new Binding(block, block::is, role, param, fn));
    }

    /** 附属或外部脚本登记正牌 NeoForge 真方块角色（零动态槽，支持热重载覆盖）。 */
    public static void bindBlock(String id, Block block, Role role, double param, ToDoubleFunction<BlockState> stateValue) {
        if (block == null || block == Blocks.AIR) return;
        REGISTRY.put(id, new Binding(null, st -> st.getBlock() == block, role, param, stateValue));
    }

    private static Binding bindingOf(BlockState state) {
        if (REGISTRY.isEmpty()) return null;
        for (Binding b : REGISTRY.values()) {
            if (b.matcher.test(state)) return b;
        }
        return null;
    }

    public static void register(ServerLevel level, BlockPos pos) {
        ACTIVE.computeIfAbsent(level, k -> new HashSet<>()).add(pos.immutable());
    }

    public static void unregister(ServerLevel level, BlockPos pos) {
        Set<BlockPos> set = ACTIVE.get(level);
        if (set != null) set.remove(pos);
        NodeKey key = new NodeKey(level, pos.immutable());
        READINGS.remove(key);
        CAP_VOLTAGE.remove(key);
        BATTERY_ENERGY.remove(key);
    }

    public static Cable connect(ServerLevel la, BlockPos a, ServerLevel lb, BlockPos b, double resistivity) {
        if (la == lb && a.equals(b)) return null;
        for (Cable c : CABLES) {
            if ((c.levelA == la && c.posA.equals(a) && c.levelB == lb && c.posB.equals(b))
                    || (c.levelA == lb && c.posA.equals(b) && c.levelB == la && c.posB.equals(a))) {
                return null;
            }
        }
        Cable cable = new Cable(la, a, lb, b, resistivity);
        CABLES.add(cable);
        register(la, a);
        register(lb, b);
        return cable;
    }

    public static int disconnectAll(ServerLevel level, BlockPos pos) {
        int removed = 0;
        Iterator<Cable> it = CABLES.iterator();
        while (it.hasNext()) {
            Cable c = it.next();
            if ((c.levelA == level && c.posA.equals(pos)) || (c.levelB == level && c.posB.equals(pos))) {
                it.remove();
                removed++;
            }
        }
        return removed;
    }

    public static Reading reading(ServerLevel level, BlockPos pos) {
        Reading r = READINGS.get(new NodeKey(level, pos.immutable()));
        return r != null ? r : new Reading();
    }

    public static double batteryEnergy(ServerLevel level, BlockPos pos) {
        return BATTERY_ENERGY.getOrDefault(new NodeKey(level, pos.immutable()), 36000.0);
    }

    public static double capacitorVoltage(ServerLevel level, BlockPos pos) {
        return CAP_VOLTAGE.getOrDefault(new NodeKey(level, pos.immutable()), 0.0);
    }

    /** 判断某方块是否导电（返回单格接线端电阻 Ω；不导电返回 -1）。 */
    public static double blockResistance(BlockState state) {
        Binding bind = bindingOf(state);
        if (bind != null) {
            return switch (bind.role) {
                case WIRE -> bind.param > 0 ? bind.param : 0.05;
                case BATTERY -> 0.15;
                case CAPACITOR -> 0.10;
                case SWITCH -> (bind.stateValue != null ? bind.stateValue.applyAsDouble(state) > 0.5 : ScriptBlock.stageOf(state) == 1) ? 0.02 : -1.0;
                case FUSE -> (bind.stateValue != null ? bind.stateValue.applyAsDouble(state) > 0.5 : ScriptBlock.stageOf(state) == 0) ? 0.20 : -1.0;
                case TRANSFORMER -> 0.08;
                case LAMP, HEATER, COIL, FAN -> 0.05;
                case GROUND -> 0.02;
            };
        }
        Block b = state.getBlock();
        if (b == Blocks.COPPER_BLOCK || b == Blocks.WAXED_COPPER_BLOCK || b == Blocks.CUT_COPPER
                || b == Blocks.LIGHTNING_ROD || b == Blocks.COPPER_GRATE) return 0.06;
        if (b == Blocks.EXPOSED_COPPER || b == Blocks.WEATHERED_COPPER || b == Blocks.OXIDIZED_COPPER) return 0.14;
        if (b == Blocks.GOLD_BLOCK) return 0.08;
        if (b == Blocks.IRON_BLOCK || b == Blocks.IRON_BARS || b == Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE) return 0.30;
        return -1.0;
    }

    @Update(interval = 4)
    public void step(MinecraftServer server) {
        if (ACTIVE.isEmpty() && CABLES.isEmpty()) return;

        CABLES.removeIf(c -> !c.levelA.isLoaded(c.posA) || !c.levelB.isLoaded(c.posB)
                || blockResistance(c.levelA.getBlockState(c.posA)) < 0
                || blockResistance(c.levelB.getBlockState(c.posB)) < 0);

        Set<NodeKey> visited = new HashSet<>();
        List<NodeKey> seeds = new ArrayList<>();
        for (var entry : ACTIVE.entrySet()) {
            ServerLevel level = entry.getKey();
            Iterator<BlockPos> it = entry.getValue().iterator();
            while (it.hasNext()) {
                BlockPos pos = it.next();
                if (!level.isLoaded(pos)) continue;
                BlockState state = level.getBlockState(pos);
                if (bindingOf(state) == null && blockResistance(state) < 0) {
                    it.remove();
                    continue;
                }
                seeds.add(new NodeKey(level, pos));
            }
        }

        for (NodeKey seed : seeds) {
            if (visited.contains(seed)) continue;
            solveIsland(seed, visited);
        }

        for (Cable c : CABLES) {
            renderCable(c);
        }
    }

    private void solveIsland(NodeKey seed, Set<NodeKey> globalVisited) {
        List<NodeKey> nodes = new ArrayList<>();
        Map<NodeKey, Integer> indexOf = new HashMap<>();
        ArrayDeque<NodeKey> queue = new ArrayDeque<>();
        queue.add(seed);
        indexOf.put(seed, 0);
        nodes.add(seed);
        globalVisited.add(seed);

        List<Cable> islandCables = new ArrayList<>();

        while (!queue.isEmpty() && nodes.size() < MAX_ISLAND_NODES) {
            NodeKey cur = queue.poll();
            BlockState st = cur.level.getBlockState(cur.pos);
            Binding bind = bindingOf(st);
            if (blockResistance(st) < 0 && (bind == null || (bind.role != Role.SWITCH && bind.role != Role.FUSE))) continue;

            if (blockResistance(st) >= 0) {
                for (Direction d : Direction.values()) {
                    BlockPos np = cur.pos.relative(d);
                    if (!cur.level.isLoaded(np)) continue;
                    BlockState ns = cur.level.getBlockState(np);
                    if (blockResistance(ns) < 0) continue;
                    NodeKey nk = new NodeKey(cur.level, np.immutable());
                    if (!indexOf.containsKey(nk) && nodes.size() < MAX_ISLAND_NODES) {
                        indexOf.put(nk, nodes.size());
                        nodes.add(nk);
                        globalVisited.add(nk);
                        queue.add(nk);
                    }
                }
            }
            for (Cable c : CABLES) {
                NodeKey other = null;
                if (c.levelA == cur.level && c.posA.equals(cur.pos)) other = new NodeKey(c.levelB, c.posB);
                else if (c.levelB == cur.level && c.posB.equals(cur.pos)) other = new NodeKey(c.levelA, c.posA);
                if (other == null) continue;
                if (!islandCables.contains(c)) islandCables.add(c);
                if (!indexOf.containsKey(other) && nodes.size() < MAX_ISLAND_NODES) {
                    indexOf.put(other, nodes.size());
                    nodes.add(other);
                    globalVisited.add(other);
                    queue.add(other);
                }
            }
        }

        int blockNodes = nodes.size();
        int gnd = blockNodes;
        Binding[] bindings = new Binding[blockNodes];
        List<Integer> transformerIdx = new ArrayList<>();
        for (int i = 0; i < blockNodes; i++) {
            NodeKey nk = nodes.get(i);
            bindings[i] = bindingOf(nk.level.getBlockState(nk.pos));
            if (bindings[i] != null && bindings[i].role == Role.TRANSFORMER) {
                transformerIdx.add(i);
            }
        }

        SOLVER.reset(blockNodes + 1 + transformerIdx.size());
        SOLVER.ground(gnd);

        Map<Integer, CircuitSolver.Branch> selfBranch = new HashMap<>();
        Map<Integer, List<CircuitSolver.Branch>> wireBranches = new HashMap<>();

        for (int i = 0; i < blockNodes; i++) {
            NodeKey nk = nodes.get(i);
            BlockState st = nk.level.getBlockState(nk.pos);
            double r1 = blockResistance(st);
            if (r1 < 0) continue;

            boolean isTrans = bindings[i] != null && bindings[i].role == Role.TRANSFORMER;
            int secNode = isTrans ? (blockNodes + 1 + transformerIdx.indexOf(i)) : -1;

            for (Direction d : new Direction[]{Direction.EAST, Direction.UP, Direction.SOUTH}) {
                BlockPos np = nk.pos.relative(d);
                Integer j = indexOf.get(new NodeKey(nk.level, np));
                if (j == null) continue;
                double r2 = blockResistance(nk.level.getBlockState(np));
                if (r2 < 0) continue;
                int from = isTrans && (d == Direction.EAST || d == Direction.SOUTH) ? secNode : i;
                double rEdge = 0.5 * (r1 + r2);
                CircuitSolver.Branch br = SOLVER.addBranch(from, j, rEdge, 0.0);
                wireBranches.computeIfAbsent(i, k -> new ArrayList<>()).add(br);
                wireBranches.computeIfAbsent(j, k -> new ArrayList<>()).add(br);
            }
        }

        Map<Cable, CircuitSolver.Branch> cableBranchMap = new HashMap<>();
        for (Cable c : islandCables) {
            Integer ia = indexOf.get(new NodeKey(c.levelA, c.posA));
            Integer ib = indexOf.get(new NodeKey(c.levelB, c.posB));
            if (ia == null || ib == null) continue;
            CircuitSolver.Branch br = SOLVER.addBranch(ia, ib, c.resistance(), 0.0);
            cableBranchMap.put(c, br);
            wireBranches.computeIfAbsent(ia, k -> new ArrayList<>()).add(br);
            wireBranches.computeIfAbsent(ib, k -> new ArrayList<>()).add(br);
        }

        for (int i = 0; i < blockNodes; i++) {
            Binding bind = bindings[i];
            if (bind == null) continue;
            NodeKey nk = nodes.get(i);
            BlockState stNow = nk.level.getBlockState(nk.pos);
            switch (bind.role) {
                case GROUND -> SOLVER.ground(i);
                case BATTERY -> {
                    double energy = BATTERY_ENERGY.getOrDefault(nk, 36000.0);
                    double emf = energy > 1.0 && bind.stateValue != null ? bind.stateValue.applyAsDouble(stNow) : 0.0;
                    if (emf > 0) selfBranch.put(i, SOLVER.addBranch(gnd, i, 0.20, emf));
                }
                case CAPACITOR -> {
                    double prevV = CAP_VOLTAGE.getOrDefault(nk, 0.0);
                    selfBranch.put(i, SOLVER.addCapacitor(i, gnd, bind.param > 0 ? bind.param : 0.5, DT, prevV));
                }
                case LAMP, HEATER, COIL, FAN -> selfBranch.put(i, SOLVER.addBranch(i, gnd, bind.param > 0 ? bind.param : 8.0, 0.0));
                case TRANSFORMER -> {
                    int secNode = blockNodes + 1 + transformerIdx.indexOf(i);
                    double ratio = bind.stateValue != null ? bind.stateValue.applyAsDouble(stNow) : 1.0;
                    SOLVER.addTransformer(i, gnd, secNode, gnd, ratio);
                }
                default -> {}
            }
        }

        SOLVER.solve();

        for (var e : cableBranchMap.entrySet()) {
            e.getKey().current = e.getValue().current;
            e.getKey().power = e.getValue().power;
        }

        List<NodeKey> hvNodes = null;
        for (int i = 0; i < blockNodes; i++) {
            NodeKey nk = nodes.get(i);
            BlockState st = nk.level.getBlockState(nk.pos);
            Binding bind = bindings[i];
            double v = SOLVER.voltage(i);
            double cur = 0.0, pwr = 0.0;
            CircuitSolver.Branch sb = selfBranch.get(i);
            if (sb != null) {
                cur = sb.current;
                pwr = sb.power;
            } else {
                List<CircuitSolver.Branch> list = wireBranches.get(i);
                if (list != null) {
                    for (CircuitSolver.Branch br : list) {
                        cur = Math.max(cur, Math.abs(br.current));
                        pwr += 0.5 * br.power;
                    }
                }
            }

            Reading r = READINGS.computeIfAbsent(nk, k -> new Reading());
            r.voltage = v;
            r.current = cur;
            r.power = pwr;
            r.resistance = Math.max(0, blockResistance(st));
            r.energy = 0.0;
            r.role = st.getBlock().getDescriptionId();

            if (pwr > 5.0 && PhysicsRule.HEAT.on()) {
                Heat.add(nk.level, nk.pos, Math.min(80.0, pwr * DT * 0.15));
            }

            if (bind != null) {
                switch (bind.role) {
                    case BATTERY -> {
                        double e = BATTERY_ENERGY.getOrDefault(nk, 36000.0);
                        double emf = bind.stateValue != null ? bind.stateValue.applyAsDouble(st) : 0.0;
                        e = Math.clamp(e - emf * cur * DT, 0.0, 72000.0);
                        BATTERY_ENERGY.put(nk, e);
                        r.energy = e;
                    }
                    case CAPACITOR -> {
                        CAP_VOLTAGE.put(nk, v);
                        double cap = bind.param > 0 ? bind.param : 0.5;
                        r.energy = 0.5 * cap * v * v;
                    }
                    case FUSE -> {
                        double limit = bind.param > 0 ? bind.param : 15.0;
                        if (ScriptBlock.stageOf(st) == 0 && Math.abs(cur) > limit) {
                            ScriptBlock.setStage(nk.level, nk.pos, 1);
                            Vec3 wp = BlockPiece.real(nk.level, nk.pos);
                            ServerLevel real = (ServerLevel) BlockPiece.realLevel(nk.level);
                            real.sendParticles(ParticleTypes.ELECTRIC_SPARK, wp.x, wp.y + 0.5, wp.z, 16, 0.3, 0.3, 0.3, 0.15);
                            real.playSound(null, wp.x, wp.y, wp.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.6F, 1.8F);
                        }
                    }
                    case LAMP -> {
                        int target = pwr > 60 ? 3 : pwr > 20 ? 2 : pwr > 3 ? 1 : 0;
                        if (ScriptBlock.stageOf(st) != target) ScriptBlock.setStage(nk.level, nk.pos, target);
                    }
                    case HEATER -> {
                        int target = pwr > 40 ? 2 : pwr > 8 ? 1 : 0;
                        if (ScriptBlock.stageOf(st) != target) ScriptBlock.setStage(nk.level, nk.pos, target);
                        if (pwr > 8 && PhysicsRule.HEAT.on()) {
                            Heat.add(nk.level, nk.pos, Math.min(600.0, pwr * DT * 4.0));
                        }
                    }
                    case COIL -> {
                        int target = Math.abs(cur) > 0.5 ? 1 : 0;
                        if (ScriptBlock.stageOf(st) != target) ScriptBlock.setStage(nk.level, nk.pos, target);
                        if (Math.abs(cur) > 0.25 && PhysicsRule.MAGNETS.on()) {
                            double strength = Math.clamp(cur * 2.5, -35.0, 35.0);
                            Magnets.hold(nk.level, nk.pos, new Vec3(0, strength, 0), 8.0, 6);
                        }
                    }
                    case FAN -> {
                        int target = pwr > 6 ? 1 : 0;
                        if (ScriptBlock.stageOf(st) != target) ScriptBlock.setStage(nk.level, nk.pos, target);
                        if (pwr > 6) applyFanThrust(nk.level, nk.pos, pwr);
                    }
                    default -> {}
                }
            }

            if (Math.abs(v) >= 48.0) {
                if (hvNodes == null) hvNodes = new ArrayList<>();
                hvNodes.add(nk);
                applyShock(nk.level, nk.pos, v);
            }
        }

        if (hvNodes != null && hvNodes.size() >= 2) {
            int maxChecks = Math.min(hvNodes.size(), 12);
            for (int a = 0; a < maxChecks; a++) {
                NodeKey na = hvNodes.get(a);
                double va = reading(na.level, na.pos).voltage;
                Vec3 pa = BlockPiece.real(na.level, na.pos);
                for (int b = a + 1; b < maxChecks; b++) {
                    NodeKey nb = hvNodes.get(b);
                    double vb = reading(nb.level, nb.pos).voltage;
                    if (Math.abs(va - vb) < 500.0) continue;
                    Vec3 pb = BlockPiece.real(nb.level, nb.pos);
                    if (pa.distanceToSqr(pb) > 2.2 * 2.2) continue;
                    ServerLevel real = (ServerLevel) BlockPiece.realLevel(na.level);
                    Vec3 mid = pa.add(pb).scale(0.5);
                    real.sendParticles(ParticleTypes.ELECTRIC_SPARK, mid.x, mid.y, mid.z, 8, 0.25, 0.25, 0.25, 0.1);
                    real.playSound(null, mid.x, mid.y, mid.z, SoundEvents.BEE_STING, SoundSource.BLOCKS, 0.35F, 2.0F);
                }
            }
        }
    }

    private static void applyFanThrust(ServerLevel level, BlockPos pos, double power) {
        double thrust = Math.min(240.0, Math.sqrt(power) * 18.0);
        BlockPiece piece = BlockPiece.of(level, pos);
        ServerLevel real = (ServerLevel) BlockPiece.realLevel(level);
        Vec3 worldPos = BlockPiece.real(level, pos);
        Vec3 pushDir = piece != null ? piece.direction(Direction.NORTH) : new Vec3(0, 0, -1);

        if (piece != null) {
            piece.body().pushAt(worldPos, pushDir.scale(thrust * DT));
        }
        Vec3 blow = pushDir.scale(-1);
        AABB box = new AABB(worldPos, worldPos).inflate(1.2).expandTowards(blow.scale(5.0));
        for (var e : real.getEntities((net.minecraft.world.entity.Entity) null, box, ent -> !ent.isSpectator())) {
            e.push(blow.x * 0.08, 0.02, blow.z * 0.08);
            e.hurtMarked = true;
        }
        real.sendParticles(ParticleTypes.CLOUD, worldPos.x + blow.x * 0.7, worldPos.y + 0.5, worldPos.z + blow.z * 0.7,
                1, blow.x * 0.25, 0.02, blow.z * 0.25, 0.05);
    }

    private static void applyShock(ServerLevel level, BlockPos pos, double voltage) {
        ServerLevel real = (ServerLevel) BlockPiece.realLevel(level);
        Vec3 wp = BlockPiece.real(level, pos);
        AABB box = new AABB(wp, wp).inflate(0.95);
        for (LivingEntity ent : real.getEntitiesOfClass(LivingEntity.class, box)) {
            if (ent.isSpectator() || ent.isInvulnerable()) continue;
            if (inFaradayCage(real, ent.blockPosition())) continue;
            double rBody = ent.isInWaterOrRain() ? 250.0 : 1200.0;
            double iBody = Math.abs(voltage) / rBody;
            if (iBody < 0.04) continue;
            float dmg = (float) Math.min(12.0, (iBody - 0.03) * 18.0);
            ent.hurt(real.damageSources().lightningBolt(), dmg);
            real.sendParticles(ParticleTypes.ELECTRIC_SPARK, ent.getX(), ent.getY() + 0.9, ent.getZ(), 10, 0.25, 0.4, 0.25, 0.12);
        }
    }

    private static boolean inFaradayCage(ServerLevel level, BlockPos center) {
        int metalSides = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            for (int r = 1; r <= 2; r++) {
                double res = blockResistance(level.getBlockState(center.relative(d, r)));
                if (res >= 0 && res <= 0.35) {
                    metalSides++;
                    break;
                }
            }
        }
        return metalSides >= 4;
    }

    private static void renderCable(Cable c) {
        ServerLevel real = (ServerLevel) BlockPiece.realLevel(c.levelA);
        Vec3 a = BlockPiece.real(c.levelA, c.posA);
        Vec3 b = BlockPiece.real(c.levelB, c.posB);
        if (real.getNearestPlayer(a.x, a.y, a.z, 36, false) == null) return;
        int segs = Math.clamp((int) Math.ceil(a.distanceTo(b) * 2.5), 4, 24);
        double sag = Math.min(1.2, a.distanceTo(b) * 0.08);
        var particle = Math.abs(c.current) > 2.0 ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.CRIT;
        for (int i = 1; i < segs; i++) {
            double t = (double) i / segs;
            double x = a.x + (b.x - a.x) * t;
            double y = a.y + (b.y - a.y) * t - 4.0 * sag * t * (1.0 - t);
            double z = a.z + (b.z - a.z) * t;
            real.sendParticles(particle, x, y, z, 1, 0, 0, 0, 0);
        }
    }
}
