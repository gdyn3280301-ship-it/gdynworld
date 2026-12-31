package core.fluid;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.ToDoubleFunction;

/**
 * 主模组内置管道流体 / 蒸汽 / 液压 / 水冷基础运行时骨架（与 {@code core.electric.ElectricGrid} 同级并列底座）。
 * <p>
 * 数学上与电路 MNA 完全同构：压力 P ↔ 电压 V、流量 Q ↔ 电流 I、管阻 ↔ 电阻、储罐 ↔ 电容、水泵 ↔ 电源、单向阀 ↔ 二极管。
 * 零依赖任何附属；无活跃管道节点时零每刻开销。
 */
@Script(defaultOn = true)
public final class FluidPipeNet extends RuleScript {
    /** 流体物性描述（支持液体、高压蒸汽、冷却液、工业气体）。 */
    public record FluidKind(String id, double density, double viscosity, double specificHeat,
                            double boilingPointC, boolean isGas) {}

    public static final FluidKind WATER = new FluidKind("water", 1000.0, 1.0, 4.18, 100.0, false);
    public static final FluidKind STEAM = new FluidKind("steam", 0.6, 0.02, 2.0, 100.0, true);
    public static final FluidKind OIL = new FluidKind("oil", 850.0, 12.0, 2.1, 280.0, false);
    public static final FluidKind COOLANT = new FluidKind("coolant", 1080.0, 1.4, 4.6, 145.0, false);
    public static final FluidKind HYDROGEN = new FluidKind("hydrogen", 0.09, 0.01, 14.3, -253.0, true);
    public static final FluidKind OXYGEN = new FluidKind("oxygen", 1.43, 0.02, 0.92, -183.0, true);

    /** 管网方块基础物理角色。 */
    public enum Role {
        PIPE, PUMP, TANK, VALVE, CHECK_VALVE, HEAT_EXCHANGER, TURBINE, VENT
    }

    /** 单格管网实时读数。 */
    public static final class Reading {
        public FluidKind fluid = WATER;
        public double pressureKpa = 101.3;
        public double flowLps = 0.0;
        public double temperatureC = 20.0;
        public double fillRatio = 0.0;
    }

    private record Binding(String id, Block block, Role role, double param, ToDoubleFunction<BlockState> stateValue) {}
    private record NodeKey(ServerLevel level, BlockPos pos) {}

    private static final Map<String, FluidKind> FLUIDS = new HashMap<>();
    private static final Map<String, Binding> REGISTRY = new HashMap<>();
    private static final Map<Block, Binding> BLOCK_BINDINGS = new IdentityHashMap<>();
    private static final Map<ServerLevel, Set<BlockPos>> ACTIVE = new WeakHashMap<>();
    private static final Map<NodeKey, Reading> READINGS = new HashMap<>();

    static {
        registerFluid(WATER);
        registerFluid(STEAM);
        registerFluid(OIL);
        registerFluid(COOLANT);
        registerFluid(HYDROGEN);
        registerFluid(OXYGEN);
    }

    public static void registerFluid(FluidKind kind) {
        if (kind != null) FLUIDS.put(kind.id(), kind);
    }

    public static FluidKind fluid(String id) {
        return FLUIDS.getOrDefault(id, WATER);
    }

    public static void bindBlock(String id, Block block, Role role, double param, ToDoubleFunction<BlockState> stateValue) {
        if (block == null || block == Blocks.AIR) return;
        Binding b = new Binding(id, block, role, param, stateValue);
        REGISTRY.put(id, b);
        BLOCK_BINDINGS.put(block, b);
    }

    public static void register(ServerLevel level, BlockPos pos) {
        ACTIVE.computeIfAbsent(level, l -> new HashSet<>()).add(pos.immutable());
    }

    public static void unregister(ServerLevel level, BlockPos pos) {
        BlockPos imm = pos.immutable();
        Set<BlockPos> s = ACTIVE.get(level);
        if (s != null) s.remove(imm);
        READINGS.remove(new NodeKey(level, imm));
    }

    public static Reading reading(ServerLevel level, BlockPos pos) {
        return READINGS.getOrDefault(new NodeKey(level, pos.immutable()), new Reading());
    }

    @Override
    public void onAttach(MinecraftServer server) {
        listen(net.neoforged.neoforge.event.level.LevelEvent.Unload.class, e -> {
            if (e.getLevel() instanceof ServerLevel sl) {
                ACTIVE.remove(sl);
                READINGS.keySet().removeIf(k -> k.level == sl);
            }
        });
    }

    @Override
    public void onDetach(MinecraftServer server) {
        ACTIVE.clear();
        READINGS.clear();
    }

    /** 管网步进占位钩子（无管道方块入网时零开销；后续可直接复用 CircuitSolver 求解压力-流量网络）。 */
    @Update(interval = 4)
    public void step(MinecraftServer server) {
        if (ACTIVE.isEmpty()) return;
    }
}
