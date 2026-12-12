package core;

import com.gaodynasty.gdynworld.api.script.Damage;
import com.gaodynasty.gdynworld.api.script.Lifesteal;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.SkillTags;
import net.minecraft.server.MinecraftServer;

/**
 * 核心内置规则脚本 core:BasicLifesteal：带 {@code lifesteal} 语义的伤害（{@link Damage}）真的扣了血以后，攻击者按扣掉的血乘倍率回血。
 * 回血走 {@link Lifesteal#of}，所以修改点 {@code lordera:combat/lifesteal} 的吸血翻倍、重伤减疗、溢出转吸收照样生效。
 * 怎么让一下伤害带 {@code lifesteal}：脚本 {@code Damage.hurt(..., TagSet.of(SkillTags.LIFESTEAL))}、技能标签里有它、
 * 或者攻击者身上的效果 / 装备脚本在 {@code onDeal} 里 {@code hit.tag(SkillTags.LIFESTEAL)}（原版攻击也能这样加）。
 * 之后随「领主纪元-战斗」分发。
 */
@Script(defaultOn = true)
public class BasicLifesteal extends RuleScript {
    public static final String ID = "core:lifesteal";
    static final Param.Dbl RATIO = Param.decimal("ratio", 0.5).range(0, 2).step(0.05);

    @Override
    public void onAttach(MinecraftServer server) {
        double ratio = RATIO.get(this);
        Damage.onDealt(ID, (hit, dealt) -> {
            if (hit.attacker != null && hit.has(SkillTags.LIFESTEAL)) {
                Lifesteal.of(hit.attacker, hit.victim, (float) (dealt * ratio), hit.tags());
            }
        });
    }

    @Override
    public void onDetach(MinecraftServer server) {
        Damage.removeDealt(ID);
    }
}
