package core.chemistry;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 主模组内置化学与气体相变基础注册表骨架（与 {@code core.electric} / {@code core.fluid} / {@code core.wave} 同级并列底座）。
 * <p>
 * 负责统一物质物性（摩尔质量、可燃性、毒性、焓值）与化学反应契约（电解水、氢氧燃烧/燃料电池、干馏制煤气等），
 * 供热力学 {@code Heat}、气室 {@code AirRoom}、电路 {@code ElectricGrid} 与工业附属共享。
 */
@Script(defaultOn = true)
public final class ChemRegistry extends RuleScript {
    public enum Phase { SOLID, LIQUID, GAS }

    /** 基础化学物质定义。 */
    public record Substance(String id, double molarMass, double flammability, double toxicity,
                            double enthalpyKJ, Phase phase) {}

    /** 化学反应契约：deltaHKJ < 0 表示放热反应，> 0 表示吸热反应；minVolts > 0 表示电化学反应。 */
    public record Reaction(String id, Map<String, Double> reactants, Map<String, Double> products,
                           double minTempC, double minVolts, double deltaHKJ) {}

    private static final Map<String, Substance> SUBSTANCES = new HashMap<>();
    private static final Map<String, Reaction> REACTIONS = new HashMap<>();

    static {
        // 预置基础物质
        registerSubstance(new Substance("h2o", 18.0, 0.0, 0.0, -285.8, Phase.LIQUID));
        registerSubstance(new Substance("h2", 2.0, 1.0, 0.0, 0.0, Phase.GAS));
        registerSubstance(new Substance("o2", 32.0, 0.0, 0.0, 0.0, Phase.GAS));
        registerSubstance(new Substance("co", 28.0, 0.7, 0.9, -110.5, Phase.GAS));
        registerSubstance(new Substance("co2", 44.0, 0.0, 0.2, -393.5, Phase.GAS));
        registerSubstance(new Substance("syngas", 20.0, 0.85, 0.5, -180.0, Phase.GAS));

        // 预置三大工业核心反应契约
        registerReaction(new Reaction("electrolysis_water",
                Map.of("h2o", 2.0), Map.of("h2", 2.0, "o2", 1.0),
                0.0, 4.0, +571.6));
        registerReaction(new Reaction("hydrogen_combustion",
                Map.of("h2", 2.0, "o2", 1.0), Map.of("h2o", 2.0),
                500.0, 0.0, -571.6));
        registerReaction(new Reaction("coal_pyrolysis",
                Map.of("coal", 1.0), Map.of("coke", 1.0, "syngas", 0.5),
                650.0, 0.0, +120.0));
    }

    public static void registerSubstance(Substance s) {
        if (s != null) SUBSTANCES.put(s.id(), s);
    }

    public static void registerReaction(Reaction r) {
        if (r != null) REACTIONS.put(r.id(), r);
    }

    public static Substance substance(String id) {
        return SUBSTANCES.get(id);
    }

    public static Map<String, Reaction> reactions() {
        return Collections.unmodifiableMap(REACTIONS);
    }

    /** 按当前反应物、温度与外加电压匹配可发生的反应列表。 */
    public static List<Reaction> match(Map<String, Double> available, double tempC, double volts) {
        List<Reaction> out = new ArrayList<>();
        for (Reaction r : REACTIONS.values()) {
            if (tempC < r.minTempC() || Math.abs(volts) < r.minVolts()) continue;
            boolean ok = true;
            for (var e : r.reactants().entrySet()) {
                if (available.getOrDefault(e.getKey(), 0.0) < e.getValue()) {
                    ok = false;
                    break;
                }
            }
            if (ok) out.add(r);
        }
        return out;
    }

    @Override public void onAttach(MinecraftServer server) {}
    @Override public void onDetach(MinecraftServer server) {}
}
