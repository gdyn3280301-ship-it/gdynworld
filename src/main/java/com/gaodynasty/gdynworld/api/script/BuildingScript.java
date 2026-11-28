package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/**
 * Base class of building scripts. The script's name is its class name; attach it to a building
 * type with the script wand (every building of that type gets its own instance). Only overridden
 * hooks are ever called, so empty scripts cost nothing.
 */
public abstract class BuildingScript extends ScriptBase {
    /** Attached (also after loading or a script reload). */
    public void onAttach(ServerLevel level, BuildingInstance building) {}

    /** Detached (removed, reloaded, building gone or abandoned). */
    public void onDetach(ServerLevel level, BuildingInstance building) {}

    /** Every server tick. Prefer a passive {@link Effect} with an interval. */
    public void onTick(ServerLevel level, BuildingInstance building) {}

    /** The building just started working (first completion, or repaired). */
    public void onWorking(ServerLevel level, BuildingInstance building) {}

    /** The building stopped working (damaged below its threshold, or being taken apart). */
    public void onBroken(ServerLevel level, BuildingInstance building) {}

    /** An NPC moved in (it is saved data now). */
    public void onResidentEnter(ServerLevel level, BuildingInstance building, CompoundTag resident) {}

    /** A resident came out (it is an entity again). */
    public void onResidentLeave(ServerLevel level, BuildingInstance building, Entity resident) {}
}
