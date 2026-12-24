package com.gaodynasty.gdynworld.internal.client.script;

import com.gaodynasty.gdynworld.internal.script.ClientScriptLoader;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * 客户端注册表记「是哪个脚本登记的」：热重载只换了几个脚本时，只撤掉被换掉（或删掉）的脚本登记的东西，
 * 没改的脚本的按键、按钮、监听、着色器都留着，不用重新 init。
 * <p>
 * 登记者按调用栈找：最近一层脚本类（lambda 算它所在的类）。引擎自己登记的找不到脚本类，只在整套重载时清。
 */
public final class ScriptOwner {
    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    private static final List<Consumer<Predicate<Class<?>>>> TABLES = new ArrayList<>();

    private ScriptOwner() {}

    /** 核心以外的登记表（{@code ScriptTable}）：每次要撤脚本登记的东西时叫一声。 */
    public static void onPurge(Consumer<Predicate<Class<?>>> table) { TABLES.add(table); }

    static void purgeTables(Predicate<Class<?>> stale) { TABLES.forEach(t -> t.accept(stale)); }

    /** 调用方是哪个脚本类（最外层类）；不是脚本调的返回 null。只在登记时调，开销是一次栈遍历。 */
    public static Class<?> caller() {
        return WALKER.walk(s -> s.map(StackWalker.StackFrame::getDeclaringClass)
                .filter(ClientScriptLoader::isScript).findFirst().map(Class::getNestHost).orElse(null));
    }

    public static boolean isScript(Class<?> c) { return ClientScriptLoader.isScript(c); }

    /** 这个登记者被新一代顶掉了（null 是引擎登记的，不算）。 */
    public static boolean stale(Predicate<Class<?>> stale, Class<?> owner) {
        return owner != null && stale.test(owner);
    }

    /** 一张登记表的「键 → 登记者」。 */
    public static final class Tags<K> {
        private final Map<K, Class<?>> owners;

        private Tags(Map<K, Class<?>> owners) {
            this.owners = owners;
        }

        /** 按键（equals）。 */
        public static <K> Tags<K> byKey() {
            return new Tags<>(new HashMap<>());
        }

        /** 按对象本身（列表里的元素）。 */
        public static <K> Tags<K> byIdentity() {
            return new Tags<>(new IdentityHashMap<>());
        }

        /** 登记 {@code key} 时调：记下是谁登记的（引擎登记的抹掉记录）。 */
        public K tag(K key) {
            Class<?> c = caller();
            if (c == null) {
                owners.remove(key);
            } else {
                owners.put(key, c);
            }
            return key;
        }

        public void forget(K key) {
            owners.remove(key);
        }

        public void clear() {
            owners.clear();
        }

        public int size() {
            return owners.size();
        }

        /** 只留 {@code keep} 成立的记录（登记表自己会过期的东西用来清理）。 */
        public void retain(Predicate<? super K> keep) {
            owners.keySet().removeIf(k -> !keep.test(k));
        }

        /** 被顶掉的脚本登记的键逐个交给 {@code remove}。 */
        public void purge(Predicate<Class<?>> stale, Consumer<? super K> remove) {
            List<K> gone = new ArrayList<>();
            owners.entrySet().removeIf(e -> {
                if (stale.test(e.getValue())) {
                    gone.add(e.getKey());
                    return true;
                }
                return false;
            });
            gone.forEach(remove);
        }
    }
}
