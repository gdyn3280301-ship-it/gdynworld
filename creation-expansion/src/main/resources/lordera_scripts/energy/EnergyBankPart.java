package creation.energy;

import com.gaodynasty.gdynworld.api.script.ScriptPart;
import net.minecraft.nbt.CompoundTag;

/**
 * 通用储能组件（电池 / 油箱 / 飞轮 / 魔力池）。
 * <p>
 * 可直接作为字段组合进任意 {@code RuleScript}、{@code BuildingScript}、{@code NpcScript}、{@code BodyScript}
 * 或普通 Java 类中复用：
 * <pre>{@code
 * final EnergyBankPart battery = new EnergyBankPart(Energy.Type.ELECTRIC, 50_000, 2_000, 4_000);
 * final EnergyBankPart fuelTank = EnergyBankPart.fuelTank(200_000);
 * }</pre>
 */
public class EnergyBankPart extends ScriptPart implements Energy.Store {
    private final Energy.Type type;
    private double capacity;
    private double maxChargeW;
    private double maxDischargeW;
    private double leakW;
    private double stored;

    public EnergyBankPart(Energy.Type type, double capacity, double maxChargeW, double maxDischargeW) {
        this.type = type;
        this.capacity = Math.max(0.0, capacity);
        this.maxChargeW = Math.max(0.0, maxChargeW);
        this.maxDischargeW = Math.max(0.0, maxDischargeW);
    }

    /** 快捷构造：电池（默认满电）。 */
    public static EnergyBankPart battery(double capacityJ, double maxPowerW) {
        return new EnergyBankPart(Energy.Type.ELECTRIC, capacityJ, maxPowerW, maxPowerW).fill();
    }

    /** 快捷构造：油箱（默认满油，不限加注速率）。 */
    public static EnergyBankPart fuelTank(double capacityJ) {
        return new EnergyBankPart(Energy.Type.FUEL, capacityJ, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY).fill();
    }

    public EnergyBankPart leak(double leakWatts) {
        this.leakW = Math.max(0.0, leakWatts);
        return this;
    }

    public EnergyBankPart fill() {
        this.stored = this.capacity;
        return this;
    }

    public EnergyBankPart set(double joules) {
        this.stored = Math.clamp(joules, 0.0, capacity);
        return this;
    }

    public EnergyBankPart capacity(double capacityJ) {
        this.capacity = Math.max(0.0, capacityJ);
        this.stored = Math.min(this.stored, this.capacity);
        return this;
    }

    @Override
    public Energy.Type type() {
        return type;
    }

    @Override
    public double stored() {
        return stored;
    }

    @Override
    public double capacity() {
        return capacity;
    }

    @Override
    public double supply(double watts, double dt) {
        if (watts <= 0 || dt <= 0 || stored <= 0) return 0.0;
        double rate = Math.min(watts, maxDischargeW);
        double want = rate * dt;
        double out = Math.min(stored, want);
        stored -= out;
        return out;
    }

    @Override
    public double accept(double joules) {
        if (joules <= 0 || stored >= capacity) return 0.0;
        double space = capacity - stored;
        double in = Math.min(space, joules);
        stored += in;
        return in;
    }

    /** 按充电功率上限注入（适用于带充放限流的电池/电容）。 */
    public double charge(double watts, double dt) {
        if (watts <= 0 || dt <= 0) return 0.0;
        return accept(Math.min(watts, maxChargeW) * dt);
    }

    /** 自然漏电/挥发损耗。 */
    public void tickLeak(double dt) {
        if (leakW > 0 && dt > 0 && stored > 0) {
            stored = Math.max(0.0, stored - leakW * dt);
        }
    }

    /** 持久化到任意 NBT（作为存档契约）。 */
    public void save(CompoundTag tag, String key) {
        tag.putDouble(key, stored);
    }

    public void load(CompoundTag tag, String key) {
        if (tag.contains(key)) set(tag.getDouble(key));
    }
}
