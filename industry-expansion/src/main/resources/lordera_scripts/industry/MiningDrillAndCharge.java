package industry.core;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 时代 I～II 工业开采双支柱（告别“一把镐子撸空矿脉”）：
 * <ul>
 *   <li><b>机械采矿钻机</b>（{@code lordera_industry:mining_drill}）：架在 {@link RegionalDeposits} 探测到的深层矿床上，
 *       贴接水车/蒸汽机/传动轴/马达后持续钻采该矿床对应的矿石与矿渣；</li>
 *   <li><b>定向采矿爆破包</b>（{@code lordera_industry:mining_charge}）：贴岩壁右键引爆，沿朝向精准炸出 3x3x4 规整隧道，
 *       完整保留矿石掉落（替代被削弱的原版 TNT 来开山修隧道、平跑道）。</li>
 * </ul>
 */
@Script(defaultOn = true)
public final class MiningDrillAndCharge extends RuleScript {
    private static final String TAG_EXTRACTED = "extracted";

    public static final ScriptBlock MINING_DRILL = ScriptBlock.define("lordera_industry:mining_drill")
            .cube("lordera_industry:block/slag_concrete", "lordera_industry:block/mining_drill", "minecraft:block/iron_block")
            .hardness(4.5F).tool("pickaxe").needsTool().sound("metal").keepsData()
            .onUse((state, level, pos, player, hit) -> {
                if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
                    return InteractionResult.SUCCESS;
                }
                RegionalDeposits.Deposit dep = RegionalDeposits.findNearest(sl, pos);
                if (dep == null || dep.center().distSqr(new BlockPos(pos.getX(), dep.center().getY(), pos.getZ())) > 24 * 24) {
                    sp.displayClientMessage(Component.translatable("message.lordera_industry.drill.no_deposit"), true);
                    return InteractionResult.SUCCESS;
                }
                boolean powered = hasAdjacentDrive(sl, pos);
                int done = ScriptBlock.data(sl, pos).getInt(TAG_EXTRACTED);
                Component kindName = Component.translatable("deposit.lordera_industry." + dep.kind().key);
                sp.displayClientMessage(Component.translatable(
                        powered ? "message.lordera_industry.drill.running" : "message.lordera_industry.drill.need_power",
                        kindName, done, dep.totalYield()), true);
                return InteractionResult.SUCCESS;
            })
            .onTick(60, (state, level, pos, data) -> {
                if (!hasAdjacentDrive(level, pos)) return;
                RegionalDeposits.Deposit dep = RegionalDeposits.findNearest(level, pos);
                if (dep == null || dep.center().distSqr(new BlockPos(pos.getX(), dep.center().getY(), pos.getZ())) > 24 * 24) {
                    return;
                }
                int extracted = data.getInt(TAG_EXTRACTED);
                if (extracted >= dep.totalYield()) return;

                int batch = Math.max(1, dep.grade());
                data.putInt(TAG_EXTRACTED, extracted + batch);

                ItemStack oreDrop = oreForDeposit(dep.kind(), batch);
                level.addFreshEntity(new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 1.15, pos.getZ() + 0.5, oreDrop));
                if (level.random.nextInt(2) == 0) {
                    level.addFreshEntity(new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 1.1, pos.getZ() + 0.5,
                            IndustryOresAndResources.SLAG.stack(1)));
                }
                level.playSound(null, pos, SoundEvents.GRINDSTONE_USE, SoundSource.BLOCKS, 0.4F, 0.7F);
                level.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + 0.2, pos.getZ() + 0.5,
                        4, 0.25, 0.1, 0.25, 0.02);
            });

    public static final ScriptBlock MINING_CHARGE = ScriptBlock.define("lordera_industry:mining_charge")
            .cube("lordera_industry:block/mining_charge")
            .shape(3, 0, 3, 13, 10, 13)
            .hardness(1.2F).sound("metal")
            .onUse((state, level, pos, player, hit) -> {
                if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
                    return InteractionResult.SUCCESS;
                }
                Direction blastDir = hit.getDirection().getOpposite();
                sl.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                sl.playSound(null, pos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.4F, 0.9F);
                sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                        1, 0, 0, 0, 0);

                // 沿 blastDir 精准掘进 3x3x4 规整隧道（完整保留方块掉落，不炸毁基岩与机器）
                Direction u = blastDir.getAxis() == Direction.Axis.Y ? Direction.EAST : Direction.UP;
                Direction v = blastDir.getAxis() == Direction.Axis.Y ? Direction.SOUTH : blastDir.getClockWise();
                int broken = 0;
                for (int depth = 1; depth <= 4; depth++) {
                    for (int du = -1; du <= 1; du++) {
                        for (int dv = -1; dv <= 1; dv++) {
                            BlockPos target = pos.relative(blastDir, depth).relative(u, du).relative(v, dv);
                            if (!sl.isLoaded(target)) continue;
                            BlockState ts = sl.getBlockState(target);
                            if (ts.isAir() || ts.getDestroySpeed(sl, target) < 0 || ts.getDestroySpeed(sl, target) > 25.0F) continue;
                            sl.destroyBlock(target, true, sp);
                            broken++;
                        }
                    }
                }
                sp.displayClientMessage(Component.translatable("message.lordera_industry.charge.fired", broken), true);
                return InteractionResult.SUCCESS;
            });

    private static boolean hasAdjacentDrive(ServerLevel level, BlockPos pos) {
        for (Direction d : Direction.values()) {
            BlockPos adj = pos.relative(d);
            if (SteamBoilerMultiblock.isPressurized(level, adj)) return true;
            String path = BuiltInRegistries.BLOCK.getKey(level.getBlockState(adj).getBlock()).getPath();
            if (path.contains("kinetic_shaft") || path.contains("cogwheel") || path.contains("gearbox")
                    || path.contains("water_wheel") || path.contains("wind_rotor") || path.contains("steam_engine")
                    || path.contains("electric_motor") || path.contains("creative_motor")) {
                return true;
            }
        }
        return false;
    }

    private static ItemStack oreForDeposit(RegionalDeposits.Kind kind, int count) {
        return switch (kind) {
            case TIN -> new ItemStack(IndustryOresAndResources.TIN_ORE.block(), count);
            case ZINC -> new ItemStack(IndustryOresAndResources.ZINC_ORE.block(), count);
            case BAUXITE -> new ItemStack(IndustryOresAndResources.BAUXITE_ORE.block(), count);
            case SULFUR -> new ItemStack(IndustryOresAndResources.SULFUR_ORE.block(), count);
            case SALTPETER -> new ItemStack(IndustryOresAndResources.SALTPETER_ORE.block(), count);
            case LIMESTONE -> new ItemStack(IndustryOresAndResources.LIMESTONE.block(), count);
            case CRUDE_OIL -> IndustryOresAndResources.PLANT_OIL.stack(count);
        };
    }
}
