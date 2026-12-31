package industry.core;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 时代 I 防风油灯（{@code lordera_industry:storm_lamp}）：
 * 完全防雨防酸雨、亮度 14，配合「夜晚全黑」与「火把遇雨熄灭」成为前期前哨与工坊的核心稳定光源。
 * 投入植物油/煤炭/木炭补充燃料，每份可燃烧 60 分钟（低开销每 20 刻扣减一次）。
 */
@Script(defaultOn = true)
public final class StormLampScript extends RuleScript {
    private static final String TAG_OIL = "oil_sec";
    private static final int MAX_OIL_SEC = 7200; // 最长存 2 小时燃料

    public static final ScriptBlock STORM_LAMP = ScriptBlock.define("lordera_industry:storm_lamp")
            .cube("lordera_industry:block/slag_concrete", "lordera_industry:block/storm_lamp_off", "lordera_industry:block/slag_concrete")
            .cutout().shape(4, 0, 4, 12, 13, 12)
            .stage(1, s -> s.cube("lordera_industry:block/slag_concrete", "lordera_industry:block/storm_lamp_on", "lordera_industry:block/slag_concrete")
                    .emissive().light(14).shape(4, 0, 4, 12, 13, 12))
            .hardness(1.8F).sound("metal").keepsData()
            .onUse((state, level, pos, player, hit) -> {
                if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
                    return InteractionResult.SUCCESS;
                }
                var data = ScriptBlock.data(sl, pos);
                int oil = data.getInt(TAG_OIL);
                ItemStack held = sp.getMainHandItem();

                int addSec = fuelSeconds(held);
                if (addSec > 0) {
                    if (!sp.isCreative()) held.shrink(1);
                    oil = Math.min(MAX_OIL_SEC, oil + addSec);
                    data.putInt(TAG_OIL, oil);
                    ScriptBlock.setStage(sl, pos, 1);
                    sl.playSound(null, pos, SoundEvents.FLINTANDSTEEL_USE, SoundSource.BLOCKS, 0.7F, 1.25F);
                    sp.displayClientMessage(Component.translatable("message.lordera_industry.lamp.refueled", oil / 60), true);
                    return InteractionResult.SUCCESS;
                }

                int stage = ScriptBlock.stageOf(state);
                if (stage == 1) {
                    ScriptBlock.setStage(sl, pos, 0);
                    sl.playSound(null, pos, SoundEvents.CANDLE_EXTINGUISH, SoundSource.BLOCKS, 0.6F, 1.0F);
                    sp.displayClientMessage(Component.translatable("message.lordera_industry.lamp.off", oil / 60), true);
                } else if (oil > 0) {
                    ScriptBlock.setStage(sl, pos, 1);
                    sl.playSound(null, pos, SoundEvents.FLINTANDSTEEL_USE, SoundSource.BLOCKS, 0.6F, 1.3F);
                    sp.displayClientMessage(Component.translatable("message.lordera_industry.lamp.on", oil / 60), true);
                } else {
                    sp.displayClientMessage(Component.translatable("message.lordera_industry.lamp.empty"), true);
                }
                return InteractionResult.SUCCESS;
            })
            .onTick(40, (state, level, pos, data) -> {
                if (ScriptBlock.stageOf(state) != 1) return;
                int oil = data.getInt(TAG_OIL);
                if (oil <= 2) {
                    data.putInt(TAG_OIL, 0);
                    ScriptBlock.setStage(level, pos, 0);
                    level.playSound(null, pos, SoundEvents.CANDLE_EXTINGUISH, SoundSource.BLOCKS, 0.5F, 0.9F);
                    return;
                }
                data.putInt(TAG_OIL, oil - 2);
                if (level.random.nextInt(4) == 0) {
                    level.sendParticles(ParticleTypes.SMALL_FLAME, pos.getX() + 0.5, pos.getY() + 0.65, pos.getZ() + 0.5,
                            1, 0.04, 0.02, 0.04, 0.0);
                }
            });

    private static int fuelSeconds(ItemStack stack) {
        if (stack.isEmpty()) return 0;
        if (IndustryOresAndResources.PLANT_OIL.is(stack)) return 3600;
        if (stack.is(Items.COAL) || stack.is(Items.CHARCOAL)) return 1800;
        return 0;
    }
}
