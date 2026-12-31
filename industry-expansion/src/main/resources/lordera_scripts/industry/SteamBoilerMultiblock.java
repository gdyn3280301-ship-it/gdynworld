package industry.core;

import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/**
 * 时代 II 工业蒸汽锅炉（{@code lordera_industry:steam_boiler}）：
 * <p>
 * 物理驱动规则（去 UI 化 + 真实安全边界）：
 * <ul>
 *   <li>注水：手持水桶右键加注 250 mB 水，或在旁边贴近水源自动缓慢补水；</li>
 *   <li>添煤：手持焦煤（+80）、煤炭（+25）、煤炭块（+220）或植物油（+40）右键添料；</li>
 *   <li>升压供电/鼓风：水温超过 100°C 后持续产生蒸汽压力（0~100 bar），压力 ≥ 30 bar 时可为相邻高炉鼓风与采矿钻机供能；</li>
 *   <li>安全泄压与干烧风险：潜行空手右键拉开安全阀泄压；若锅炉高温干烧（>320°C 且无水）此时强行泼入冷水，将触发蒸汽热冲击爆炸！</li>
 * </ul>
 */
@Script(defaultOn = true)
public final class SteamBoilerMultiblock extends RuleScript {
    private static final String TAG_WATER = "water";
    private static final String TAG_FUEL = "fuel";
    private static final String TAG_PRESSURE = "pressure";

    public static final ScriptBlock STEAM_BOILER = ScriptBlock.define("lordera_industry:steam_boiler")
            .cube("lordera_industry:block/slag_concrete", "lordera_industry:block/steam_boiler_front", "lordera_industry:block/slag_concrete")
            .stage(1, s -> s.cube("lordera_industry:block/slag_concrete", "lordera_industry:block/steam_boiler_front", "lordera_industry:block/slag_concrete")
                    .light(10))
            .hardness(5.5F).tool("pickaxe").needsTool().sound("metal").keepsData()
            .onUse((state, level, pos, player, hit) -> {
                if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
                    return InteractionResult.SUCCESS;
                }
                CompoundTag data = ScriptBlock.data(sl, pos);
                ItemStack held = sp.getMainHandItem();

                // 潜行空手：手动拉开安全阀泄压
                if (sp.isShiftKeyDown() && held.isEmpty()) {
                    int p = data.getInt(TAG_PRESSURE);
                    if (p > 0) {
                        data.putInt(TAG_PRESSURE, Math.max(0, p - 35));
                        sl.playSound(null, pos, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.9F, 1.8F);
                        sl.sendParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 1.2, pos.getZ() + 0.5,
                                12, 0.25, 0.4, 0.25, 0.08);
                        sp.displayClientMessage(Component.translatable("message.lordera_industry.boiler.vented",
                                data.getInt(TAG_PRESSURE)), true);
                    }
                    return InteractionResult.SUCCESS;
                }

                // 注入冷水（干烧高温 > 320°C 强行注水 → 热冲击炸锅！）
                if (held.is(Items.WATER_BUCKET)) {
                    double temp = Heat.get(sl, pos);
                    int water = data.getInt(TAG_WATER);
                    if (!sp.isCreative()) {
                        held.shrink(1);
                        sp.addItem(new ItemStack(Items.BUCKET));
                    }
                    if (water == 0 && temp >= 320.0) {
                        data.putInt(TAG_FUEL, 0);
                        data.putInt(TAG_PRESSURE, 0);
                        sl.explode(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                                2.8F, Level.ExplosionInteraction.BLOCK);
                        sp.displayClientMessage(Component.translatable("message.lordera_industry.boiler.thermal_shock"), true);
                        return InteractionResult.SUCCESS;
                    }
                    data.putInt(TAG_WATER, Math.min(1000, water + 250));
                    sl.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 0.7F, 1.0F);
                    sp.displayClientMessage(Component.translatable("message.lordera_industry.boiler.water_added",
                            data.getInt(TAG_WATER)), true);
                    return InteractionResult.SUCCESS;
                }

                // 添燃料
                int fuelAdd = 0;
                if (CokeOvenMultiblock.COKE.is(held)) fuelAdd = 80;
                else if (IndustryOresAndResources.PLANT_OIL.is(held)) fuelAdd = 40;
                else if (held.is(Items.COAL) || held.is(Items.CHARCOAL)) fuelAdd = 25;
                else if (held.is(Items.COAL_BLOCK)) fuelAdd = 220;

                if (fuelAdd > 0) {
                    if (!sp.isCreative()) held.shrink(1);
                    data.putInt(TAG_FUEL, Math.min(2000, data.getInt(TAG_FUEL) + fuelAdd));
                    sl.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.5F, 1.0F);
                    sp.displayClientMessage(Component.translatable("message.lordera_industry.boiler.fuel_added",
                            data.getInt(TAG_FUEL)), true);
                    return InteractionResult.SUCCESS;
                }

                sp.displayClientMessage(Component.translatable("message.lordera_industry.boiler.status",
                        (int) Math.round(Heat.get(sl, pos)),
                        data.getInt(TAG_WATER),
                        data.getInt(TAG_PRESSURE),
                        data.getInt(TAG_FUEL)), true);
                return InteractionResult.SUCCESS;
            })
            .onTick(20, (state, level, pos, data) -> {
                int water = data.getInt(TAG_WATER);
                int fuel = data.getInt(TAG_FUEL);
                int pressure = data.getInt(TAG_PRESSURE);
                double temp = Heat.get(level, pos);

                // 相邻有水源方块且未干烧时，缓慢自动吸水补水
                if (water < 1000 && (water > 0 || temp < 260.0) && hasAdjacentWater(level, pos)) {
                    water = Math.min(1000, water + 10);
                    data.putInt(TAG_WATER, water);
                }

                if (fuel > 0) {
                    data.putInt(TAG_FUEL, fuel - 1);
                    if (ScriptBlock.stageOf(state) != 1) ScriptBlock.setStage(level, pos, 1);

                    // 有水时温度稳定在 ~180°C 产汽；无水干烧则飙升至 420°C 发出警报烟雾
                    double targetTemp = water > 0 ? 185.0 : 420.0;
                    if (temp < targetTemp) {
                        temp = Math.min(targetTemp, temp + (water > 0 ? 18.0 : 28.0));
                        Heat.set(level, pos, temp);
                    }

                    if (water > 0 && temp >= 100.0) {
                        water = Math.max(0, water - 4);
                        data.putInt(TAG_WATER, water);
                        pressure = Math.min(100, pressure + 6);
                        data.putInt(TAG_PRESSURE, pressure);

                        // 产汽视觉与节律喷汽
                        level.sendParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 1.15, pos.getZ() + 0.5,
                                pressure >= 70 ? 4 : 2, 0.18, 0.15, 0.18, 0.03);
                        if (pressure >= 95 && level.random.nextInt(3) == 0) {
                            // 接近满压自动微泄，发出尖锐汽笛声提醒玩家
                            level.playSound(null, pos, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.5F, 2.0F);
                        }
                    } else if (water == 0 && temp >= 260.0) {
                        // 干烧预警：冒黑烟 + 金属爆裂声
                        level.sendParticles(ParticleTypes.LARGE_SMOKE, pos.getX() + 0.5, pos.getY() + 1.1, pos.getZ() + 0.5,
                                3, 0.2, 0.15, 0.2, 0.03);
                        if (level.random.nextInt(4) == 0) {
                            level.playSound(null, pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.35F, 1.9F);
                        }
                        if (pressure > 0) data.putInt(TAG_PRESSURE, Math.max(0, pressure - 4));
                    }
                } else {
                    if (ScriptBlock.stageOf(state) != 0) ScriptBlock.setStage(level, pos, 0);
                    if (temp > 25.0) Heat.set(level, pos, Math.max(20.0, temp - 10.0));
                    if (pressure > 0) data.putInt(TAG_PRESSURE, Math.max(0, pressure - 3));
                }
            });

    /** 供周边工业设备查询该锅炉当前是否具备有效蒸汽压力（>= 30 bar）。 */
    public static boolean isPressurized(ServerLevel level, BlockPos pos) {
        if (!level.getBlockState(pos).is(STEAM_BOILER.block())) return false;
        return ScriptBlock.data(level, pos).getInt(TAG_PRESSURE) >= 30;
    }

    private static boolean hasAdjacentWater(ServerLevel level, BlockPos pos) {
        for (Direction d : Direction.values()) {
            if (level.getBlockState(pos.relative(d)).is(Blocks.WATER)) return true;
        }
        return false;
    }
}
