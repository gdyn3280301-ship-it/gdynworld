package demo.slots;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.ScriptItem;

public final class CrossbowSlotDemo extends RuleScript {
    public static final ScriptItem CROSSBOW = ScriptItem.define("demo:slot_crossbow").crossbow(32, 1.1F)
            .texture("minecraft:item/crossbow_standby")
            .useFrames("minecraft:item/crossbow_pulling_0", "minecraft:item/crossbow_pulling_1", "minecraft:item/crossbow_pulling_2");
}
