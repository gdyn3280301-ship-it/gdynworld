package creation.energy;

import com.gaodynasty.gdynworld.api.script.ScriptPart;
import core.electric.ElectricGrid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * 电网 ↔ 通用能源标准桥接组件。
 * <p>
 * 读取 {@link ElectricGrid#reading(ServerLevel, BlockPos)} 的实时电压/功率，
 * 将真实 MNA 直流电网接入 {@link Energy.Source} 规范：接上电线的任意机器、充电桩或载具
 * 都能直接用它给 {@link EnergyBankPart} 充电或驱动 {@link PowerDrivePart}。
 */
public class PowerGridBridgePart extends ScriptPart implements Energy.Source {
    private ServerLevel level;
    private BlockPos pos;
    public double loadOhms;
    public double maxDrawW;
    private double lastVoltage;
    private double lastAvailableW;

    public PowerGridBridgePart(double loadOhms, double maxDrawW) {
        this.loadOhms = Math.max(0.1, loadOhms);
        this.maxDrawW = Math.max(0.0, maxDrawW);
    }

    public PowerGridBridgePart bind(ServerLevel level, BlockPos pos) {
        this.level = level;
        this.pos = pos != null ? pos.immutable() : null;
        return this;
    }

    public double lastVoltage() {
        return lastVoltage;
    }

    public double lastAvailableW() {
        return lastAvailableW;
    }

    @Override
    public Energy.Type type() {
        return Energy.Type.ELECTRIC;
    }

    @Override
    public double supply(double watts, double dt) {
        lastVoltage = 0.0;
        lastAvailableW = 0.0;
        if (level == null || pos == null || watts <= 0 || dt <= 0) return 0.0;

        ElectricGrid.Reading r = ElectricGrid.reading(level, pos);
        if (r == null) return 0.0;

        lastVoltage = Math.abs(r.voltage);
        // 优先使用该格已计算的真实负载功率，若为纯母线/接线端则按等效负载电阻 V²/R 估算可用功率
        double availW = r.power > 1e-6 ? r.power : (lastVoltage * lastVoltage) / loadOhms;
        if (maxDrawW > 0) availW = Math.min(availW, maxDrawW);
        lastAvailableW = availW;

        double outW = Math.min(watts, availW);
        return outW * dt;
    }
}
