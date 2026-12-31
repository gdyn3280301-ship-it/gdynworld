package core.wave;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.ToDoubleFunction;

/**
 * 主模组内置电磁波与光学基础运行时（与 {@code core.electric.ElectricGrid} 同级并列底座）。
 * <p>
 * 零依赖任何附属；无活跃发射器/接收器时零每刻开销。
 * <ul>
 *   <li><b>无线电通道（RADIO）</b>：全向 LC 调谐耦合 + 距离衰减 + 金属法拉第笼屏蔽；</li>
 *   <li><b>定向波束通道（OPTICAL / MICROWAVE）</b>：轻量离散射线追踪，支持镜面反射、透镜聚焦与热/电接收。</li>
 * </ul>
 */
@Script(defaultOn = true)
public final class WaveField extends RuleScript {
    private record Binding(String id, Block block, WaveSpectrum.Role role, double param,
                           ToDoubleFunction<BlockState> stateValue) {}

    private record NodeKey(ServerLevel level, BlockPos pos) {}

    public static final class RadioNode {
        public double frequencyHz = 1.0;
        public double powerW = 0.0;
        public double qFactor = 8.0;
        public boolean jammer;
    }

    private static final Map<String, Binding> REGISTRY = new HashMap<>();
    private static final Map<Block, Binding> BLOCK_BINDINGS = new IdentityHashMap<>();
    private static final Map<ServerLevel, Map<BlockPos, RadioNode>> RADIO_TX = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<BlockPos, RadioNode>> RADIO_RX = new WeakHashMap<>();
    private static final Map<NodeKey, WaveSpectrum.RadioReading> RADIO_READINGS = new HashMap<>();

    /** 附属或外部脚本登记无线电/光学/雷达真方块角色。 */
    public static void bindBlock(String id, Block block, WaveSpectrum.Role role, double param,
                                 ToDoubleFunction<BlockState> stateValue) {
        if (block == null || block == Blocks.AIR) return;
        Binding b = new Binding(id, block, role, param, stateValue);
        REGISTRY.put(id, b);
        BLOCK_BINDINGS.put(block, b);
    }

    public static void setRadioTx(ServerLevel level, BlockPos pos, double freqHz, double powerW, boolean jammer) {
        RadioNode n = RADIO_TX.computeIfAbsent(level, l -> new HashMap<>())
                .computeIfAbsent(pos.immutable(), p -> new RadioNode());
        n.frequencyHz = Math.max(0.01, freqHz);
        n.powerW = Math.max(0.0, powerW);
        n.jammer = jammer;
    }

    public static void setRadioRx(ServerLevel level, BlockPos pos, double tunedFreqHz, double qFactor) {
        RadioNode n = RADIO_RX.computeIfAbsent(level, l -> new HashMap<>())
                .computeIfAbsent(pos.immutable(), p -> new RadioNode());
        n.frequencyHz = Math.max(0.01, tunedFreqHz);
        n.qFactor = Math.max(0.5, qFactor);
    }

    public static void unregister(ServerLevel level, BlockPos pos) {
        BlockPos imm = pos.immutable();
        Map<BlockPos, RadioNode> tx = RADIO_TX.get(level);
        if (tx != null) tx.remove(imm);
        Map<BlockPos, RadioNode> rx = RADIO_RX.get(level);
        if (rx != null) rx.remove(imm);
        RADIO_READINGS.remove(new NodeKey(level, imm));
    }

    public static WaveSpectrum.RadioReading radioReading(ServerLevel level, BlockPos pos) {
        return RADIO_READINGS.getOrDefault(new NodeKey(level, pos.immutable()), new WaveSpectrum.RadioReading());
    }

    /**
     * 轻量光学 / 微波定向射线追踪骨架（支持镜面反射，最多 {@code maxBounces} 次）。
     * 供激光器、太阳聚光镜、微波传能与雷达脚本直接调用。
     */
    public static List<WaveSpectrum.BeamSegment> traceBeam(ServerLevel level, Vec3 origin, Vec3 dir,
                                                           WaveSpectrum.Band band, double power,
                                                           double maxDist, int maxBounces, int colorRgb) {
        List<WaveSpectrum.BeamSegment> out = new ArrayList<>();
        if (power <= 1e-3 || dir.lengthSqr() < 1e-6) return out;
        Vec3 curStart = origin;
        Vec3 curDir = dir.normalize();
        double remDist = Math.clamp(maxDist, 1.0, 128.0);
        double curPower = power;

        for (int bounce = 0; bounce <= Math.clamp(maxBounces, 0, 8) && remDist > 0.25 && curPower > 0.1; bounce++) {
            double step = 0.5;
            Vec3 end = curStart;
            boolean hitSolid = false;
            BlockPos hitPos = null;
            for (double d = step; d <= remDist; d += step) {
                Vec3 pt = curStart.add(curDir.scale(d));
                BlockPos bp = BlockPos.containing(pt);
                if (!level.isLoaded(bp)) { end = pt; hitSolid = true; break; }
                BlockState st = level.getBlockState(bp);
                if (!st.isAir() && st.isSolidRender(level, bp)) {
                    end = pt;
                    hitSolid = true;
                    hitPos = bp;
                    break;
                }
                end = pt;
            }
            out.add(new WaveSpectrum.BeamSegment(curStart, end, band, curPower, colorRgb));
            if (!hitSolid || hitPos == null) break;
            Binding b = BLOCK_BINDINGS.get(level.getBlockState(hitPos).getBlock());
            if (b != null && b.role == WaveSpectrum.Role.MIRROR) {
                // 镜面反射骨架（具体法线可由方块朝向决定）
                curDir = curDir.scale(-1.0);
                curStart = end.add(curDir.scale(0.6));
                remDist -= curStart.distanceTo(end);
                curPower *= 0.92;
            } else {
                break;
            }
        }
        return out;
    }

    @Override
    public void onAttach(MinecraftServer server) {
        listen(net.neoforged.neoforge.event.level.LevelEvent.Unload.class, e -> {
            if (e.getLevel() instanceof ServerLevel sl) {
                RADIO_TX.remove(sl);
                RADIO_RX.remove(sl);
                RADIO_READINGS.keySet().removeIf(k -> k.level == sl);
            }
        });
    }

    @Override
    public void onDetach(MinecraftServer server) {
        RADIO_TX.clear();
        RADIO_RX.clear();
        RADIO_READINGS.clear();
    }

    /** 每 5 刻结算一次无线电 LC 调谐场强与干扰（无天线注册时零开销）。 */
    @Update(interval = 5)
    public void tickRadio(MinecraftServer server) {
        if (RADIO_RX.isEmpty() || RADIO_TX.isEmpty()) return;
        for (var entry : RADIO_RX.entrySet()) {
            ServerLevel level = entry.getKey();
            Map<BlockPos, RadioNode> txs = RADIO_TX.get(level);
            if (txs == null || txs.isEmpty()) continue;
            for (var rxEntry : entry.getValue().entrySet()) {
                BlockPos rxPos = rxEntry.getKey();
                if (!level.isLoaded(rxPos)) continue;
                RadioNode rx = rxEntry.getValue();
                Vec3 rxW = BlockPiece.real(level, rxPos);
                boolean shielded = isMetalShielded(level, rxPos);
                double sig = 0.0;
                double noise = 0.0;
                for (var txEntry : txs.entrySet()) {
                    BlockPos txPos = txEntry.getKey();
                    if (txPos.equals(rxPos) || !level.isLoaded(txPos)) continue;
                    RadioNode tx = txEntry.getValue();
                    if (tx.powerW <= 0.01) continue;
                    double dist = rxW.distanceTo(BlockPiece.real(level, txPos));
                    double att = WaveSpectrum.inverseSquare(tx.powerW, dist) * (shielded ? 0.05 : 1.0);
                    if (tx.jammer) {
                        noise += att;
                    } else {
                        sig += att * WaveSpectrum.resonanceGain(tx.frequencyHz, rx.frequencyHz, rx.qFactor);
                    }
                }
                WaveSpectrum.RadioReading r = RADIO_READINGS.computeIfAbsent(new NodeKey(level, rxPos), k -> new WaveSpectrum.RadioReading());
                r.frequencyHz = rx.frequencyHz;
                r.jammed = noise > sig * 0.5 && noise > 0.5;
                r.signalStrength = r.jammed ? 0.0 : sig;
                r.inducedVolts = r.jammed ? 0.0 : Math.min(24.0, Math.sqrt(sig) * 3.5);
            }
        }
    }

    private static boolean isMetalShielded(ServerLevel level, BlockPos pos) {
        int walls = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            Block b = level.getBlockState(pos.relative(d)).getBlock();
            if (b == Blocks.IRON_BLOCK || b == Blocks.COPPER_BLOCK || b == Blocks.GOLD_BLOCK) walls++;
        }
        return walls >= 4;
    }
}
