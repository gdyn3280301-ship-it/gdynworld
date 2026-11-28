package com.gaodynasty.gdynworld.api.script;

import java.util.HashMap;
import java.util.Map;

/** What NPC and building scripts share: access to this attachment's own skill objects. */
public abstract class ScriptBase {
    private final Map<Class<?>, Skill<?>> skills = new HashMap<>();

    /** This attachment's instance of one of the script's skill classes, or null. */
    @SuppressWarnings("unchecked")
    protected final <S extends Skill<?>> S skill(Class<S> type) {
        return (S) skills.get(type);
    }

    /** Engine use only. */
    public final void registerSkill(Skill<?> skill) {
        skills.put(skill.getClass(), skill);
    }
}
