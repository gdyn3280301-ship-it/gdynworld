package creation.energy;

import com.gaodynasty.gdynworld.api.script.ScriptPart;

/**
 * 通用动力驱动 / 用电负载组件（旋翼电机、推进器、绞盘、加工机器、充能武器等）。
 * <p>
 * 负责按需求功率从 {@link Energy.Source} 抽取能量，并输出平滑的负载系数 {@code loadFactor ∈ [0, 1]}：
 * 供能不足时自动按比例降功率（掉转速、减推力、慢加工），而不是生硬断电。
 */
public class PowerDrivePart extends ScriptPart {
    public record Result(double loadFactor, double effectiveW, double wasteHeatW) {
        public static final Result IDLE = new Result(0.0, 0.0, 0.0);
    }

    private Energy.Source source;
    public double ratedW;
    public double efficiency;
    private Result last = Result.IDLE;

    public PowerDrivePart(Energy.Source source, double ratedW, double efficiency) {
        this.source = source;
        this.ratedW = Math.max(0.0, ratedW);
        this.efficiency = Math.clamp(efficiency, 0.05, 1.0);
    }

    public static PowerDrivePart motor(Energy.Source source, double ratedW) {
        return new PowerDrivePart(source, ratedW, 0.85);
    }

    public void source(Energy.Source source) {
        this.source = source;
    }

    public Energy.Source source() {
        return source;
    }

    public Result last() {
        return last;
    }

    /** 按油门/负载比 {@code demandRatio ∈ [0, 1]} 驱动一步。 */
    public Result driveRatio(double demandRatio, double dt) {
        return drive(ratedW * Math.clamp(demandRatio, 0.0, 1.0), dt);
    }

    /** 按指定目标输入功率（瓦特）驱动一步。 */
    public Result drive(double demandW, double dt) {
        if (source == null || demandW <= 1e-9 || dt <= 0) {
            last = Result.IDLE;
            return last;
        }
        double wantW = Math.min(demandW, ratedW > 0 ? ratedW : demandW);
        double gotJ = source.supply(wantW, dt);
        double gotW = gotJ / dt;
        double factor = Math.clamp(gotW / wantW, 0.0, 1.0);
        double effW = gotW * efficiency;
        double heatW = Math.max(0.0, gotW - effW);
        last = new Result(factor, effW, heatW);
        return last;
    }
}
