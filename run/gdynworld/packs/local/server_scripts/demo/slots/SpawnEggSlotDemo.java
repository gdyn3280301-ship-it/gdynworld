package demo.slots;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.ScriptItem;

public final class SpawnEggSlotDemo extends RuleScript {
    public static final ScriptItem ZOMBIE = ScriptItem.define("demo:slot_zombie_egg")
            .spawnEgg("minecraft:zombie", 0x305760, 0xB8FF90);
    public static final ScriptItem COPY = ScriptItem.define("demo:slot_guard_egg")
            .npcEgg("unsorted", "Guard", 0x53415F, 0xEEB65B);
}
