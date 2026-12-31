package industry.core;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * 领主纪元：工业 — 第一批核心自然资源、割胶产线与废料建材注册（零重复注册，命名空间 lordera_industry）。
 */
@Script(defaultOn = true)
public final class IndustryOresAndResources extends RuleScript {
    // ---- 核心原材料物品 ----
    public static final ScriptItem RAW_LATEX = ScriptItem.define("lordera_industry:raw_latex")
            .texture("lordera_industry:item/raw_latex")
            .stackSize(64);

    public static final ScriptItem INDUSTRIAL_RUBBER = ScriptItem.define("lordera_industry:industrial_rubber")
            .texture("lordera_industry:item/industrial_rubber")
            .stackSize(64);

    public static final ScriptItem PLANT_OIL = ScriptItem.define("lordera_industry:plant_oil")
            .texture("lordera_industry:item/plant_oil")
            .stackSize(16);

    public static final ScriptItem SLAG = ScriptItem.define("lordera_industry:slag")
            .texture("lordera_industry:item/slag")
            .stackSize(64);

    // ---- 5 种区域富矿 + 石灰石 + 炉渣混凝土 ----
    public static final ScriptBlock TIN_ORE = ScriptBlock.define("lordera_industry:tin_ore")
            .cube("lordera_industry:block/tin_ore")
            .hardness(3.0F).tool("pickaxe").needsTool().sound("stone");

    public static final ScriptBlock ZINC_ORE = ScriptBlock.define("lordera_industry:zinc_ore")
            .cube("lordera_industry:block/zinc_ore")
            .hardness(3.5F).tool("pickaxe").needsTool().sound("stone");

    public static final ScriptBlock BAUXITE_ORE = ScriptBlock.define("lordera_industry:bauxite_ore")
            .cube("lordera_industry:block/bauxite_ore")
            .hardness(4.0F).tool("pickaxe").needsTool().sound("stone");

    public static final ScriptBlock SULFUR_ORE = ScriptBlock.define("lordera_industry:sulfur_ore")
            .cube("lordera_industry:block/sulfur_ore")
            .hardness(3.5F).tool("pickaxe").needsTool().sound("stone");

    public static final ScriptBlock SALTPETER_ORE = ScriptBlock.define("lordera_industry:saltpeter_ore")
            .cube("lordera_industry:block/saltpeter_ore")
            .hardness(2.8F).tool("pickaxe").needsTool().sound("stone");

    public static final ScriptBlock LIMESTONE = ScriptBlock.define("lordera_industry:limestone")
            .cube("lordera_industry:block/limestone")
            .hardness(2.0F).tool("pickaxe").needsTool().sound("stone");

    public static final ScriptBlock SLAG_CONCRETE = ScriptBlock.define("lordera_industry:slag_concrete")
            .cube("lordera_industry:block/slag_concrete")
            .hardness(6.0F).tool("pickaxe").needsTool().sound("stone");

    // ---- 橡胶原木割胶口（stage 0=满胶可割, stage 1=已割待自然恢复） ----
    public static final ScriptBlock RUBBER_LOG_TAP = ScriptBlock.define("lordera_industry:rubber_log_tap")
            .cube("minecraft:block/spruce_log_top", "lordera_industry:block/rubber_log_tap", "minecraft:block/spruce_log_top")
            .stage(1, s -> s.cube("minecraft:block/spruce_log_top", "minecraft:block/spruce_log", "minecraft:block/spruce_log_top"))
            .hardness(2.2F).tool("axe").sound("wood")
            .onUse((state, level, pos, player, hit) -> {
                if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
                    return InteractionResult.SUCCESS;
                }
                int stage = ScriptBlock.stageOf(state);
                if (stage != 0) {
                    sp.displayClientMessage(Component.translatable("message.lordera_industry.rubber.empty"), true);
                    return InteractionResult.SUCCESS;
                }
                ScriptBlock.setStage(sl, pos, 1);
                ItemStack latex = RAW_LATEX.stack(1 + sl.random.nextInt(2));
                if (!sp.addItem(latex)) {
                    ItemEntity drop = new ItemEntity(sl, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, latex);
                    sl.addFreshEntity(drop);
                }
                sl.playSound(null, pos, SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.BLOCKS, 0.7F, 1.15F);
                sl.sendParticles(ParticleTypes.DRIPPING_HONEY, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                        5, 0.25, 0.2, 0.25, 0.01);
                sp.displayClientMessage(Component.translatable("message.lordera_industry.rubber.tapped"), true);
                return InteractionResult.SUCCESS;
            })
            .onRandomTick((state, level, pos, random) -> {
                if (ScriptBlock.stageOf(state) == 1 && random.nextInt(5) == 0) {
                    ScriptBlock.setStage(level, pos, 0);
                }
            });
}
