package demo;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import net.minecraft.world.InteractionResult;

/**
 * 多个状态的脚本方块（{@code /lordera give @s demo:switch_lamp}、{@code demo:crystal_bud}）。全用内置贴图和模型。
 * <ul>
 *   <li>开关灯：右键在状态 0（灭）和 1（亮、发光、输出 15 级红石信号）之间切；旁边有红石信号时自己亮。</li>
 *   <li>水晶芽：四个状态从小芽长到晶簇（随机刻长一级），越大越亮。</li>
 * </ul>
 * 状态就是原版方块属性 {@code stage}，{@code /setblock ~ ~ ~ gdynworld:block_solid_0[stage=1]} 也行。
 */
public class StageBlockDemo extends RuleScript {
    static final ScriptBlock SWITCH_LAMP = ScriptBlock.define("demo:switch_lamp")
            .cube("minecraft:block/redstone_lamp").hardness(0.3F).sound("glass")
            .stage(1, s -> s.cube("minecraft:block/redstone_lamp_on").emissive().light(15).signal(15))
            .onUse((state, level, pos, player, hit) -> {
                ScriptBlock.setStage(level, pos, 1 - ScriptBlock.stageOf(state));
                return InteractionResult.SUCCESS;
            })
            .onNeighbor((state, level, pos, power) -> {
                if (power > 0 && ScriptBlock.stageOf(state) == 0) {
                    ScriptBlock.setStage(level, pos, 1);
                }
            });

    static final ScriptBlock CRYSTAL_BUD = ScriptBlock.define("demo:crystal_bud")
            .model("minecraft:block/small_amethyst_bud").cutout().noCollision().hardness(0.5F).sound("amethyst").light(1)
            .stage(1, s -> s.model("minecraft:block/medium_amethyst_bud").light(2))
            .stage(2, s -> s.model("minecraft:block/large_amethyst_bud").light(4))
            .stage(3, s -> s.model("minecraft:block/amethyst_cluster").light(5))
            .onRandomTick((state, level, pos, random) -> {
                int stage = ScriptBlock.stageOf(state);
                if (stage < 3 && random.nextInt(3) == 0) {
                    ScriptBlock.setStage(level, pos, stage + 1);
                }
            });
}
