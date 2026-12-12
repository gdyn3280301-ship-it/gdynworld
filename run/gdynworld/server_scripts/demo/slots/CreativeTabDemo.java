package demo.slots;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import com.gaodynasty.gdynworld.api.script.ScriptTabs;
import net.minecraft.world.item.Items;

/** 静态声明随脚本收集，创造模式打开「空位示例」分页。 */
public final class CreativeTabDemo extends RuleScript {
    public static final ScriptTabs TAB = ScriptTabs.define("demo:slot_demos")
            .icon(Items.NETHER_STAR).items(Items.COMPASS, Items.SPYGLASS)
            .stack(() -> ScriptItem.stackOf("demo:slot_longbow", 1));
}
