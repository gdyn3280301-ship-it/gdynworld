package demo;

import com.gaodynasty.gdynworld.api.script.Mounts;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.ScriptDef;
import net.minecraft.world.entity.LivingEntity;

/** 演示：每份挂载独立挡三次伤害，前一份耗尽后才消耗下一份。 */
public final class ShieldDefinitions {
    public static final Param.Int CHARGES = Param.integer("charges", 3).range(0, 20);

    public static final ScriptDef SHIELD = ScriptDef.npc("demo:god_shield")
            .multi().tags("demo:shield").param(CHARGES)
            .hook("hurt", (script, self, args) -> {
                int left = CHARGES.getInt(script);
                if (left > 0) {
                    CHARGES.set(script, left - 1);
                    args.cancel(false);
                }
            });

    public static void giveTwo(LivingEntity npc) {
        Mounts.add(npc, SHIELD, null);
        Mounts.add(npc, SHIELD, null);
    }
}
