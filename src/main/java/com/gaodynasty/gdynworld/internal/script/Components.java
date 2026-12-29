package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.ScriptPart;
import com.gaodynasty.gdynworld.api.script.client.ClientPart;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import org.jetbrains.annotations.Nullable;

import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * 组件不用声明自己是组件：脚本文件里写的类，只要里面有脚本的东西（{@code Param} 句柄、{@code @Update}、钩子、{@code @Action}、
 * {@code @Button}、技能内部类、{@code @Part}、生命周期方法），放进字段就是组件。继承 {@link ScriptPart} / {@link ClientPart}
 * 只是多几个现成方法（{@code script()}、{@code with(...)}）和最快的参数读法。
 * <p>
 * 没继承基类的组件：所在脚本和组件名、参数槽位记在旁表里；{@code onAttach(Object)}、{@code processes(Object, Processes)}、
 * 客户端的 {@code tick()} 这些按方法签名找（每个类找一次，缓存）。
 */
public final class Components {
    private Components() {}

    /** 哪些类是脚本写的（测试里换掉）。 */
    static Predicate<Class<?>> fromScripts = c -> c.getClassLoader() instanceof ScriptClassLoader;

    /** 这个类是不是脚本编出来的。 */
    public static boolean isScriptClass(Class<?> c) {
        return c.getClassLoader() instanceof ScriptClassLoader;
    }

    private static final Set<Class<? extends Annotation>> MARKS = Set.of(
            com.gaodynasty.gdynworld.api.script.Update.class, com.gaodynasty.gdynworld.api.script.Before.class,
            com.gaodynasty.gdynworld.api.script.After.class, com.gaodynasty.gdynworld.api.script.Around.class,
            com.gaodynasty.gdynworld.api.script.Replace.class, com.gaodynasty.gdynworld.api.script.Action.class,
            com.gaodynasty.gdynworld.api.script.Button.class);
    /** 生命周期方法名：写了其中一个（按名字，参数随脚本端）也算组件。 */
    private static final Set<String> LIFECYCLE = Set.of("onAttach", "onDetach", "processes",
            "init", "close", "tick", "renderWorld", "renderHud", "renderStage");

    private static final ClassValue<Boolean> IS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> c) {
            return compute(c, Collections.newSetFromMap(new IdentityHashMap<>()));
        }
    };

    /** 这个类型的字段算不算组件。 */
    public static boolean is(Class<?> c) {
        return IS.get(c);
    }

    private static boolean compute(Class<?> c, Set<Class<?>> walking) {
        if (ScriptPart.class.isAssignableFrom(c) || ClientPart.class.isAssignableFrom(c)) return true;
        if (c.isPrimitive() || c.isArray() || c.isInterface() || c.isEnum() || c.isAnnotation()
                || ScriptBase.class.isAssignableFrom(c) || ClientScript.class.isAssignableFrom(c) || !fromScripts.test(c)) {
            return false;
        }
        if (!walking.add(c)) return false;   // 自己引用自己的字段：不算
        try {
            for (Class<?> k : ScriptInherit.chain(c)) {
                if (k.isAnnotationPresent(com.gaodynasty.gdynworld.api.script.Part.class)) return true;
                for (Field f : k.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) ? Param.class.isAssignableFrom(f.getType())
                            : compute(f.getType(), walking)) {
                        return true;
                    }
                }
                for (Method m : k.getDeclaredMethods()) {
                    if (LIFECYCLE.contains(m.getName()) && !Modifier.isStatic(m.getModifiers())) return true;
                    for (Class<? extends Annotation> a : MARKS) {
                        if (m.isAnnotationPresent(a)) return true;
                    }
                }
                for (Class<?> inner : k.getDeclaredClasses()) {
                    if (inner.isAnnotationPresent(com.gaodynasty.gdynworld.api.script.Effect.class)) return true;
                }
            }
            return false;
        } finally {
            walking.remove(c);
        }
    }

    // ---- 所在脚本、组件名 ----

    private static final Map<Object, Object[]> BOUND = Collections.synchronizedMap(new IdentityHashMap<>());

    /** 组件接上所在的脚本和名字。 */
    public static void bind(Object part, Object script, String name) {
        if (part instanceof ScriptPart p && script instanceof ScriptBase s) p.bindEngine(s, name);
        else if (part instanceof ClientPart p && script instanceof ClientScript s) p.bindEngine(s, name);
        else BOUND.put(part, new Object[] {script, name});
    }

    /** 脚本摘掉、客户端脚本关掉：旁表里的记录清掉。 */
    public static void unbind(Object part) {
        if (part instanceof ScriptPart || part instanceof ClientPart) return;
        BOUND.remove(part);
        Param.engineForgetPresets(part);
    }

    @Nullable
    public static Object scriptOf(Object part) {
        if (part instanceof ScriptPart p) return p.script();
        if (part instanceof ClientPart p) return p.script();
        Object[] b = BOUND.get(part);
        return b != null ? b[0] : null;
    }

    public static String nameOf(Object part) {
        if (part instanceof ScriptPart p) return p.name();
        if (part instanceof ClientPart p) return p.name();
        Object[] b = BOUND.get(part);
        return b != null ? (String) b[1] : "";
    }

    // ---- 按签名调 ----

    private record PartCall(Method method, java.lang.invoke.MethodHandle invoke) {}
    private static final ClassValue<Map<String, Optional<PartCall>>> METHODS = new ClassValue<>() {
        @Override
        protected Map<String, Optional<PartCall>> computeValue(Class<?> type) {
            return new ConcurrentHashMap<>();
        }
    };

    /** 这个类（连同基类）有没有这个方法（基类是 {@code base} 时，要是在 base 以下声明的才算）。 */
    @Nullable
    public static Method find(Class<?> c, String name, Class<?>... types) {
        PartCall call = resolve(c, name, types);
        return call == null ? null : call.method();
    }

    @Nullable
    private static PartCall resolve(Class<?> c, String name, Class<?>[] types) {
        StringBuilder key = new StringBuilder(name);
        for (Class<?> t : types) key.append('/').append(t.getName());
        return METHODS.get(c).computeIfAbsent(key.toString(), k -> {
            for (Class<?> x = c; x != null && x != Object.class && x != ScriptPart.class && x != ClientPart.class; x = x.getSuperclass()) {
                try {
                    Method m = x.getDeclaredMethod(name, types);
                    if (Modifier.isStatic(m.getModifiers())) continue;
                    m.setAccessible(true);
                    return Optional.of(new PartCall(m, ScriptInvoker.part(m)));
                } catch (NoSuchMethodException ignored) {
                    // 往基类找
                }
            }
            return Optional.empty();
        }).orElse(null);
    }

    /** 没继承基类的组件：按签名调一个方法，没有就跳过。 */
    public static void call(Object part, String name, Class<?>[] types, Object... args) {
        PartCall call = resolve(part.getClass(), name, types);
        if (call == null) return;
        try (var span = CallbackProfiler.enter(part.getClass(), "part", name)) {
            try {
                call.invoke().invokeExact(part, args);
            } catch (Throwable cause) {
                throw cause instanceof RuntimeException re ? re : new RuntimeException(cause);
            }
        }
    }

    private static final Class<?>[] OWNER = {Object.class};
    private static final Class<?>[] PROCESSES = {Object.class, com.gaodynasty.gdynworld.api.script.Processes.class};

    public static void onAttach(Object part, Object owner) {
        if (part instanceof ScriptPart p) p.onAttach(owner);
        else call(part, "onAttach", OWNER, owner);
    }

    public static void onDetach(Object part, Object owner) {
        if (part instanceof ScriptPart p) p.onDetach(owner);
        else call(part, "onDetach", OWNER, owner);
    }

    public static boolean declaresProcesses(Class<?> c) {
        return find(c, "processes", PROCESSES) != null;
    }

    public static void processes(Object part, Object owner, com.gaodynasty.gdynworld.api.script.Processes out) {
        if (part instanceof ScriptPart p) p.processes(owner, out);
        else call(part, "processes", PROCESSES, owner, out);
    }
}
