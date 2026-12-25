package com.gaodynasty.gdynworld.internal.script;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 脚本继承：脚本类可以继承别的脚本里的（通常是抽象的）基类。基类里的技能、{@code @Update}、钩子、参数、按钮、
 * {@code @Script} 标签都算子类的。
 * <ul>
 *   <li>脚本家族 = 同一代脚本类加载器加载的那几层类（到 {@code LivingScript}、{@code BuildingScript} 这些 API 基类为止）；</li>
 *   <li>方法上的注解跟着方法签名走：子类重写同签名方法、不写注解，基类的注解照样生效，调用走子类的实现（Java 虚调用）；
 *       子类重写时写了同种注解，用子类的（比如改 {@code @Update} 的间隔）；</li>
 *   <li>技能（内部 {@code @Effect} 类）按类名，子类写同名内部类就顶掉基类的。</li>
 * </ul>
 */
public final class ScriptInherit {
    private ScriptInherit() {}

    /** 从这个类往上、同一个类加载器加载的各层（最派生的在前）。 */
    public static List<Class<?>> chain(Class<?> cls) {
        List<Class<?>> out = new ArrayList<>();
        ClassLoader loader = cls.getClassLoader();
        // 只改了子类时，没改的基类还在上一代的加载器里，照样算脚本
        for (Class<?> c = cls; c != null && c != Object.class && (c.getClassLoader() == loader || ScriptClasses.isScript(cls) && ScriptClasses.isScript(c)); c = c.getSuperclass()) {
            out.add(c);
        }
        return out;
    }

    /** 这个类之上的脚本基类的简单名（最近的在前），给语言键继承用。 */
    public static List<String> ancestors(Class<?> cls) {
        List<Class<?>> chain = chain(cls);
        List<String> out = new ArrayList<>(chain.size() - 1);
        for (int i = 1; i < chain.size(); i++) if (!chain.get(i).isAnonymousClass()) out.add(chain.get(i).getSimpleName());
        return out;
    }

    /** 整条链上带某种注解的方法，每个签名只取最派生的那一处声明。 */
    public static List<Method> methods(Class<?> cls, Predicate<Method> annotated) {
        List<Method> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Class<?> c : chain(cls)) {
            for (Method m : c.getDeclaredMethods()) {
                if (!m.isSynthetic() && annotated.test(m) && seen.add(m.getName() + Arrays.toString(m.getParameterTypes()))) {
                    out.add(m);
                }
            }
        }
        return out;
    }

    /** 链上最近的、带这个注解的类（匿名子类、不写注解的子类用基类的），没有返回 null。 */
    @org.jetbrains.annotations.Nullable
    public static Class<?> annotated(Class<?> cls, Class<? extends java.lang.annotation.Annotation> annotation) {
        for (Class<?> c : chain(cls)) if (c.isAnnotationPresent(annotation)) return c;
        return null;
    }

    /** 整条链上的内部类，同名的取最派生的。 */
    public static List<Class<?>> innerClasses(Class<?> cls) {
        List<Class<?>> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Class<?> c : chain(cls)) {
            for (Class<?> inner : c.getDeclaredClasses()) {
                if (seen.add(inner.getSimpleName())) out.add(inner);
            }
        }
        return out;
    }

    /** 整条链上的字段，基类的在前（参数列号：基类的固定在前面）。 */
    public static List<Field> fieldsBaseFirst(Class<?> cls) {
        List<Class<?>> chain = chain(cls);
        List<Field> out = new ArrayList<>();
        for (int i = chain.size() - 1; i >= 0; i--) out.addAll(Arrays.asList(chain.get(i).getDeclaredFields()));
        return out;
    }
    // ---- 组件（ScriptPart 字段）----

    /** 一个组件：从脚本对象沿字段一路取到它（组件里的组件是两段）。{@code name} 是 {@code 外层.里层}。 */
    public record PartRef(java.lang.reflect.Field[] path, String name, Class<?> type) {
        public Object of(Object script) {
            Object o = script;
            try {
                for (java.lang.reflect.Field f : path) o = f.get(o);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
            if (o == null) throw new IllegalStateException("component " + name + " is null: give the field a value where it is declared");
            return o;
        }
    }

    /** 引擎用：沿组件路径取到实际收回调的对象（没有路径就是脚本本身）。 */
    public static Object target(Object script, java.lang.reflect.Field @org.jetbrains.annotations.Nullable [] path) {
        if (path == null || path.length == 0) return script;
        Object o = script;
        try {
            for (java.lang.reflect.Field f : path) o = f.get(o);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
        return o;
    }

    /**
     * 这个类（连同继承链）里的全部组件，组件里的组件也展开（外层在前）。
     * 类型按字段里实际放的对象（建一个原型对象读）：{@code Volley wide = new SnowVolley()}、匿名子类新加的钩子都算。
     * 同一个对象放在好几个字段里只算一个组件（第一次出现的路径），其余字段只是引用它：这就是组件之间共享。
     */
    public static List<PartRef> parts(Class<?> cls) {
        return LAYOUTS.get(cls).parts;
    }

    /** 只按字段声明的类型展开组件：不建对象，类不会初始化（写完代码只检查、不加载时用）。 */
    static List<PartRef> declaredParts(Class<?> cls) {
        List<PartRef> out = new ArrayList<>();
        collectParts(cls, null, new java.lang.reflect.Field[0], "", out, new ArrayList<>(), new java.util.IdentityHashMap<>(), new HashSet<>());
        return out;
    }

    /** 组件布局：组件，加上引用同一个组件的其余字段（别名路径 → 它引用的组件）。 */
    private record Layout(List<PartRef> parts, List<PartRef[]> aliases) {}

    private static final ClassValue<Layout> LAYOUTS = new ClassValue<>() {
        @Override
        protected Layout computeValue(Class<?> cls) {
            List<PartRef> out = new ArrayList<>();
            List<PartRef[]> aliases = new ArrayList<>();
            collectParts(cls, prototype(cls), new java.lang.reflect.Field[0], "", out, aliases,
                    new java.util.IdentityHashMap<>(), new java.util.HashSet<>());
            return new Layout(List.copyOf(out), List.copyOf(aliases));
        }
    };

    /** 建一个原型对象读组件的实际类型。抽象类、没有无参构造的、构造出错的返回 null（按字段声明的类型）。 */
    @org.jetbrains.annotations.Nullable
    private static Object prototype(Class<?> cls) {
        if (java.lang.reflect.Modifier.isAbstract(cls.getModifiers()) || cls.isInterface()) return null;
        try {
            var ctor = cls.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    private static void collectParts(Class<?> cls, @org.jetbrains.annotations.Nullable Object holder, java.lang.reflect.Field[] prefix, String prefixName,
                                     List<PartRef> out, List<PartRef[]> aliases, java.util.Map<Object, PartRef> seen, java.util.Set<Class<?>> walking) {
        if (!walking.add(cls)) {
            throw new IllegalArgumentException("component " + cls.getSimpleName() + " contains itself");
        }
        for (java.lang.reflect.Field f : fieldsBaseFirst(cls)) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.isSynthetic()) continue;
            Object value = null;
            if (holder != null) {
                try {
                    f.setAccessible(true);
                    value = f.get(holder);
                } catch (IllegalAccessException | RuntimeException e) {
                    value = null;
                }
            }
            Class<?> type = value != null && !value.getClass().isHidden() && !value.getClass().isSynthetic() ? value.getClass() : f.getType();
            if (!Components.is(type)) continue;
            f.setAccessible(true);
            java.lang.reflect.Field[] path = Arrays.copyOf(prefix, prefix.length + 1);
            path[prefix.length] = f;
            String name = prefixName.isEmpty() ? f.getName() : prefixName + "." + f.getName();
            PartRef ref = new PartRef(path, name, type);
            PartRef same = value != null ? seen.get(value) : null;
            if (same != null) {
                aliases.add(new PartRef[] {ref, same});   // 共享：只是引用，不再登记、不往里展开
                continue;
            }
            if (value != null) seen.put(value, ref);
            out.add(ref);
            collectParts(type, value, path, name, out, aliases, seen, walking);
        }
        walking.remove(cls);
    }

    /**
     * 引擎用：一个新建的脚本对象里的组件都接上所在的脚本和名字，返回组件对象（和 {@link #parts} 同序）。
     * 每个对象的组件布局要和原型一样：类型相同、该共享的共享、不该共享的不共享，不然报错（存档键、回调都按布局定）。
     */
    public static List<Object> attachParts(Class<?> cls, Object script) {
        Layout layout = LAYOUTS.get(cls);
        List<Object> objects = new ArrayList<>(layout.parts.size());
        java.util.Map<Object, PartRef> seen = new java.util.IdentityHashMap<>();
        for (PartRef part : layout.parts) {
            Object o = part.of(script);
            if (o.getClass() != part.type()) {
                throw new IllegalStateException("component " + part.name() + " is a " + o.getClass().getName() + " here but a "
                        + part.type().getName() + " in the first object of " + cls.getSimpleName() + ": a script class must put the same component type in a field every time");
            }
            PartRef other = seen.put(o, part);
            if (other != null) {
                throw new IllegalStateException("components " + other.name() + " and " + part.name() + " are the same object here but separate in the first object of "
                        + cls.getSimpleName() + ": share it every time or never");
            }
            objects.add(o);
        }
        for (PartRef[] alias : layout.aliases) {
            Object ref = alias[0].of(script), target = alias[1].of(script);
            if (ref != target) {
                throw new IllegalStateException("field " + alias[0].name() + " shares component " + alias[1].name() + " in the first object of "
                        + cls.getSimpleName() + " but not here: share it every time or never");
            }
        }
        for (int i = 0; i < objects.size(); i++) Components.bind(objects.get(i), script, layout.parts.get(i).name());
        return objects;
    }

    /** 一个类（连同继承链）声明的组件 ID（{@link com.gaodynasty.gdynworld.api.script.Part}），第一次见到时登记。 */
    public static void partIds(Class<?> cls, java.util.Set<String> into) {
        for (Class<?> c : chain(cls)) {
            var p = c.getAnnotation(com.gaodynasty.gdynworld.api.script.Part.class);
            if (p != null && into.add(p.value())) {
                com.gaodynasty.gdynworld.api.script.Parts.register(p.value(), p.lang(), p.implies());
            }
        }
    }

    /** 引擎用：脚本对象里的组件都接上所在的脚本和名字，静态参数句柄按声明它的类定存档键（物品、方块这类不走挂载的脚本用）。 */
    public static List<PartRef> bindParts(Class<?> cls, com.gaodynasty.gdynworld.api.script.ScriptBase script, java.util.Set<String> ids) {
        List<PartRef> parts = parts(cls);
        bindStoreKeys(cls);
        partIds(cls, ids);
        attachParts(cls, script);
        for (PartRef part : parts) {
            bindStoreKeys(part.type());
            partIds(part.type(), ids);
        }
        return parts;
    }

    private static void bindStoreKeys(Class<?> cls) {
        for (Field f : fieldsBaseFirst(cls)) {
            if (!java.lang.reflect.Modifier.isStatic(f.getModifiers()) || !com.gaodynasty.gdynworld.api.script.Param.class.isAssignableFrom(f.getType())) continue;
            try {
                f.setAccessible(true);
                if (f.get(null) instanceof com.gaodynasty.gdynworld.api.script.Param<?> p) p.bindStoreKey(f.getDeclaringClass().getSimpleName());
            } catch (IllegalAccessException ignored) {
            }
        }
    }
}
