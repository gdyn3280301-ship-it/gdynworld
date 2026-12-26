package creation.industry;

import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import core.electric.ElectricGrid;
import creation.energy.Energy;
import creation.energy.EnergyBankPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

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

    public static final double[] BATTERY_VOLTS = {0.0, 12.0, 24.0, 48.0};
    public static final double[] TRANS_RATIOS = {4.0, 10.0, 0.25, 0.1};
    public static final String[] TRANS_LABELS = {"1:4 (升压)", "1:10 (高压)", "4:1 (降压)", "10:1 (降压)"};

    private static final Map<ServerLevel, Set<BlockPos>> TRACKED =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ServerLevel, Map<BlockPos, IndustryRuntime.MechanicalShaftSource>> MOTORS =
            Collections.synchronizedMap(new WeakHashMap<>());

    @Override
    public void onAttach(MinecraftServer server) {
        bindAll();
    }

    @Override
    public void onDetach(MinecraftServer server) {
        TRACKED.clear();
        MOTORS.clear();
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

        synchronized (TRACKED) {
            for (var entry : TRACKED.entrySet()) {
                ServerLevel level = entry.getKey();
                Iterator<BlockPos> it = entry.getValue().iterator();
                while (it.hasNext()) {
                    BlockPos pos = it.next();
                    if (!level.isLoaded(pos)) continue;
                    BlockState st = level.getBlockState(pos);
                    Block b = st.getBlock();

                    if (b == dynamoB) {
                        Energy.Source mech = IndustryRuntime.findAdjacentMechanical(level, pos);
                        boolean active = mech != null && mech.supply(250.0, 0.2) >= 20.0;
                        setLit(level, pos, st, active);
                    } else if (b == motorB) {
                        ElectricGrid.Reading rd = ElectricGrid.reading(level, pos);
                        boolean powered = rd != null && rd.power > 4.0;
                        setLit(level, pos, st, powered);
                        var shaft = MOTORS.computeIfAbsent(level, k -> new HashMap<>())
                                .computeIfAbsent(pos.immutable(), k -> new IndustryRuntime.MechanicalShaftSource());
                        Energy.register(level, pos, shaft);
                        if (powered) {
                            double watts = Math.min(3000.0, rd.power * 20.0);
                            shaft.update(20.0, watts / 20.0);
                        } else {
                            shaft.update(0.0, 0.0);
                        }
                    } else if (b == lampB) {
                        ElectricGrid.Reading rd = ElectricGrid.reading(level, pos);
                        setLit(level, pos, st, rd != null && Math.abs(rd.voltage) >= 6.0);
                    } else if (b == fuseB) {
                        ElectricGrid.Reading rd = ElectricGrid.reading(level, pos);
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
                        ElectricGrid.Reading rd = ElectricGrid.reading(level, pos);
                        boolean powered = rd != null && Math.abs(rd.voltage) >= 12.0;
                        setLit(level, pos, st, powered);
                        if (powered) {
                            double cur = Heat.get(level, pos);
                            Heat.set(level, pos, Math.min(1250.0, cur + 45.0));
                        } else {
                            double cur = Heat.get(level, pos);
                            if (cur > 22.0) Heat.set(level, pos, Math.max(20.0, cur - 8.0));
                        }
                    } else if (b != block(BATTERY_ID) && b != block(SWITCH_ID) && b != block(TRANSFORMER_ID) && b != block(CABLE_ID)) {
                        it.remove();
                    }
                }
            }
        }
    }

    private static void setLit(ServerLevel level, BlockPos pos, BlockState st, boolean lit) {
        if (st.hasProperty(BlockStateProperties.LIT) && st.getValue(BlockStateProperties.LIT) != lit) {
            level.setBlock(pos, st.setValue(BlockStateProperties.LIT, lit), Block.UPDATE_ALL);
        }
    }

    private static Block block(ResourceLocation id) {
        return BuiltInRegistries.BLOCK.get(id);
    }

    public static int intProp(BlockState st, String name, int fallback) {
        for (Property<?> p : st.getProperties()) {
            if (p instanceof IntegerProperty ip && name.equals(ip.getName())) return st.getValue(ip);
        }
        return fallback;
    }

    public static IntegerProperty findInt(BlockState st, String name) {
        for (Property<?> p : st.getProperties()) {
            if (p instanceof IntegerProperty ip && name.equals(ip.getName())) return ip;
        }
        return null;
    }

    public static boolean boolProp(BlockState st, String name, boolean fallback) {
        BooleanProperty bp = findBool(st, name);
        return bp != null ? st.getValue(bp) : fallback;
    }

    public static BooleanProperty findBool(BlockState st, String name) {
        for (Property<?> p : st.getProperties()) {
            if (p instanceof BooleanProperty bp && name.equals(bp.getName())) return bp;
        }
        return null;
    }
}
