package core.electric;

import com.gaodynasty.gdynworld.api.script.Async;
import com.gaodynasty.gdynworld.api.script.SparseSolver;
import com.gaodynasty.gdynworld.api.script.BlockPorts;
import com.gaodynasty.gdynworld.api.script.WorldCache;
import net.minecraft.core.SectionPos;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.physics.Magnets;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.api.script.client.ClientEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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

    /** 方块在电路中的基础物理角色。 */
    public enum Role {
        WIRE, BATTERY, CAPACITOR, INDUCTOR, SWITCH, FUSE, TRANSFORMER, LAMP, HEATER, COIL, FAN, GROUND, METER, RESISTOR, BUZZER, DIODE, RELAY
    }

    /** 导线材质常量：0=铜(35A), 1=铁(12A), 2=金(60A)。 */
    public static final int MAT_COPPER = 0, MAT_IRON = 1, MAT_GOLD = 2;

    /** 是否为双端器件（拥有独立正极+ / 负极-两个电学节点，必须形成完整闭合回路才能通电）。 */
    private static boolean isTwoPole(Role role) {
        return role != null && role != Role.WIRE && role != Role.GROUND;
    }

    private record Binding(String id, ScriptBlock block, Predicate<BlockState> matcher, Role role, double param,
                           ToDoubleFunction<BlockState> stateValue) {}

    /** 软体导线连接（两端可位于不同世界/船体；pole: +1 红正极 / -1 蓝负极 / 0 中心；支持材质与过载熔断）。 */
    public static final class Cable {
        public final ServerLevel levelA, levelB;
        public final BlockPos posA, posB;
        public final int poleA, poleB;
        public final int material;
        public final double maxCurrent;
        public double resistivity;
        private boolean conducting;
        public double current;
        public double power;
        public double heat;
        public boolean insulated;

        public Cable(ServerLevel levelA, BlockPos posA, int poleA, ServerLevel levelB, BlockPos posB, int poleB,
                     double resistivity, int material, double maxCurrent) {
            this.levelA = levelA;
            this.posA = posA.immutable();
            this.poleA = poleA;
            this.levelB = levelB;
            this.posB = posB.immutable();
            this.poleB = poleB;
            this.material = material;
            this.maxCurrent = Math.max(1.0, maxCurrent);
            this.resistivity = Math.max(0.01, resistivity);
        }

        public Cable(ServerLevel levelA, BlockPos posA, int poleA, ServerLevel levelB, BlockPos posB, int poleB, double resistivity) {
            this(levelA, posA, poleA, levelB, posB, poleB, resistivity, MAT_COPPER, 35.0);
        }

        public Cable(ServerLevel levelA, BlockPos posA, ServerLevel levelB, BlockPos posB, double resistivity) {
            this(levelA, posA, 0, levelB, posB, 0, resistivity, MAT_COPPER, 35.0);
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
    private record PoleKey(ServerLevel level, BlockPos pos, int pole) {}

    private static final Map<String, Binding> REGISTRY = new HashMap<>();
    private static final Map<Block, Binding> BLOCK_BINDINGS = new java.util.IdentityHashMap<>();
    private static final Map<ServerLevel, Set<BlockPos>> ACTIVE = new WeakHashMap<>();
    private static final Map<NodeKey, Reading> READINGS = new HashMap<>();
    private static final Map<NodeKey, Double> CAP_VOLTAGE = new HashMap<>();
    private static final Map<NodeKey, Double> CAP_CURRENT = new HashMap<>();
    private static final Map<NodeKey, Double> IND_CURRENT = new HashMap<>();
    private static final Map<NodeKey, Double> IND_VOLTAGE = new HashMap<>();
    private static final Map<NodeKey, Double> BATTERY_ENERGY = new HashMap<>();
    private static final Map<NodeKey, Double> DYNAMIC_EMF = new HashMap<>();
    private static final Map<NodeKey, Double> DYNAMIC_OHMS = new HashMap<>();
    private static final Set<NodeKey> FAULTED = new HashSet<>();
    private static final Set<PoleKey> INSULATED_POLES = new HashSet<>();
    private static final Set<Cable> CABLES = new java.util.LinkedHashSet<>();

    /** 附属或外部脚本登记自己的脚本方块角色（支持热重载覆盖）。 */
    public static void bind(ScriptBlock block, Role role, double param, IntToDoubleFunction stageValue) {
        ToDoubleFunction<BlockState> fn = stageValue == null ? null : st -> stageValue.applyAsDouble(ScriptBlock.stageOf(st));
        resetTopology();
        Binding previous = REGISTRY.put(block.id(), new Binding(block.id(), block, block::is, role, param, fn));
        if (previous != null && previous.block == null) BLOCK_BINDINGS.values().removeIf(value -> value == previous);
    }

    /** 附属或外部脚本登记正牌 NeoForge 真方块角色（零动态槽，支持热重载覆盖）。 */
    public static void bindBlock(String id, Block block, Role role, double param, ToDoubleFunction<BlockState> stateValue) {
        if (block == null || block == Blocks.AIR) return;
        Binding b = new Binding(id, null, st -> st.getBlock() == block, role, param, stateValue);
        resetTopology();
        Binding previous = REGISTRY.put(id, b);
        if (previous != null && previous.block == null) BLOCK_BINDINGS.values().removeIf(value -> value == previous);
        BLOCK_BINDINGS.put(block, b);
    }

    private static Binding bindingOf(BlockState state) {
        Binding fast = BLOCK_BINDINGS.get(state.getBlock());
        if (fast != null) return fast;
        if (REGISTRY.isEmpty()) return null;
        for (Binding b : REGISTRY.values()) {
            if (b.block != null && b.matcher.test(state)) return b;
        }
        return null;
    }

    public static void register(ServerLevel level, BlockPos pos) {
        if (ACTIVE.computeIfAbsent(level, k -> new HashSet<>()).add(pos.immutable())) dirty = true;
    }

    public static void unregister(ServerLevel level, BlockPos pos) {
        Set<BlockPos> set = ACTIVE.get(level);
        if (set != null && set.remove(pos)) invalidate(new NodeKey(level, pos));
        forgetNode(level,pos);
    }

    private static void forgetNode(ServerLevel level,BlockPos pos) {
        NodeKey key = new NodeKey(level,pos.immutable());
        READINGS.remove(key);
        CAP_VOLTAGE.remove(key);
        CAP_CURRENT.remove(key);
        IND_CURRENT.remove(key);
        IND_VOLTAGE.remove(key);
        BATTERY_ENERGY.remove(key);
        DYNAMIC_EMF.remove(key);
        DYNAMIC_OHMS.remove(key);
        FAULTED.remove(key);
        INSULATED_POLES.removeIf(pk -> pk.level == level && pk.pos.equals(key.pos));
    }

    public static double inductorCurrent(ServerLevel level, BlockPos pos) {
        return IND_CURRENT.getOrDefault(new NodeKey(level, pos.immutable()), 0.0);
    }

    /** 设置动态发电电压（供温差发电器、太阳能板等新能源脚本实时更新电动势）。 */
    public static void setDynamicEmf(ServerLevel level, BlockPos pos, double volts) {
        DYNAMIC_EMF.put(new NodeKey(level, pos.immutable()), Math.max(0.0, volts));
    }

    /** 设置动态阻值（供热敏电阻、光敏电阻等传感器实时更新电阻 Ω）。 */
    public static void setDynamicOhms(ServerLevel level, BlockPos pos, double ohms) {
        DYNAMIC_OHMS.put(new NodeKey(level, pos.immutable()), Math.max(0.05, ohms));
    }

    public static double dynamicOhms(ServerLevel level, BlockPos pos, double fallback) {
        return DYNAMIC_OHMS.getOrDefault(new NodeKey(level, pos.immutable()), fallback);
    }

    public static boolean isPoleInsulated(ServerLevel level, BlockPos pos, int pole) {
        return INSULATED_POLES.contains(new PoleKey(level, pos.immutable(), pole));
    }

    public static boolean isBlockInsulated(ServerLevel level, BlockPos pos) {
        BlockPos imm = pos.immutable();
        for (PoleKey pk : INSULATED_POLES) {
            if (pk.level == level && pk.pos.equals(imm)) return true;
        }
        return false;
    }

    /** 给指定端点及其相连导线套上/取下绝缘套，返回受影响的导线数（正=套上，负=取下）。 */
    public static int toggleInsulation(ServerLevel level, BlockPos pos, int pole) {
        PoleKey pk = new PoleKey(level, pos.immutable(), pole);
        boolean enable = !INSULATED_POLES.contains(pk);
        if (enable) INSULATED_POLES.add(pk);
        else INSULATED_POLES.remove(pk);
        int affected = 0;
        Set<Cable> incident = adjacency.get(new NodeKey(level, pos.immutable()));
        if (incident != null) {
            for (Cable c : incident) {
                int end = c.levelA == level && c.posA.equals(pos) ? c.poleA : c.poleB;
                if (pole != 0 && end != 0 && end != pole) continue;
                c.insulated = enable || isPoleInsulated(c.levelA, c.posA, c.poleA) || isPoleInsulated(c.levelB, c.posB, c.poleB);
                affected++;
            }
        }
        return enable ? (affected + 1) : -(affected + 1);
    }

    /** 标记或解除器件烧毁/故障断路状态（断路后不再形成内部通路，保留接线等待检修）。 */
    public static void setFaulted(ServerLevel level, BlockPos pos, boolean faulted) {
        NodeKey key = new NodeKey(level, pos.immutable());
        if (faulted) FAULTED.add(key);
        else FAULTED.remove(key);
    }

    public static boolean isFaulted(ServerLevel level, BlockPos pos) {
        return FAULTED.contains(new NodeKey(level, pos.immutable()));
    }

    public static Cable connect(ServerLevel la, BlockPos a, ServerLevel lb, BlockPos b, double resistivity) {
        return connect(la, a, 0, lb, b, 0, resistivity);
    }

    public static Cable connect(ServerLevel la, BlockPos a, int poleA, ServerLevel lb, BlockPos b, int poleB, double resistivity) {
        return connect(la, a, poleA, lb, b, poleB, resistivity, MAT_COPPER, 35.0);
    }

    public static Cable connect(ServerLevel la, BlockPos a, int poleA, ServerLevel lb, BlockPos b, int poleB,
                                double resistivity, int material, double maxCurrent) {
        if (la == lb && a.equals(b)) return null;
        NodeKey ka = new NodeKey(la, a.immutable()), kb = new NodeKey(lb, b.immutable());
        Link key = new Link(ka, poleA, kb, poleB);
        if (links.contains(key) || links.contains(new Link(kb, poleB, ka, poleA))) return null;
        Cable cable = new Cable(la, a, poleA, lb, b, poleB, resistivity, material, maxCurrent);
        links.add(key);
        CABLES.add(cable);
        adjacency.computeIfAbsent(ka, k -> new java.util.LinkedHashSet<>()).add(cable);
        adjacency.computeIfAbsent(kb, k -> new java.util.LinkedHashSet<>()).add(cable);
        invalidate(ka);
        invalidate(kb);
        register(la, a);
        register(lb, b);
        return cable;
    }

    public static int disconnectAll(ServerLevel level, BlockPos pos) {
        return disconnectPole(level, pos, 0);
    }

    /** 拆除连接在指定端子（+1 红正极 / -1 蓝负极 / 0 任意）上的导线。 */
    public static int disconnectPole(ServerLevel level, BlockPos pos, int pole) {
        NodeKey key = new NodeKey(level, pos);
        Set<Cable> incident = adjacency.get(key);
        if (incident == null) return 0;
        int removed = 0;
        for (Cable c : List.copyOf(incident)) {
            int end = c.levelA == level && c.posA.equals(pos) ? c.poleA : c.poleB;
            if (pole != 0 && end != 0 && end != pole) continue;
            CABLES.remove(c);
            unlink(c);
            removed++;
        }
        return removed;
    }

    /** 根据点击位置和 BlockPorts 识别端子（+1=一次红+, -1=一次蓝-, +2=二次橙+, -2=二次青-）。 */
    public static int detectPole(BlockState st, BlockPos pos, Vec3 hit) {
        var ports = BlockPorts.of(st);
        if (!ports.isEmpty()) {
            Vec3 local = hit.subtract(pos.getX(), pos.getY(), pos.getZ());
            String nearest = null;
            double best = Double.POSITIVE_INFINITY;
            for (var e : ports.entrySet()) {
                double d = e.getValue().anchor().distanceToSqr(local);
                if (d < best) { best = d; nearest = e.getKey(); }
            }
            if ("g".equals(nearest)) return 3;
            if ("s+".equals(nearest)) return 2;
            if ("s-".equals(nearest)) return -2;
            if ("-".equals(nearest)) return -1;
            if ("+".equals(nearest)) return 1;
        }
        double dx = hit.x - (pos.getX() + 0.5);
        double dz = hit.z - (pos.getZ() + 0.5);
        Direction facing = Direction.NORTH;
        if (st.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)) {
            facing = st.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING);
        } else if (st.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING)) {
            Direction f = st.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING);
            if (f.getAxis().isHorizontal()) facing = f;
        }
        double localX = switch (facing) {
            case NORTH -> dx;
            case SOUTH -> -dx;
            case EAST -> dz;
            case WEST -> -dz;
            default -> dx;
        };
        return localX <= 0.0 ? 1 : -1;
    }

    private static String poleLabel(int pole) {
        return switch (pole) {
            case 1 -> "§c红柱(+)§r";
            case -1 -> "§9蓝柱(-)§r";
            case 2 -> "§6次级橙(+)§r";
            case -2 -> "§b次级青(-)§r";
            case 3 -> "§a控制极(G)§r";
            default -> "节点";
        };
    }

    private static String poleShort(int pole) {
        return switch (pole) {
            case 1 -> "§c(+)§r";
            case -1 -> "§9(-)§r";
            case 2 -> "§6(次+)§r";
            case -2 -> "§b(次-)§r";
            case 3 -> "§a(G)§r";
            default -> "节点";
        };
    }

    public static Reading reading(ServerLevel level, BlockPos pos) {
        Reading r = readingOrNull(level,pos);
        return r != null ? r : new Reading();
    }

    /** Last solved sample. Absence is distinct from an unpowered node. */
    public static Reading readingOrNull(ServerLevel level, BlockPos pos) {
        return READINGS.get(new NodeKey(level,pos.immutable()));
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
                case METER -> bind.param > 0 ? bind.param : 0.005;
                case BATTERY -> 0.15;
                case CAPACITOR, INDUCTOR -> 0.10;
                case SWITCH -> (bind.stateValue != null ? bind.stateValue.applyAsDouble(state) > 0.5 : ScriptBlock.stageOf(state) == 1) ? 0.02 : -1.0;
                case FUSE -> (bind.stateValue != null ? bind.stateValue.applyAsDouble(state) > 0.5 : ScriptBlock.stageOf(state) == 0) ? 0.20 : -1.0;
                case TRANSFORMER -> 0.08;
                case LAMP, HEATER, COIL, FAN, RESISTOR, BUZZER, DIODE, RELAY -> 0.05;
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

    // Missing terminals sever a wire. Unloaded or open terminals only suspend conduction.
    private static int terminalState(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) return 0;
        BlockState state=level.getBlockState(pos);
        if (blockResistance(state)>=0) return 1;
        return bindingOf(state)==null ? -1 : 0;
    }

    private record SpoolPending(ServerLevel level, BlockPos pos, int pole, int material) {}
    private static final Map<java.util.UUID, SpoolPending> SPOOL_PENDING = new java.util.concurrent.ConcurrentHashMap<>();

    @Override public void onDetach(MinecraftServer server) {
        resetTopology();
    }

    @Override public void onAttach(MinecraftServer server) {
        resetTopology();
        listen(net.neoforged.neoforge.event.level.LevelEvent.Unload.class, event -> {
            if (!(event.getLevel() instanceof ServerLevel level) || level.getServer()!=server) return;
            CABLES.removeIf(c -> {
                if (c.levelA != level && c.levelB != level) return false;
                unlink(c);
                return true;
            });
            resetTopology();
            SPOOL_PENDING.values().removeIf(v -> v.level == level);
            FAULTED.removeIf(n -> n.level == level);
            ACTIVE.remove(level);
            READINGS.keySet().removeIf(n -> n.level==level);
            CAP_VOLTAGE.keySet().removeIf(n -> n.level==level);
            CAP_CURRENT.keySet().removeIf(n -> n.level==level);
            IND_CURRENT.keySet().removeIf(n -> n.level==level);
            IND_VOLTAGE.keySet().removeIf(n -> n.level==level);
            INSULATED_POLES.removeIf(pk -> pk.level==level);
            DYNAMIC_EMF.keySet().removeIf(n -> n.level==level);
            DYNAMIC_OHMS.keySet().removeIf(n -> n.level==level);
            BATTERY_ENERGY.keySet().removeIf(n -> n.level==level);
        });
        // 统一拦截：1) 手持任意导线卷轴点电器优先拉线（绝不误触方块切档/拉闸）；2) 空手点端子直接取下导线
        listen(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock.class, event -> {
            if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND) return;
            if (!(event.getLevel() instanceof ServerLevel sl) || !(event.getEntity() instanceof ServerPlayer sp)) return;
            BlockPos pos = event.getPos().immutable();
            BlockState st = sl.getBlockState(pos);
            Binding bind = bindingOf(st);
            if (bind == null && blockResistance(st) < 0) return;

            var held = sp.getMainHandItem();
            String heldPath = held.isEmpty() ? "" : net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(held.getItem()).getPath();
            Vec3 hit = event.getHitVec().getLocation();

            // 1. 任意导线卷轴（铜/铁/金）：直接接管拉线，拦截方块自身的切档/拉闸交互
            if (heldPath.equals("copper_wire_spool") || heldPath.equals("iron_wire_spool") || heldPath.equals("gold_wire_spool")) {
                handleSpoolInteract(sl, sp, pos, st, bind, hit, heldPath);
                event.setCanceled(true);
                event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
                return;
            }

            // 1.5 电力绝缘套：右键任意端点，给该端点及相连导线套上/取下防触电绝缘套
            if (heldPath.equals("insulation_sleeve")) {
                int pole = (bind != null && isTwoPole(bind.role)) ? detectPole(st, pos, hit) : 0;
                int res = toggleInsulation(sl, pos, pole);
                boolean added = res > 0;
                int wires = Math.abs(res) - 1;
                sl.playSound(null, pos, SoundEvents.WOOL_PLACE, SoundSource.PLAYERS, 0.75F, added ? 1.25F : 0.85F);
                sp.displayClientMessage(net.minecraft.network.chat.Component.literal(added
                        ? String.format("§a[电力绝缘套] §f已为 %s 及 %d 根相连导线套上绝缘套（防高压触电）", poleLabel(pole), wires)
                        : String.format("§e[电力绝缘套] §f已取下 %s 绝缘套", poleLabel(pole))), true);
                event.setCanceled(true);
                event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
                return;
            }

            // 2. 空手右键取下导线（带切档/拉闸功能的设备：点顶面接线柱或潜行右键取线，点侧面照常切档/拉闸）
            if (!held.isEmpty()) return;
            String path = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock()).getPath();
            boolean hasOwnRightClick = path.contains("battery_box") || path.contains("creative_power")
                    || path.contains("knife_switch") || path.contains("transformer")
                    || path.contains("electric_meter") || path.contains("resistor_box")
                    || path.contains("capacitor_box") || path.contains("inductor_coil")
                    || path.contains("induction_cooker") || path.contains("electric_furnace")
                    || path.contains("electric_relay") || path.contains("electric_potentiometer")
                    || path.contains("circuit_breaker") || path.contains("photocell_sensor");
            boolean hitTop = hit.y >= pos.getY() + 0.80;
            if (hasOwnRightClick && !hitTop && !sp.isShiftKeyDown()) return;

            int pole = (bind != null && isTwoPole(bind.role)) ? detectPole(st, pos, hit) : 0;
            int cut = sp.isShiftKeyDown() ? disconnectAll(sl, pos) : disconnectPole(sl, pos, pole);
            if (cut <= 0 && !hasOwnRightClick) cut = disconnectAll(sl, pos);
            if (cut > 0) {
                sl.playSound(null, pos, SoundEvents.SHEEP_SHEAR, SoundSource.PLAYERS, 0.65F, 1.35F);
                sp.displayClientMessage(net.minecraft.network.chat.Component.literal("⚡ 已取下 " + cut + " 根导线"), true);
                event.setCanceled(true);
                event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
            }
        });
    }

    private static void handleSpoolInteract(ServerLevel sl, ServerPlayer sp, BlockPos pos, BlockState st,
                                            Binding bind, Vec3 hit, String spoolPath) {
        if (sp.isShiftKeyDown()) {
            SPOOL_PENDING.remove(sp.getUUID());
            syncPending(sp, null, null, 0, 0);
            int cut = disconnectAll(sl, pos);
            sl.playSound(null, pos, SoundEvents.SHEEP_SHEAR, SoundSource.PLAYERS, 0.7F, 1.2F);
            sp.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.lordera_creation.spool.disconnected", cut), true);
            return;
        }
        int mat = spoolPath.equals("iron_wire_spool") ? MAT_IRON : (spoolPath.equals("gold_wire_spool") ? MAT_GOLD : MAT_COPPER);
        double res = mat == MAT_IRON ? 0.18 : (mat == MAT_GOLD ? 0.05 : 0.04);
        double maxA = mat == MAT_IRON ? 12.0 : (mat == MAT_GOLD ? 60.0 : 35.0);
        String matName = mat == MAT_IRON ? "铁线" : (mat == MAT_GOLD ? "金线" : "铜线");

        register(sl, pos);
        int pole = (bind != null && isTwoPole(bind.role)) ? detectPole(st, pos, hit) : 0;
        String poleText = poleLabel(pole);
        String roleHint = polarityHint(bind, pole);

        SpoolPending first = SPOOL_PENDING.get(sp.getUUID());
        if (first == null || (first.level == sl && first.pos.equals(pos)) || first.material != mat) {
            SPOOL_PENDING.put(sp.getUUID(), new SpoolPending(sl, pos, pole, mat));
            syncPending(sp, sl, pos, pole, mat);
            Vec3 real = BlockPiece.real(sl, pos);
            ((ServerLevel) BlockPiece.realLevel(sl)).playSound(null, real.x, real.y, real.z,
                    SoundEvents.LEVER_CLICK, SoundSource.PLAYERS, 0.6F, pole > 0 ? 1.4F : 1.1F);
            sp.displayClientMessage(net.minecraft.network.chat.Component.literal(
                    "⚡ [" + matName + "] 起点 " + poleText + roleHint), true);
            return;
        }

        SPOOL_PENDING.remove(sp.getUUID());
        syncPending(sp, null, null, 0, 0);
        if (BlockPiece.realLevel(first.level) != BlockPiece.realLevel(sl)) {
            sp.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.lordera_creation.spool.too_far"), true);
            return;
        }
        Vec3 worldA = BlockPiece.real(first.level, first.pos);
        Vec3 worldB = BlockPiece.real(sl, pos);
        if (worldA.distanceTo(worldB) > 32.0) {
            sp.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.lordera_creation.spool.too_far"), true);
            return;
        }
        Cable cable = connect(first.level, first.pos, first.pole, sl, pos, pole, res, mat, maxA);
        if (cable != null) {
            if (isPoleInsulated(first.level, first.pos, first.pole) || isPoleInsulated(sl, pos, pole)) {
                cable.insulated = true;
            }
            ServerLevel realLevel = (ServerLevel) BlockPiece.realLevel(sl);
            realLevel.playSound(null, worldB.x, worldB.y, worldB.z, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.6F, 1.4F);
            String pA = poleShort(first.pole);
            String pB = poleShort(pole);
            String flowTip = connectionTip(bindingOf(first.level.getBlockState(first.pos)), first.pole, bind, pole);
            sp.displayClientMessage(net.minecraft.network.chat.Component.literal(
                    String.format("⚡ [%s] %s → %s (%.1fm, 上限%dA)%s", matName, pA, pB, cable.length(), (int) maxA, flowTip)), true);
        } else {
            sp.displayClientMessage(net.minecraft.network.chat.Component.literal("⚡ 该对端子已存在导线连接"), true);
        }
    }

    private static String polarityHint(Binding bind, int pole) {
        if (bind == null) return " · 导电节点";
        return switch (bind.role) {
            case BATTERY -> pole > 0 ? " · 电流流出端(+)" : " · 电流回流端(-)";
            case METER -> pole > 0 ? " · 电流从此端流入为正(+)" : " · 电流从此端流出为正(-)";
            case TRANSFORMER -> Math.abs(pole) == 2 ? " · 次级绕组输出端" : " · 一次绕组输入端";
            case CAPACITOR -> " · 储能电容(接电感可LC震荡)";
            case INDUCTOR -> " · 电感线圈(接电容可LC震荡)";
            case DIODE -> pole > 0 ? " · 阳极(+ 电流从此进)" : " · 阴极(- 反向截止)";
            case RELAY -> pole == 3 ? " · 控制极G (≥5V触发开关)" : " · 受控主通路端子";
            case COIL -> pole > 0 ? " · 正极进则正转" : " · 负极出则正转(反接倒转)";
            case BUZZER -> pole > 0 ? " · 需接高电位(+)才鸣响" : " · 需接低电位(-)";
            case RESISTOR, HEATER, LAMP, SWITCH, FUSE -> " · 无极性(正反均可)";
            default -> "";
        };
    }

    private static String connectionTip(Binding a, int poleA, Binding b, int poleB) {
        if (a != null && a.role == Role.BATTERY && b != null) {
            if (b.role == Role.BUZZER && ((poleA > 0 && poleB < 0) || (poleA < 0 && poleB > 0))) {
                return " §e⚠ 反接蜂鸣器将静音";
            }
            if (b.role == Role.METER) {
                return (poleA > 0 && poleB > 0) || (poleA < 0 && poleB < 0) ? " §a(顺向读数为正)" : " §e(反接读数为负)";
            }
            if (b.role == Role.COIL) {
                return (poleA > 0 && poleB > 0) || (poleA < 0 && poleB < 0) ? " §a(正向驱动)" : " §e(反接将倒转)";
            }
        }
        return "";
    }

    @Update(interval = 4)
    public void step(MinecraftServer server) {
        if (islands.isEmpty() && ACTIVE.isEmpty() && CABLES.isEmpty()) return;
        refreshTopology();
        for (Cable c : CABLES) c.current = c.power = 0;
        solveIslands(islands);

        Iterator<Cable> cit = CABLES.iterator();
        while (cit.hasNext()) {
            Cable c = cit.next();
            double cur = Math.abs(c.current);
            double ratio = cur / c.maxCurrent;
            if (ratio > 0.75) {
                c.heat += Math.min(2.0, (ratio * ratio - 0.5) * 0.28);
            } else {
                c.heat = Math.max(0.0, c.heat - 0.10);
            }
            if (c.heat > 0.25 && BlockPiece.realLevel(c.levelA) instanceof ServerLevel real) {
                Vec3 wa = terminalAnchor(c.levelA, c.posA, c.poleA);
                Vec3 wb = terminalAnchor(c.levelB, c.posB, c.poleB);
                Vec3 mid = wa.add(wb).scale(0.5);
                if (c.heat >= 1.0) {
                    cit.remove();
                    unlink(c);
                    for (int k = 1; k <= 5; k++) {
                        double t = k / 6.0;
                        Vec3 pt = wa.lerp(wb, t);
                        real.sendParticles(ParticleTypes.ELECTRIC_SPARK, pt.x, pt.y, pt.z, 6, 0.15, 0.15, 0.15, 0.12);
                        real.sendParticles(ParticleTypes.LAVA, pt.x, pt.y, pt.z, 2, 0.1, 0.1, 0.1, 0.05);
                    }
                    real.playSound(null, mid.x, mid.y, mid.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.9F, 1.6F);
                    real.playSound(null, mid.x, mid.y, mid.z, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.7F, 0.8F);
                    String matName = c.material == MAT_IRON ? "铁线" : (c.material == MAT_GOLD ? "金线" : "铜线");
                    for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                        if (p.serverLevel() == real && p.position().distanceToSqr(mid) <= 32 * 32) {
                            p.displayClientMessage(net.minecraft.network.chat.Component.literal(
                                    String.format("§c⚠ %s过载熔断！(%.1fA > %.0fA，请串联电阻或保险丝)", matName, cur, c.maxCurrent)), true);
                        }
                    }
                    continue;
                }
                real.sendParticles(ParticleTypes.SMOKE, mid.x, mid.y, mid.z, 2, 0.25, 0.1, 0.25, 0.02);
                if (c.heat > 0.35) {
                    applyBurntSmell(real, mid, c.heat > 0.65 ? 1 : 0);
                }
                if (c.heat > 0.55) {
                    real.sendParticles(ParticleTypes.ELECTRIC_SPARK, mid.x, mid.y, mid.z, 3, 0.2, 0.1, 0.2, 0.06);
                    real.playSound(null, mid.x, mid.y, mid.z, SoundEvents.FIRE_AMBIENT, SoundSource.BLOCKS, 0.45F, 1.8F);
                }
            }
        }

        syncCablesToClients(server);
    }

    private static void applyBurntSmell(ServerLevel level, Vec3 origin, int amplifier) {
        var eff = com.gaodynasty.gdynworld.api.script.EffectScript.of(level, "lordera_creation:industry/BurntSmellEffect",
                amplifier > 0 ? 140 : 100, amplifier);
        if (eff == null) return;
        for (ServerPlayer p : level.players()) {
            if (p.position().distanceToSqr(origin) <= 8.0 * 8.0) {
                p.addEffect(new net.minecraft.world.effect.MobEffectInstance(eff));
            }
        }
    }


    // Main server thread. Only structural data survives a solve.
    private record Link(NodeKey a, int poleA, NodeKey b, int poleB) {}
    private record Edge(int i, int j, int a, int b, double resistance, Cable cable) {}
    private record Island(List<NodeKey> nodes, Binding[] bindings, int[] posIdx, int[] negIdx,
                          int[] secPosIdx, int[] secNegIdx, int nextNode, int refGround,
                          List<Edge> edges, Checks checks) {}
    private static final Set<Link> links = new HashSet<>();
    private static final Map<NodeKey, Set<Cable>> adjacency = new HashMap<>();
    private static Map<NodeKey, Island> owners = Map.of();
    private static List<Island> islands = List.of();
    private static Checks sleeping = new Checks();
    private static boolean dirty = true;
    private static long builds, refreshes, hits;

    public record TopologyStats(int islands, int nodes, long refreshes, long islandBuilds, long cacheHits) {}
    public static TopologyStats topologyStats() {
        return new TopologyStats(islands.size(), owners.size(), refreshes, builds, hits);
    }

    /** Large-island diagnostics, server thread only. Null for small or unsolved islands. */
    public static CircuitSolver.Stats solverStats(ServerLevel level, BlockPos pos) {
        Island island = owners.get(new NodeKey(level, pos));
        Job job = island == null ? null : island.checks.largeJob;
        return job == null || job.failure != null ? null : job.solver.stats();
    }

    private static void resetTopology() {
        islands = List.of();
        owners = Map.of();
        sleeping = new Checks();
        dirty = true;
    }

    private static void invalidate(NodeKey key) {
        dirty = true;
        Island island = owners.get(key);
        if (island != null) island.checks.changed = true;
    }

    private static void unlink(Cable c) {
        NodeKey a = new NodeKey(c.levelA, c.posA), b = new NodeKey(c.levelB, c.posB);
        links.remove(new Link(a, c.poleA, b, c.poleB));
        detachEdge(a, c);
        detachEdge(b, c);
    }

    private static void detachEdge(NodeKey key, Cable c) {
        Set<Cable> edges = adjacency.get(key);
        if (edges != null && edges.remove(c) && edges.isEmpty()) adjacency.remove(key);
        invalidate(key);
    }

    // Include the six-face frontier: placing a bridge must wake BOTH formerly separate islands.
    private record Section(ServerLevel level, SectionPos pos) {}
    private record Probe(BlockPos pos, Binding binding, double resistance) {
        boolean differs(ServerLevel level) {
            if (!level.isLoaded(pos)) return resistance != -2;
            if (resistance == -2) return true;
            BlockState state = level.getBlockState(pos);
            return bindingOf(state) != binding || blockResistance(state) != resistance;
        }
    }

    private static final class Watch {
        final Section section;
        final List<Probe> cells = new ArrayList<>(), dynamic = new ArrayList<>();
        WorldCache.Stamp stamp;

        Watch(Section section) {
            this.section = section;
            ServerLevel level = section.level;
            // Virtual block spaces may not use vanilla chunk revisions.
            if (BlockPiece.realLevel(level) == level && level.getServer().getLevel(level.dimension()) == level)
                stamp = WorldCache.section(level, section.pos);
        }

        boolean changed() {
            boolean valid = stamp != null && stamp.valid();
            List<Probe> probes = valid ? dynamic : cells;
            for (int i = 0; i < probes.size(); i++)
                if (probes.get(i).differs(section.level)) return true;
            if (!valid && stamp != null) stamp = WorldCache.section(section.level, section.pos);
            return false;
        }
    }

    private static final class Checks {
        final Map<Section, Watch> sections = new HashMap<>();
        boolean changed;
        Job largeJob;

        void add(ServerLevel level, BlockPos pos) {
            if (level.isOutsideBuildHeight(pos) || pos.getX() < -30000000 || pos.getX() >= 30000000
                    || pos.getZ() < -30000000 || pos.getZ() >= 30000000) return;
            Watch watch = sections.computeIfAbsent(new Section(level, SectionPos.of(pos)), Watch::new);
            BlockState st = level.isLoaded(pos) ? level.getBlockState(pos) : null;
            Binding b = st == null ? null : bindingOf(st);
            Probe probe = new Probe(pos, b, st == null ? -2 : blockResistance(st));
            watch.cells.add(probe);
            if (b != null && b.stateValue != null && (b.role == Role.SWITCH || b.role == Role.FUSE))
                watch.dynamic.add(probe);
        }

        boolean stale() {
            if (!changed) for (Watch watch : sections.values()) {
                if (watch.changed()) {
                    changed = true;
                    break;
                }
            }
            return changed;
        }
    }

    private void refreshTopology() {
        // Do not short-circuit: multiple edits in one 4-tick window can affect different islands.
        dirty |= sleeping.stale();
        for (Island island : islands) dirty |= island.checks.stale();
        if (!dirty) {
            hits++;
            return;
        }
        Checks pending = new Checks();
        CABLES.removeIf(c -> {
            int a = terminalState(c.levelA, c.posA), b = terminalState(c.levelB, c.posB);
            if (a < 0 || b < 0) {
                unlink(c);
                return true;
            }
            boolean active = a > 0 && b > 0;
            if (active != c.conducting) {
                invalidate(new NodeKey(c.levelA, c.posA));
                invalidate(new NodeKey(c.levelB, c.posB));
                c.conducting = active;
            }
            if (!active) {
                pending.add(c.levelA, c.posA);
                pending.add(c.levelB, c.posB);
            }
            return false;
        });
        Set<NodeKey> visited = new HashSet<>();
        List<NodeKey> seeds = new ArrayList<>();
        for (var entry : ACTIVE.entrySet()) {
            ServerLevel level = entry.getKey();
            Iterator<BlockPos> it = entry.getValue().iterator();
            while (it.hasNext()) {
                BlockPos pos = it.next();
                if (!level.isLoaded(pos)) {
                    pending.add(level, pos);
                    continue;
                }
                BlockState state = level.getBlockState(pos);
                if (bindingOf(state) == null && blockResistance(state) < 0) {
                    it.remove();
                    forgetNode(level,pos);
                    continue;
                }
                seeds.add(new NodeKey(level, pos));
            }
        }

        for (Cable c : CABLES) {
            if (!c.conducting) continue;
            seeds.add(new NodeKey(c.levelA, c.posA));
            seeds.add(new NodeKey(c.levelB, c.posB));
        }
        List<Island> next = new ArrayList<>();
        Map<NodeKey, Island> nextOwners = new HashMap<>();
        for (NodeKey seed : seeds) {
            if (visited.contains(seed)) continue;
            Island island = owners.get(seed);
            if (island == null || island.checks.changed) {
                island = buildIsland(seed, visited);
                builds++;
            } else visited.addAll(island.nodes);
            next.add(island);
            for (NodeKey node : island.nodes) nextOwners.put(node, island);
        }
        READINGS.keySet().removeIf(key -> !visited.contains(key));
        owners = nextOwners;
        islands = next;
        sleeping = pending;
        dirty = false;
        refreshes++;
    }

    private Island buildIsland(NodeKey seed, Set<NodeKey> globalVisited) {
        List<NodeKey> nodes = new ArrayList<>();
        Map<NodeKey, Integer> indexOf = new HashMap<>();
        Checks checks = new Checks();
        ArrayDeque<NodeKey> queue = new ArrayDeque<>();
        queue.add(seed);
        indexOf.put(seed, 0);
        nodes.add(seed);
        globalVisited.add(seed);

        Set<Cable> islandCables = new java.util.LinkedHashSet<>();

        while (!queue.isEmpty()) {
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
                    if (globalVisited.add(nk)) {
                        indexOf.put(nk, nodes.size());
                        nodes.add(nk);
                        queue.add(nk);
                    }
                }
            }
            Set<Cable> incident = adjacency.get(cur);
            if (incident != null) {
                for (Cable c : incident) {
                    if (!c.conducting) continue;
                    NodeKey other = (c.levelA == cur.level && c.posA.equals(cur.pos))
                            ? new NodeKey(c.levelB, c.posB)
                            : new NodeKey(c.levelA, c.posA);
                    islandCables.add(c);
                    if (globalVisited.add(other)) {
                        indexOf.put(other, nodes.size());
                        nodes.add(other);
                        queue.add(other);
                    }
                }
            }
        }

        int blockNodes = nodes.size();
        Binding[] bindings = new Binding[blockNodes];
        int[] posIdx = new int[blockNodes];
        int[] negIdx = new int[blockNodes];
        int[] secPosIdx = new int[blockNodes];
        int[] secNegIdx = new int[blockNodes];
        int nextNode = 0;
        int refGround = -1;

        for (int i = 0; i < blockNodes; i++) {
            NodeKey nk = nodes.get(i);
            Binding b = bindingOf(nk.level.getBlockState(nk.pos));
            bindings[i] = b;
            posIdx[i] = nextNode++;
            if (b != null && isTwoPole(b.role)) {
                negIdx[i] = nextNode++;
                if (b.role == Role.BATTERY && refGround < 0) refGround = negIdx[i];
                if (b.role == Role.TRANSFORMER) {
                    secPosIdx[i] = nextNode++;
                    secNegIdx[i] = nextNode++;
                } else if (b.role == Role.RELAY) {
                    secPosIdx[i] = nextNode++; // 控制极 G 节点
                }
            } else {
                negIdx[i] = posIdx[i];
                if (b != null && b.role == Role.GROUND) refGround = posIdx[i];
            }
        }
        if (refGround < 0 && nextNode > 0) refGround = negIdx[0];

        List<Edge> edges = new ArrayList<>();
        for (int i = 0; i < blockNodes; i++) {
            NodeKey nk = nodes.get(i);
            BlockState st = nk.level.getBlockState(nk.pos);
            double r1 = blockResistance(st);
            if (r1 < 0) continue;
            boolean iTwo = bindings[i] != null && isTwoPole(bindings[i].role);

            for (Direction d : new Direction[]{Direction.EAST, Direction.UP, Direction.SOUTH}) {
                BlockPos np = nk.pos.relative(d);
                Integer j = indexOf.get(new NodeKey(nk.level, np));
                if (j == null) continue;
                double r2 = blockResistance(nk.level.getBlockState(np));
                if (r2 < 0) continue;
                boolean jTwo = bindings[j] != null && isTwoPole(bindings[j].role);
                if (iTwo && jTwo) continue;
                double rEdge = 0.5 * (r1 + r2);
                edges.add(new Edge(i, j, posIdx[i], posIdx[j], rEdge, null));
            }
        }

        for (Cable c : islandCables) {
            Integer ia = indexOf.get(new NodeKey(c.levelA, c.posA));
            Integer ib = indexOf.get(new NodeKey(c.levelB, c.posB));
            if (ia == null || ib == null) continue;
            int nodeA = poleNode(c.poleA, ia, bindings, posIdx, negIdx, secPosIdx, secNegIdx);
            int nodeB = poleNode(c.poleB, ib, bindings, posIdx, negIdx, secPosIdx, secNegIdx);
            edges.add(new Edge(ia, ib, nodeA, nodeB, 0, c));
        }
        Set<NodeKey> seen = new HashSet<>();
        for (NodeKey node : nodes) {
            if (seen.add(node)) checks.add(node.level, node.pos);
            for (Direction d : Direction.values()) {
                BlockPos pos = node.pos.relative(d);
                if (seen.add(new NodeKey(node.level, pos))) checks.add(node.level, pos);
            }
        }
        return new Island(nodes, bindings, posIdx, negIdx, secPosIdx, secNegIdx, nextNode, refGround, edges, checks);
    }

    // Bound the number of simultaneously live dense matrices. Only numeric jobs reach Workers.
    private static final int WAVE = 16;
    private static final class Job {
        final CircuitSolver solver = new CircuitSolver(this::iterate);
        SparseSolver iterative;
        ArithmeticException failure;
        boolean reported;

        private boolean iterate(int[] row, int[] col, double[] a, double[] rhs, double[] x, boolean positive) {
            if (iterative == null) iterative = new SparseSolver();
            double norm = 0;
            for (double v : rhs) norm += v*v;
            double tolerance = 1e-11 * Math.max(1, Math.sqrt(norm));
            if (!Double.isFinite(tolerance)) return false;
            int limit = Math.min(2048, rhs.length * 2);
            int steps = positive ? iterative.solve(row, col, a, rhs, x, tolerance, limit)
                    : iterative.solveGeneral(row, col, a, rhs, x, tolerance, limit);
            if (steps < 0) return false;
            // CG recurrence can drift. Accept only a finite residual on the original CSR rows.
            double error = 0;
            for (int i = 0; i < rhs.length; i++) {
                double sum = 0;
                for (int j = row[i]; j < row[i+1]; j++) sum += a[j] * x[col[j]];
                double diff = rhs[i] - sum;
                error += diff * diff;
            }
            return Double.isFinite(error) && Math.sqrt(error) <= 10 * tolerance;
        }

        void solve(CircuitSolver.Batch executor) {
            failure = null;
            try { solver.solve(executor); }
            catch (ArithmeticException ex) { failure = ex; }
        }
        CircuitSolver.Branch[] self = new CircuitSolver.Branch[0], edges = new CircuitSolver.Branch[0];

        void reset(int nodes, int blocks, int count) {
            solver.reset(nodes);
            if (self.length < blocks) self = new CircuitSolver.Branch[blocks];
            else java.util.Arrays.fill(self, null);
            if (edges.length < count) edges = new CircuitSolver.Branch[count];
            else if (edges.length > count) java.util.Arrays.fill(edges, count, edges.length, null);
        }
    }
    private final Job[] jobs = new Job[WAVE];
    private final Job[] small = new Job[WAVE];
    private double[] peak = new double[0], loss = new double[0];

    private void solveIslands(List<Island> plans) {
        Job[] wave = jobs;
        for (int start = 0; start < plans.size(); start += WAVE) {
            int size = Math.min(WAVE, plans.size() - start);
            long cost = 0;
            for (int i = 0; i < size; i++) {
                Island plan = plans.get(start + i);
                // Keep the factorization with the topology, not the fluctuating seed order.
                if (plan.nextNode >= CircuitSolver.SPARSE_AT - 1) {
                    if (plan.checks.largeJob == null) plan.checks.largeJob = new Job();
                    wave[i] = plan.checks.largeJob;
                } else {
                    if (small[i] == null) small[i] = new Job();
                    wave[i] = small[i];
                }
                prepare(plan, wave[i]);
                cost += (long) plan.nextNode * plan.nextNode;
            }
            if (size > 1 && cost >= 32768) {
                Async.parallelFor(size, 1, i -> wave[i].solve(null));
            } else {
                for (int i = 0; i < size; i++) wave[i].solve(Async::parallelFor);
            }
            for (int i = 0; i < size; i++) {
                Job job = wave[i];
                Island island = plans.get(start + i);
                if (job.failure == null) {
                    job.reported = false;
                    applyIsland(island, job);
                } else {
                    // Never bill batteries, heat wires or publish a partial iterate as a solution.
                    for (NodeKey key : island.nodes) READINGS.remove(key);
                    if (!job.reported) {
                        job.reported = true;
                        System.getLogger("core.electric").log(System.Logger.Level.WARNING,
                                "Electrical solve skipped for " + island.nodes.size() + " blocks", job.failure);
                    }
                }
            }
            java.util.Arrays.fill(wave, 0, size, null);
        }
    }

    private void prepare(Island island, Job job) {
        List<NodeKey> nodes = island.nodes;
        int blockNodes = nodes.size(), nextNode = island.nextNode, refGround = island.refGround;
        Binding[] bindings = island.bindings;
        int[] posIdx = island.posIdx, negIdx = island.negIdx;
        int[] secPosIdx = island.secPosIdx, secNegIdx = island.secNegIdx;
        job.reset(nextNode, blockNodes, island.edges.size());
        CircuitSolver solver = job.solver;
        var selfBranch = job.self;
        var branches = job.edges;
        if (refGround >= 0) solver.ground(refGround);
        for (int i = 0; i < blockNodes; i++) {
            if (bindings[i] != null && bindings[i].role == Role.GROUND) solver.ground(posIdx[i]);
        }

        int edgeCount = island.edges.size();
        for (int k = 0; k < edgeCount; k++) {
            Edge edge = island.edges.get(k);
            double resistance = edge.cable == null ? edge.resistance : edge.cable.resistance();
            branches[k] = solver.addBranch(edge.a, edge.b, resistance, 0.0);
        }

        for (int i = 0; i < blockNodes; i++) {
            Binding bind = bindings[i];
            if (bind == null) continue;
            NodeKey nk = nodes.get(i);
            BlockState stNow = nk.level.getBlockState(nk.pos);
            int pNode = posIdx[i], nNode = negIdx[i];
            switch (bind.role) {
                case BATTERY -> {
                    Double dyn = DYNAMIC_EMF.get(nk);
                    boolean infinite = dyn != null || bind.param <= 0.02 || (bind.id != null && (bind.id.contains("creative") || bind.id.contains("dynamo") || bind.id.contains("solar") || bind.id.contains("teg")));
                    double energy = infinite ? 72000.0 : BATTERY_ENERGY.getOrDefault(nk, 36000.0);
                    double emf = dyn != null ? dyn : (energy > 1.0 && bind.stateValue != null ? bind.stateValue.applyAsDouble(stNow) : 0.0);
                    if (emf > 0.01) selfBranch[i] = solver.addBranch(nNode, pNode, Math.max(0.01, bind.param > 0 ? bind.param : 0.20), emf);
                }
                case CAPACITOR -> {
                    double cap = bind.stateValue != null ? Math.max(0.05, bind.stateValue.applyAsDouble(stNow)) : (bind.param > 0 ? bind.param : 1.0);
                    double prevV = CAP_VOLTAGE.getOrDefault(nk, 0.0);
                    double prevI = CAP_CURRENT.getOrDefault(nk, 0.0);
                    selfBranch[i] = solver.addCapacitorTrap(pNode, nNode, cap, DT, prevV, prevI);
                }
                case INDUCTOR -> {
                    double ind = bind.stateValue != null ? Math.max(0.05, bind.stateValue.applyAsDouble(stNow)) : (bind.param > 0 ? bind.param : 1.0);
                    double prevV = IND_VOLTAGE.getOrDefault(nk, 0.0);
                    double prevI = IND_CURRENT.getOrDefault(nk, 0.0);
                    selfBranch[i] = solver.addInductorTrap(pNode, nNode, ind, DT, prevV, prevI);
                }
                case SWITCH -> {
                    boolean closed = bind.stateValue != null ? bind.stateValue.applyAsDouble(stNow) > 0.5 : ScriptBlock.stageOf(stNow) == 1;
                    if (closed) selfBranch[i] = solver.addBranch(pNode, nNode, 0.02, 0.0);
                }
                case FUSE -> {
                    boolean intact = bind.stateValue != null ? bind.stateValue.applyAsDouble(stNow) > 0.5 : ScriptBlock.stageOf(stNow) == 0;
                    if (intact) selfBranch[i] = solver.addBranch(pNode, nNode, 0.05, 0.0);
                }
                case METER -> {
                    int mMode = bind.stateValue != null ? (int) Math.round(bind.stateValue.applyAsDouble(stNow)) : 0;
                    if (mMode == 1) {
                        // 电压表模式：100 kΩ 超高内阻，并联测压不分流
                        selfBranch[i] = solver.addBranch(pNode, nNode, 100_000.0, 0.0);
                    } else if (mMode == 2) {
                        // 欧姆表模式：内置 1.0 V 测试源 + 10 Ω 基准电阻（离线测阻）
                        selfBranch[i] = solver.addBranch(nNode, pNode, 10.0, 1.0);
                    } else {
                        // 电流表模式：0.005 Ω 超低内阻，串联测流
                        selfBranch[i] = solver.addBranch(pNode, nNode, bind.param > 0 ? bind.param : 0.005, 0.0);
                    }
                }
                case RESISTOR -> {
                    Double dynR = DYNAMIC_OHMS.get(nk);
                    double rVal = dynR != null ? Math.max(0.1, dynR) : (bind.stateValue != null ? Math.max(0.1, bind.stateValue.applyAsDouble(stNow)) : (bind.param > 0 ? bind.param : 20.0));
                    selfBranch[i] = solver.addBranch(pNode, nNode, rVal, 0.0);
                }
                case DIODE -> {
                    Reading prev = READINGS.get(nk);
                    boolean forward = prev == null || prev.voltage >= -0.05;
                    selfBranch[i] = solver.addBranch(pNode, nNode, forward ? 0.1 : 1_000_000.0, 0.0);
                }
                case RELAY -> {
                    // 控制极 G 相对负极 (-) 的高阻检测支路
                    solver.addBranch(secPosIdx[i], nNode, 100_000.0, 0.0);
                    boolean closed = bind.stateValue != null ? bind.stateValue.applyAsDouble(stNow) > 0.5 : false;
                    selfBranch[i] = solver.addBranch(pNode, nNode, closed ? 0.05 : 1_000_000.0, 0.0);
                }
                case BUZZER -> {
                    if (!FAULTED.contains(nk)) selfBranch[i] = solver.addBranch(pNode, nNode, bind.param > 0 ? bind.param : 24.0, 0.0);
                }
                case LAMP, HEATER, COIL, FAN -> {
                    if (!FAULTED.contains(nk)) selfBranch[i] = solver.addBranch(pNode, nNode, bind.param > 0 ? bind.param : 8.0, 0.0);
                }
                case TRANSFORMER -> {
                    double ratio = bind.stateValue != null ? bind.stateValue.applyAsDouble(stNow) : 1.0;
                    solver.addTransformer(pNode, nNode, secPosIdx[i], secNegIdx[i], ratio);
                }
                default -> {}
            }
        }
    }

    private void applyIsland(Island island, Job job) {
        List<NodeKey> nodes = island.nodes;
        int blockNodes = nodes.size(), edgeCount = island.edges.size();
        Binding[] bindings = island.bindings;
        int[] posIdx = island.posIdx, negIdx = island.negIdx;
        CircuitSolver solver = job.solver;
        var selfBranch = job.self;
        var branches = job.edges;

        if (peak.length < blockNodes) {
            peak = new double[blockNodes];
            loss = new double[blockNodes];
        }
        java.util.Arrays.fill(peak, 0, blockNodes, 0.0);
        java.util.Arrays.fill(loss, 0, blockNodes, 0.0);
        for (int k = 0; k < edgeCount; k++) {
            Edge edge = island.edges.get(k);
            CircuitSolver.Branch br = branches[k];
            if (edge.cable != null) {
                edge.cable.current = br.current;
                edge.cable.power = br.power;
            }
            peak[edge.i] = Math.max(peak[edge.i], Math.abs(br.current));
            peak[edge.j] = Math.max(peak[edge.j], Math.abs(br.current));
            loss[edge.i] += 0.5 * br.power;
            loss[edge.j] += 0.5 * br.power;
        }

        List<NodeKey> hvNodes = null;
        for (int i = 0; i < blockNodes; i++) {
            NodeKey nk = nodes.get(i);
            BlockState st = nk.level.getBlockState(nk.pos);
            Binding bind = bindings[i];
            double vp = solver.voltage(posIdx[i]);
            double vn = solver.voltage(negIdx[i]);
            CircuitSolver.Branch sb = selfBranch[i];
            double cur = sb != null ? sb.current : peak[i];
            double pwr = sb != null ? 0.0 : loss[i];
            double v;
            double measuredOhms = Math.max(0, blockResistance(st));
            if (bind != null && isTwoPole(bind.role)) {
                if (bind.role == Role.METER) {
                    int mMode = bind.stateValue != null ? (int) Math.round(bind.stateValue.applyAsDouble(st)) : 0;
                    if (mMode == 1) {
                        // 电压表模式：直接测红(+)与蓝(-)之间的精确电势差
                        v = vp - vn;
                    } else if (mMode == 2) {
                        // 欧姆表模式：内置 1.0V / 10Ω 测试源 -> Rx = (vp - vn) / cur
                        v = vp - vn;
                        if (v < -0.05 || v > 1.05 || cur < -0.001) {
                            measuredOhms = -2.0; // 电路带电，请断电测阻
                        } else if (cur < 1e-5) {
                            measuredOhms = -1.0; // 开路 (∞ Ω)
                        } else {
                            measuredOhms = Math.max(0.0, v / cur);
                        }
                    } else {
                        // 电流表模式：电流从红(+)流向蓝(-)为正，反接为负
                        double magV = Math.max(Math.abs(vp), Math.abs(vn));
                        v = cur < -0.01 ? -magV : magV;
                    }
                } else {
                    v = vp - vn;
                }
            } else {
                v = vp;
            }
            if (sb != null) {
                pwr = bind != null && bind.role == Role.METER ? Math.abs(v * cur) : sb.power;
            }

            Reading r = READINGS.computeIfAbsent(nk, k -> new Reading());
            r.voltage = v;
            r.current = cur;
            r.power = pwr;
            r.resistance = measuredOhms;
            r.energy = 0.0;
            r.role = st.getBlock().getDescriptionId();

            if (pwr > 5.0 && PhysicsRule.HEAT.on()) {
                Heat.add(nk.level, nk.pos, Math.min(80.0, pwr * DT * 0.15));
            }

            if (bind != null) {
                switch (bind.role) {
                    case BATTERY -> {
                        boolean infinite = DYNAMIC_EMF.containsKey(nk) || bind.param <= 0.02 || (bind.id != null && (bind.id.contains("creative") || bind.id.contains("dynamo") || bind.id.contains("solar") || bind.id.contains("teg")));
                        if (infinite) {
                            BATTERY_ENERGY.put(nk, 72000.0);
                            r.energy = 72000.0;
                        } else {
                            double e = BATTERY_ENERGY.getOrDefault(nk, 36000.0);
                            double emf = bind.stateValue != null ? bind.stateValue.applyAsDouble(st) : 0.0;
                            e = Math.clamp(e - emf * cur * DT, 0.0, 72000.0);
                            BATTERY_ENERGY.put(nk, e);
                            r.energy = e;
                        }
                    }
                    case RELAY -> {
                        // 把控制极 G 相对负极的实时电压存进 r.energy 供继电器脚本读取
                        r.energy = solver.voltage(island.secPosIdx[i]) - vn;
                    }
                    case CAPACITOR -> {
                        CAP_VOLTAGE.put(nk, v);
                        CAP_CURRENT.put(nk, cur);
                        double cap = bind.stateValue != null ? Math.max(0.05, bind.stateValue.applyAsDouble(st)) : (bind.param > 0 ? bind.param : 1.0);
                        r.energy = 0.5 * cap * v * v;
                    }
                    case INDUCTOR -> {
                        IND_CURRENT.put(nk, cur);
                        IND_VOLTAGE.put(nk, v);
                        double ind = bind.stateValue != null ? Math.max(0.05, bind.stateValue.applyAsDouble(st)) : (bind.param > 0 ? bind.param : 1.0);
                        r.energy = 0.5 * ind * cur * cur;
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
        if (isBlockInsulated(level, pos)) return;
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

    private static final String CABLE_SYNC_CHANNEL = "gdynworld:electric_cables";
    private static final String PENDING_SYNC_CHANNEL = "gdynworld:electric_pending";

    public static void syncPending(ServerPlayer player, ServerLevel level, BlockPos pos, int pole) {
        syncPending(player, level, pos, pole, MAT_COPPER);
    }

    /** 向正在拉线的玩家同步“手中待连接导线”的起点与材质（传 null 或 level==null 表示清除预览）。 */
    public static void syncPending(ServerPlayer player, ServerLevel level, BlockPos pos, int pole, int material) {
        if (level == null || pos == null) {
            ScriptEvents.of(PENDING_SYNC_CHANNEL).bool("active", false).to(player);
            return;
        }
        Vec3 anchor = terminalAnchor(level, pos, pole);
        ScriptEvents.Data data = ScriptEvents.of(PENDING_SYNC_CHANNEL)
                .bool("active", true)
                .integer("pole", pole)
                .integer("mat", material);
        CompoundTag tag = data.tag();
        tag.putDouble("x", anchor.x);
        tag.putDouble("y", anchor.y);
        tag.putDouble("z", anchor.z);
        data.to(player);
    }

    /** 将悬空电缆的真实 3D 端点同步给附近玩家，由客户端 {@link WorldDraw#tube} 渲染实体铜缆（不再撒粒子）。 */
    private static void syncCablesToClients(MinecraftServer server) {
        if (CABLES.isEmpty()) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                ScriptEvents.of(CABLE_SYNC_CHANNEL).integer("n", 0).to(p);
            }
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerLevel pLevel = player.serverLevel();
            Vec3 pPos = player.position();
            List<Cable> near = new ArrayList<>();
            for (Cable c : CABLES) {
                if (BlockPiece.realLevel(c.levelA) != pLevel
                        || !c.levelA.isLoaded(c.posA) || !c.levelB.isLoaded(c.posB)) continue;
                Vec3 a = BlockPiece.real(c.levelA, c.posA);
                if (a.distanceToSqr(pPos) <= 96.0 * 96.0) near.add(c);
            }
            ScriptEvents.Data data = ScriptEvents.of(CABLE_SYNC_CHANNEL).integer("n", near.size());
            CompoundTag tag = data.tag();
            int[] packed = new int[near.size() * 8];
            for (int i = 0; i < near.size(); i++) {
                Cable c = near.get(i);
                Vec3 a = terminalAnchor(c.levelA, c.posA, c.poleA);
                Vec3 b = terminalAnchor(c.levelB, c.posB, c.poleB);
                int base = i * 8;
                packed[base] = (int) Math.round(a.x * 100.0);
                packed[base + 1] = (int) Math.round(a.y * 100.0);
                packed[base + 2] = (int) Math.round(a.z * 100.0);
                packed[base + 3] = (int) Math.round(b.x * 100.0);
                packed[base + 4] = (int) Math.round(b.y * 100.0);
                packed[base + 5] = (int) Math.round(b.z * 100.0);
                int heatLevel = c.heat > 0.55 ? 2 : (c.heat > 0.22 ? 1 : 0);
                packed[base + 6] = (int) Math.round(Math.abs(c.current) * 10.0);
                packed[base + 7] = (c.material & 3) | (heatLevel << 2) | (c.insulated ? 16 : 0);
            }
            tag.putIntArray("cables", packed);
            data.to(player);
        }
    }

    private static int poleNode(int pole, int idx, Binding[] bindings, int[] posIdx, int[] negIdx, int[] secPosIdx, int[] secNegIdx) {
        if (bindings[idx] != null && bindings[idx].role == Role.TRANSFORMER) {
            if (pole == 2) return secPosIdx[idx];
            if (pole == -2) return secNegIdx[idx];
        }
        if (bindings[idx] != null && bindings[idx].role == Role.RELAY && pole == 3) {
            return secPosIdx[idx];
        }
        return pole < 0 ? negIdx[idx] : posIdx[idx];
    }

    /** 将 3D 导线端点精准吸附到各电器顶部的接线端子中心（支持双极 + / -、变压器 4 端子 s+ / s-、继电器控制极 g）。 */
    public static Vec3 terminalAnchor(ServerLevel level, BlockPos pos, int pole) {
        if (pole==0 || !level.isLoaded(pos)) return BlockPiece.real(level,pos);
        String key = switch (pole) {
            case 3 -> "g";
            case 2 -> "s+";
            case -2 -> "s-";
            case -1 -> "-";
            default -> "+";
        };
        var port=BlockPorts.of(level.getBlockState(pos)).get(key);
        if (port==null) return BlockPiece.real(level,pos);
        return BlockPiece.real(level,Vec3.atLowerCornerOf(pos).add(port.anchor()));
    }

    /** 客户端真实 3D 悬垂实体铜缆渲染（正极红线 / 负极蓝线分色，通电高亮，支持跨刚体动态跟随与手中拉线实时预览）。 */
    public static final class Client extends ClientScript {
        private record RenderCable(Vec3 a, Vec3 b, double current, int meta) {}
        private record PendingWire(Vec3 start, int pole, int mat) {}
        private volatile List<RenderCable> cables = List.of();
        private volatile PendingWire pending = null;

        @Override
        public void init() {
            ClientEvents.on(CABLE_SYNC_CHANNEL, data -> {
                int n = data.tag().getInt("n");
                if (n <= 0) {
                    cables = List.of();
                    return;
                }
                int[] packed = data.tag().getIntArray("cables");
                List<RenderCable> list = new ArrayList<>(n);
                for (int i = 0; i + 7 < packed.length && list.size() < n; i += 8) {
                    Vec3 a = new Vec3(packed[i] / 100.0, packed[i + 1] / 100.0, packed[i + 2] / 100.0);
                    Vec3 b = new Vec3(packed[i + 3] / 100.0, packed[i + 4] / 100.0, packed[i + 5] / 100.0);
                    list.add(new RenderCable(a, b, packed[i + 6] / 10.0, packed[i + 7]));
                }
                cables = list;
            });
            ClientEvents.on(PENDING_SYNC_CHANNEL, data -> {
                if (!data.bool("active")) {
                    pending = null;
                    return;
                }
                CompoundTag tag = data.tag();
                pending = new PendingWire(
                        new Vec3(tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z")),
                        data.integer("pole"),
                        data.integer("mat"));
            });
        }

        private static BlockState wireSkin(int mat, int heatLevel) {
            if (heatLevel >= 2) return Blocks.MAGMA_BLOCK.defaultBlockState();
            if (heatLevel == 1) return Blocks.REDSTONE_BLOCK.defaultBlockState();
            return switch (mat) {
                case MAT_IRON -> Blocks.IRON_BLOCK.defaultBlockState();
                case MAT_GOLD -> Blocks.GOLD_BLOCK.defaultBlockState();
                default -> Blocks.COPPER_BLOCK.defaultBlockState();
            };
        }

        @Override
        public void renderWorld(WorldDraw draw) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) return;
            Vec3 up = new Vec3(0, 1, 0);

            List<RenderCable> list = cables;
            for (RenderCable c : list) {
                double dist = c.a.distanceTo(c.b);
                if (dist < 0.1) continue;
                int mat = c.meta & 3;
                int heatLevel = (c.meta >> 2) & 3;
                boolean insulated = (c.meta & 16) != 0;
                BlockState skin = (insulated && heatLevel == 0) ? Blocks.GRAY_WOOL.defaultBlockState() : wireSkin(mat, heatLevel);
                drawSagWire(draw, c.a, c.b, up, skin, insulated ? 0.058 : 0.042);
            }

            // 玩家正在用任意导线卷轴拉线时，实时从起点端子牵一根对应材质的 3D 悬垂导线到玩家身上/右手
            PendingWire pw = pending;
            if (pw != null && mc.player != null) {
                String mainPath = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(mc.player.getMainHandItem().getItem()).getPath();
                String offPath = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(mc.player.getOffhandItem().getItem()).getPath();
                boolean holdingSpool = mainPath.endsWith("_wire_spool") || offPath.endsWith("_wire_spool");
                if (holdingSpool) {
                    Vec3 eye = mc.player.getEyePosition(draw.partialTick());
                    Vec3 look = mc.player.getViewVector(draw.partialTick());
                    Vec3 right = look.cross(up);
                    if (right.lengthSqr() < 1e-4) right = new Vec3(1, 0, 0);
                    else right = right.normalize();
                    Vec3 handPos = eye.add(look.scale(0.45)).add(right.scale(0.28)).add(0.0, -0.32, 0.0);
                    double dist = pw.start.distanceTo(handPos);
                    if (dist >= 0.15 && dist <= 40.0) {
                        boolean tooFar = dist > 32.0;
                        drawSagWire(draw, pw.start, handPos, up, tooFar ? Blocks.BLACK_CONCRETE.defaultBlockState() : wireSkin(pw.mat, 0), 0.042);
                    }
                }
            }
        }

        private static void drawSagWire(WorldDraw draw, Vec3 a, Vec3 b, Vec3 up, BlockState skin, double radius) {
            double dist = a.distanceTo(b);
            int segs = Math.clamp((int) Math.ceil(dist * 2.0), 6, 20);
            double sag = Math.min(1.1, dist * 0.08);
            List<Vec3> pts = new ArrayList<>(segs + 1);
            for (int i = 0; i <= segs; i++) {
                double t = (double) i / segs;
                double x = a.x + (b.x - a.x) * t;
                double y = a.y + (b.y - a.y) * t - 4.0 * sag * t * (1.0 - t);
                double z = a.z + (b.z - a.z) * t;
                pts.add(new Vec3(x, y, z));
            }
            draw.tube(pts, radius, 6, up, skin);
        }
    }
}
