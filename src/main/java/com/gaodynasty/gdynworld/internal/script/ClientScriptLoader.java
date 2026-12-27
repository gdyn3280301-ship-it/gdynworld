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
    private final ScriptLibrary library;
    private boolean initialized;
    /** 类名 → 上次建的脚本对象：类没换（没改、也不依赖改了的）就接着用同一个对象。 */
    private Map<String, Loaded> instances = Map.of();

    public synchronized java.util.Set<String> preview(String source) { return library.preview(source); }
    public synchronized List<ScriptDiagnostics.Symbol> symbols(String query,int limit) { return library.symbols(query,limit); }

    public ClientScriptLoader() { this(new ScriptLibrary(false)); }

    /** 这个类是脚本类（任何一代）。 */
    public static boolean isScript(Class<?> c) {
        return c.getClassLoader() instanceof ScriptClassLoader;
    }

    /** 这个脚本类（lambda 按所在类）被这一代顶掉了，或者脚本删了。 */
    public synchronized boolean stale(Class<?> c) {
        return library.stale(c);
    }

    /** 现在这一代里叫这个名字的类，没有是 null。 */
    public synchronized Class<?> current(String name) { return library.current(name); }

    /** 最近一次加载本机脚本的那个，只检查脚本时拿它编好的当底。 */
    private static volatile ClientScriptLoader latest;

    /** 本机脚本库的副本；还没加载过是空的。 */
    static ScriptLibrary copyLibrary() {
        ClientScriptLoader l = latest;
        if (l == null) return new ScriptLibrary(false);
        synchronized (l) {
            return l.library.fork();
        }
    }

    private ClientScriptLoader(ScriptLibrary library) { this.library = library; }

    public synchronized ClientScriptLoader fork() {
        var copy = new ClientScriptLoader(library.fork());
        copy.initialized = initialized;
        copy.lastErrors = lastErrors;
        copy.instances = instances;
        return copy;
    }

    /** 一个客户端脚本：稳定 ID（脚本 ID + 内部类名）和对象。 */
    public record Loaded(String id, ClientScript script) {}


    public List<Loaded> loadBuiltin() {
        return load(Map.of(), true, false).scripts();
    }

    public record Batch(List<Loaded> scripts, int errors) {}
    private int lastErrors;

    /** scripts 为 null 表示源码未变化，保留现有实例。 */
    public synchronized Batch load(Map<String, String> remote, boolean force, boolean authoritative) {
        ClassLoader parent = ClientScriptLoader.class.getClassLoader();
        int prevCount = library.entries().size();
        // 可信服务器：只用它发来的；否则用本机的包
        var dirty = library.reload(authoritative ? null : com.gaodynasty.gdynworld.internal.pack.Packs.CLIENT_SCRIPTS, parent, remote);
        if (!force && initialized && dirty.isEmpty() && library.entries().size() == prevCount) {
            return new Batch(null, lastErrors);
        }
        if (force) {
            library.forgetLoaded();   // 整套重来：不留旧对象、静态状态
        }
        initialized = false;
        int errors = 0;
        ScriptClassLoader loader = library.newGeneration(parent);
        List<Loaded> out = new ArrayList<>();
        Map<String, Loaded> made = new java.util.HashMap<>();
        Map<String, ScriptLibrary.Entry> sorted = new TreeMap<>(library.entries());
        for (ScriptLibrary.Entry e : sorted.values()) {
            errors += e.errors.size();
            e.errors.forEach(err -> LOGGER.warn("Client script {}: {}", e.id, err));
        }
        if (errors != 0 && (authoritative || !force)) return new Batch(null, errors);
        for (ScriptLibrary.Entry e : sorted.values()) {
            LOGGER.debug("Client scripts: {} compiled {} class(es)", e.id, e.classes.size());
            for (String name : new TreeMap<>(e.classes).keySet()) {
                boolean builtin = !ScriptLibrary.external(e.origin);
                if (builtin && !name.contains("$")) {
                    continue;   // 内置的只加载内部类（外层是服务端脚本）
                }
                try {
                    Class<?> c = Class.forName(name, false, loader);   // 不初始化：外层服务端类不会被碰到
                    if (!ClientScript.class.isAssignableFrom(c) || Modifier.isAbstract(c.getModifiers())
                            || (c.isMemberClass() && !Modifier.isStatic(c.getModifiers()))) {
                        continue;
                    }
                    Loaded prev = instances.get(name);
                    Loaded l = prev != null && prev.script().getClass() == c ? prev
                            : new Loaded(e.id + "/" + c.getSimpleName(), (ClientScript) c.getDeclaredConstructor().newInstance());
                    out.add(l);
                    made.put(name, l);
                } catch (Throwable t) {
                    errors++;
                    LOGGER.warn("Client script {} could not be loaded", name, t);
                }
            }
        }
        lastErrors = errors;
        instances = Map.copyOf(made);
        initialized = true;
        if (!authoritative) latest = this;
        LOGGER.info("Loaded {} client scripts, {} errors, {} remote sources", out.size(), errors, remote.size());
        return new Batch(out, errors);
    }
}
