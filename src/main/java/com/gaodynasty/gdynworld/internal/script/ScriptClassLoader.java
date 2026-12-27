package com.gaodynasty.gdynworld.internal.script;

import java.util.Map;

/**
 * 一代脚本类加载器：只装这一代要换的脚本的字节码，别的脚本类名交给原来加载它的那一代（{@code others}），
 * 所以没改的脚本还是同一个类、同一份静态状态。旧加载器没有类被引用了就能回收。
 */
final class ScriptClassLoader extends ClassLoader {
    private final Map<String, byte[]> classes;
    private volatile boolean preloaded;

    /** 后台已经把类定义、链接好了。 */
    void markPreloaded() {
        preloaded = true;
    }

    boolean preloaded() {
        return preloaded;
    }

    /** 不归这一代的脚本类：类名 → 加载它的那一代。 */
    // Active owners are strongly held by ScriptLibrary.classOwner. Do not retain every unrelated
    // past generation transitively just because a later loader delegates a class lookup.
    private final Map<String, java.lang.ref.WeakReference<ScriptClassLoader>> others;
    private final java.lang.ref.WeakReference<ScriptClassLoader> weak=new java.lang.ref.WeakReference<>(this);
    /** 哪个脚本库建的（服务端、客户端各一个库；单人游戏两边的类在同一个进程里）。 */
    Object libraryIdentity;
    private final Map<String,String> sources;

    String source(String name) { return sources.get(name); }

    ScriptClassLoader(Map<String, byte[]> classes, ClassLoader parent) {
        this(classes, Map.of(), Map.of(), parent);
    }

    ScriptClassLoader(Map<String, byte[]> classes, Map<String, ScriptClassLoader> others, Map<String,String> sources, ClassLoader parent) {
        super("gdynworld-scripts", parent);
        this.classes = classes;
        this.others = new java.util.HashMap<>(others.size());
        others.forEach((name,loader)->this.others.put(name,loader.weak));
        this.sources = Map.copyOf(sources);
        com.gaodynasty.gdynworld.internal.profile.Leaks.Loaders.add(this);
    }

    /** 这一代自己装的类名。 */
    java.util.Set<String> ownNames() {
        return classes.keySet();
    }

    /** 这一轮编出来的某个类的字节码（没有是 null）。 */
    byte[] bytes(String name) {
        return classes.get(name);
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        byte[] bytes = classes.get(name);
        if (bytes == null) {
            throw new ClassNotFoundException(name);
        }
        return defineClass(name, bytes, 0, bytes.length);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> found = findLoadedClass(name);
            if (found == null && classes.containsKey(name)) {
                found = findClass(name); // 优先从本轮脚本字节码加载，避免解析到旧版本的脚本类。
            }
            if (found == null) {
                var ref=others.get(name);
                ScriptClassLoader other=ref==null?null:ref.get();
                if(ref!=null && other==null) throw new ClassNotFoundException("Retired script generation: "+name);
                if (other != null) found = other.loadClass(name);   // 没改的脚本：还是原来那一代的类
            }
            if (found == null) {
                found = super.loadClass(name, false);
            }
            if (resolve) {
                resolveClass(found);
            }
            return found;
        }
    }
}
