package examples;

import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

/**
 * Example NPC script. Its name is the class name: "Regeneration".
 * Attach it with the script wand (right-click an NPC). Texts are in lang/*.json.
 */
public class Regeneration extends NpcScript {
    /** Fields are per attachment: every NPC counts its own kills. */
    private int kills;

    /**
     * Passive skill, method form. Its id is the method name: "regen".
     * Every 100 ticks (5 s) it heals 1 HP, but only while the NPC is hurt (the "when" method).
     */
    @Effect(interval = 100, when = "isHurt")
    public void regen(GdynNpc npc) {
        npc.heal(1.0F);
    }

    boolean isHurt(GdynNpc npc) {
        return npc.getHealth() < npc.getMaxHealth();
    }

    /**
     * Active skill, class form. Its id is the class name: "LastStand".
     * Shown as a button in the unit panel; usable only below 10 HP; 30 s cooldown; costs 30 mana.
     */
    @Effect(cooldown = 600, mana = 30)
    public static class LastStand extends Skill<GdynNpc> {
        @Override
        public boolean canCast(GdynNpc npc) {
            return npc.getHealth() < 10.0F;
        }

        @Override
        public String reason(GdynNpc npc) {
            return "effect.Regeneration.LastStand.reason"; // lang key, shown when it can't be cast
        }

        @Override
        public void cast(GdynNpc npc) {
            npc.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 2));
            npc.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100, 1));
        }
    }

    /** Events are hooks on the script (just override them). 3 kills reset LastStand's cooldown. */
    @Override
    public void onKill(GdynNpc npc, LivingEntity victim) {
        if (++kills >= 3) {
            kills = 0;
            skill(LastStand.class).resetCooldown();
        }
    }
}
