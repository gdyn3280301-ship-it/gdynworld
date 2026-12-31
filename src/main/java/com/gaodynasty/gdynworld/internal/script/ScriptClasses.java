package com.gaodynasty.gdynworld.internal.script;

import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

/**
 * 「是哪个脚本登记的」：订阅、协程、延时任务记下登记它的脚本类，热重载只撤被换掉（或删掉）的脚本登记的，
 * 没改的脚本不用重新登记。服务端、客户端各一个脚本库，单人游戏两边的类在同一个进程里，撤的时候只看自己库的。
 */
public final class ScriptClasses {
    /** Source ID bound to the defining loader, including lambdas and inner classes. */
    @Nullable
    public static String source(Class<?> type) {
        Class<?> host = type.getNestHost();
        return host.getClassLoader() instanceof ScriptClassLoader loader ? loader.source(host.getName()) : null;
    }

    /** Read-only label for a live instance. Fallback identity labels are session-local. */
    public static String describe(Object value) {
        if (value instanceof com.gaodynasty.gdynworld.api.script.ScriptBase b && b.engineHost() instanceof ScriptHost host)
            value=host.owner;
        if (value instanceof net.minecraft.world.entity.Entity e) return e.level().dimension().location()+"/"+e.getUUID();
        if (value instanceof net.minecraft.world.level.Level l) return l.dimension().location().toString();
        return value==null ? "-" : value.getClass().getSimpleName()+"@"+Integer.toHexString(System.identityHashCode(value));
    }

    public static String sourceOrClass(Class<?> type) {
        String id = source(type);
        return id == null ? type.getNestHost().getName() : id;
    }

    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    private ScriptClasses() {}

    public static boolean isScript(Class<?> c) {
        return c.getClassLoader() instanceof ScriptClassLoader;
    }

    /** 调用方是哪个脚本类（最外层类）；不是脚本调的返回 null。开销是一次栈遍历，只在登记时调。 */
    @Nullable
    public static Class<?> caller() {
        return WALKER.walk(s -> s.map(StackWalker.StackFrame::getDeclaringClass)
                .filter(ScriptClasses::isScript).findFirst().map(Class::getNestHost).orElse(null));
    }

    /** 服务端脚本库：重载后这个类被顶掉了（只认服务端库装的类）。 */
    public static Predicate<Class<?>> serverStale() {
        ScriptLibrary lib = ScriptRuntime.library();
        return c -> lib.owns(c) && lib.stale(c);
    }

    /** 服务端脚本库装的类（整套重载时全撤）。 */
    public static Predicate<Class<?>> serverOwned() {
        ScriptLibrary lib = ScriptRuntime.library();
        return lib::owns;
    }

    /** 客户端脚本库装的类（不是服务端库装的脚本类）。 */
    public static Predicate<Class<?>> clientOwned() {
        ScriptLibrary lib = ScriptRuntime.library();
        return c -> {
            Class<?> host = c.getNestHost();
            return isScript(host) && !lib.owns(host);
        };
    }

    /** 服务端现在这一代里叫这个名字的脚本类（协程热重载、读档时找新类）。 */
    @Nullable
    public static Class<?> currentServer(String name) {
        return ScriptRuntime.library().current(name);
    }
}
