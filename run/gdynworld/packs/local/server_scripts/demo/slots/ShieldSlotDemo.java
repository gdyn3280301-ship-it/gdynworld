package demo.slots;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.ScriptItem;

public final class ShieldSlotDemo extends RuleScript {
    public static final ScriptItem SHIELD = ScriptItem.define("demo:slot_shield").shield().durability(420)
            .texture("minecraft:entity/shield_base_nopattern").useFrames("minecraft:entity/shield_base");
}
