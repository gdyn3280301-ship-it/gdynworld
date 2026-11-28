package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.Skill;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * The scripts attached to one NPC or one building, ready to run: per hook, an array of exactly
 * the attachments that override it (empty arrays are never looped over by anyone), plus the
 * attachments' skills.
 */
final class ScriptHost {
    static final int HOOKS = 10;
    private static final Attached[] NONE = new Attached[0];

    record Attached(ScriptType type, ScriptBase script) {}

    /** One skill of one attachment. {@code key} = Script.effectId (the same for repeated attachments). */
    static final class SkillEntry {
        final String key;
        final Attached from;
        final Skill<Object> skill;
        boolean broken;

        SkillEntry(String key, Attached from, Skill<Object> skill) {
            this.key = key;
            this.from = from;
            this.skill = skill;
        }
    }

    final Object owner;
    final ServerLevel level;
    final int generation;
    boolean alive = true;
    final List<Attached> attached = new ArrayList<>();
    final List<SkillEntry> skills = new ArrayList<>();
    private final Attached[][] byHook = new Attached[HOOKS][];
    /** Buildings: whether it was working at the last check (for onWorking / onBroken). */
    boolean lastFunctional;

    ScriptHost(Object owner, ServerLevel level, int generation) {
        this.owner = owner;
        this.level = level;
        this.generation = generation;
        java.util.Arrays.fill(byHook, NONE);
    }

    Attached[] hook(int bit) {
        return byHook[Integer.numberOfTrailingZeros(bit)];
    }

    boolean has(int bit) {
        return hook(bit).length > 0;
    }

    void index() {
        for (int i = 0; i < HOOKS; i++) {
            int bit = 1 << i;
            byHook[i] = attached.stream().filter(a -> a.type().has(bit)).toArray(Attached[]::new);
        }
    }

    /** A hook threw: stop calling it for this attachment (others keep running). */
    void disable(int bit, Attached which) {
        int i = Integer.numberOfTrailingZeros(bit);
        byHook[i] = java.util.Arrays.stream(byHook[i]).filter(a -> a != which).toArray(Attached[]::new);
    }

    @Nullable
    SkillEntry firstUsable(String key) {
        for (SkillEntry e : skills) {
            if (e.key.equals(key) && !e.broken) {
                return e;
            }
        }
        return null;
    }

    /** A method-form skill: calls the script's @Effect method (and its when-method). */
    static final class MethodSkill extends Skill<Object> {
        private final Object script;
        private final Method method;
        @Nullable
        private final Method when;
        private final String reason;

        MethodSkill(Object script, Method method, @Nullable Method when, Effect effect) {
            this.script = script;
            this.method = method;
            this.when = when;
            this.reason = effect.reason();
        }

        @Override
        public void cast(Object owner) {
            try {
                method.invoke(script, owner);
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw rethrow(e.getCause());
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public boolean canCast(Object owner) {
            if (when == null) {
                return true;
            }
            try {
                return (boolean) when.invoke(script, owner);
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw rethrow(e.getCause());
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        @Nullable
        public String reason(Object owner) {
            return reason.isEmpty() ? null : reason;
        }

        private static RuntimeException rethrow(Throwable t) {
            return t instanceof RuntimeException r ? r : new RuntimeException(t);
        }
    }
}
