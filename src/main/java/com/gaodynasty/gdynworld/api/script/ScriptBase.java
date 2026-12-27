package com.gaodynasty.gdynworld.api.script;

import java.util.HashMap;
import java.util.Map;

/** NPC 和建筑脚本的公共基类，用来访问当前挂载所拥有的技能对象。 */
public abstract class ScriptBase extends ManagedScript {
    private final Map<Class<?>, Skill<?>> skills = new HashMap<>();

    /** 返回当前挂载中的指定技能类实例。没有该技能时返回 null。 */
    @SuppressWarnings("unchecked")
    protected final <S extends Skill<?>> S skill(Class<S> type) {
        return (S) skills.get(type);
    }

    /** 挂着的宿主（引擎在挂载时设，改写点按它取函数池）。 */
    private Object engineHost;

    /** 供脚本引擎内部使用。 */
    public final void bindEngineHost(Object host) {
        engineHost = host;
    }

    /** 供脚本引擎内部使用。 */
    public final Object engineHost() {
        return engineHost;
    }

    /** 不挂在执行者上的协程，拥有者是这份挂载（{@link Coroutines#launch}）。 */
    protected final Job launch(net.minecraft.server.level.ServerLevel level, Runnable starter) {
        return Coroutines.launch(this, level, starter);
    }

    /** 供脚本引擎内部使用。 */
    public final void registerSkill(Skill<?> skill) {
        skills.put(skill.getClass(), skill);
    }
}
