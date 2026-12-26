package creation.energy;

import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.script.ScriptPart;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * 通用燃料动力源组件（内燃机 / 蒸汽机 / 燃气轮机 / 燃油发电机）。
 * <p>
 * 从任意燃料 {@link Energy.Source} 抽能，按油门 {@link #throttle()} 与热效率 {@link #efficiency}
 * 转换为机械能或电能输出；未转化的部分记为废热，可直接调用 {@link #emitHeat} 注入世界热力系统。
 */
public class FuelEnginePart extends ScriptPart implements Energy.Source {
    private final Energy.Source fuel;
    private final Energy.Type outputType;
    public double maxOutputW;
    public double efficiency;
    public double idleBurnW;

    private double throttle;
    private double lastOutputW;
    private double lastWasteHeatW;
    private boolean running;

    public FuelEnginePart(Energy.Source fuel, Energy.Type outputType, double maxOutputW, double efficiency) {
        this.fuel = fuel;
        this.outputType = outputType;
        this.maxOutputW = Math.max(0.0, maxOutputW);
        this.efficiency = Math.clamp(efficiency, 0.05, 1.0);
    }

    /** 快捷构造：机械输出内燃机（默认热效率 35%）。 */
    public static FuelEnginePart combustion(Energy.Source fuel, double maxOutputW) {
        return new FuelEnginePart(fuel, Energy.Type.MECHANICAL, maxOutputW, 0.35);
    }

    /** 快捷构造：燃油发电机（默认效率 30%）。 */
    public static FuelEnginePart generator(Energy.Source fuel, double maxOutputW) {
        return new FuelEnginePart(fuel, Energy.Type.ELECTRIC, maxOutputW, 0.30);
    }

    public FuelEnginePart idleBurn(double watts) {
        this.idleBurnW = Math.max(0.0, watts);
        return this;
    }

    public double throttle() {
        return throttle;
    }

    public void throttle(double t) {
        this.throttle = Math.clamp(t, 0.0, 1.0);
    }

    public double lastOutputW() {
        return lastOutputW;
    }

    public double lastWasteHeatW() {
        return lastWasteHeatW;
    }

    public boolean running() {
        return running;
    }

    @Override
    public Energy.Type type() {
        return outputType;
    }

    @Override
    public double supply(double watts, double dt) {
        lastOutputW = 0.0;
        lastWasteHeatW = 0.0;
        running = false;
        if (fuel == null || dt <= 0 || maxOutputW <= 0) return 0.0;

        double capW = maxOutputW * throttle;
        double wantOutW = Math.min(Math.max(0.0, watts), capW);
        double wantFuelW = (wantOutW / efficiency) + (throttle > 0.01 ? idleBurnW : 0.0);
        if (wantFuelW <= 1e-9) return 0.0;

        double burnedJ = fuel.supply(wantFuelW, dt);
        if (burnedJ <= 1e-9) return 0.0;

        double actualFuelW = burnedJ / dt;
        double usableFuelW = Math.max(0.0, actualFuelW - (throttle > 0.01 ? idleBurnW : 0.0));
        double outW = Math.min(wantOutW, usableFuelW * efficiency);
        lastOutputW = outW;
        lastWasteHeatW = Math.max(0.0, actualFuelW - outW);
        running = true;
        return outW * dt;
    }

    /** 将本步产生的废热注入方块热力系统（可选，按需调用）。 */
    public void emitHeat(ServerLevel level, BlockPos pos, double dt, double degreesPerKJ) {
        if (lastWasteHeatW <= 0 || dt <= 0 || level == null || pos == null) return;
        double kj = (lastWasteHeatW * dt) / 1000.0;
        Heat.add(level, pos, kj * degreesPerKJ);
    }
}
