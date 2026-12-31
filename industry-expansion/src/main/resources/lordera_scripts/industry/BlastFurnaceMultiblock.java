package industry.core;

import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 时代 II 3x4x3 立式多方块砖石鼓风高炉核心（{@code lordera_industry:blast_furnace_hearth}）。
 * <p>
 * 物理工艺规则（完全去 UI 化）：
 * <ul>
 *   <li>多方块结构：以核心炉缸为底面中心（y=0），向外围筑 3x3 砖石底座（y=0）、3x3 中空炉膛（y=1..2，中心留空）及顶层炉口（y=3）；</li>
 *   <li>烟囱排烟：炉口上方建议接至少 2 格烟囱，否则排烟不畅降低升温效率并冒浓烟；</li>
 *   <li>鼓风升温：仅靠自然通风最高约 820°C（炼铁/铜）；旁边贴放鼓风设备/风扇/水车传动轴可冲破 1150°C 炼出<b>锻钢</b>并产出<b>工业炉渣</b>。</li>
 * </ul>
 */
@Script(defaultOn = true)
public final class BlastFurnaceMultiblock extends RuleScript {
    private static final String TAG_FUEL = "fuel";
    private static final String TAG_IRON = "iron";
    private static final String TAG_FLUX = "flux";
    private static final String TAG_PROG = "prog";

    public static final ScriptBlock HEARTH = ScriptBlock.define("lordera_industry:blast_furnace_hearth")
            .cube("lordera_industry:block/slag_concrete", "lordera_industry:block/blast_furnace_off", "lordera_industry:block/slag_concrete")
            .stage(1, s -> s.cube("lordera_industry:block/slag_concrete", "lordera_industry:block/blast_furnace_off", "lordera_industry:block/slag_concrete"))
            .stage(2, s -> s.cube("lordera_industry:block/slag_concrete", "lordera_industry:block/blast_furnace_on", "lordera_industry:block/slag_concrete")
                    .emissive().light(15))
            .hardness(5.0F).tool("pickaxe").needsTool().sound("stone").keepsData()
            .onUse((state, level, pos, player, hit) -> {
                if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
                    return InteractionResult.SUCCESS;
                }
                StructureCheck check = checkStructure(sl, pos);
                if (!check.valid) {
                    ScriptBlock.setStage(sl, pos, 0);
                    sp.displayClientMessage(Component.translatable("message.lordera_industry.bf.incomplete", check.missing), true);
                    return InteractionResult.SUCCESS;
                }
                if (ScriptBlock.stageOf(state) == 0) {
                    ScriptBlock.setStage(sl, pos, 1);
                    sl.playSound(null, pos, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.7F, 1.1F);
                }

                CompoundTag data = ScriptBlock.data(sl, pos);
                ItemStack held = sp.getMainHandItem();
                if (CokeOvenMultiblock.COKE.is(held) || held.is(Items.COAL) || held.is(Items.CHARCOAL) || held.is(Items.COAL_BLOCK)) {
                    int add = CokeOvenMultiblock.COKE.is(held) ? 60 : (held.is(Items.COAL_BLOCK) ? 180 : 20);
                    if (!sp.isCreative()) held.shrink(1);
                    data.putInt(TAG_FUEL, Math.min(2000, data.getInt(TAG_FUEL) + add));
                    sl.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.5F, 1.1F);
                    sp.displayClientMessage(Component.translatable("message.lordera_industry.bf.loaded_fuel", data.getInt(TAG_FUEL)), true);
                    return InteractionResult.SUCCESS;
                }
                if (held.is(Items.RAW_IRON) || held.is(Items.IRON_INGOT)) {
                    if (!sp.isCreative()) held.shrink(1);
                    data.putInt(TAG_IRON, Math.min(64, data.getInt(TAG_IRON) + 1));
                    sl.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.5F, 0.9F);
                    sp.displayClientMessage(Component.translatable("message.lordera_industry.bf.loaded_ore",
                            data.getInt(TAG_IRON), data.getInt(TAG_FLUX)), true);
                    return InteractionResult.SUCCESS;
                }
                if (held.is(IndustryOresAndResources.LIMESTONE.block().asItem())) {
                    if (!sp.isCreative()) held.shrink(1);
                    data.putInt(TAG_FLUX, Math.min(64, data.getInt(TAG_FLUX) + 2));
                    sl.playSound(null, pos, SoundEvents.STONE_PLACE, SoundSource.BLOCKS, 0.6F, 1.0F);
                    sp.displayClientMessage(Component.translatable("message.lordera_industry.bf.loaded_ore",
                            data.getInt(TAG_IRON), data.getInt(TAG_FLUX)), true);
                    return InteractionResult.SUCCESS;
                }

                double temp = Heat.get(sl, pos);
                sp.displayClientMessage(Component.translatable("message.lordera_industry.bf.status",
                        (int) Math.round(temp), data.getInt(TAG_FUEL), data.getInt(TAG_IRON), data.getInt(TAG_FLUX),
                        check.chimneyHeight), true);
                return InteractionResult.SUCCESS;
            })
            .onTick(20, (state, level, pos, data) -> {
                if (ScriptBlock.stageOf(state) == 0) return;
                StructureCheck check = checkStructure(level, pos);
                if (!check.valid) {
                    ScriptBlock.setStage(level, pos, 0);
                    return;
                }

                int fuel = data.getInt(TAG_FUEL);
                boolean hasBlast = hasForcedBlast(level, pos);
                double maxTemp = (hasBlast ? 1280.0 : 820.0) + Math.min(120.0, check.chimneyHeight * 30.0);
                double cur = Heat.get(level, pos);

                if (fuel > 0) {
                    data.putInt(TAG_FUEL, fuel - 1);
                    double rise = hasBlast ? 42.0 : 20.0;
                    if (cur < maxTemp) {
                        cur = Math.min(maxTemp, cur + rise);
                        Heat.set(level, pos, cur);
                    }
                    if (ScriptBlock.stageOf(state) != 2) ScriptBlock.setStage(level, pos, 2);

                    // 烟囱顶端排出高耸黑烟；无烟囱则在炉口弥漫浓烟
                    BlockPos smokeAt = pos.above(4 + check.chimneyHeight);
                    level.sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
                            smokeAt.getX() + 0.5, smokeAt.getY() + 0.2, smokeAt.getZ() + 0.5,
                            check.chimneyHeight >= 2 ? 2 : 5, 0.25, 0.1, 0.25, 0.04);

                    // 高温 >= 1100°C 且具备铁料 → 冶炼锻钢 + 炉渣
                    int iron = data.getInt(TAG_IRON);
                    if (iron > 0 && cur >= 1100.0) {
                        int prog = data.getInt(TAG_PROG) + (data.getInt(TAG_FLUX) > 0 ? 25 : 14);
                        if (prog >= 100) {
                            data.putInt(TAG_PROG, 0);
                            data.putInt(TAG_IRON, iron - 1);
                            if (data.getInt(TAG_FLUX) > 0) data.putInt(TAG_FLUX, data.getInt(TAG_FLUX) - 1);

                            ItemStack out = IndustryAlloysAndRefractory.STEEL_INGOT.stack(1);
                            spawnTapDrop(level, pos, out);
                            spawnTapDrop(level, pos, IndustryOresAndResources.SLAG.stack(1));
                            level.playSound(null, pos, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.55F, 1.3F);
                            level.sendParticles(ParticleTypes.FLAME, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 1.1,
                                    6, 0.15, 0.1, 0.15, 0.02);
                        } else {
                            data.putInt(TAG_PROG, prog);
                        }
                    }
                } else {
                    if (cur > 25.0) Heat.set(level, pos, Math.max(20.0, cur - 14.0));
                    if (ScriptBlock.stageOf(state) == 2 && cur < 200.0) ScriptBlock.setStage(level, pos, 1);
                }
            });

    private record StructureCheck(boolean valid, int missing, int chimneyHeight) {}

    private static StructureCheck checkStructure(ServerLevel level, BlockPos center) {
        int missing = 0;
        // y=0: 3x3 底座外圈 8 格必须是耐火砖/砖块/深板岩砖
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                if (!isRefractory(level.getBlockState(center.offset(dx, 0, dz)))) missing++;
            }
        }
        // y=1..2: 3x3 外壳 8 格耐火砖（中心留空作炉膛）
        for (int dy = 1; dy <= 2; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    if (!isRefractory(level.getBlockState(center.offset(dx, dy, dz)))) missing++;
                }
            }
        }
        // y=3: 顶部收口四边至少 4 格耐火砖
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (!isRefractory(level.getBlockState(center.above(3).relative(d)))) missing++;
        }

        // 计算顶部烟囱高度（y=4..11 连续围绕中心开口的砖壁）
        int chimney = 0;
        for (int h = 0; h < 8; h++) {
            BlockPos ringCenter = center.above(4 + h);
            boolean ringOk = true;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                if (!isRefractory(level.getBlockState(ringCenter.relative(d)))) {
                    ringOk = false;
                    break;
                }
            }
            if (ringOk) chimney++;
            else break;
        }
        return new StructureCheck(missing == 0, missing, chimney);
    }

    private static boolean isRefractory(BlockState st) {
        Block b = st.getBlock();
        return b == IndustryAlloysAndRefractory.FIREBRICK.block()
                || b == Blocks.BRICKS || b == Blocks.DEEPSLATE_BRICKS || b == Blocks.NETHER_BRICKS
                || b == Blocks.POLISHED_BLACKSTONE_BRICKS || b == IndustryOresAndResources.SLAG_CONCRETE.block();
    }

    /** 检查高炉底层外围 2 格内是否有承压蒸汽锅炉、水车/风车/蒸汽机/创造马达/传动轴提供强制鼓风。 */
    private static boolean hasForcedBlast(ServerLevel level, BlockPos center) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) continue;
                BlockPos p = center.offset(dx, 0, dz);
                if (SteamBoilerMultiblock.isPressurized(level, p)) return true;
                String path = BuiltInRegistries.BLOCK.getKey(level.getBlockState(p).getBlock()).getPath();
                if (path.contains("water_wheel") || path.contains("wind_rotor") || path.contains("steam_engine")
                        || path.contains("kinetic_shaft") || path.contains("creative_motor") || path.contains("electric_motor")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void spawnTapDrop(ServerLevel level, BlockPos pos, ItemStack stack) {
        ItemEntity drop = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 1.55, stack);
        drop.setDeltaMovement(0.0, 0.12, 0.08);
        level.addFreshEntity(drop);
    }
}
