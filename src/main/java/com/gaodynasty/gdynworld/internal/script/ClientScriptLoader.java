package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 客户端加载内置客户端脚本：在客户端把各模组 JAR 里的 {@code lordera_scripts/} 编译一遍（和服务端同一套编译器、改写），
 * 找出继承 {@link ClientScript} 的静态内部类，只加载那些类（不初始化外层的服务端脚本类，所以服务端的静态字段不会在客户端跑）。
 * 另外加载本机的外置客户端脚本：游戏目录下 {@code gdynworld/client_scripts/}，另可加载本机明确可信的服务器发送的会话源码。
 * 外置的可以直接写顶层的 {@code extends ClientScript} 类，也可以写成内部类。
 */
public final class ClientScriptLoader {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 复用同一套增量库：保留源码哈希与改写锚点集合（@Before/@After 注入点未变时不重编目标文件）。 */
    private static final ScriptLibrary LIBRARY = new ScriptLibrary(false);
    private static boolean initialized;

    private ClientScriptLoader() {}

    /** 一个客户端脚本：稳定 ID（脚本 ID + 内部类名）和对象。 */
    public record Loaded(String id, ClientScript script) {}

    static Path root() {
        return net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve("gdynworld").resolve("client_scripts");
    }

    public static List<Loaded> loadBuiltin() {
        return load(Map.of());
    }

    public static synchronized List<Loaded> load(Map<String, String> remote) {
        return loadInternal(remote, true);
    }

    /** 增量检查并加载：若已初始化且源码与注入锚点均无变化，返回 null（不重编、不重建实例）。 */
    @org.jetbrains.annotations.Nullable
    public static synchronized List<Loaded> reloadIfChanged(Map<String, String> remote) {
        return loadInternal(remote, false);
    }

    @org.jetbrains.annotations.Nullable
    private static List<Loaded> loadInternal(Map<String, String> remote, boolean force) {
        ClassLoader parent = ClientScriptLoader.class.getClassLoader();
        Path local = root();
        try {
            java.nio.file.Files.createDirectories(local);
        } catch (java.io.IOException ignored) {
        }
        var dirty = LIBRARY.reload(local, parent, remote);   // 模组内置的 + 本机外置的（增量编译 + 锚点注入比对）
        if (!force && initialized && dirty.isEmpty()) {
            return null;
        }
        initialized = true;
        ScriptClassLoader loader = LIBRARY.newGeneration(parent);
        List<Loaded> out = new ArrayList<>();
        Map<String, ScriptLibrary.Entry> sorted = new TreeMap<>(LIBRARY.entries());
        for (ScriptLibrary.Entry e : sorted.values()) {
            e.errors.forEach(err -> LOGGER.warn("Client script {}: {}", e.id, err));
            LOGGER.debug("Client scripts: {} compiled {} class(es)", e.id, e.classes.size());
            for (String name : new TreeMap<>(e.classes).keySet()) {
                boolean builtin = !e.origin.equals(ScriptLibrary.SERVER) && !e.origin.equals(ScriptLibrary.REMOTE_CLIENT);
                if (builtin && !name.contains("$")) {
                    continue;   // 内置的只加载内部类（外层是服务端脚本）
                }
                try {
                    Class<?> c = Class.forName(name, false, loader);   // 不初始化：外层服务端类不会被碰到
                    if (!ClientScript.class.isAssignableFrom(c) || Modifier.isAbstract(c.getModifiers())
                            || (c.isMemberClass() && !Modifier.isStatic(c.getModifiers()))) {
                        continue;
                    }
                    ClientScript script = (ClientScript) c.getDeclaredConstructor().newInstance();
                    out.add(new Loaded(e.id + "/" + c.getSimpleName(), script));
                } catch (Throwable t) {
                    LOGGER.warn("Client script {} could not be loaded", name, t);
                }
            }
        }
        LOGGER.info("Loaded {} built-in client script(s)", out.size());
        return out;
    }
}
