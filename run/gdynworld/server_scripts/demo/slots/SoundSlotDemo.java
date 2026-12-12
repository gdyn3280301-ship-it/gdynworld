package demo.slots;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.ScriptSounds;

/** 用 /playsound 的补全选择 gdynworld:sound_slot_N。 */
public final class SoundSlotDemo extends RuleScript {
    public static final ScriptSounds CHIME = ScriptSounds.define("demo:slot_chime", "server:sounds/slot_demo_chime")
            .subtitle("subtitles.demo.slot_chime");
}
