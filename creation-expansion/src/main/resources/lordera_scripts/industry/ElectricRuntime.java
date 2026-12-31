package creation.industry;

import com.gaodynasty.gdynworld.api.script.PerLevel;

import static core.kit.States.*;
import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.api.script.WorldWatch;
import core.electric.ElectricGrid;
import creation.energy.Energy;
import creation.energy.EnergyBankPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.AABB;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * 时代 III 工业电气运行时（零动态槽，把 9 个正牌电气真方块接入 {@link ElectricGrid} MNA 求解器与 {@link Energy} 标准）。
 */
@Script(defaultOn = true)
public final class ElectricRuntime extends RuleScript {
    public static final ResourceLocation DYNAMO_ID = ResourceLocation.parse("lordera_creation:dynamo");
    public static final ResourceLocation MOTOR_ID = ResourceLocation.parse("lordera_creation:electric_motor");
    public static final ResourceLocation CABLE_ID = ResourceLocation.parse("lordera_creation:insulated_cable");
    public static final ResourceLocation BATTERY_ID = ResourceLocation.parse("lordera_creation:battery_box");
    public static final ResourceLocation SWITCH_ID = ResourceLocation.parse("lordera_creation:knife_switch");
    public static final ResourceLocation FUSE_ID = ResourceLocation.parse("lordera_creation:fuse_box");
    public static final ResourceLocation TRANSFORMER_ID = ResourceLocation.parse("lordera_creation:transformer");
    public static final ResourceLocation LAMP_ID = ResourceLocation.parse("lordera_creation:industrial_lamp");
    public static final ResourceLocation FURNACE_ID = ResourceLocation.parse("lordera_creation:electric_furnace");
    public static final ResourceLocation CREATIVE_POWER_ID = ResourceLocation.parse("lordera_creation:creative_power_source");
    public static final ResourceLocation RESISTOR_ID = ResourceLocation.parse("lordera_creation:resistor_box");
    public static final ResourceLocation HEATING_COIL_ID = ResourceLocation.parse("lordera_creation:heating_coil");
    public static final ResourceLocation BUZZER_ID = ResourceLocation.parse("lordera_creation:electric_buzzer");
    public static final ResourceLocation CAPACITOR_ID = ResourceLocation.parse("lordera_creation:capacitor_box");
    public static final ResourceLocation INDUCTOR_ID = ResourceLocation.parse("lordera_creation:inductor_coil");
    public static final ResourceLocation COOKER_ID = ResourceLocation.parse("lordera_creation:induction_cooker");
    public static final ResourceLocation COLD_STORAGE_ID = ResourceLocation.parse("lordera_creation:cold_storage");
    public static final ResourceLocation STROBE_ID = ResourceLocation.parse("lordera_creation:electric_strobe");
    public static final ResourceLocation RELAY_ID = ResourceLocation.parse("lordera_creation:electric_relay");
    public static final ResourceLocation DIODE_ID = ResourceLocation.parse("lordera_creation:electric_diode");
    public static final ResourceLocation POT_ID = ResourceLocation.parse("lordera_creation:electric_potentiometer");
    public static final ResourceLocation BREAKER_ID = ResourceLocation.parse("lordera_creation:circuit_breaker");
    public static final ResourceLocation THERMISTOR_ID = ResourceLocation.parse("lordera_creation:thermistor_sensor");
    public static final ResourceLocation PHOTOCELL_ID = ResourceLocation.parse("lordera_creation:photocell_sensor");
    public static final ResourceLocation TEG_ID = ResourceLocation.parse("lordera_creation:teg_generator");
    public static final ResourceLocation SOLAR_ID = ResourceLocation.parse("lordera_creation:solar_panel");
    public static final ResourceLocation ELECTROMAGNET_ID = ResourceLocation.parse("lordera_creation:electromagnet_block");
    public static final ResourceLocation REDSTONE_BRIDGE_ID = ResourceLocation.parse("lordera_creation:redstone_bridge");

    public static final double[] BATTERY_VOLTS = {0.0, 12.0, 24.0, 48.0};
    public static final double[] CREATIVE_VOLTS = {12.0, 48.0, 220.0, 1000.0};
    public static final double[] RESISTOR_OHMS = {5.0, 20.0, 100.0, 500.0};
    public static final double[] POT_OHMS = {1.0, 3.0, 8.0, 15.0, 30.0, 60.0, 150.0, 400.0};
    public static final double[] BREAKER_AMPS = {6.0, 12.0, 25.0, 50.0};
    public static final double[] CAPACITOR_FARADS = {0.5, 1.0, 2.0, 5.0};
    public static final double[] INDUCTOR_HENRYS = {0.5, 1.0, 2.0, 5.0};
    public static final double[] TRANS_RATIOS = {4.0, 10.0, 0.25, 0.1};
    public static final String[] TRANS_LABELS = {"1:4 (升压)", "1:10 (高压)", "4:1 (降压)", "10:1 (降压)"};

    private final MachineTelemetry readings = new MachineTelemetry("lordera_creation:machine_reading", 4);
    private int scanCooldown = 0;
    private int buzzTick = 0;
    private static final Map<ServerLevel, Set<BlockPos>> TRACKED =
            Collections.synchronizedMap(PerLevel.map());
    private static final Map<ServerLevel, Map<BlockPos, IndustryRuntime.MechanicalShaftSource>> MOTORS =
            Collections.synchronizedMap(PerLevel.map());
    private static final Map<ServerLevel, Map<BlockPos, Double>> MOTOR_HEAT =
            Collections.synchronizedMap(PerLevel.map());
    private static final Map<ServerLevel, Set<BlockPos>> MOTOR_BURNED =
            Collections.synchronizedMap(PerLevel.map());

    @Override
    public void onAttach(MinecraftServer server) {
        bindAll();
    }

    @Override
    public void onDetach(MinecraftServer server) {
        readings.close();
        TRACKED.clear();
        MOTORS.clear();
        MOTOR_HEAT.clear();
        MOTOR_BURNED.clear();
    }

    public static boolean isMotorBurned(ServerLevel level, BlockPos pos) {
        synchronized (MOTOR_BURNED) {
            Set<BlockPos> s = MOTOR_BURNED.get(level);
            return s != null && s.contains(pos);
        }
    }

    public static boolean repairMotor(ServerLevel level, ServerPlayer player, BlockPos pos) {
        BlockPos imm = pos.immutable();
        boolean wasBurned;
        synchronized (MOTOR_BURNED) {
            Set<BlockPos> s = MOTOR_BURNED.get(level);
            wasBurned = s != null && s.remove(imm);
        }
        synchronized (MOTOR_HEAT) {
            Map<BlockPos, Double> h = MOTOR_HEAT.get(level);
            if (h != null) h.remove(imm);
        }
        if (!wasBurned && !ElectricGrid.isFaulted(level, imm)) return false;
        ElectricGrid.setFaulted(level, imm, false);
        level.playSound(null, imm, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.55F, 1.45F);
        level.sendParticles(ParticleTypes.CRIT, imm.getX() + 0.5, imm.getY() + 0.8, imm.getZ() + 0.5,
                10, 0.25, 0.2, 0.25, 0.08);
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.lordera_creation.elec.motor_repaired"), true);
        return true;
    }

    public static void bindAll() {
        ElectricGrid.bindBlock(CABLE_ID.toString(), block(CABLE_ID), ElectricGrid.Role.WIRE, 0.02, null);
        ElectricGrid.bindBlock(BATTERY_ID.toString(), block(BATTERY_ID), ElectricGrid.Role.BATTERY, 0.15,
                st -> BATTERY_VOLTS[Math.clamp(intProp(st, "mode", 2), 0, 3)]);
        ElectricGrid.bindBlock(DYNAMO_ID.toString(), block(DYNAMO_ID), ElectricGrid.Role.BATTERY, 0.20,
                st -> boolProp(st, "lit", false) ? 36.0 : 0.0);
        ElectricGrid.bindBlock(SWITCH_ID.toString(), block(SWITCH_ID), ElectricGrid.Role.SWITCH, 0.02,
                st -> boolProp(st, "powered", true) ? 1.0 : 0.0);
        ElectricGrid.bindBlock(FUSE_ID.toString(), block(FUSE_ID), ElectricGrid.Role.FUSE, 12.0,
                st -> boolProp(st, "blown", false) ? 0.0 : 1.0);
        ElectricGrid.bindBlock(TRANSFORMER_ID.toString(), block(TRANSFORMER_ID), ElectricGrid.Role.TRANSFORMER, 0.08,
                st -> TRANS_RATIOS[Math.clamp(intProp(st, "mode", 0), 0, 3)]);
        ElectricGrid.bindBlock(LAMP_ID.toString(), block(LAMP_ID), ElectricGrid.Role.LAMP, 12.0, null);
        ElectricGrid.bindBlock(MOTOR_ID.toString(), block(MOTOR_ID), ElectricGrid.Role.COIL, 6.0, null);
        ElectricGrid.bindBlock(FURNACE_ID.toString(), block(FURNACE_ID), ElectricGrid.Role.HEATER, 4.0, null);
        ElectricGrid.bindBlock(CREATIVE_POWER_ID.toString(), block(CREATIVE_POWER_ID), ElectricGrid.Role.BATTERY, 0.01,
                st -> CREATIVE_VOLTS[Math.clamp(intProp(st, "mode", 1), 0, 3)]);
        ElectricGrid.bindBlock(RESISTOR_ID.toString(), block(RESISTOR_ID), ElectricGrid.Role.RESISTOR, 20.0,
                st -> RESISTOR_OHMS[Math.clamp(intProp(st, "mode", 1), 0, 3)]);
        ElectricGrid.bindBlock(HEATING_COIL_ID.toString(), block(HEATING_COIL_ID), ElectricGrid.Role.HEATER, 8.0, null);
        ElectricGrid.bindBlock(BUZZER_ID.toString(), block(BUZZER_ID), ElectricGrid.Role.BUZZER, 24.0, null);
        ElectricGrid.bindBlock(CAPACITOR_ID.toString(), block(CAPACITOR_ID), ElectricGrid.Role.CAPACITOR, 1.0,
                st -> CAPACITOR_FARADS[Math.clamp(intProp(st, "mode", 1), 0, 3)]);
        ElectricGrid.bindBlock(INDUCTOR_ID.toString(), block(INDUCTOR_ID), ElectricGrid.Role.INDUCTOR, 1.0,
                st -> INDUCTOR_HENRYS[Math.clamp(intProp(st, "mode", 1), 0, 3)]);
        ElectricGrid.bindBlock(COOKER_ID.toString(), block(COOKER_ID), ElectricGrid.Role.HEATER, 10.0, null);
        ElectricGrid.bindBlock(COLD_STORAGE_ID.toString(), block(COLD_STORAGE_ID), ElectricGrid.Role.HEATER, 12.0, null);
        ElectricGrid.bindBlock(STROBE_ID.toString(), block(STROBE_ID), ElectricGrid.Role.LAMP, 16.0, null);
        ElectricGrid.bindBlock(RELAY_ID.toString(), block(RELAY_ID), ElectricGrid.Role.RELAY, 0.05,
                st -> boolProp(st, "lit", false) ? 1.0 : 0.0);
        ElectricGrid.bindBlock(DIODE_ID.toString(), block(DIODE_ID), ElectricGrid.Role.DIODE, 0.1, null);
        ElectricGrid.bindBlock(POT_ID.toString(), block(POT_ID), ElectricGrid.Role.RESISTOR, 15.0,
                st -> POT_OHMS[(boolProp(st, "lit", false) ? 4 : 0) + Math.clamp(intProp(st, "mode", 1), 0, 3)]);
        ElectricGrid.bindBlock(BREAKER_ID.toString(), block(BREAKER_ID), ElectricGrid.Role.SWITCH, 0.02,
                st -> boolProp(st, "lit", false) ? 1.0 : 0.0);
        ElectricGrid.bindBlock(THERMISTOR_ID.toString(), block(THERMISTOR_ID), ElectricGrid.Role.RESISTOR, 500.0, null);
        ElectricGrid.bindBlock(PHOTOCELL_ID.toString(), block(PHOTOCELL_ID), ElectricGrid.Role.RESISTOR, 500.0, null);
        ElectricGrid.bindBlock(TEG_ID.toString(), block(TEG_ID), ElectricGrid.Role.BATTERY, 1.2, null);
        ElectricGrid.bindBlock(SOLAR_ID.toString(), block(SOLAR_ID), ElectricGrid.Role.BATTERY, 0.8, null);
        ElectricGrid.bindBlock(ELECTROMAGNET_ID.toString(), block(ELECTROMAGNET_ID), ElectricGrid.Role.COIL, 8.0, null);
        ElectricGrid.bindBlock(REDSTONE_BRIDGE_ID.toString(), block(REDSTONE_BRIDGE_ID), ElectricGrid.Role.RESISTOR, 10_000.0, null);
    }

    public static void track(ServerLevel level, BlockPos pos) {
        ElectricGrid.register(level, pos);
        synchronized (TRACKED) {
            TRACKED.computeIfAbsent(level, k -> new HashSet<>()).add(pos.immutable());
        }
    }

    public static void ensureBatteryEnergy(ServerLevel level, BlockPos pos) {
        if (Energy.storeAt(level, pos) == null) {
            Energy.register(level, pos, EnergyBankPart.battery(100_000.0, 2_000.0));
        }
    }

    @Update(interval = 4)
    public void tickElectric(MinecraftServer server) {
        Block dynamoB = block(DYNAMO_ID);
        Block motorB = block(MOTOR_ID);
        Block lampB = block(LAMP_ID);
        Block fuseB = block(FUSE_ID);
        Block furnaceB = block(FURNACE_ID);
        Block resistorB = block(RESISTOR_ID);
        Block coilB = block(HEATING_COIL_ID);
        Block buzzerB = block(BUZZER_ID);
        Block batteryB = block(BATTERY_ID);
        Block switchB = block(SWITCH_ID);
        Block transformerB = block(TRANSFORMER_ID);
        Block cableB = block(CABLE_ID);
        Block creativePowerB = block(CREATIVE_POWER_ID);
        Block capB = block(CAPACITOR_ID);
        Block indB = block(INDUCTOR_ID);
        Block cookerB = block(COOKER_ID);
        Block coldB = block(COLD_STORAGE_ID);
        Block strobeB = block(STROBE_ID);
        Block relayB = block(RELAY_ID);
        Block diodeB = block(DIODE_ID);
        Block potB = block(POT_ID);
        Block breakerB = block(BREAKER_ID);
        Block thermB = block(THERMISTOR_ID);
        Block photoB = block(PHOTOCELL_ID);
        Block tegB = block(TEG_ID);
        Block solarB = block(SOLAR_ID);
        Block emagB = block(ELECTROMAGNET_ID);
        Block rsBridgeB = block(REDSTONE_BRIDGE_ID);
        buzzTick++;

        if (--scanCooldown <= 0) {
            scanCooldown = 5;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                ServerLevel lv = player.serverLevel();
                BlockPos c = player.blockPosition();
                WorldWatch.findInSections(lv,
                        new AABB(c.getX() - 18, c.getY() - 8, c.getZ() - 18, c.getX() + 19, c.getY() + 9, c.getZ() + 19),
                        st -> {
                            Block blk = st.getBlock();
                            return blk == dynamoB || blk == motorB || blk == lampB || blk == fuseB || blk == furnaceB
                                    || blk == resistorB || blk == coilB || blk == buzzerB
                                    || blk == batteryB || blk == switchB || blk == transformerB || blk == cableB || blk == creativePowerB
                                    || blk == capB || blk == indB || blk == cookerB || blk == coldB || blk == strobeB
                                    || blk == relayB || blk == diodeB || blk == potB || blk == breakerB
                                    || blk == thermB || blk == photoB || blk == tegB || blk == solarB
                                    || blk == emagB || blk == rsBridgeB;
                        }, (pos, st) -> track(lv, pos));
            }
        }
        synchronized (TRACKED) {
            for (var entry : TRACKED.entrySet()) {
                ServerLevel level = entry.getKey();
                Iterator<BlockPos> it = entry.getValue().iterator();
                while (it.hasNext()) {
                    BlockPos pos = it.next();
                    if (!level.isLoaded(pos)) { readings.remove(level,pos); continue; }
                    BlockState st = level.getBlockState(pos);
                    Block b = st.getBlock();
                    var rd = ElectricGrid.readingOrNull(level,pos);
                    if (rd == null) readings.remove(level,pos);
                    else readings.publish(level,pos,rd.voltage,rd.current,rd.power,0);
                    var motors = MOTORS.get(level);
                    if (b != motorB) {
                        if (motors != null) {
                            var old = motors.remove(pos);
                            if (old != null && Energy.at(level,pos)==old) Energy.unregister(level,pos);
                        }
                        var mh = MOTOR_HEAT.get(level);
                        if (mh != null) mh.remove(pos);
                        var mb = MOTOR_BURNED.get(level);
                        if (mb != null && mb.remove(pos)) ElectricGrid.setFaulted(level, pos, false);
                    }

                    if (b == dynamoB) {
                        Energy.Source mech = IndustryRuntime.findAdjacentMechanical(level, pos);
                        boolean active = (mech != null && mech.supply(250.0, 0.2) >= 20.0)
                                || KineticNetwork.sample(level, pos).powered();
                        setLit(level, pos, st, active);
                    } else if (b == motorB) {
                        var shaft = MOTORS.computeIfAbsent(level, k -> new HashMap<>())
                                .computeIfAbsent(pos.immutable(), k -> new IndustryRuntime.MechanicalShaftSource());
                        if (Energy.at(level, pos) != shaft) Energy.register(level, pos, shaft);
                        if (isMotorBurned(level, pos)) {
                            ElectricGrid.setFaulted(level, pos, true);
                            setLit(level, pos, st, false);
                            shaft.update(0.0, 0.0);
                            if (((buzzTick + pos.hashCode()) % 5) == 0) {
                                level.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + 0.85, pos.getZ() + 0.5,
                                        1, 0.15, 0.1, 0.15, 0.01);
                                BurntSmellEffect.emit(level, net.minecraft.world.phys.Vec3.atCenterOf(pos), 4.5, 0);
                            }
                            readings.publish(level, pos, rd != null ? rd.voltage : 0.0, 0.0, 0.0, -1.0);
                        } else {
                            double absV = rd != null ? Math.abs(rd.voltage) : 0.0;
                            double absI = rd != null ? Math.abs(rd.current) : 0.0;
                            boolean powered = absV >= 2.5;
                            Map<BlockPos, Double> heatMap = MOTOR_HEAT.computeIfAbsent(level, k -> new HashMap<>());
                            double heat = heatMap.getOrDefault(pos, 0.0);
                            double overV = Math.max(0.0, absV - 65.0);
                            double overI = Math.max(0.0, absI - 14.0);
                            if (overV > 0.0 || overI > 0.0) {
                                heat = Math.min(1.0, heat + Math.min(0.45, 0.014 + overV * 0.0018 + overI * 0.0045));
                            } else if (heat > 0.0) {
                                heat = Math.max(0.0, heat - 0.025);
                            }
                            if (heat >= 1.0) {
                                // 电机绕组彻底烧毁：爆火花黑烟、发出爆裂焦糊声、内部断路停转、保留外壳待扳手检修
                                MOTOR_BURNED.computeIfAbsent(level, k -> new HashSet<>()).add(pos.immutable());
                                heatMap.remove(pos);
                                ElectricGrid.setFaulted(level, pos, true);
                                setLit(level, pos, st, false);
                                shaft.update(0.0, 0.0);
                                level.sendParticles(ParticleTypes.LARGE_SMOKE, pos.getX() + 0.5, pos.getY() + 0.85, pos.getZ() + 0.5,
                                        16, 0.3, 0.25, 0.3, 0.04);
                                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.75, pos.getZ() + 0.5,
                                        24, 0.35, 0.3, 0.35, 0.14);
                                level.sendParticles(ParticleTypes.LAVA, pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5,
                                        6, 0.2, 0.15, 0.2, 0.05);
                                level.playSound(null, pos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 0.35F, 1.65F);
                                level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.9F, 0.75F);
                                level.playSound(null, pos, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.65F, 0.8F);
                                BurntSmellEffect.emit(level, net.minecraft.world.phys.Vec3.atCenterOf(pos), 12.0, 1);
                                for (ServerPlayer sp : level.players()) {
                                    if (sp.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 14.0 * 14.0) {
                                        sp.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.lordera_creation.elec.motor_burned"), true);
                                    }
                                }
                                readings.publish(level, pos, rd != null ? rd.voltage : 0.0, 0.0, 0.0, -1.0);
                            } else {
                                if (heat > 0.0) heatMap.put(pos.immutable(), heat);
                                else heatMap.remove(pos);
                                setLit(level, pos, st, powered);
                                if (powered) {
                                    // 连续平滑响应：欠压(2.5~20V)吃力慢转 -> 正常(24~60V)平稳高速 -> 超压(>65V)超频飙速发热直至烧毁
                                    double dir = rd.voltage < 0 ? -1.0 : 1.0;
                                    double speed = absV <= 48.0
                                            ? Math.clamp(2.5 + (absV / 48.0) * 18.5, 2.5, 21.0)
                                            : Math.min(38.0, 21.0 + Math.sqrt(absV - 48.0) * 1.4);
                                    double watts = Math.min(4000.0, Math.max(25.0, Math.abs(rd.power) * 18.0));
                                    shaft.update(speed * dir, watts / Math.max(1.0, speed));
                                    if (absV < 14.0 && (buzzTick % 4) == 0) {
                                        level.playSound(null, pos, SoundEvents.MINECART_RIDING, SoundSource.BLOCKS, 0.15F, 0.55F);
                                    } else if (absV > 65.0 || heat > 0.25) {
                                        int smokeCnt = heat > 0.65 ? 5 : (absV > 120.0 ? 3 : 1);
                                        level.sendParticles(heat > 0.65 ? ParticleTypes.LARGE_SMOKE : ParticleTypes.SMOKE,
                                                pos.getX() + 0.5, pos.getY() + 0.9, pos.getZ() + 0.5,
                                                smokeCnt, 0.25, 0.15, 0.25, 0.02);
                                        if (heat > 0.45 || absV > 110.0) {
                                            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5,
                                                    heat > 0.75 ? 6 : 3, 0.25, 0.2, 0.25, 0.09);
                                            if ((buzzTick & 1) == 0) {
                                                level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.35F, 1.4F + (float) heat * 0.5F);
                                            }
                                            BurntSmellEffect.emit(level, net.minecraft.world.phys.Vec3.atCenterOf(pos), 9.0, 1);
                                        } else {
                                            BurntSmellEffect.emit(level, net.minecraft.world.phys.Vec3.atCenterOf(pos), 7.0, 0);
                                        }
                                    }
                                } else {
                                    shaft.update(0.0, 0.0);
                                }
                                if (rd != null) readings.publish(level, pos, rd.voltage, rd.current, rd.power, heat);
                            }
                        }
                    } else if (b == lampB) {
                        double absV = rd != null ? Math.abs(rd.voltage) : 0.0;
                        // 欠压(4~11V)微弱不稳定闪烁；正常(12~75V)稳定常亮；超压(>80V)刺眼频闪冒火花+焦糊味
                        boolean lit = absV >= 11.0 || (absV >= 4.0 && ((buzzTick + pos.hashCode()) % 3) != 0);
                        setLit(level, pos, st, lit);
                        if (absV > 80.0) {
                            level.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                                    2, 0.3, 0.3, 0.3, 0.02);
                            if (absV > 140.0) {
                                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5,
                                        3, 0.25, 0.25, 0.25, 0.08);
                                BurntSmellEffect.emit(level, net.minecraft.world.phys.Vec3.atCenterOf(pos), 7.0, 1);
                            }
                        }
                    } else if (b == fuseB) {
                        if (rd != null && Math.abs(rd.current) > 12.0 && !boolProp(st, "blown", false)) {
                            BooleanProperty bp = findBool(st, "blown");
                            if (bp != null) {
                                level.setBlock(pos, st.setValue(bp, true), Block.UPDATE_ALL);
                                level.playSound(null, pos, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.6F, 1.5F);
                                level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                                        pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 8, 0.2, 0.2, 0.2, 0.05);
                            }
                        }
                    } else if (b == furnaceB) {
                        boolean powered = rd != null && Math.abs(rd.voltage) >= 12.0;
                        setLit(level, pos, st, powered);
                        if (powered) {
                            double cur = Heat.get(level, pos);
                            Heat.set(level, pos, Math.min(1250.0, cur + 45.0));
                        } else {
                            double cur = Heat.get(level, pos);
                            if (cur > 22.0) Heat.set(level, pos, Math.max(20.0, cur - 8.0));
                        }
                    } else if (b == coilB) {
                        // 电热丝：欠压微温 -> 正常暗红/炽红 -> 极端超载过度白炽刺眼闪亮 + 焦糊味
                        double pwr = rd != null ? Math.abs(rd.power) : 0.0;
                        int targetHeat = pwr >= 220.0 ? 3 : (pwr >= 55.0 ? 2 : (pwr >= 5.0 ? 1 : 0));
                        IntegerProperty mp = findInt(st, "mode");
                        if (mp != null && st.getValue(mp) != targetHeat) {
                            level.setBlock(pos, st.setValue(mp, targetHeat), Block.UPDATE_ALL);
                        }
                        if (targetHeat > 0) {
                            double cur = Heat.get(level, pos);
                            Heat.set(level, pos, Math.min(1600.0, cur + targetHeat * 40.0));
                            if (pwr >= 450.0) {
                                // 极端超载：过度白炽闪亮刺眼！
                                level.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5,
                                        4, 0.35, 0.35, 0.35, 0.03);
                                level.sendParticles(ParticleTypes.FLAME, pos.getX() + 0.5, pos.getY() + 0.65, pos.getZ() + 0.5,
                                        3, 0.25, 0.2, 0.25, 0.02);
                                if ((buzzTick & 1) == 0) {
                                    level.playSound(null, pos, SoundEvents.FIRE_AMBIENT, SoundSource.BLOCKS, 0.65F, 1.9F);
                                }
                                BurntSmellEffect.emit(level, net.minecraft.world.phys.Vec3.atCenterOf(pos), 9.0, 1);
                            } else if (targetHeat >= 2 && (buzzTick & 1) == 0) {
                                level.sendParticles(targetHeat == 3 ? ParticleTypes.FLAME : ParticleTypes.SMOKE,
                                        pos.getX() + 0.5, pos.getY() + 0.65, pos.getZ() + 0.5, targetHeat, 0.22, 0.15, 0.22, 0.01);
                                if (targetHeat == 3) BurntSmellEffect.emit(level, net.minecraft.world.phys.Vec3.atCenterOf(pos), 6.0, 0);
                            }
                            if (targetHeat >= 2) {
                                AABB hotBox = new AABB(pos).inflate(0.22);
                                for (LivingEntity ent : level.getEntitiesOfClass(LivingEntity.class, hotBox)) {
                                    ent.hurt(level.damageSources().hotFloor(), pwr >= 450.0 ? 4.0F : (targetHeat == 3 ? 2.5F : 1.0F));
                                }
                            }
                        } else {
                            double cur = Heat.get(level, pos);
                            if (cur > 22.0) Heat.set(level, pos, Math.max(20.0, cur - 10.0));
                        }
                    } else if (b == buzzerB) {
                        // 有源直流电鸣器（极性敏感）：欠压虚弱断续 -> 正常清脆 -> 超压(>75V)声音变形走音破音 + 焦糊味
                        double v = rd != null ? rd.voltage : 0.0;
                        boolean active = v >= 3.0;
                        setLit(level, pos, st, active);
                        if (active) {
                            if (v < 11.0) {
                                // 欠压：声音低沉虚弱、断断续续
                                if ((buzzTick % 4) == 0) {
                                    float pitch = (float) Math.clamp(0.45 + (v / 11.0) * 0.25, 0.45, 0.72);
                                    level.playSound(null, pos, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.BLOCKS, 0.35F, pitch);
                                }
                            } else if (v <= 75.0) {
                                // 正常区：清脆稳定蜂鸣
                                int period = v >= 36.0 ? 2 : 3;
                                if (buzzTick % period == 0) {
                                    float pitch = (float) Math.clamp(0.85 + ((v - 11.0) / 64.0) * 0.65, 0.85, 1.55);
                                    level.playSound(null, pos, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.BLOCKS, 0.80F, pitch);
                                    level.sendParticles(ParticleTypes.NOTE,
                                            pos.getX() + 0.5, pos.getY() + 1.05, pos.getZ() + 0.5, 1, 0.12, 0.05, 0.12, 0.0);
                                }
                            } else {
                                // 超压极端情况：声音严重变形走音（双频刺耳破音 + 随机抖动 + 冒焦烟焦糊味）
                                float jitter = (float) (((buzzTick * 37 + pos.hashCode()) & 15) - 7) * 0.045F;
                                float warpPitch = Math.clamp(1.75F + jitter, 1.35F, 2.0F);
                                level.playSound(null, pos, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.BLOCKS, 1.0F, warpPitch);
                                level.playSound(null, pos, SoundEvents.NOTE_BLOCK_DIDGERIDOO.value(), SoundSource.BLOCKS, 0.75F, Math.clamp(0.55F - jitter, 0.5F, 0.9F));
                                level.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + 0.9, pos.getZ() + 0.5,
                                        2, 0.2, 0.1, 0.2, 0.02);
                                BurntSmellEffect.emit(level, net.minecraft.world.phys.Vec3.atCenterOf(pos), 8.0, v > 160.0 ? 1 : 0);
                            }
                        }
                    } else if (b == cookerB) {
                        double absV = rd != null ? Math.abs(rd.voltage) : 0.0;
                        boolean active = absV >= 12.0;
                        setLit(level, pos, st, active);
                        if (active && (buzzTick % 4) == 0) {
                            level.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + 0.92, pos.getZ() + 0.5,
                                    1, 0.18, 0.04, 0.18, 0.01);
                        }
                    } else if (b == coldB) {
                        // 电力冷藏机 / 热泵：将前方热量转移到背面散热口（严格热力学守恒，非凭空造冷）
                        double absV = rd != null ? Math.abs(rd.voltage) : 0.0;
                        double pwr = rd != null ? Math.abs(rd.power) : 0.0;
                        boolean active = absV >= 12.0;
                        setLit(level, pos, st, active);
                        if (active) {
                            net.minecraft.core.Direction facing = st.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)
                                    ? st.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)
                                    : net.minecraft.core.Direction.NORTH;
                            BlockPos frontPos = pos.relative(facing);
                            BlockPos rearPos = pos.relative(facing.getOpposite());
                            double frontT = Heat.get(level, frontPos);
                            double rearT = Heat.get(level, rearPos);
                            // 背面散热口越热，COP 越低；超 350°C 过热冒烟告警
                            double cop = Math.clamp(1.0 - Math.max(0.0, rearT - 80.0) / 300.0, 0.12, 1.0);
                            double pumpDeg = Math.min(8.0, (pwr / 60.0) * 1.8 * cop);
                            if (!level.getBlockState(frontPos).isAir()) {
                                Heat.set(level, frontPos, Math.max(-45.0, frontT - pumpDeg));
                            } else {
                                // 前方为空气时顺便给再前一格和下方制冷，若前方是水则结冰
                                BlockPos belowFront = frontPos.below();
                                if (!level.getBlockState(belowFront).isAir()) {
                                    Heat.set(level, belowFront, Math.max(-45.0, Heat.get(level, belowFront) - pumpDeg));
                                }
                            }
                            if (level.getBlockState(frontPos).is(net.minecraft.world.level.block.Blocks.WATER) && frontT < 5.0 && (buzzTick % 8) == 0) {
                                level.setBlock(frontPos, net.minecraft.world.level.block.Blocks.ICE.defaultBlockState(), Block.UPDATE_ALL);
                            }
                            // 背面排热 = 抽走的热量 + 压缩机自身耗电废热（热力学第一定律！）
                            if (!level.getBlockState(rearPos).isAir()) {
                                Heat.set(level, rearPos, Math.min(600.0, rearT + pumpDeg * 1.45 + pwr * 0.015));
                            }
                            if ((buzzTick % 3) == 0) {
                                level.sendParticles(ParticleTypes.SNOWFLAKE, frontPos.getX() + 0.5, frontPos.getY() + 0.5, frontPos.getZ() + 0.5,
                                        2, 0.25, 0.25, 0.25, 0.01);
                                level.sendParticles(rearT > 200.0 ? ParticleTypes.LARGE_SMOKE : ParticleTypes.SMOKE,
                                        rearPos.getX() + 0.5, rearPos.getY() + 0.6, rearPos.getZ() + 0.5,
                                        rearT > 200.0 ? 3 : 1, 0.2, 0.15, 0.2, 0.02);
                                if (rearT > 320.0) BurntSmellEffect.emit(level, net.minecraft.world.phys.Vec3.atCenterOf(pos), 6.0, 0);
                            }
                        }
                    } else if (b == strobeB) {
                        // 电力闪光器：通电高频脉冲强光（接进 LC 回路时天然随震荡波峰闪烁！）
                        double absV = rd != null ? Math.abs(rd.voltage) : 0.0;
                        boolean flash = false;
                        if (absV >= 10.0) {
                            int period = absV >= 80.0 ? 2 : (absV >= 30.0 ? 3 : 4);
                            flash = ((buzzTick + pos.hashCode()) % period) == 0;
                        }
                        setLit(level, pos, st, flash);
                        if (flash) {
                            level.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 0.85, pos.getZ() + 0.5,
                                    absV >= 60.0 ? 6 : 3, 0.35, 0.35, 0.35, 0.04);
                            level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.22F,
                                    (float) Math.clamp(1.2 + absV / 120.0, 1.2, 2.0));
                        }
                    } else if (b == relayB) {
                        // 电力继电器：控制极 G >= 5V 或红石触发；Mode 0=常开(NO), Mode 1=常闭(NC 非门)
                        double gateV = rd != null ? rd.energy : 0.0;
                        boolean triggered = Math.abs(gateV) >= 5.0 || level.hasNeighborSignal(pos);
                        boolean nc = (intProp(st, "mode", 0) % 2) == 1;
                        boolean closed = nc ? !triggered : triggered;
                        boolean prev = boolProp(st, "lit", false);
                        if (closed != prev) {
                            setLit(level, pos, st, closed);
                            level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.35F, closed ? 1.4F : 0.9F);
                        }
                        readings.publish(level, pos, rd != null ? rd.voltage : 0, rd != null ? rd.current : 0, rd != null ? rd.power : 0, gateV);
                    } else if (b == diodeB) {
                        boolean fwd = rd != null && rd.current > 0.05;
                        setLit(level, pos, st, fwd);
                    } else if (b == breakerB) {
                        int m = Math.clamp(intProp(st, "mode", 1), 0, 3);
                        double limit = BREAKER_AMPS[m];
                        if (boolProp(st, "lit", false) && rd != null && Math.abs(rd.current) > limit) {
                            setLit(level, pos, st, false);
                            level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.8F, 0.7F);
                            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.7, pos.getZ() + 0.5,
                                    10, 0.25, 0.2, 0.25, 0.08);
                            for (ServerPlayer sp : level.players()) {
                                if (sp.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 16.0 * 16.0) {
                                    sp.displayClientMessage(net.minecraft.network.chat.Component.literal(
                                            String.format("§c⚠ [电力空气开关] 过流跳闸！(%.1fA > %.0fA，右键复位)", Math.abs(rd.current), limit)), true);
                                }
                            }
                        }
                    } else if (b == thermB) {
                        double maxT = sampleThermal(level, pos);
                        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                            maxT = Math.max(maxT, sampleThermal(level, pos.relative(d)));
                        }
                        double ohms = Math.clamp(500.0 * Math.exp(-(maxT - 20.0) / 60.0), 2.0, 2000.0);
                        ElectricGrid.setDynamicOhms(level, pos, ohms);
                        setLit(level, pos, st, maxT >= 60.0);
                        readings.publish(level, pos, rd != null ? rd.voltage : 0, rd != null ? rd.current : 0, maxT, ohms);
                    } else if (b == photoB) {
                        int light = level.getMaxLocalRawBrightness(pos.above());
                        boolean dark = level.isNight() || light <= 7;
                        boolean nightMode = (intProp(st, "mode", 1) % 2) == 1;
                        boolean lowR = nightMode ? dark : !dark;
                        double ohms = lowR ? 5.0 : 2000.0;
                        ElectricGrid.setDynamicOhms(level, pos, ohms);
                        setLit(level, pos, st, lowR);
                        readings.publish(level, pos, rd != null ? rd.voltage : 0, rd != null ? rd.current : 0, light, ohms);
                    } else if (b == tegB) {
                        net.minecraft.core.Direction facing = st.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)
                                ? st.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)
                                : net.minecraft.core.Direction.NORTH;
                        double tFront = sampleThermal(level, pos.relative(facing));
                        double tRear = sampleThermal(level, pos.relative(facing.getOpposite()));
                        double dt = Math.abs(tFront - tRear);
                        double emf = dt >= 15.0 ? Math.min(96.0, dt * 0.12) : 0.0;
                        ElectricGrid.setDynamicEmf(level, pos, emf);
                        setLit(level, pos, st, emf >= 3.0);
                        readings.publish(level, pos, emf, rd != null ? rd.current : 0, dt, tFront - tRear);
                    } else if (b == solarB) {
                        double emf = 0.0;
                        if (level.canSeeSky(pos.above()) && level.isDay()) {
                            double sun = Math.max(0.0, Math.cos(level.getTimeOfDay(1.0F) * Math.PI * 2.0));
                            double weather = level.isThundering() ? 0.15 : (level.isRaining() ? 0.35 : 1.0);
                            emf = 36.0 * sun * weather;
                        }
                        ElectricGrid.setDynamicEmf(level, pos, emf);
                        setLit(level, pos, st, emf >= 3.0);
                        readings.publish(level, pos, emf, rd != null ? rd.current : 0, rd != null ? rd.power : 0, emf);
                    } else if (b == emagB) {
                        double cur = rd != null ? rd.current : 0.0;
                        boolean active = Math.abs(cur) >= 0.3;
                        setLit(level, pos, st, active);
                        if (active) {
                            net.minecraft.core.Direction f = st.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)
                                    ? st.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)
                                    : net.minecraft.core.Direction.NORTH;
                            double mag = Math.clamp(cur * 5.0, -45.0, 45.0);
                            com.gaodynasty.gdynworld.api.physics.Magnets.hold(level, pos,
                                    new net.minecraft.world.phys.Vec3(f.getStepX() * mag, f.getStepY() * mag, f.getStepZ() * mag), 12.0, 6);
                        }
                    } else if (b == rsBridgeB) {
                        double absV = rd != null ? Math.abs(rd.voltage) : 0.0;
                        int pwrLvl = Math.clamp((int) Math.round((absV / 60.0) * 15.0), 0, 15);
                        IntegerProperty pp = findInt(st, "power");
                        if (pp != null && st.getValue(pp) != pwrLvl) {
                            level.setBlock(pos, st.setValue(pp, pwrLvl), Block.UPDATE_ALL);
                        }
                    } else if (b != batteryB && b != switchB && b != transformerB
                            && b != cableB && b != creativePowerB && b != resistorB
                            && b != capB && b != indB && b != potB) {
                        readings.remove(level,pos);
                        it.remove();
                    }
                }
            }
        }
    }

    private static double sampleThermal(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) return 20.0;
        BlockState s = level.getBlockState(pos);
        if (s.getFluidState().is(net.minecraft.tags.FluidTags.LAVA)) return 1100.0;
        if (s.is(net.minecraft.world.level.block.Blocks.FIRE) || s.is(net.minecraft.world.level.block.Blocks.SOUL_FIRE)) return 750.0;
        if (s.is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK)) return 500.0;
        if (s.is(net.minecraft.world.level.block.Blocks.BLUE_ICE)) return -35.0;
        if (s.is(net.minecraft.world.level.block.Blocks.PACKED_ICE) || s.is(net.minecraft.world.level.block.Blocks.ICE)) return -15.0;
        if (s.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) return 10.0;
        return Heat.get(level, pos);
    }

    private static Block block(ResourceLocation id) {
        return BuiltInRegistries.BLOCK.get(id);
    }

}
