package com.gaodynasty.gdynworld.internal.profile;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.internal.physics.backend.Backends;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;
import sun.misc.Unsafe;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 数一遍脚本可能留下的东西，热重载几次前后各数一次，一直涨的就是漏了。
 * <p>
 * 登记表不用一张张报名：直接读本模组每个已经用上的类的静态字段，数里面的集合、映射、对象数组装了多少
 * （往下再看两层自己的对象），名字就是「类.字段」，新加的表自动算进来。只在有人问的时候做，平时没有开销。
 */
public final class Leaks {
    private static final String OURS = "com.gaodynasty.gdynworld.";
    private static final int DEPTH = 2;

    private Leaks() {}

    /** 造过的脚本类加载器。单独一个类：离线检查里没有游戏也能用。 */
    public static final class Loaders {
        private static final List<WeakReference<ClassLoader>> MADE = new ArrayList<>();

        private Loaders() {}
        public record Retired(String side,int classes,List<String> sample,long ageSeconds) {}
        private record Mark(String side,int classes,List<String> sample,long time) {}
        private static final Map<ClassLoader,Mark> OLD=new java.util.WeakHashMap<>();

        public static synchronized void retire(ClassLoader loader,String side,int count,List<String> sample) {
            OLD.put(loader,new Mark(side,count,List.copyOf(sample),System.nanoTime()));
        }
        public static synchronized void activate(ClassLoader loader) { OLD.remove(loader); }
        public static synchronized List<Retired> retired() {
            long now=System.nanoTime();
            return OLD.values().stream().map(m->new Retired(m.side,m.classes,m.sample,(now-m.time)/1_000_000_000L))
                    .sorted(java.util.Comparator.comparingLong(Retired::ageSeconds).reversed()).limit(64).toList();
        }

        public static synchronized void add(ClassLoader loader) {
            MADE.removeIf(r -> r.get() == null);
            MADE.add(new WeakReference<>(loader));
        }

        /** 还没被回收的。 */
        public static synchronized long alive() {
            return MADE.stream().filter(r -> r.get() != null).count();
        }
    }

    /**
     * 名字 → 还有多少个，0 的不列。服务端线程上调（只有客户端时在渲染线程）；客户端的部分会到渲染线程上数，等它数完。
     * 会先回收两次内存，要停几百毫秒。
     */
    public static Map<String, Long> count() {
        for (int i = 0; i < 2; i++) {
            System.gc();
            try {
                Thread.sleep(50);   // 弱引用的表要等回收线程通知到才清
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        var out = new TreeMap<String, Long>();
        scan(false, out);
        put(out, "event bus listeners", busListeners(false));
        put(out, "event bus listeners from scripts", busListeners(true));
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server != null && server.isSameThread()) for (var level : server.getAllLevels()) {
            out.merge("rigid bodies", (long) Backends.of(level).all(level).size(), Long::sum);
            out.merge("joints", (long) Joints.all(level).size(), Long::sum);
        }
        if (FMLEnvironment.dist.isClient()) out.putAll(com.gaodynasty.gdynworld.internal.client.profile.LeaksClient.count());
        put(out, "script class loaders", Loaders.alive());
        out.values().removeIf(n -> n == 0);
        return out;
    }

    public static void put(Map<String, Long> out, String name, long n) {
        if (n != 0) out.put(name, n);
    }

    // ---- 静态字段里的登记表 ----

    /** 要看的类名。类没加载、没初始化就跳过，不会因为数一遍把它带起来。 */
    private static @Nullable List<String> names;
    private static final ClassValue<Field[]> STATICS = cache(true), FIELDS = cache(false);
    private static ClassValue<Field[]> cache(boolean statics) {
        return new ClassValue<>() {
            @Override protected Field[] computeValue(Class<?> type) { return fields(type,statics); }
        };
    }

    private static synchronized List<String> names() {
        if (names == null) {
            names = ModList.get().getModFileById(GdynWorld.MOD_ID).getFile().getScanResult().getClasses().stream()
                    .map(c -> c.clazz().getClassName()).filter(n -> n.startsWith(OURS) && !n.startsWith(OURS + "internal.profile.") && !n.startsWith(OURS + "internal.testing.")).sorted().toList();
        }
        return names;
    }

    /** 这些类只在渲染线程上用，专服上不能碰。 */
    private static boolean client(String name) {
        return name.contains(".client.") || name.startsWith("api.render.", OURS.length()) || name.startsWith("api.ui.", OURS.length());
    }

    /** 数一边的（{@code client}：客户端的表，要在渲染线程上）。 */
    public static void scan(boolean client, Map<String, Long> out) {
        for (String name : names()) {
            if (client(name) != client) continue;
            Class<?> c = Raw.loaded(name);
            if (c == null) continue;
            for (Field f : STATICS.get(c)) {
                try {
                    long[] n = {0};
                    walk(f.get(null), DEPTH, Collections.newSetFromMap(new IdentityHashMap<>()), n);
                    put(out, name.substring(OURS.length()) + "." + f.getName(), n[0]);
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
    }

    private static Field[] fields(Class<?> c, boolean statics) {
        var out = new ArrayList<Field>();
        for (Class<?> k = c; k != null && ours(k); k = statics ? null : k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) != statics || f.isSynthetic() || !holds(f.getType())) continue;
                f.setAccessible(true);
                out.add(f);
            }
        }
        return out.toArray(Field[]::new);
    }

    /** 这种类型的字段里可能装着东西。 */
    private static boolean holds(Class<?> t) {
        return t == Object.class || Iterable.class.isAssignableFrom(t) || Map.class.isAssignableFrom(t) || t.isArray() && !t.getComponentType().isPrimitive()
                || ours(t) && !t.isEnum();
    }

    private static boolean ours(Class<?> c) {
        return c.getClassLoader() == Leaks.class.getClassLoader() && c.getName().startsWith(OURS) && !c.isHidden();
    }

    /** 总数加进 {@code n}。别的线程正好在改的话，数到哪算哪。 */
    private static void walk(@Nullable Object o, int depth, Set<Object> seen, long[] n) {
        if (o == null || !seen.add(o)) return;
        try {
            if (o instanceof Map<?, ?> m) {
                n[0] += m.size();
                each(m.values(), depth, seen, n);
            } else if (o instanceof Collection<?> c) {
                n[0] += c.size();
                each(c, depth, seen, n);
            } else if (o instanceof Object[] a) {
                for (Object x : a) {
                    if (x == null) continue;
                    n[0]++;
                    if (deeper(x, depth)) walk(x, depth, seen, n);
                }
            } else if (depth > 0 && ours(o.getClass()) && !(o instanceof Enum<?>)) {
                for (Field f : FIELDS.get(o.getClass())) walk(f.get(o), depth - 1, seen, n);
            }
        } catch (RuntimeException | IllegalAccessException ignored) {
        }
    }

    private static void each(Collection<?> all, int depth, Set<Object> seen, long[] n) {
        for (Object x : all) if (x != null && deeper(x, depth)) walk(x, depth, seen, n);
    }

    private static boolean deeper(Object x, int depth) {
        return x instanceof Map || x instanceof Collection || x instanceof Object[] || depth > 0 && ours(x.getClass());
    }

    // ---- NeoForge 事件总线 ----

    /** 登记在总线上的监听者，{@code scripts} 只数脚本类登记的。 */
    private static long busListeners(boolean scripts) {
        return Raw.busTargets().stream().filter(k -> {
            ClassLoader l = (k instanceof Class<?> c ? c : k.getClass()).getClassLoader();
            return !scripts || l != null && "gdynworld-scripts".equals(l.getName());
        }).count();
    }

    /** 标准接口问不到的两件事：一个类加载、初始化过没有（问了不能把它带起来），总线上登记了谁。 */
    private static final class Raw {
        private static final Unsafe UNSAFE;
        private static final MethodHandle FIND, LISTENERS;

        static {
            try {
                Field u = Unsafe.class.getDeclaredField("theUnsafe");
                u.setAccessible(true);
                UNSAFE = (Unsafe) u.get(null);
                Field l = MethodHandles.Lookup.class.getDeclaredField("IMPL_LOOKUP");
                var lookup = (MethodHandles.Lookup) UNSAFE.getObject(UNSAFE.staticFieldBase(l), UNSAFE.staticFieldOffset(l));
                FIND = lookup.findVirtual(ClassLoader.class, "findLoadedClass", MethodType.methodType(Class.class, String.class));
                LISTENERS = lookup.findGetter(NeoForge.EVENT_BUS.getClass(), "listeners", ConcurrentHashMap.class);
            } catch (ReflectiveOperationException e) {
                throw new ExceptionInInitializerError(e);
            }
        }

        @SuppressWarnings("removal")
        static @Nullable Class<?> loaded(String name) {
            try {
                Class<?> c = (Class<?>) FIND.invoke(Leaks.class.getClassLoader(), name);
                return c == null || UNSAFE.shouldBeInitialized(c) ? null : c;
            } catch (Throwable t) {
                throw new IllegalStateException(t);
            }
        }

        static Set<?> busTargets() {
            try {
                return ((Map<?, ?>) LISTENERS.invoke(NeoForge.EVENT_BUS)).keySet();
            } catch (Throwable t) {
                throw new IllegalStateException(t);
            }
        }
    }
}
