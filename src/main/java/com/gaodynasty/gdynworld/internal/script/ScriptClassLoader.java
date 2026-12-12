package com.gaodynasty.gdynworld.internal.script;

import java.util.Map;

/**
 * 保存本次编译出的脚本类。重载时创建新的类加载器，旧加载器和它的类在失去引用后可被回收。
 */
final class ScriptClassLoader extends ClassLoader {
    private final Map<String, byte[]> classes;

    ScriptClassLoader(Map<String, byte[]> classes, ClassLoader parent) {
        super("gdynworld-scripts", parent);
        this.classes = classes;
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
                found = super.loadClass(name, false);
            }
            if (resolve) {
                resolveClass(found);
            }
            return found;
        }
    }
}
