package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * A loaded script class: what kind it is, which hooks it really overrides (only those are ever
 * called) and its skills. Built once per (re)load; instances are made per attachment.
 */
final class ScriptType {
    enum Kind { NPC, BUILDING }

    /** Hook bits. */
    static final int ATTACH = 1, DETACH = 1 << 1, TICK = 1 << 2, HURT = 1 << 3, DEATH = 1 << 4, KILL = 1 << 5,
            WORKING = 1 << 6, BROKEN = 1 << 7, RESIDENT_ENTER = 1 << 8, RESIDENT_LEAVE = 1 << 9;

    /** One skill: a method of the script, or a nested {@link Skill} class. */
    record EffectDef(String id, Effect effect, @Nullable Method method, @Nullable Method when,
                     @Nullable Constructor<?> skillConstructor, boolean needsOuter) {}

    final String name;
    final Kind kind;
    final Class<? extends ScriptBase> type;
    final int hooks;
    final List<EffectDef> effects;

    private ScriptType(String name, Kind kind, Class<? extends ScriptBase> type, int hooks, List<EffectDef> effects) {
        this.name = name;
        this.kind = kind;
        this.type = type;
        this.hooks = hooks;
        this.effects = effects;
    }

    boolean has(int hook) {
        return (hooks & hook) != 0;
    }

    /** Reads a compiled script class; null if it isn't a concrete NpcScript / BuildingScript. */
    @Nullable
    @SuppressWarnings("unchecked")
    static ScriptType of(Class<?> cls) throws ReflectiveOperationException {
        if (Modifier.isAbstract(cls.getModifiers()) || cls.getEnclosingClass() != null) {
            return null;
        }
        Kind kind;
        int hooks = 0;
        if (NpcScript.class.isAssignableFrom(cls)) {
            kind = Kind.NPC;
            hooks |= bit(cls, NpcScript.class, ATTACH, "onAttach", GdynNpc.class);
            hooks |= bit(cls, NpcScript.class, DETACH, "onDetach", GdynNpc.class);
            hooks |= bit(cls, NpcScript.class, TICK, "onTick", GdynNpc.class);
            hooks |= bit(cls, NpcScript.class, HURT, "onHurt", GdynNpc.class, DamageSource.class, float.class);
            hooks |= bit(cls, NpcScript.class, DEATH, "onDeath", GdynNpc.class, DamageSource.class);
            hooks |= bit(cls, NpcScript.class, KILL, "onKill", GdynNpc.class, LivingEntity.class);
        } else if (BuildingScript.class.isAssignableFrom(cls)) {
            kind = Kind.BUILDING;
            hooks |= bit(cls, BuildingScript.class, ATTACH, "onAttach", ServerLevel.class, BuildingInstance.class);
            hooks |= bit(cls, BuildingScript.class, DETACH, "onDetach", ServerLevel.class, BuildingInstance.class);
            hooks |= bit(cls, BuildingScript.class, TICK, "onTick", ServerLevel.class, BuildingInstance.class);
            hooks |= bit(cls, BuildingScript.class, WORKING, "onWorking", ServerLevel.class, BuildingInstance.class);
            hooks |= bit(cls, BuildingScript.class, BROKEN, "onBroken", ServerLevel.class, BuildingInstance.class);
            hooks |= bit(cls, BuildingScript.class, RESIDENT_ENTER, "onResidentEnter", ServerLevel.class, BuildingInstance.class, CompoundTag.class);
            hooks |= bit(cls, BuildingScript.class, RESIDENT_LEAVE, "onResidentLeave", ServerLevel.class, BuildingInstance.class, Entity.class);
        } else {
            return null;
        }
        Class<?> owner = kind == Kind.NPC ? GdynNpc.class : BuildingInstance.class;
        List<EffectDef> effects = new ArrayList<>();
        for (Method m : cls.getDeclaredMethods()) {
            Effect effect = m.getAnnotation(Effect.class);
            if (effect == null) {
                continue;
            }
            if (m.getParameterCount() != 1 || !m.getParameterTypes()[0].isAssignableFrom(owner)) {
                throw new IllegalArgumentException("@Effect method " + m.getName() + " must take one "
                        + owner.getSimpleName() + " parameter");
            }
            m.setAccessible(true);
            Method when = null;
            if (!effect.when().isEmpty()) {
                when = cls.getDeclaredMethod(effect.when(), m.getParameterTypes()[0]);
                if (when.getReturnType() != boolean.class) {
                    throw new IllegalArgumentException("when-method " + effect.when() + " must return boolean");
                }
                when.setAccessible(true);
            }
            effects.add(new EffectDef(m.getName(), effect, m, when, null, false));
        }
        for (Class<?> inner : cls.getDeclaredClasses()) {
            Effect effect = inner.getAnnotation(Effect.class);
            if (effect == null) {
                continue;
            }
            if (!Skill.class.isAssignableFrom(inner) || Modifier.isAbstract(inner.getModifiers())) {
                throw new IllegalArgumentException("@Effect class " + inner.getSimpleName() + " must extend Skill");
            }
            boolean needsOuter = !Modifier.isStatic(inner.getModifiers());
            Constructor<?> ctor = needsOuter ? inner.getDeclaredConstructor(cls) : inner.getDeclaredConstructor();
            ctor.setAccessible(true);
            effects.add(new EffectDef(inner.getSimpleName(), effect, null, null, ctor, needsOuter));
        }
        effects.sort(java.util.Comparator.comparing(EffectDef::id));
        return new ScriptType(cls.getSimpleName(), kind, (Class<? extends ScriptBase>) cls, hooks, effects);
    }

    private static int bit(Class<?> cls, Class<?> base, int bit, String name, Class<?>... params) {
        try {
            return cls.getMethod(name, params).getDeclaringClass() != base ? bit : 0;
        } catch (NoSuchMethodException e) {
            return 0;
        }
    }
}
