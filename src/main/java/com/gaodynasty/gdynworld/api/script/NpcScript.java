package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * Base class of NPC scripts. The script's name is its class name; attach it to NPCs with the
 * script wand (the same script may be attached several times; each attachment is its own object,
 * so fields are per NPC).
 * <p>
 * Hooks are plain overrides. Only the hooks a script actually overrides are ever called: an empty
 * script costs nothing, however many are attached. {@link #onTick} runs every tick, so prefer a
 * passive {@link Effect} with an interval for periodic work.
 */
public abstract class NpcScript extends ScriptBase {
    /** Attached (also after loading or a script reload). */
    public void onAttach(GdynNpc npc) {}

    /** Detached (removed, reloaded, or the NPC unloads / moves into a building). */
    public void onDetach(GdynNpc npc) {}

    /** Every server tick. */
    public void onTick(GdynNpc npc) {}

    /** After the NPC took damage. */
    public void onHurt(GdynNpc npc, DamageSource source, float amount) {}

    /** The NPC died. */
    public void onDeath(GdynNpc npc, DamageSource source) {}

    /** The NPC killed something. */
    public void onKill(GdynNpc npc, LivingEntity victim) {}
}
