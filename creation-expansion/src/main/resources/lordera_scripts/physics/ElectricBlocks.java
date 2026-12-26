package creation.physics;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import core.electric.ElectricGrid;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;

/**
 * 电力与电磁系统的全部具体方块元件（归属创造附属，向主模组 {@link ElectricGrid} 底座登记角色）。
 */
@Script(defaultOn = true)
public final class ElectricBlocks extends RuleScript {
    public static final String NS = "lordera_creation:";

    private static final double[] BATTERY_VOLTS = {0.0, 12.0, 24.0, 48.0};
    private static final double[] TRANS_RATIOS = {4.0, 10.0, 0.25, 0.10};

    public static double batteryVoltage(int stage) {
        return BATTERY_VOLTS[Math.clamp(stage, 0, BATTERY_VOLTS.length - 1)];
    }

    public static double transformerRatio(int stage) {
        return TRANS_RATIOS[Math.clamp(stage, 0, TRANS_RATIOS.length - 1)];
    }

    /** 1. 铜导线块：低阻 0.05 Ω，自动与相邻电路方块及金属块连通。 */
    public static final ScriptBlock WIRE = ScriptBlock.define(NS + "copper_wire_block")
            .cube("minecraft:block/copper_block")
            .shape(5, 5, 5, 11, 11, 11)
            .hardness(1.0F).sound("copper")
            .onPlace((s, l, p) -> { if (l instanceof ServerLevel sl) ElectricGrid.register(sl, p); })
            .onBreak((s, l, p, pl) -> { if (l instanceof ServerLevel sl) ElectricGrid.unregister(sl, p); });

    /** 2. 蓄电池方块：stage 0=关, 1=12V, 2=24V, 3=48V，右键切换档位，带真实充放电储能。 */
    public static final ScriptBlock BATTERY = battery();

    private static ScriptBlock battery() {
        var b = ScriptBlock.define(NS + "battery_block")
                .cube("minecraft:block/copper_block", "minecraft:block/redstone_lamp", "minecraft:block/iron_block")
                .hardness(2.5F).sound("metal")
                .onPlace((s, l, p) -> {
                    if (l instanceof ServerLevel sl) {
                        ScriptBlock.setStage(sl, p, 2);
                        ElectricGrid.register(sl, p);
                    }
                })
                .onBreak((s, l, p, pl) -> { if (l instanceof ServerLevel sl) ElectricGrid.unregister(sl, p); })
                .onUse((s, l, p, pl, hit) -> {
                    if (l instanceof ServerLevel sl) {
                        int next = (ScriptBlock.stageOf(s) + 1) % BATTERY_VOLTS.length;
                        ScriptBlock.setStage(sl, p, next);
                        ElectricGrid.register(sl, p);
                        double wh = ElectricGrid.batteryEnergy(sl, p) / 3600.0;
                        pl.displayClientMessage(Component.translatable("message.lordera_creation.electric.battery",
                                String.format("%.0f", batteryVoltage(next)), String.format("%.1f", wh)), true);
                        sl.playSound(null, p, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, 0.8F + next * 0.15F);
                    }
                    return InteractionResult.SUCCESS;
                });
        b.stage(1, s -> s.cube("minecraft:block/copper_block", "minecraft:block/lime_concrete", "minecraft:block/iron_block").light(5));
        b.stage(2, s -> s.cube("minecraft:block/copper_block", "minecraft:block/yellow_concrete", "minecraft:block/iron_block").light(9));
        b.stage(3, s -> s.cube("minecraft:block/copper_block", "minecraft:block/orange_concrete", "minecraft:block/iron_block").emissive().light(13));
        return b;
    }

    /** 3. 电容器方块（0.5 F）：向后欧拉伴随模型，稳压或瞬时脉冲放电。 */
    public static final ScriptBlock CAPACITOR = ScriptBlock.define(NS + "capacitor_block")
            .cube("minecraft:block/iron_block", "minecraft:block/cyan_terracotta", "minecraft:block/iron_block")
            .hardness(2.0F).sound("metal")
            .onPlace((s, l, p) -> { if (l instanceof ServerLevel sl) ElectricGrid.register(sl, p); })
            .onBreak((s, l, p, pl) -> { if (l instanceof ServerLevel sl) ElectricGrid.unregister(sl, p); })
            .onUse((s, l, p, pl, hit) -> {
                if (l instanceof ServerLevel sl) {
                    double v = ElectricGrid.capacitorVoltage(sl, p);
                    double j = 0.5 * 0.5 * v * v;
                    pl.displayClientMessage(Component.translatable("message.lordera_creation.electric.capacitor",
                            String.format("%.1f", v), String.format("%.1f", j)), true);
                }
                return InteractionResult.SUCCESS;
            });

    /** 4. 电闸开关方块：stage 0=断开, 1=闭合，右键切换，红石有信号自动闭合。 */
    public static final ScriptBlock SWITCH = breakerSwitch();

    private static ScriptBlock breakerSwitch() {
        var b = ScriptBlock.define(NS + "switch_block")
                .cube("minecraft:block/red_concrete")
                .hardness(1.5F).sound("metal")
                .onPlace((s, l, p) -> { if (l instanceof ServerLevel sl) ElectricGrid.register(sl, p); })
                .onBreak((s, l, p, pl) -> { if (l instanceof ServerLevel sl) ElectricGrid.unregister(sl, p); })
                .onNeighbor((s, l, p, power) -> {
                    if (l instanceof ServerLevel sl && power > 0 && ScriptBlock.stageOf(s) == 0) {
                        ScriptBlock.setStage(sl, p, 1);
                        ElectricGrid.register(sl, p);
                    }
                })
                .onUse((s, l, p, pl, hit) -> {
                    if (l instanceof ServerLevel sl) {
                        int next = 1 - ScriptBlock.stageOf(s);
                        ScriptBlock.setStage(sl, p, next);
                        ElectricGrid.register(sl, p);
                        pl.displayClientMessage(Component.translatable(next == 1
                                ? "message.lordera_creation.electric.switch_on"
                                : "message.lordera_creation.electric.switch_off"), true);
                        sl.playSound(null, p, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, next == 1 ? 1.1F : 0.7F);
                    }
                    return InteractionResult.SUCCESS;
                });
        b.stage(1, s -> s.cube("minecraft:block/lime_concrete").light(6));
        return b;
    }

    /** 5. 保险丝方块：额定 15 A，过流自动熔断保护电路；右键更换新丝。 */
    public static final ScriptBlock FUSE = fuse();

    private static ScriptBlock fuse() {
        var b = ScriptBlock.define(NS + "fuse_block")
                .cube("minecraft:block/glass")
                .translucent()
                .hardness(0.8F).sound("glass")
                .onPlace((s, l, p) -> { if (l instanceof ServerLevel sl) ElectricGrid.register(sl, p); })
                .onBreak((s, l, p, pl) -> { if (l instanceof ServerLevel sl) ElectricGrid.unregister(sl, p); })
                .onUse((s, l, p, pl, hit) -> {
                    if (l instanceof ServerLevel sl && ScriptBlock.stageOf(s) == 1) {
                        ScriptBlock.setStage(sl, p, 0);
                        ElectricGrid.register(sl, p);
                        pl.displayClientMessage(Component.translatable("message.lordera_creation.electric.fuse_reset"), true);
                        sl.playSound(null, p, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.5F, 1.4F);
                    }
                    return InteractionResult.SUCCESS;
                });
        b.stage(1, s -> s.cube("minecraft:block/tinted_glass"));
        return b;
    }

    /** 6. 变压器方块：右键切换 1:4 升压 / 1:10 高压 / 4:1 降压 / 10:1 低压，功率守恒。 */
    public static final ScriptBlock TRANSFORMER = transformer();

    private static ScriptBlock transformer() {
        var b = ScriptBlock.define(NS + "transformer_block")
                .cube("minecraft:block/copper_grate", "minecraft:block/copper_block", "minecraft:block/iron_block")
                .hardness(3.0F).sound("copper")
                .onPlace((s, l, p) -> { if (l instanceof ServerLevel sl) ElectricGrid.register(sl, p); })
                .onBreak((s, l, p, pl) -> { if (l instanceof ServerLevel sl) ElectricGrid.unregister(sl, p); })
                .onUse((s, l, p, pl, hit) -> {
                    if (l instanceof ServerLevel sl) {
                        int next = (ScriptBlock.stageOf(s) + 1) % TRANS_RATIOS.length;
                        ScriptBlock.setStage(sl, p, next);
                        ElectricGrid.register(sl, p);
                        pl.displayClientMessage(Component.translatable("message.lordera_creation.electric.transformer",
                                String.format("%.2fx", transformerRatio(next))), true);
                        sl.playSound(null, p, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, 1.0F);
                    }
                    return InteractionResult.SUCCESS;
                });
        for (int i = 1; i < TRANS_RATIOS.length; i++) {
            b.stage(i, s -> s.cube("minecraft:block/oxidized_copper_grate", "minecraft:block/copper_block", "minecraft:block/iron_block"));
        }
        return b;
    }

    /** 7. 电灯方块（12 Ω）：按实时电功率自动分 4 档发光。 */
    public static final ScriptBlock LAMP = lamp();

    private static ScriptBlock lamp() {
        var b = ScriptBlock.define(NS + "lamp_block")
                .cube("minecraft:block/redstone_lamp")
                .hardness(1.0F).sound("glass")
                .onPlace((s, l, p) -> { if (l instanceof ServerLevel sl) ElectricGrid.register(sl, p); })
                .onBreak((s, l, p, pl) -> { if (l instanceof ServerLevel sl) ElectricGrid.unregister(sl, p); });
        b.stage(1, s -> s.cube("minecraft:block/redstone_lamp_on").light(7));
        b.stage(2, s -> s.cube("minecraft:block/redstone_lamp_on").emissive().light(12));
        b.stage(3, s -> s.cube("minecraft:block/ochre_froglight_side").emissive().light(15));
        return b;
    }

    /** 8. 电热丝方块（4 Ω）：将 I²R 电能高效转为 Heat 热能。 */
    public static final ScriptBlock HEATER = heater();

    private static ScriptBlock heater() {
        var b = ScriptBlock.define(NS + "heater_block")
                .cube("minecraft:block/blast_furnace_side")
                .hardness(2.0F).sound("metal")
                .onPlace((s, l, p) -> { if (l instanceof ServerLevel sl) ElectricGrid.register(sl, p); })
                .onBreak((s, l, p, pl) -> { if (l instanceof ServerLevel sl) ElectricGrid.unregister(sl, p); });
        b.stage(1, s -> s.cube("minecraft:block/magma").light(7));
        b.stage(2, s -> s.cube("minecraft:block/magma").emissive().light(13));
        return b;
    }

    /** 9. 电磁线圈方块（6 Ω）：按有向电流 I 产生可反转 N/S 极的 Magnets 磁场。 */
    public static final ScriptBlock COIL = coil();

    private static ScriptBlock coil() {
        var b = ScriptBlock.define(NS + "coil_block")
                .cube("minecraft:block/copper_block", "minecraft:block/chiseled_copper", "minecraft:block/copper_block")
                .hardness(2.5F).sound("copper")
                .onPlace((s, l, p) -> { if (l instanceof ServerLevel sl) ElectricGrid.register(sl, p); })
                .onBreak((s, l, p, pl) -> { if (l instanceof ServerLevel sl) ElectricGrid.unregister(sl, p); });
        b.stage(1, s -> s.cube("minecraft:block/copper_bulb_lit", "minecraft:block/chiseled_copper", "minecraft:block/copper_bulb_lit").emissive().light(10));
        return b;
    }

    /** 10. 电风扇 / 电动推进器方块（8 Ω）：通电吹风推物，拼在车/船上直接提供推力。 */
    public static final ScriptBlock FAN = fan();

    private static ScriptBlock fan() {
        var b = ScriptBlock.define(NS + "fan_block")
                .cube("minecraft:block/iron_block", "minecraft:block/crafter_top", "minecraft:block/iron_block")
                .hardness(2.0F).sound("metal")
                .onPlace((s, l, p) -> { if (l instanceof ServerLevel sl) ElectricGrid.register(sl, p); })
                .onBreak((s, l, p, pl) -> { if (l instanceof ServerLevel sl) ElectricGrid.unregister(sl, p); });
        b.stage(1, s -> s.cube("minecraft:block/iron_block", "minecraft:block/crafter_top_triggered", "minecraft:block/iron_block").light(6));
        return b;
    }

    /** 11. 接地极方块：固定 0 V 参考地。 */
    public static final ScriptBlock GROUND = ScriptBlock.define(NS + "ground_block")
            .cube("minecraft:block/lightning_rod")
            .hardness(2.0F).sound("copper")
            .onPlace((s, l, p) -> { if (l instanceof ServerLevel sl) ElectricGrid.register(sl, p); })
            .onBreak((s, l, p, pl) -> { if (l instanceof ServerLevel sl) ElectricGrid.unregister(sl, p); });

    static {
        ElectricGrid.bind(WIRE, ElectricGrid.Role.WIRE, 0.05, null);
        ElectricGrid.bind(BATTERY, ElectricGrid.Role.BATTERY, 0.20, ElectricBlocks::batteryVoltage);
        ElectricGrid.bind(CAPACITOR, ElectricGrid.Role.CAPACITOR, 0.5, null);
        ElectricGrid.bind(SWITCH, ElectricGrid.Role.SWITCH, 0.02, null);
        ElectricGrid.bind(FUSE, ElectricGrid.Role.FUSE, 15.0, null);
        ElectricGrid.bind(TRANSFORMER, ElectricGrid.Role.TRANSFORMER, 0.08, ElectricBlocks::transformerRatio);
        ElectricGrid.bind(LAMP, ElectricGrid.Role.LAMP, 12.0, null);
        ElectricGrid.bind(HEATER, ElectricGrid.Role.HEATER, 4.0, null);
        ElectricGrid.bind(COIL, ElectricGrid.Role.COIL, 6.0, null);
        ElectricGrid.bind(FAN, ElectricGrid.Role.FAN, 8.0, null);
        ElectricGrid.bind(GROUND, ElectricGrid.Role.GROUND, 0.02, null);
    }
}
