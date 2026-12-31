package industry.core;

import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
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
 * 时代 II 3x3x3 多方块砖石焦煤窑（{@code lordera_industry:coke_oven_door}）：
 * 将普通煤炭无氧干馏为高热值<b>冶金焦煤（Coke）</b>并副产植物油/煤焦油，供给鼓风高炉与蒸汽机车。
 */
@Script(defaultOn = true)
public final class CokeOvenMultiblock extends RuleScript {
    private static final String TAG_COAL = "coal";
    private static final String TAG_PROG = "prog";
    private static final String TAG_DONE = "done";

    public static final ScriptItem COKE = ScriptItem.define("lordera_industry:coke")
            .texture("lordera_industry:item/coke")
            .stackSize(64);

    public static final ScriptBlock COKE_OVEN_DOOR = ScriptBlock.define("lordera_industry:coke_oven_door")
            .cube("minecraft:block/bricks", "lordera_industry:block/coke_oven_off", "minecraft:block/bricks")
            .stage(1, s -> s.cube("minecraft:block/bricks", "lordera_industry:block/coke_oven_on", "minecraft:block/bricks")
                    .emissive().light(12))
            .hardness(4.0F).tool("pickaxe").needsTool().sound("stone").keepsData()
            .onUse((state, level, pos, player, hit) -> {
                if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
                    return InteractionResult.SUCCESS;
                }
                int missing = check3x3x3Bricks(sl, pos);
                if (missing > 0) {
                    ScriptBlock.setStage(sl, pos, 0);
                    sp.displayClientMessage(Component.translatable("message.lordera_industry.coke.incomplete", missing), true);
                    return InteractionResult.SUCCESS;
                }

                CompoundTag data = ScriptBlock.data(sl, pos);
                int done = data.getInt(TAG_DONE);
                if (done > 0 && sp.getMainHandItem().isEmpty()) {
                    data.putInt(TAG_DONE, 0);
                    ItemStack out = COKE.stack(done);
                    if (!sp.addItem(out)) {
                        sl.addFreshEntity(new ItemEntity(sl, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, out));
                    }
                    sl.playSound(null, pos, SoundEvents.STONE_BREAK, SoundSource.BLOCKS, 0.6F, 1.1F);
                    sp.displayClientMessage(Component.translatable("message.lordera_industry.coke.collected", done), true);
                    return InteractionResult.SUCCESS;
                }

                ItemStack held = sp.getMainHandItem();
                if (held.is(Items.COAL)) {
                    int add = Math.min(held.getCount(), 32 - data.getInt(TAG_COAL));
                    if (add > 0) {
                        if (!sp.isCreative()) held.shrink(add);
                        data.putInt(TAG_COAL, data.getInt(TAG_COAL) + add);
                        ScriptBlock.setStage(sl, pos, 1);
                        sl.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.5F, 0.9F);
                        sp.displayClientMessage(Component.translatable("message.lordera_industry.coke.loaded",
                                data.getInt(TAG_COAL)), true);
                        return InteractionResult.SUCCESS;
                    }
                }

                sp.displayClientMessage(Component.translatable("message.lordera_industry.coke.status",
                        data.getInt(TAG_COAL), data.getInt(TAG_PROG), data.getInt(TAG_DONE)), true);
                return InteractionResult.SUCCESS;
            })
            .onTick(40, (state, level, pos, data) -> {
                int coal = data.getInt(TAG_COAL);
                if (coal <= 0) {
                    if (ScriptBlock.stageOf(state) != 0) ScriptBlock.setStage(level, pos, 0);
                    return;
                }
                if (check3x3x3Bricks(level, pos) > 0) {
                    ScriptBlock.setStage(level, pos, 0);
                    return;
                }
                if (ScriptBlock.stageOf(state) != 1) ScriptBlock.setStage(level, pos, 1);
                Heat.set(level, pos, Math.max(Heat.get(level, pos), 480.0));
                level.sendParticles(ParticleTypes.LARGE_SMOKE, pos.getX() + 0.5, pos.getY() + 2.3, pos.getZ() + 0.5,
                        2, 0.2, 0.1, 0.2, 0.02);

                int prog = data.getInt(TAG_PROG) + 20;
                if (prog >= 100) {
                    data.putInt(TAG_PROG, 0);
                    data.putInt(TAG_COAL, coal - 1);
                    data.putInt(TAG_DONE, Math.min(64, data.getInt(TAG_DONE) + 1));
                    // 每 4 块焦煤副产 1 瓶煤焦油/工业油
                    if (level.random.nextInt(4) == 0) {
                        level.addFreshEntity(new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 1.2,
                                IndustryOresAndResources.PLANT_OIL.stack(1)));
                    }
                } else {
                    data.putInt(TAG_PROG, prog);
                }
            });

    /** 校验焦煤窑门周围的 3x3x3 砖石结构（以门为底面中心，需至少 16 块红砖/耐火砖构成窑体）。 */
    private static int check3x3x3Bricks(ServerLevel level, BlockPos center) {
        int bricks = 0;
        for (int dy = 0; dy <= 2; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    BlockState st = level.getBlockState(center.offset(dx, dy, dz));
                    Block b = st.getBlock();
                    if (b == IndustryAlloysAndRefractory.FIREBRICK.block()
                            || b == Blocks.BRICKS || b == Blocks.DEEPSLATE_BRICKS || b == Blocks.NETHER_BRICKS
                            || b == IndustryOresAndResources.SLAG_CONCRETE.block()) {
                        bricks++;
                    }
                }
            }
        }
        return Math.max(0, 16 - bricks);
    }
}
