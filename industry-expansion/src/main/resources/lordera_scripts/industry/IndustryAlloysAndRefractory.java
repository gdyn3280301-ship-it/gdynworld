package industry.core;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import com.gaodynasty.gdynworld.api.script.ScriptItem;

/**
 * 时代 II 工业冶金基础材料：
 * <ul>
 *   <li>耐火砖块（{@code lordera_industry:firebrick}）：高炉与焦煤窑的优质耐火砌体；</li>
 *   <li>工业锻钢锭（{@code lordera_industry:steel_ingot}）：鼓风高炉 1100°C 以上炼出；</li>
 *   <li>工业黄铜锭（{@code lordera_industry:brass_ingot}）：铜 + 锌合金，用于阀门、仪表与精密传动。</li>
 * </ul>
 */
@Script(defaultOn = true)
public final class IndustryAlloysAndRefractory extends RuleScript {
    public static final ScriptBlock FIREBRICK = ScriptBlock.define("lordera_industry:firebrick")
            .cube("lordera_industry:block/firebrick")
            .hardness(3.2F).tool("pickaxe").needsTool().sound("stone");

    public static final ScriptItem STEEL_INGOT = ScriptItem.define("lordera_industry:steel_ingot")
            .texture("lordera_industry:item/steel_ingot")
            .stackSize(64);

    public static final ScriptItem BRASS_INGOT = ScriptItem.define("lordera_industry:brass_ingot")
            .texture("lordera_industry:item/brass_ingot")
            .stackSize(64);
}
