package com.gaodynasty.gdynworld.api.script;

import java.util.HashMap;
import java.util.Map;

/** NPC 和建筑脚本的公共基类，用来访问当前挂载所拥有的技能对象。 */
public abstract class ScriptBase extends ParamHolder {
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

    /** 跟着这份挂载走的东西（订阅、协程）：挂载摘掉时关掉。 */
    private java.util.List<AutoCloseable> owned;

    /**
     * 让 {@code thing} 跟着这份挂载走：挂载摘掉（脚本卸下、NPC 卸载或死亡、热重载换掉这个脚本）时关掉。
     * 典型用法 {@code own(Skills.USED.on(e -> ...))}。返回原对象。
     */
    public final <T extends AutoCloseable> T own(T thing) {
        if (owned == null) owned = new java.util.ArrayList<>();
        owned.add(thing);
        return thing;
    }

    /** 提前结束的东西（协程做完了）从这份挂载上撤掉，不再拉着它。 */
    public final void disown(AutoCloseable thing) {
        java.util.List<AutoCloseable> list = owned;
        if (list == null) return;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i) == thing) {
                list.remove(i);
                return;
            }
        }
    }

    /** 不挂在执行者上的协程，拥有者是这份挂载（{@link Coroutines#launch}）。 */
    protected final Job launch(net.minecraft.server.level.ServerLevel level, Runnable starter) {
        return Coroutines.launch(this, level, starter);
    }

    /** 供脚本引擎内部使用：挂载摘掉了。 */
    public final void engineCloseOwned() {
        java.util.List<AutoCloseable> list = owned;
        owned = null;
        if (list == null) return;
        for (int i = list.size() - 1; i >= 0; i--) {
            try {
                list.get(i).close();
            } catch (Throwable t) {
                com.mojang.logging.LogUtils.getLogger().error("Closing a resource owned by script {} failed", getClass().getName(), t);
            }
        }
    }

    /** 供脚本引擎内部使用。 */
    public final void registerSkill(Skill<?> skill) {
        skills.put(skill.getClass(), skill);
    }
}
