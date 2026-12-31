package creation.industry;

import com.gaodynasty.gdynworld.api.script.PerLevel;

import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import creation.energy.Energy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 时代 I～II 工业与动力核心运行时（零动态槽，连接 {@link Heat} 与 {@link Energy} / {@link Energy.Shaft}）。
 */
@Script(defaultOn = true)
public final class IndustryRuntime extends RuleScript {
    public static final ResourceLocation KILN_ID = ResourceLocation.parse("lordera_creation:alloy_kiln");
    public static final ResourceLocation WATER_WHEEL_ID = ResourceLocation.parse("lordera_creation:water_wheel");
    public static final ResourceLocation WIND_ROTOR_ID = ResourceLocation.parse("lordera_creation:wind_rotor");
    public static final ResourceLocation BOILER_ID = ResourceLocation.parse("lordera_creation:steam_boiler");
    public static final ResourceLocation ENGINE_ID = ResourceLocation.parse("lordera_creation:steam_engine");

    public static final class KilnState {
        public final List<ItemStack> inputs = new ArrayList<>();
        public int burnTicks;
        public double targetTemp = 20.0;
    }

    public static final class BoilerState {
        public double waterRatio; // 0..1
        public int burnTicks;
        public double steamKpa;
    }

    /** 机械轴动力源（同时实现 Energy.Source 与可选 Energy.Shaft）。 */
    public static final class MechanicalShaftSource implements Energy.Source, Energy.Shaft {
        private double speedRad;
        private double torqueNm;

        public void update(double speedRad, double torqueNm) {
            this.speedRad = speedRad;
            this.torqueNm = Math.max(0.0, torqueNm);
        }

        @Override public Energy.Type type() { return Energy.Type.MECHANICAL; }
        @Override public double speed() { return speedRad; }
        @Override public double torque() { return torqueNm; }
        @Override public double shaftPower() { return Math.abs(speedRad) * torqueNm; }

        @Override
        public double supply(double watts, double dt) {
            if (watts <= 0 || dt <= 0) return 0.0;
            double avail = shaftPower();
            return Math.min(watts, avail) * dt;
        }
    }

    private static final Map<ServerLevel, Map<BlockPos, KilnState>> KILNS =
            Collections.synchronizedMap(PerLevel.map());
    private static final Map<ServerLevel, Map<BlockPos, BoilerState>> BOILERS =
            Collections.synchronizedMap(PerLevel.map());
    private static final Map<ServerLevel, Map<BlockPos, MechanicalShaftSource>> GENERATORS =
            Collections.synchronizedMap(PerLevel.map());

    @Override
    public void onDetach(MinecraftServer server) {
        KILNS.clear();
        BOILERS.clear();
        GENERATORS.clear();
    }

    public static KilnState kiln(ServerLevel level, BlockPos pos) {
        synchronized (KILNS) {
            return KILNS.computeIfAbsent(level, k -> new HashMap<>())
                    .computeIfAbsent(pos.immutable(), k -> new KilnState());
        }
    }

    public static BoilerState boiler(ServerLevel level, BlockPos pos) {
        synchronized (BOILERS) {
            return BOILERS.computeIfAbsent(level, k -> new HashMap<>())
                    .computeIfAbsent(pos.immutable(), k -> new BoilerState());
        }
    }

    public static MechanicalShaftSource ensureGenerator(ServerLevel level, BlockPos pos) {
        synchronized (GENERATORS) {
            MechanicalShaftSource src = GENERATORS.computeIfAbsent(level, k -> new HashMap<>())
                    .computeIfAbsent(pos.immutable(), k -> new MechanicalShaftSource());
            if (Energy.at(level,pos)!=src) Energy.register(level, pos, src);
            return src;
        }
    }

    /** 检查相邻 6 格是否有水车/风车/蒸汽机并自动登记，返回可用机械功率源。 */
    public static Energy.Source findAdjacentMechanical(ServerLevel level, BlockPos pos) {
        Block ww = BuiltInRegistries.BLOCK.get(WATER_WHEEL_ID);
        Block wr = BuiltInRegistries.BLOCK.get(WIND_ROTOR_ID);
        Block eng = BuiltInRegistries.BLOCK.get(ENGINE_ID);

        for (Direction d : Direction.values()) {
            BlockPos nb = pos.relative(d);
            Block b = level.getBlockState(nb).getBlock();
            if (b == ww || b == wr || b == eng) {
                MechanicalShaftSource src = ensureGenerator(level, nb);
                updateGeneratorNow(level, nb, b, src);
                if (src.shaftPower() > 1.0) return src;
            }
            Energy.Source s = Energy.sourceAt(level, nb);
            if (s != null && s.type().equals(Energy.Type.MECHANICAL)) return s;
        }
        return null;
    }

    private static void updateGeneratorNow(ServerLevel level, BlockPos pos, Block b, MechanicalShaftSource src) {
        Block ww = BuiltInRegistries.BLOCK.get(WATER_WHEEL_ID);
        Block wr = BuiltInRegistries.BLOCK.get(WIND_ROTOR_ID);
        Block eng = BuiltInRegistries.BLOCK.get(ENGINE_ID);

        if (b == ww) {
            boolean hasWater = false;
            for (Direction d : Direction.values()) {
                var f = level.getFluidState(pos.relative(d));
                if (f.is(Fluids.WATER) || f.is(Fluids.FLOWING_WATER)) { hasWater = true; break; }
            }
            if (hasWater) src.update(4.0, 150.0); // 600 W
            else src.update(0.0, 0.0);
        } else if (b == wr) {
            if (level.canSeeSky(pos.above())) {
                double altFactor = Math.clamp((pos.getY() - 50.0) / 80.0, 0.35, 1.5);
                src.update(4.0 + altFactor * 3.0, 140.0 * altFactor); // ~400..1500 W
            } else {
                src.update(0.0, 0.0);
            }
        } else if (b == eng) {
            double maxSteam = 0.0;
            for (Direction d : Direction.values()) {
                BlockPos nb = pos.relative(d);
                if (level.getBlockState(nb).getBlock() == BuiltInRegistries.BLOCK.get(BOILER_ID)) {
                    BoilerState bs = boiler(level, nb);
                    if (bs.steamKpa > maxSteam) maxSteam = bs.steamKpa;
                }
            }
            if (maxSteam > 10.0) {
                double scale = Math.clamp(maxSteam / 200.0, 0.2, 1.5);
                src.update(16.0 * scale, 250.0); // 最高 ~6000 W 高扭矩蒸汽动力
            } else {
                src.update(0.0, 0.0);
            }
        }
    }

    @Update(interval = 4)
    public void tickMachines(MinecraftServer server) {
        Block kilnBlock = BuiltInRegistries.BLOCK.get(KILN_ID);
        Block boilerBlock = BuiltInRegistries.BLOCK.get(BOILER_ID);

        // 1. 耐火合金炉：真热力升温 + 自动合金熔炼
        synchronized (KILNS) {
            for (var entry : KILNS.entrySet()) {
                ServerLevel level = entry.getKey();
                Iterator<Map.Entry<BlockPos, KilnState>> it = entry.getValue().entrySet().iterator();
                while (it.hasNext()) {
                    var e = it.next();
                    BlockPos pos = e.getKey();
                    if (!level.isLoaded(pos)) continue;
                    KilnState ks = e.getValue();
                    BlockState st = level.getBlockState(pos);
                    if (st.getBlock() != kilnBlock) { it.remove(); continue; }

                    boolean burning = ks.burnTicks > 0;
                    if (burning) {
                        ks.burnTicks = Math.max(0, ks.burnTicks - 4);
                        double cur = Heat.get(level, pos);
                        if (cur < ks.targetTemp) {
                            Heat.set(level, pos, Math.min(ks.targetTemp, cur + 35.0));
                        }
                        if (level.random.nextInt(3) == 0) {
                            level.sendParticles(ParticleTypes.FLAME,
                                    pos.getX() + 0.5, pos.getY() + 0.55, pos.getZ() + 0.5, 1, 0.2, 0.1, 0.2, 0.01);
                        }
                    } else {
                        double cur = Heat.get(level, pos);
                        if (cur > 22.0) Heat.set(level, pos, Math.max(20.0, cur - 6.0));
                    }

                    if (st.hasProperty(BlockStateProperties.LIT) && st.getValue(BlockStateProperties.LIT) != burning) {
                        level.setBlock(pos, st.setValue(BlockStateProperties.LIT, burning), Block.UPDATE_ALL);
                    }

                    // 检查是否满足合金配方与温度门槛
                    if (ks.inputs.size() >= 2) {
                        AlloyRecipes.Recipe r = AlloyRecipes.find(ks.inputs.get(0).getItem(), ks.inputs.get(1).getItem());
                        double temp = Heat.get(level, pos);
                        if (r != null && temp >= r.minCelsius()) {
                            ks.inputs.remove(1);
                            ks.inputs.remove(0);
                            ItemStack out = r.createResult();
                            if (!out.isEmpty()) {
                                ItemEntity drop = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 1.1, pos.getZ() + 0.5, out);
                                drop.setDeltaMovement(0, 0.18, 0);
                                level.addFreshEntity(drop);
                                level.playSound(null, pos, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.45F, 1.35F);
                                level.sendParticles(ParticleTypes.LARGE_SMOKE,
                                        pos.getX() + 0.5, pos.getY() + 1.05, pos.getZ() + 0.5, 5, 0.15, 0.1, 0.15, 0.02);
                            }
                        }
                    }
                }
            }
        }

        // 2. 蒸汽锅炉：烧水升压产生蒸汽
        synchronized (BOILERS) {
            for (var entry : BOILERS.entrySet()) {
                ServerLevel level = entry.getKey();
                Iterator<Map.Entry<BlockPos, BoilerState>> it = entry.getValue().entrySet().iterator();
                while (it.hasNext()) {
                    var e = it.next();
                    BlockPos pos = e.getKey();
                    if (!level.isLoaded(pos)) continue;
                    BoilerState bs = e.getValue();
                    BlockState st = level.getBlockState(pos);
                    if (st.getBlock() != boilerBlock) { it.remove(); continue; }

                    boolean burning = bs.burnTicks > 0;
                    if (burning) {
                        bs.burnTicks = Math.max(0, bs.burnTicks - 4);
                        double cur = Heat.get(level, pos);
                        Heat.set(level, pos, Math.min(260.0, cur + 18.0));
                    } else {
                        double cur = Heat.get(level, pos);
                        if (cur > 22.0) Heat.set(level, pos, Math.max(20.0, cur - 4.0));
                    }

                    double temp = Heat.get(level, pos);
                    if (bs.waterRatio > 0.01 && temp >= 100.0) {
                        bs.steamKpa = Math.min(300.0, (temp - 95.0) * 1.8);
                        bs.waterRatio = Math.max(0.0, bs.waterRatio - 0.0015);
                        if (level.random.nextInt(2) == 0) {
                            level.sendParticles(ParticleTypes.CLOUD,
                                    pos.getX() + 0.5, pos.getY() + 1.15, pos.getZ() + 0.5, 1, 0.1, 0.05, 0.1, 0.03);
                        }
                    } else {
                        bs.steamKpa = Math.max(0.0, bs.steamKpa - 12.0);
                    }

                    boolean lit = burning || bs.steamKpa > 20.0;
                    if (st.hasProperty(BlockStateProperties.LIT) && st.getValue(BlockStateProperties.LIT) != lit) {
                        level.setBlock(pos, st.setValue(BlockStateProperties.LIT, lit), Block.UPDATE_ALL);
                    }
                }
            }
        }

        // 3. 更新已登记的水车 / 风车 / 蒸汽机轴功率
        synchronized (GENERATORS) {
            for (var entry : GENERATORS.entrySet()) {
                ServerLevel level = entry.getKey();
                Iterator<Map.Entry<BlockPos, MechanicalShaftSource>> it = entry.getValue().entrySet().iterator();
                while (it.hasNext()) {
                    var e = it.next();
                    BlockPos pos = e.getKey();
                    if (!level.isLoaded(pos)) continue;
                    Block b = level.getBlockState(pos).getBlock();
                    if (b != BuiltInRegistries.BLOCK.get(WATER_WHEEL_ID)
                            && b != BuiltInRegistries.BLOCK.get(WIND_ROTOR_ID)
                            && b != BuiltInRegistries.BLOCK.get(ENGINE_ID)) {
                        if (Energy.at(level,pos)==e.getValue()) Energy.unregister(level, pos);
                        it.remove();
                        continue;
                    }
                    updateGeneratorNow(level, pos, b, e.getValue());
                }
            }
        }
    }
}
