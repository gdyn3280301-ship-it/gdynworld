package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.script.BlockPorts;
import com.gaodynasty.gdynworld.api.script.client.ClientDelta;
import com.gaodynasty.lordera.creation.CreationExpansion;
import com.gaodynasty.lordera.creation.block.ElectricMachines;
import com.gaodynasty.lordera.creation.block.ElectricMeterState;
import com.gaodynasty.lordera.creation.block.IndustrialMachines;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Create（机械动力）护目镜风格准星实时信息卡：
 * 准星对准任意传动件或电气设备时，在屏幕右侧优雅浮现半透明深色面板，
 * 实时展示设备名称、转速/旋向、电压/变比/开关状态与快捷交互提示。
 */
@EventBusSubscriber(modid = CreationExpansion.MOD_ID, value = Dist.CLIENT)
public final class KineticElectricHud {
    private static final double[] BATTERY_VOLTS = {0.0, 12.0, 24.0, 48.0};
    private static final double[] CREATIVE_VOLTS = {12.0, 48.0, 220.0, 1000.0};
    private static final String[] TRANS_LABELS = {"1:4 (升压)", "1:10 (高压)", "4:1 (降压)", "10:1 (降压)"};

    private KineticElectricHud() {}

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.screen != null || mc.options.hideGui) return;
        if (!(mc.hitResult instanceof BlockHitResult bhr) || bhr.getType() != HitResult.Type.BLOCK) return;

        BlockPos pos = bhr.getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        Block block = state.getBlock();

        List<Component> lines = buildLines(pos, state, block, bhr.getLocation());
        String table="lordera_creation:machine_reading";
        float volts=ClientDelta.get(table,pos,0,Float.NaN);
        if (Float.isFinite(volts) && block != ElectricMachines.ELECTRIC_METER.get()) {
            lines.add(Component.translatable("hud.lordera_creation.machine_reading",
                    String.format(java.util.Locale.ROOT,"%.1f",volts),
                    String.format(java.util.Locale.ROOT,"%.2f",ClientDelta.get(table,pos,1,0)),
                    String.format(java.util.Locale.ROOT,"%.1f",ClientDelta.get(table,pos,2,0)))
                    .withStyle(ChatFormatting.AQUA));
        }
        if (lines.isEmpty()) return;

        GuiGraphics gg = event.getGuiGraphics();
        Font font = mc.font;
        ItemStack icon = new ItemStack(block.asItem());

        int maxW = 0;
        for (Component c : lines) {
            maxW = Math.max(maxW, font.width(c));
        }

        int padX = 6;
        int padY = 5;
        int lineH = 10;
        int iconW = icon.isEmpty() ? 0 : 18;
        int boxW = padX * 2 + iconW + maxW;
        int boxH = padY * 2 + lines.size() * lineH;

        int sw = gg.guiWidth();
        int sh = gg.guiHeight();
        // 偏右下放置，彻底避开准星中心视野区，不挡接线和搭建
        int x = sw / 2 + 42;
        int y = sh / 2 + 24;
        if (x + boxW > sw - 8) x = sw - boxW - 8;
        if (y + boxH > sh - 28) y = sh - boxH - 28;

        // Create 经典深蓝黑半透明磨砂底（更轻透）+ 沉稳黄铜顶边
        gg.fill(x - 1, y - 1, x + boxW + 1, y + boxH + 1, 0x992C2E35);
        gg.fill(x, y, x + boxW, y + boxH, 0xB812141A);
        gg.fill(x, y, x + boxW, y + 1, 0xCC9C7A42);

        if (!icon.isEmpty()) {
            gg.renderFakeItem(icon, x + padX - 2, y + (boxH - 16) / 2);
        }

        int ty = y + padY + 1;
        for (int i = 0; i < lines.size(); i++) {
            gg.drawString(font, lines.get(i), x + padX + iconW, ty + i * lineH, 0xFFFFFF, true);
        }
    }

    private static Component aimedPoleLine(BlockPos pos, BlockState st, net.minecraft.world.phys.Vec3 hitLoc) {
        var ports = BlockPorts.of(st);
        if (ports.containsKey("s+") && ports.containsKey("s-") || ports.containsKey("g")) {
            net.minecraft.world.phys.Vec3 local = hitLoc.subtract(pos.getX(), pos.getY(), pos.getZ());
            String p = "+";
            double best = Double.POSITIVE_INFINITY;
            for (var e : ports.entrySet()) {
                double d = e.getValue().anchor().distanceToSqr(local);
                if (d < best) { best = d; p = e.getKey(); }
            }
            if ("g".equals(p)) return Component.literal("▸ 当前接头: 控制极 (G) 绿柱").withStyle(ChatFormatting.GREEN);
            if ("s+".equals(p)) return Component.literal("▸ 当前接头: 次级正极 (s+) 橙柱").withStyle(ChatFormatting.GOLD);
            if ("s-".equals(p)) return Component.literal("▸ 当前接头: 次级负极 (s-) 青柱").withStyle(ChatFormatting.AQUA);
            if ("-".equals(p)) return Component.literal("▸ 当前接头: 一次负极 (-) 蓝柱").withStyle(ChatFormatting.BLUE);
            return Component.literal("▸ 当前接头: 一次正极 (+) 红柱").withStyle(ChatFormatting.RED);
        }
        return "+".equals(BlockPorts.nearest(st,pos,hitLoc,"+","-"))
                ? Component.literal("● 当前接头: 正极 (+) 红柱").withStyle(ChatFormatting.RED)
                : Component.literal("● 当前接头: 负极 (-) 蓝柱").withStyle(ChatFormatting.AQUA);
    }

    private static List<Component> buildLines(BlockPos pos, BlockState st, Block b, net.minecraft.world.phys.Vec3 hitLoc) {
        List<Component> out = new ArrayList<>(4);

        // 1. 机械动力传动件
        if (b == IndustrialMachines.KINETIC_SHAFT.get()
                || b == IndustrialMachines.COGWHEEL.get()
                || b == IndustrialMachines.LARGE_COGWHEEL.get()
                || b == IndustrialMachines.GEARBOX.get()
                || b == IndustrialMachines.GEARSHIFT.get()
                || b == IndustrialMachines.ENCASED_CHAIN_DRIVE.get()
                || b == IndustrialMachines.CREATIVE_MOTOR.get()
                || b == IndustrialMachines.KINETIC_CLUTCH.get()
                || b == IndustrialMachines.HAND_CRANK.get()
                || b == IndustrialMachines.MILLSTONE.get()
                || b == IndustrialMachines.WATER_WHEEL.get()
                || b == IndustrialMachines.WIND_ROTOR.get()
                || b == IndustrialMachines.STEAM_ENGINE.get()) {

            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            double rad = ClientDelta.get("lordera_creation:shaft_speed",pos,0,0);
            double rpm = Math.abs(rad) * 60.0 / (Math.PI * 2.0);
            if (rpm > 0.05) {
                String dir = rad >= 0 ? "正转" : "反转";
                out.add(Component.literal(String.format("转速: %.1f RPM (%s)", rpm, dir)).withStyle(ChatFormatting.AQUA));
            } else {
                out.add(Component.literal("转速: 0.0 RPM (静止)").withStyle(ChatFormatting.GRAY));
            }
            if (st.hasProperty(BlockStateProperties.FACING)) {
                Direction f = st.getValue(BlockStateProperties.FACING);
                out.add(Component.literal("轴向: " + f.getAxis().getName().toUpperCase() + " (" + f.getName() + ")")
                        .withStyle(ChatFormatting.DARK_GRAY));
            }
            if (b == IndustrialMachines.CREATIVE_MOTOR.get()) {
                out.add(Component.literal("右键切换转速 · 潜行右键反转").withStyle(ChatFormatting.YELLOW));
            } else if (b == IndustrialMachines.KINETIC_CLUTCH.get()) {
                boolean eng = st.hasProperty(BlockStateProperties.POWERED) && st.getValue(BlockStateProperties.POWERED);
                out.add(Component.literal(eng ? "状态: 离合断开" : "状态: 啮合传动")
                        .withStyle(eng ? ChatFormatting.RED : ChatFormatting.GREEN));
            }
            return out;
        }

        // 2. 电气设备
        if (b == ElectricMachines.CREATIVE_POWER_SOURCE.get()) {
            int mode = st.getValue(ElectricMachines.MODE);
            out.add(b.getName().copy().withStyle(ChatFormatting.LIGHT_PURPLE));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(String.format("输出电压: %.0f V (无限直流)", CREATIVE_VOLTS[mode])).withStyle(ChatFormatting.YELLOW));
            out.add(Component.literal("空手右键切档 · 铜卷轴拉线").withStyle(ChatFormatting.GRAY));
            return out;
        }
        if (b == ElectricMachines.BATTERY_BOX.get()) {
            int mode = st.getValue(ElectricMachines.MODE);
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(String.format("输出档位: %.0f V 直流", BATTERY_VOLTS[mode]))
                    .withStyle(mode == 0 ? ChatFormatting.GRAY : ChatFormatting.GREEN));
            out.add(Component.literal("右键切换 0V / 12V / 24V / 48V").withStyle(ChatFormatting.DARK_GRAY));
            return out;
        }
        if (b == ElectricMachines.DYNAMO.get()) {
            boolean lit = st.getValue(BlockStateProperties.LIT);
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(lit ? "状态: 发电中 (36 V)" : "状态: 未接入旋转动力")
                    .withStyle(lit ? ChatFormatting.GREEN : ChatFormatting.RED));
            out.add(Component.literal("贴接水车/蒸汽机/传动轴发电").withStyle(ChatFormatting.GRAY));
            return out;
        }
        if (b == ElectricMachines.ELECTRIC_MOTOR.get()) {
            boolean lit = st.getValue(BlockStateProperties.LIT);
            float mv = ClientDelta.get("lordera_creation:machine_reading", pos, 0, 0f);
            float mp = Math.abs(ClientDelta.get("lordera_creation:machine_reading", pos, 2, 0f));
            float mHeat = ClientDelta.get("lordera_creation:machine_reading", pos, 3, 0f);
            float absV = Math.abs(mv);
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            if (mHeat < -0.5f) {
                out.add(Component.literal("状态: ✖ 线圈已烧毁 (断路停转)").withStyle(ChatFormatting.RED));
                out.add(Component.literal("持黄铜扳手右键检修重绕线圈").withStyle(ChatFormatting.YELLOW));
            } else if (lit) {
                boolean rev = mv < -1.0f;
                String zone = absV > 65f ? "⚠ 超压飙速" : (absV < 14f ? "欠压吃力" : "正常运转");
                String dir = rev ? "反转(反接)" : "正转";
                out.add(Component.literal(String.format("状态: %s · %s (%.1f V)", zone, dir, mv))
                        .withStyle(absV > 65f ? ChatFormatting.RED : (absV < 14f || rev ? ChatFormatting.YELLOW : ChatFormatting.GREEN)));
                if (mHeat > 0.12f) {
                    int pct = Math.min(99, Math.round(mHeat * 100f));
                    out.add(Component.literal(String.format("绕组过热: %d%%%s", pct, pct >= 65 ? " · 即将烧毁!" : ""))
                            .withStyle(pct >= 65 ? ChatFormatting.RED : ChatFormatting.GOLD));
                }
            } else {
                out.add(Component.literal("状态: 待机 (需红+蓝-接成闭合回路)").withStyle(ChatFormatting.GRAY));
            }
            out.add(Component.literal(String.format("功率: %.1f W / 额定 96~384 W (24~48V, 6Ω)", mp))
                    .withStyle(mp > 700f ? ChatFormatting.RED : ChatFormatting.AQUA));
            out.add(Component.literal("极性敏感: 正接正转 · 反接倒转").withStyle(ChatFormatting.DARK_GRAY));
            return out;
        }
        if (b == ElectricMachines.TRANSFORMER.get()) {
            int mode = st.getValue(ElectricMachines.MODE);
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal("变比档位: " + TRANS_LABELS[mode]).withStyle(ChatFormatting.YELLOW));
            out.add(Component.literal("右键切换升降压比例").withStyle(ChatFormatting.GRAY));
            return out;
        }
        if (b == ElectricMachines.KNIFE_SWITCH.get()) {
            boolean on = st.getValue(BlockStateProperties.POWERED);
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(Component.literal(on ? "闸刀: 闭合 (导通)" : "闸刀: 断开 (断电)")
                    .withStyle(on ? ChatFormatting.GREEN : ChatFormatting.RED));
            out.add(Component.literal("右键拉合开关").withStyle(ChatFormatting.GRAY));
            return out;
        }
        if (b == ElectricMachines.FUSE_BOX.get()) {
            boolean blown = st.getValue(ElectricMachines.BLOWN);
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(blown ? "保险丝: 已熔断 (需更换)" : "保险丝: 完好 (上限 12A)")
                    .withStyle(blown ? ChatFormatting.RED : ChatFormatting.GREEN));
            return out;
        }
        if (b == ElectricMachines.ELECTRIC_FURNACE.get() || b == ElectricMachines.INDUSTRIAL_LAMP.get()) {
            boolean lit = st.getValue(BlockStateProperties.LIT);
            boolean isLamp = b == ElectricMachines.INDUSTRIAL_LAMP.get();
            float pwr = Math.abs(ClientDelta.get("lordera_creation:machine_reading", pos, 2, 0f));
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(lit ? "供电状态: 通电运行中" : "供电状态: 未通电")
                    .withStyle(lit ? ChatFormatting.GREEN : ChatFormatting.GRAY));
            out.add(Component.literal(isLamp
                    ? String.format("功率: %.1f W / 额定 12~470 W (12~75V, 12Ω)", pwr)
                    : String.format("功率: %.1f W / 额定 144~576 W (24~48V, 4Ω)", pwr))
                    .withStyle(ChatFormatting.AQUA));
            return out;
        }
        if (b == ElectricMachines.RESISTOR_BOX.get()) {
            int mode = st.getValue(ElectricMachines.MODE);
            double[] ohms = {5.0, 20.0, 100.0, 500.0};
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(String.format("阻值档位: %.0f Ω (无极性)", ohms[Math.clamp(mode, 0, 3)])).withStyle(ChatFormatting.AQUA));
            out.add(Component.literal("空手点侧面切档 · 串联限流保护导线").withStyle(ChatFormatting.GRAY));
            return out;
        }
        if (b == ElectricMachines.HEATING_COIL.get()) {
            int heat = st.getValue(ElectricMachines.MODE);
            float pwr = Math.abs(ClientDelta.get("lordera_creation:machine_reading", pos, 2, 0f));
            String label = pwr >= 450f ? "⚠ 过度白炽闪亮!" : switch (Math.clamp(heat, 0, 3)) {
                case 1 -> "欠压微温 (暗红)";
                case 2 -> "正常炽热 (红热)";
                case 3 -> "高温白炽";
                default -> "常温 (未通电)";
            };
            ChatFormatting color = pwr >= 450f ? ChatFormatting.RED : switch (Math.clamp(heat, 0, 3)) {
                case 1 -> ChatFormatting.GOLD;
                case 2 -> ChatFormatting.RED;
                case 3 -> ChatFormatting.LIGHT_PURPLE;
                default -> ChatFormatting.GRAY;
            };
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal("发热状态: " + label).withStyle(color));
            out.add(Component.literal(String.format("功率: %.1f W / 额定 72~450 W (24~60V, 8Ω)", pwr))
                    .withStyle(pwr >= 450f ? ChatFormatting.RED : ChatFormatting.AQUA));
            out.add(Component.literal("无极性 (正反均可接)").withStyle(ChatFormatting.DARK_GRAY));
            return out;
        }
        if (b == ElectricMachines.ELECTRIC_BUZZER.get()) {
            boolean lit = st.getValue(BlockStateProperties.LIT);
            float bv = ClientDelta.get("lordera_creation:machine_reading", pos, 0, 0f);
            float bp = Math.abs(ClientDelta.get("lordera_creation:machine_reading", pos, 2, 0f));
            boolean reversed = !lit && bv <= -3.0f;
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            if (lit) {
                if (bv > 75f) out.add(Component.literal("状态: ⚠ 超压破音变形!").withStyle(ChatFormatting.RED));
                else if (bv < 11f) out.add(Component.literal("状态: 欠压虚弱低鸣").withStyle(ChatFormatting.GOLD));
                else out.add(Component.literal("状态: 正常蜂鸣 ♪").withStyle(ChatFormatting.YELLOW));
            } else if (reversed) {
                out.add(Component.literal("状态: 极性反接 (静音 · 红+需接高电位)").withStyle(ChatFormatting.RED));
            } else {
                out.add(Component.literal("状态: 静音待机 (需红+蓝-正向通电)").withStyle(ChatFormatting.GRAY));
            }
            out.add(Component.literal(String.format("功率: %.1f W / 额定 6~234 W (12~75V, 24Ω)", bp))
                    .withStyle(bv > 75f ? ChatFormatting.RED : ChatFormatting.AQUA));
            out.add(Component.literal("极性敏感 · 电压影响音调与失真").withStyle(ChatFormatting.DARK_GRAY));
            return out;
        }
        if (b == ElectricMachines.ELECTRIC_METER.get()) {
            ElectricMeterState.MeterReading r = ElectricMeterState.at(pos);
            int mMode = st.hasProperty(ElectricMachines.MODE) ? (st.getValue(ElectricMachines.MODE) % 3) : 0;
            String modeName = mMode == 1 ? "电压表 (V · 并联)" : (mMode == 2 ? "欧姆表 (Ω · 断电测阻)" : "电流表 (A · 串联)");
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal("测量档位: " + modeName + " (空手右键切档)").withStyle(ChatFormatting.YELLOW));
            if (r == null) {
                out.add(Component.literal("读数: 待接入电路").withStyle(ChatFormatting.GRAY));
                return out;
            }
            if (mMode == 2) {
                double ohms = r.energyKJ(); // 欧姆模式下 col3 传回实测阻值
                if (ohms < -1.5) {
                    out.add(Component.literal("阻值: ⚠ 检测到外部带电，请断电测阻！").withStyle(ChatFormatting.RED));
                } else if (ohms < -0.5) {
                    out.add(Component.literal("阻值: ∞ Ω (开路)").withStyle(ChatFormatting.GRAY));
                } else {
                    out.add(Component.literal(String.format("等效电阻: %.2f Ω", ohms)).withStyle(ChatFormatting.GREEN));
                }
                return out;
            }
            if (mMode == 1) {
                boolean rev = r.voltage() < -0.05;
                out.add(Component.literal(String.format("两端电压: %.2f V%s", r.voltage(), rev ? " [⇄ 反接]" : ""))
                        .withStyle(rev ? ChatFormatting.YELLOW : ChatFormatting.AQUA));
                out.add(Component.literal("高阻 100kΩ 并联测量 · 几乎不分流").withStyle(ChatFormatting.DARK_GRAY));
                return out;
            }
            boolean reversed = r.current() < -0.05;
            boolean forward = r.current() > 0.05;
            boolean overload = Math.abs(r.current()) > 35.0 || r.power() > 5000.0;
            out.add(Component.literal(String.format("电压: %.1f V  |  电流: %.2f A", r.voltage(), r.current()))
                    .withStyle(overload ? ChatFormatting.RED : (reversed ? ChatFormatting.YELLOW : ChatFormatting.AQUA)));
            if (forward) {
                out.add(Component.literal("电流方向: 红(+) ──▶ 蓝(-) [正向]").withStyle(ChatFormatting.GREEN));
            } else if (reversed) {
                out.add(Component.literal("电流方向: 蓝(-) ──▶ 红(+) [⇄ 反接]").withStyle(ChatFormatting.YELLOW));
            } else {
                out.add(Component.literal("电流方向: 无电流 (开路)").withStyle(ChatFormatting.GRAY));
            }
            out.add(Component.literal(String.format("功率: %.1f W%s  |  累计: %.2f kJ", r.power(), overload ? " ⚠ 过载!" : "", r.energyKJ()))
                    .withStyle(overload ? ChatFormatting.RED : ChatFormatting.YELLOW));
            return out;
        }
        if (b == ElectricMachines.CAPACITOR_BOX.get()) {
            double[] farads = {0.5, 1.0, 2.0, 5.0};
            int mode = st.getValue(ElectricMachines.MODE);
            float v = ClientDelta.get("lordera_creation:machine_reading", pos, 0, 0f);
            float a = ClientDelta.get("lordera_creation:machine_reading", pos, 1, 0f);
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(String.format("电容: %.1f F  |  端压: %.2f V  |  充放电: %.2f A",
                    farads[Math.clamp(mode, 0, 3)], v, a)).withStyle(ChatFormatting.AQUA));
            out.add(Component.literal("空手点侧面切档 · 串联电力电感可 LC 震荡").withStyle(ChatFormatting.GRAY));
            return out;
        }
        if (b == ElectricMachines.INDUCTOR_COIL.get()) {
            double[] henrys = {0.5, 1.0, 2.0, 5.0};
            int mode = st.getValue(ElectricMachines.MODE);
            float v = ClientDelta.get("lordera_creation:machine_reading", pos, 0, 0f);
            float a = ClientDelta.get("lordera_creation:machine_reading", pos, 1, 0f);
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(String.format("电感: %.1f H  |  电流: %.2f A  |  感生压: %.2f V",
                    henrys[Math.clamp(mode, 0, 3)], a, v)).withStyle(ChatFormatting.AQUA));
            out.add(Component.literal("空手点侧面切档 · 串联电力电容可 LC 震荡").withStyle(ChatFormatting.GRAY));
            return out;
        }
        if (b == ElectricMachines.INDUCTION_COOKER.get()) {
            boolean lit = st.getValue(BlockStateProperties.LIT);
            float p = Math.abs(ClientDelta.get("lordera_creation:machine_reading", pos, 2, 0f));
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(lit ? "状态: 电磁加热就绪 (右键放食物/矿石)" : "状态: 未通电 (需 ≥12V)")
                    .withStyle(lit ? ChatFormatting.GREEN : ChatFormatting.GRAY));
            out.add(Component.literal(String.format("功率: %.1f W / 额定 58~360 W (24~60V, 10Ω)", p)).withStyle(ChatFormatting.AQUA));
            return out;
        }
        if (b == ElectricMachines.COLD_STORAGE.get()) {
            boolean lit = st.getValue(BlockStateProperties.LIT);
            float p = Math.abs(ClientDelta.get("lordera_creation:machine_reading", pos, 2, 0f));
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(lit ? "状态: 热泵运转中 (前方制冷 · 背面排热)" : "状态: 待机 (需 ≥12V)")
                    .withStyle(lit ? ChatFormatting.AQUA : ChatFormatting.GRAY));
            out.add(Component.literal(String.format("功率: %.1f W / 额定 48~300 W (24~60V, 12Ω)", p)).withStyle(ChatFormatting.YELLOW));
            out.add(Component.literal("注意: 背面散热口切勿密闭，否则过热降效").withStyle(ChatFormatting.DARK_GRAY));
            return out;
        }
        if (b == ElectricMachines.ELECTRIC_STROBE.get()) {
            boolean lit = st.getValue(BlockStateProperties.LIT);
            float v = ClientDelta.get("lordera_creation:machine_reading", pos, 0, 0f);
            float p = Math.abs(ClientDelta.get("lordera_creation:machine_reading", pos, 2, 0f));
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(Math.abs(v) >= 10f ? String.format("状态: 脉冲闪烁中 (%.1f V)", v) : "状态: 待机 (需 ≥10V)")
                    .withStyle(lit ? ChatFormatting.YELLOW : ChatFormatting.GRAY));
            out.add(Component.literal(String.format("功率: %.1f W / 额定 9~350 W (12~75V, 16Ω)", p)).withStyle(ChatFormatting.AQUA));
            return out;
        }
        if (b == ElectricMachines.ELECTRIC_RELAY.get()) {
            boolean closed = st.getValue(BlockStateProperties.LIT);
            boolean nc = (st.getValue(ElectricMachines.MODE) % 2) == 1;
            float gv = ClientDelta.get("lordera_creation:machine_reading", pos, 3, 0f);
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal("模式: " + (nc ? "常闭 NC (逻辑非门 NOT)" : "常开 NO (高电平导通)"))
                    .withStyle(nc ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.YELLOW));
            out.add(Component.literal(String.format("主通路: %s  |  控制极 G: %.1f V", closed ? "闭合导通" : "断开", gv))
                    .withStyle(closed ? ChatFormatting.GREEN : ChatFormatting.GRAY));
            out.add(Component.literal("控制极 ≥5V 或红石信号触发 · 空手右键切模式").withStyle(ChatFormatting.DARK_GRAY));
            return out;
        }
        if (b == ElectricMachines.ELECTRIC_DIODE.get()) {
            boolean fwd = st.getValue(BlockStateProperties.LIT);
            float v = ClientDelta.get("lordera_creation:machine_reading", pos, 0, 0f);
            float a = ClientDelta.get("lordera_creation:machine_reading", pos, 1, 0f);
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(fwd ? String.format("状态: 正向导通 (%.2f A)", a) : (v < -0.5f ? "状态: 反向截止 (阻断倒灌)" : "状态: 待机"))
                    .withStyle(fwd ? ChatFormatting.GREEN : (v < -0.5f ? ChatFormatting.RED : ChatFormatting.GRAY)));
            out.add(Component.literal("单向导通: 红(+)阳极进 ──▶ 蓝(-)阴极出").withStyle(ChatFormatting.DARK_GRAY));
            return out;
        }
        if (b == ElectricMachines.ELECTRIC_POTENTIOMETER.get()) {
            double[] ohms = {1, 3, 8, 15, 30, 60, 150, 400};
            int idx = (st.getValue(BlockStateProperties.LIT) ? 4 : 0) + Math.clamp(st.getValue(ElectricMachines.MODE), 0, 3);
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(String.format("当前阻值: %.0f Ω  (%d/8 档)", ohms[idx], idx + 1)).withStyle(ChatFormatting.AQUA));
            out.add(Component.literal("右键升阻 · 潜行右键降阻 · 无极性").withStyle(ChatFormatting.GRAY));
            return out;
        }
        if (b == ElectricMachines.CIRCUIT_BREAKER.get()) {
            double[] amps = {6, 12, 25, 50};
            boolean closed = st.getValue(BlockStateProperties.LIT);
            int m = Math.clamp(st.getValue(ElectricMachines.MODE), 0, 3);
            float a = Math.abs(ClientDelta.get("lordera_creation:machine_reading", pos, 1, 0f));
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(closed ? String.format("状态: 闭合供电 (%.1f / %.0f A)", a, amps[m]) : "状态: ✖ 已跳闸断开 (右键复位)")
                    .withStyle(closed ? ChatFormatting.GREEN : ChatFormatting.RED));
            out.add(Component.literal("潜行右键切换额定电流 (6/12/25/50A)").withStyle(ChatFormatting.GRAY));
            return out;
        }
        if (b == ElectricMachines.THERMISTOR_SENSOR.get()) {
            float t = ClientDelta.get("lordera_creation:machine_reading", pos, 2, 20f);
            float ohms = ClientDelta.get("lordera_creation:machine_reading", pos, 3, 500f);
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(String.format("感应温度: %.1f °C  |  实时阻值: %.1f Ω", t, ohms)).withStyle(ChatFormatting.AQUA));
            out.add(Component.literal("NTC 特性: 越热阻值越低 · 联动继电器做温控").withStyle(ChatFormatting.DARK_GRAY));
            return out;
        }
        if (b == ElectricMachines.PHOTOCELL_SENSOR.get()) {
            boolean nightMode = (st.getValue(ElectricMachines.MODE) % 2) == 1;
            float light = ClientDelta.get("lordera_creation:machine_reading", pos, 2, 0f);
            float ohms = ClientDelta.get("lordera_creation:machine_reading", pos, 3, 500f);
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal("模式: " + (nightMode ? "暗夜导通 (自动路灯)" : "白昼导通")).withStyle(ChatFormatting.YELLOW));
            out.add(Component.literal(String.format("环境亮度: %.0f  |  实时阻值: %.0f Ω", light, ohms)).withStyle(ChatFormatting.AQUA));
            return out;
        }
        if (b == ElectricMachines.TEG_GENERATOR.get()) {
            float v = ClientDelta.get("lordera_creation:machine_reading", pos, 0, 0f);
            float dt = ClientDelta.get("lordera_creation:machine_reading", pos, 2, 0f);
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(String.format("输出电压: %.1f V  |  前后温差: %.0f °C", v, dt))
                    .withStyle(v >= 3f ? ChatFormatting.GREEN : ChatFormatting.GRAY));
            out.add(Component.literal("一面贴热源(岩浆/炉) · 另一面贴冷源(冰/水)").withStyle(ChatFormatting.DARK_GRAY));
            return out;
        }
        if (b == ElectricMachines.SOLAR_PANEL.get()) {
            float v = ClientDelta.get("lordera_creation:machine_reading", pos, 0, 0f);
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(v >= 3f ? String.format("发电中: %.1f V (晴天正午最高 36V)", v) : "未发电 (需露天日照)")
                    .withStyle(v >= 3f ? ChatFormatting.GREEN : ChatFormatting.GRAY));
            return out;
        }
        if (b == ElectricMachines.ELECTROMAGNET_BLOCK.get()) {
            boolean lit = st.getValue(BlockStateProperties.LIT);
            float a = ClientDelta.get("lordera_creation:machine_reading", pos, 1, 0f);
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(lit ? String.format("励磁中: %.2f A (%s极朝前)", Math.abs(a), a >= 0 ? "N" : "S") : "待机 (未励磁)")
                    .withStyle(lit ? ChatFormatting.AQUA : ChatFormatting.GRAY));
            out.add(Component.literal("8Ω 强磁线圈 · 反接电流即可翻转 N/S 极").withStyle(ChatFormatting.DARK_GRAY));
            return out;
        }
        if (b == ElectricMachines.REDSTONE_BRIDGE.get()) {
            int pwr = st.getValue(BlockStateProperties.POWER);
            float v = Math.abs(ClientDelta.get("lordera_creation:machine_reading", pos, 0, 0f));
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(aimedPoleLine(pos, st, hitLoc));
            out.add(Component.literal(String.format("采样电压: %.1f V  ──▶  红石信号: %d / 15", v, pwr))
                    .withStyle(pwr > 0 ? ChatFormatting.RED : ChatFormatting.GRAY));
            return out;
        }
        if (b == ElectricMachines.INSULATED_CABLE.get()) {
            out.add(b.getName().copy().withStyle(ChatFormatting.GOLD));
            out.add(Component.literal("电路节点 · 可相邻直连或铜导线拉线").withStyle(ChatFormatting.GRAY));
            return out;
        }

        return out;
    }
}
