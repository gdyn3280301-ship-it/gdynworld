package creation.energy;

import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;

/**
 * 创造附属通用能源与动力规范（轻量标准层）。
 * <p>
 * 目的：为后续所有脚本与附属（载具、工厂机器、武器充能、魔法供能等）提供统一的能量流转契约，
 * 避免各写各的电量/油量/动力字段。所有单位统一为国际单位：
 * <ul>
 *   <li>能量：焦耳（{@code J}）</li>
 *   <li>功率：瓦特（{@code W = J/s}）</li>
 *   <li>时间步：秒（{@code dt}，1 刻 = {@code 0.05 s}）</li>
 * </ul>
 * <p>
 * 支持<b>复合式连接</b>：
 * <ol>
 *   <li>组件手动装配：在载具/机器脚本里直接把 {@link EnergyBankPart}、{@link FuelEnginePart}、{@link PowerDrivePart} 作为字段组合；</li>
 *   <li>跨脚本自动发现：通过 {@link #register(ServerLevel, BlockPos, Object)} 或 {@link #register(RigidBody, Object)}
 *       登记后，其他开发者脚本可用 {@link #at(ServerLevel, BlockPos)} / {@link #on(RigidBody)} 直接查找并互通充放。</li>
 * </ol>
 */
@Script(defaultOn = true)
public final class Energy extends RuleScript {
    private static final Map<ServerLevel, Map<BlockPos, Object>> BLOCK_NODES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<RigidBody, Object> BODY_NODES =
            Collections.synchronizedMap(new WeakHashMap<>());

    @Override
    public void onDetach(MinecraftServer server) {
        BLOCK_NODES.clear();
        BODY_NODES.clear();
    }

    /** 能源种类标识（开放可扩展，可用 {@link #of(String)} 定义自定义能源）。 */
    public record Type(String id) {
        public static final Type ELECTRIC = new Type("lordera:electric");
        public static final Type MECHANICAL = new Type("lordera:mechanical");
        public static final Type FUEL = new Type("lordera:fuel");
        public static final Type THERMAL = new Type("lordera:thermal");
        public static final Type MANA = new Type("lordera:mana");

        public Type {
            Objects.requireNonNull(id, "id");
        }

        public static Type of(String id) {
            return new Type(id);
        }
    }

    /** 能量供给端：电池、油箱、发动机、电网桥接等。 */
    public interface Source {
        Type type();

        /**
         * 请求在 {@code dt} 秒内以 {@code watts} 瓦功率抽取能量。
         *
         * @return 实际提供的能量（焦耳 {@code J}，{@code >= 0}）
         */
        double supply(double watts, double dt);
    }

    /** 能量接收端：蓄电池、电容、热容、魔力池、机器缓存等。 */
    public interface Sink {
        Type type();

        /**
         * 注入 {@code joules} 焦耳能量。
         *
         * @return 实际吸收的能量（焦耳 {@code J}，{@code >= 0}）
         */
        double accept(double joules);
    }

    /** 兼具存取能力的容器（电池、油箱、飞轮、魔力池）。 */
    public interface Store extends Source, Sink {
        double stored();

        double capacity();

        default double ratio() {
            double c = capacity();
            return c <= 1e-9 ? 0.0 : Math.clamp(stored() / c, 0.0, 1.0);
        }

        default boolean empty() {
            return stored() <= 1e-9;
        }

        default boolean full() {
            return stored() >= capacity() - 1e-9;
        }
    }

    /**
     * 可选机械转轴扩展接口（齿轮、变速箱、传动轴脚本按需实现；普通能量脚本无需关心）。
     * 满足 {@code 功率 = 扭矩 × 转速}（{@code W = N·m × rad/s}）。
     */
    public interface Shaft {
        /** 当前角速度（弧度/秒）。 */
        double speed();

        /** 当前输出或承受的扭矩（牛·米）。 */
        double torque();

        /** 轴功率（瓦特）。 */
        default double shaftPower() {
            return Math.abs(torque() * speed());
        }
    }

    // ---- 复合式跨脚本发现表（方块位置 / 物理刚体） ----

    public static void register(ServerLevel level, BlockPos pos, Object node) {
        if (level == null || pos == null || node == null) return;
        synchronized (BLOCK_NODES) {
            BLOCK_NODES.computeIfAbsent(level, k -> new HashMap<>()).put(pos.immutable(), node);
        }
    }

    public static void unregister(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return;
        synchronized (BLOCK_NODES) {
            Map<BlockPos, Object> map = BLOCK_NODES.get(level);
            if (map != null) map.remove(pos);
        }
    }

    public static Object at(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return null;
        synchronized (BLOCK_NODES) {
            Map<BlockPos, Object> map = BLOCK_NODES.get(level);
            return map != null ? map.get(pos) : null;
        }
    }

    public static Source sourceAt(ServerLevel level, BlockPos pos) {
        return at(level, pos) instanceof Source s ? s : null;
    }

    public static Sink sinkAt(ServerLevel level, BlockPos pos) {
        return at(level, pos) instanceof Sink s ? s : null;
    }

    public static Store storeAt(ServerLevel level, BlockPos pos) {
        return at(level, pos) instanceof Store s ? s : null;
    }

    public static void register(RigidBody body, Object node) {
        if (body == null || node == null) return;
        BODY_NODES.put(body, node);
    }

    public static void unregister(RigidBody body) {
        if (body == null) return;
        BODY_NODES.remove(body);
    }

    public static Object on(RigidBody body) {
        return body == null ? null : BODY_NODES.get(body);
    }

    public static Source sourceOn(RigidBody body) {
        return on(body) instanceof Source s ? s : null;
    }

    public static Sink sinkOn(RigidBody body) {
        return on(body) instanceof Sink s ? s : null;
    }

    public static Store storeOn(RigidBody body) {
        return on(body) instanceof Store s ? s : null;
    }

    // ---- 能量搬运 ----

    /**
     * 在任意供给端与接收端之间搬运能量（同类或显式指定转换效率）。
     *
     * @return 实际写入接收端的能量（焦耳 {@code J}）
     */
    public static double transfer(Source from, Sink to, double maxWatts, double dt, double efficiency) {
        if (from == null || to == null || maxWatts <= 0 || dt <= 0 || efficiency <= 0) return 0.0;
        double eff = Math.min(1.0, efficiency);
        double drawn = from.supply(maxWatts, dt);
        if (drawn <= 0) return 0.0;
        double accepted = to.accept(drawn * eff);
        double unused = drawn - accepted / eff;
        if (unused > 1e-9 && from instanceof Store store) {
            store.accept(unused);
        }
        return accepted;
    }

    /** 同类能源直连搬运（效率 100%）。 */
    public static double transfer(Source from, Sink to, double maxWatts, double dt) {
        if (from == null || to == null || !from.type().equals(to.type())) return 0.0;
        return transfer(from, to, maxWatts, dt, 1.0);
    }
}
