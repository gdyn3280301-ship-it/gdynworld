package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.ScriptBase;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.HashMap;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 改写点的函数池入口（见 {@link ScriptRewriter}）。和原版 NPC 回调一样管理：
 * <ul>
 *   <li>每个改写点（调用点、命名步骤、整个方法、行为树节点）有一个编号 {@link #slot}，改写时直接写进生成的代码；</li>
 *   <li>宿主在挂载、启停、卸载、重载时把改写方法绑进按编号排的链表（{@link ScriptHost#bindSites}），每环绑着自己的脚本实例；</li>
 *   <li>运行到点上只按编号取链，没人改就直接执行原逻辑，不查脚本开没开。</li>
 * </ul>
 * 没人声明要改的点不会被改写，也就不会走到这里。
 */
public final class Patches {
    private static final Map<String, Integer> SLOTS = new HashMap<>();

    private Patches() {}

    /** 改写点的编号（同一个键在这次运行里一直是同一个号）。 */
    public static synchronized int slot(String key) {
        Integer s = SLOTS.get(key);
        if (s == null) {
            s = SLOTS.size();
            SLOTS.put(key, s);
        }
        return s;
    }

    /** 这次运行里建过的行为树节点 ID、修改点 ID（只检查脚本时用来认 {@code tree:} 写没写对）。 */
    static final java.util.Set<String> TREES = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @Nullable
    private static ScriptHost hostOf(@Nullable Object script) {
        return script instanceof ScriptBase b && b.engineHost() instanceof ScriptHost h ? h : null;
    }

    public static boolean has(@Nullable Object script, int slot) {
        ScriptHost host = hostOf(script);
        return (host != null ? host.siteChain(slot) : ScriptRuntime.globalSiteChain(slot)) != null;
    }

    @SuppressWarnings("unchecked")
    public static <R> R site(@Nullable Object script, int slot, Object[] args, Function<Object[], Object> orig) {
        ScriptHost host = hostOf(script);
        Hooks.Chain c = host != null ? host.siteChain(slot) : ScriptRuntime.globalSiteChain(slot);
        return (R) (c == null ? orig.apply(args) : c.run(0, host != null ? host.owner : null, args, orig));
    }

    public static void siteVoid(@Nullable Object script, int slot, Object[] args, Consumer<Object[]> orig) {
        site(script, slot, args, a -> {
            orig.accept(a);
            return null;
        });
    }

    /** {@code @Remove} 的语句要不要跳过。 */
    public static boolean removed(@Nullable Object script, int slot) {
        ScriptHost host = hostOf(script);
        return host != null ? host.removed(slot) : ScriptRuntime.globalRemoved(slot);
    }
}
