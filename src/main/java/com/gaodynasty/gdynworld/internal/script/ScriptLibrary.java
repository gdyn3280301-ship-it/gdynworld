package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.mojang.logging.LogUtils;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 所有脚本的源码和编译产物。
 * <ul>
 *   <li>来源：本体内置（{@code core}）、附属模组内置（模组 ID）、脚本包（包 ID，见 {@link com.gaodynasty.gdynworld.internal.pack.Packs}）。
 *       内置脚本以源码放在模组的 {@code lordera_scripts/} 下，包里的放在包的 {@code server_scripts/} 或 {@code client_scripts/}。</li>
 *   <li>脚本 ID：{@code 来源:相对路径}（不带 .java），比如 {@code core:Builder}、{@code local:custom/BackpackTnt}。</li>
 *   <li>包的代码只能用到自己声明过的依赖包里的类，编译后按字节码引用检查。</li>
 *   <li>增量：只重编哈希变了的、引用了它们的（按类名粗查，宁多勿漏）。没变的直接用上次的字节码。</li>
 *   <li>编译失败的脚本保留上一份能用的字节码，只报错。</li>
 * </ul>
 * 换类必须换类加载器，所以每次重载都会生成新一代加载器；但没改的脚本不调用编译器，只是把缓存的字节码装进去。
 */
final class ScriptLibrary {
    private static final Logger LOGGER = LogUtils.getLogger();
    static final String CORE = "core";
    /** 不是模组内置的来源就是脚本包（来源 = 包 ID）。 */
    static boolean external(String origin) {
        ModList mods = ModList.get();
        return !CORE.equals(origin) && (mods == null || !mods.isLoaded(origin));
    }
    private static final String RESOURCE_DIR = "lordera_scripts";

    /** 一个脚本源文件和它上次编译成功的结果。 */
    static final class Entry {
        final String id;
        final String origin;
        final String fileName;
        String text;
        long hash;
        /** 上次编译成功的类（类名 → 字节码）；从没成功过就是空的。 */
        Map<String, byte[]> classes = Map.of();
        List<String> errors = List.of();
        /** 改写诊断（这个脚本作为改写方，哪些锚点没生效）。不影响它自己加载。 */
        List<String> notes = List.of();
        /** 作为目标，上次改写时的锚点集合。 */
        Set<String> anchors = Set.of();

        Entry(String id, String origin, String fileName) {
            this.id = id;
            this.origin = origin;
            this.fileName = fileName;
        }

        /** 主类名（包名 + 文件名）。 */
        String mainClass() {
            String pkg = packageOf(text);
            String simple = fileName.substring(fileName.lastIndexOf('/') + 1).replace(".java", "");
            return pkg.isEmpty() ? simple : pkg + "." + simple;
        }

        String simpleName() {
            return fileName.substring(fileName.lastIndexOf('/') + 1).replace(".java", "");
        }
    }

    /** 服务端编译（去掉客户端部分）；客户端的库编完整的。 */
    private final boolean server;
    private long generation;
    private record Prepared(long generation, Map<String,Found> sources, ScriptLibrary compiled, Set<String> dirty,
                            @org.jetbrains.annotations.Nullable ScriptClassLoader loader) {}
    private Prepared prepared;
    /** 后台已经把类定义、链接好的新一代加载器，下一次 {@link #newGeneration} 直接用。 */
    @org.jetbrains.annotations.Nullable
    private ScriptClassLoader preloaded;
    private boolean lastPrepared;

    // Snapshot on the server thread. Only the detached copy is mutated by the worker.
    Runnable prepare(String kind, Map<String,String> edits, java.util.concurrent.Executor main, Runnable commit) {
        long version=generation;
        ScriptLibrary copy=fork();
        return () -> {
            Prepared result=null;
            try {
                var sources=copy.scan(kind);
                edits.forEach((file,text)->{
                    Found f=packFile(file,text==null?"":text);
                    if (text==null) sources.remove(f.id());
                    else sources.put(f.id(),f);
                });
                var dirty=copy.compileSources(sources,ScriptLibrary.class.getClassLoader());
                result=new Prepared(version,sources,copy,dirty,copy.preload(ScriptLibrary.class.getClassLoader()));
            } catch (RuntimeException | LinkageError ex) {
                LOGGER.warn("Script preparation failed, retrying during commit",ex);
            }
            Prepared ready=result;
            main.execute(()->{
                prepared=ready;
                try { commit.run(); } finally { prepared=null; }
            });
        };
    }

    ScriptLibrary() {
        this(true);
    }

    ScriptLibrary(boolean server) {
        this.server = server;
    }

    /** 候选编译只改副本。类字节数组只读，复用未变化的编译结果。 */
    ScriptLibrary fork() {
        var copy = new ScriptLibrary(server);
        copy.epoch = epoch;
        copy.classOwner = new HashMap<>(classOwner);
        copy.loadedClasses = new HashMap<>(loadedClasses);
        entries.forEach((id, e) -> {
            var next = new Entry(id, e.origin, e.fileName);
            next.text = e.text;
            next.hash = e.hash;
            next.classes = e.classes;
            next.errors = e.errors;
            next.notes = e.notes;
            next.anchors = e.anchors;
            copy.entries.put(id, next);
        });
        return copy;
    }

    void restore(ScriptLibrary snapshot) {
        generation++;
        entries.clear();
        entries.putAll(snapshot.entries);
    }

    private final Map<String, Entry> entries = new LinkedHashMap<>();
    /** 语言文件所在的目录（每个来源一个）。 */
    private final List<Path> langDirs = new ArrayList<>();

    Map<String, Entry> entries() {
        return entries;
    }

    List<Path> langDirs() {
        return langDirs;
    }

    /** 重新扫描所有来源，增量编译，返回这次重编了哪些脚本。 */
    /** @param kind 包里的哪一种子目录（{@code server_scripts} / {@code client_scripts}），null 表示不读本机的包 */
    Set<String> reload(@Nullable String kind, ClassLoader parent) {
        return reload(kind, parent, Map.of());
    }

    Set<String> reload(@Nullable String kind, ClassLoader parent, Map<String, String> remote) {
        Map<String, Found> found = scan(kind);
        remote.forEach((file, text) -> {
            // 远端清单的路径是「包ID/相对路径」，和本机同样的逻辑 ID。
            Found f = packFile(file, text);
            found.put(f.id(), f);
        });
        long version=generation;
        preloaded=null;
        lastPrepared=prepared!=null && prepared.generation==version && prepared.sources.equals(found);
        if (lastPrepared) {
            generation++;
            entries.clear();
            entries.putAll(prepared.compiled.entries);
            if (prepared.loader!=null && prepared.loader.getParent()==parent && prepared.compiled.epoch==epoch) {
                preloaded=prepared.loader;   // 后台按副本的分代状态建好的：一起接过来
                classOwner=prepared.compiled.classOwner;
                loadedClasses=prepared.compiled.loadedClasses;
                lastAffected=prepared.compiled.lastAffected;
            }
            return prepared.dirty;
        }
        Set<String> dirty = compileSources(found,parent);
        generation++;
        return dirty;
    }

    private Set<String> compileSources(Map<String,Found> found, ClassLoader parent) {
        Set<String> dirty = new HashSet<>();
        // 删掉的：记下类名，引用了它们的脚本要重编（报出找不到类的错）
        Set<String> changedNames = new HashSet<>();
        for (var it = entries.values().iterator(); it.hasNext(); ) {
            Entry e = it.next();
            if (!found.containsKey(e.id)) {
                changedNames.add(e.simpleName());
                it.remove();
            }
        }
        // 新的、改的
        for (Found f : found.values()) {
            Entry e = entries.get(f.id);
            String text = server ? ClientParts.strip(f.text) : f.text;
            long hash = text.hashCode() * 31L + text.length();
            if (e == null) {
                e = new Entry(f.id, f.origin, f.fileName);
                entries.put(f.id, e);
            } else if (e.hash == hash && text.equals(e.text) && (!e.classes.isEmpty() || !e.errors.isEmpty())) {
                continue;
            }
            e.text = text;
            e.hash = hash;
            dirty.add(f.id);
        }
        if (dirty.isEmpty() && changedNames.isEmpty()) return dirty;
        // 编译期改写：解析所有源码找锚点。目标只在需要新的点时重编：已经生成过的点（函数池里有编号）直接复用，
        // 改写方加、删、改方法体都只改运行时绑定；没人改了的点留在字节码里，空链直接走原逻辑，也不重编。
        Map<String, String> texts = new LinkedHashMap<>();
        entries.values().forEach(e -> texts.put(e.id, e.text));
        ScriptRewriter.Result rw = ScriptRewriter.run(texts);
        for (Entry e : entries.values()) {
            Set<String> now = rw.anchorsByTarget().getOrDefault(e.id, Set.of());
            if (!e.anchors.containsAll(now)) {
                dirty.add(e.id);
            }
            e.notes = rw.problems().getOrDefault(e.id, List.of());
        }
        // 引用了改动（或删掉）的脚本的也要重编，一直传下去（A 引用 B、B 引用 C，C 改了 A、B 都重编）。
        // 类名当整词出现就算引用（宁多勿漏）。每轮只拿新加进来的类名去匹配。
        for (String id : dirty) {
            changedNames.add(entries.get(id).simpleName());
        }
        Set<String> frontier = new HashSet<>(changedNames);
        while (!frontier.isEmpty()) {
            Pattern p = Pattern.compile("\\b(" + String.join("|", frontier.stream().map(Pattern::quote).toList()) + ")\\b");
            Set<String> next = new HashSet<>();
            for (Entry e : entries.values()) {
                if (!dirty.contains(e.id) && p.matcher(e.text).find()) {
                    dirty.add(e.id);
                    if (changedNames.add(e.simpleName())) {
                        next.add(e.simpleName());
                    }
                }
            }
            frontier = next;
        }
        if (dirty.isEmpty()) {
            return dirty;
        }
        List<ScriptCompiler.Unit> units = new ArrayList<>();
        Map<String, byte[]> cached = new HashMap<>();
        for (Entry e : entries.values()) {
            if (dirty.contains(e.id)) {
                units.add(new ScriptCompiler.Unit(e.id, e.fileName, rw.rewritten().getOrDefault(e.id, e.text)));
            } else {
                cached.putAll(e.classes);
            }
        }
        ScriptCompiler.Result r = ScriptCompiler.compile(units, cached, parent);
        Map<String, List<String>> leaks = dependencyLeaks(r);
        Map<String, List<Entry>> byMainClass = new HashMap<>();
        for (Entry entry : entries.values()) {
            byMainClass.computeIfAbsent(entry.mainClass(), k -> new ArrayList<>()).add(entry);
        }
        for (String id : dirty) {
            Entry e = entries.get(id);
            List<String> errs = new ArrayList<>();
            String mc = e.mainClass();
            List<Entry> same = byMainClass.getOrDefault(mc, List.of());
            if (same.size() > 1) {
                List<String> others = same.stream().filter(o -> !o.id.equals(e.id)).map(o -> o.fileName).toList();
                errs.add("重复类 " + mc + "：与已有文件 " + String.join(", ", others)
                        + " 冲突（同一类名不能放在两个路径下）。请删掉旧路径文件，或放到同一路径覆盖。");
            }
            for (String err : r.errors().getOrDefault(id, List.of())) {
                if (same.size() > 1 && err.contains("is already defined")) continue;
                errs.add(err);
            }
            errs.addAll(leaks.getOrDefault(id, List.of()));
            e.errors = List.copyOf(errs);
            if (errs.isEmpty()) {
                e.classes = Map.copyOf(r.classes().getOrDefault(id, Map.of()));
                e.anchors = rw.anchorsByTarget().getOrDefault(id, Set.of());   // 这次编进去的点
            } else if (!e.classes.isEmpty()) {
                LOGGER.warn("Script {} failed to compile; keeping the previous version", id);
            }
        }
        return dirty;
    }

    /**
     * 包只能用自己、声明过的依赖（和装了的可选依赖）里的类。按这次编出来的字节码里引用的类名查，
     * 引用了别的包的类就报错（这个脚本这次不换）。内置脚本不查。
     */
    private Map<String, List<String>> dependencyLeaks(ScriptCompiler.Result r) {
        Map<String, String> classOrigin = new HashMap<>();
        for (Entry e : entries.values()) {
            Map<String, byte[]> cls = r.classes().containsKey(e.id) ? r.classes().get(e.id) : e.classes;
            for (String n : cls.keySet()) classOrigin.put(n, e.origin);
        }
        Map<String, List<String>> out = new HashMap<>();
        for (var x : r.classes().entrySet()) {
            Entry e = entries.get(x.getKey());
            if (e == null) continue;
            Set<String> allowed = null;   // 只有真引用了别的包才去问包的依赖
            Set<String> bad = new java.util.TreeSet<>();
            for (String ref : refs(x.getValue())) {
                String o = classOrigin.get(ref);
                if (o == null || o.equals(e.origin) || !external(e.origin) || !external(o)) continue;
                if (allowed == null) allowed = com.gaodynasty.gdynworld.internal.pack.Packs.visibleFrom(e.origin);
                if (!allowed.contains(o)) bad.add(o);
            }
            for (String o : bad) {
                out.computeIfAbsent(e.id, k -> new ArrayList<>()).add(
                        "uses classes from script pack '" + o + "', which is not in this pack's \"depends\" or \"optionalDepends\"");
            }
        }
        return out;
    }

    /** 这次 {@link #reload} 用的是后台编好的结果（主线程没编译）。 */
    boolean lastReloadPrepared() {
        return lastPrepared;
    }

    // ---- 分代加载：只给改了的和依赖它们的脚本新类 ----

    /** 类名 → 现在加载它的那一代加载器。 */
    private Map<String, ScriptClassLoader> classOwner = new HashMap<>();
    /** 脚本 ID → 现在加载的那份字节码表（按引用比，编译成功换了才是新表）。 */
    private Map<String, Map<String, byte[]>> loadedClasses = new HashMap<>();
    /** 上一次 {@link #newGeneration} 换了新类的脚本 ID。 */
    private Set<String> lastAffected = Set.of();
    /** {@link #forgetLoaded} 一次加一：后台按旧状态建的加载器不能接过来。 */
    private int epoch;
    /** 每份字节码表引用了哪些类（内部名换成点分），按表的引用缓存。 */
    private static final Map<Map<String, byte[]>, Set<String>> REFS = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /** 上一次换了新类的脚本 ID（改了的、删了的、依赖它们的，一层层往外）。没在里面的脚本类、宿主上的实例都留着。 */
    Set<String> lastAffected() {
        return lastAffected;
    }

    /** 这个类（lambda 按它所在的类算）已经被新一代顶掉了，或者脚本删了。 */
    boolean stale(Class<?> c) {
        Class<?> host = c.getNestHost();
        return host.getClassLoader() instanceof ScriptClassLoader l && classOwner.get(host.getName()) != l;
    }

    /** 现在这一代里叫这个名字的脚本类；没有返回 null。 */
    @org.jetbrains.annotations.Nullable
    public Class<?> current(String name) {
        ScriptClassLoader l = classOwner.get(name);
        if (l == null) return null;
        try {
            return l.loadClass(name);
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }

    /** 这个类（lambda 按它所在的类算）是不是这个库装的脚本类。 */
    boolean owns(Class<?> c) {
        return c.getNestHost().getClassLoader() instanceof ScriptClassLoader l && l.library == this;
    }

    /** 换世界（服务器停了）：下一次全换，静态状态不带到别的存档。 */
    void forgetLoaded() {
        epoch++;
        classOwner = new HashMap<>();
        loadedClasses = new HashMap<>();
        lastAffected = Set.of();
        preloaded = null;
    }

    /**
     * 后台线程上：建新一代加载器，把新类定义好并链接（反射会触发校验，还把反射数据缓存下来）。
     * 不初始化类（静态初始化可能碰游戏状态，留给主线程）。出错的类留给主线程照常报错。
     */
    ScriptClassLoader preload(ClassLoader parent) {
        ScriptClassLoader loader = build(parent);
        for (String name : loader.ownNames()) {
            try {
                Class<?> c = Class.forName(name, false, loader);
                c.getDeclaredFields();
                c.getDeclaredMethods();
                c.getDeclaredConstructors();
                c.getDeclaredClasses();
                c.getDeclaredAnnotations();
            } catch (Throwable ignored) {
                // 主线程加载时照常报出来
            }
        }
        loader.markPreloaded();
        return loader;
    }

    /** 新一代类加载器（后台预加载过的直接用）。 */
    ScriptClassLoader newGeneration(ClassLoader parent) {
        ScriptClassLoader ready = preloaded;
        preloaded = null;
        return ready != null && ready.getParent() == parent ? ready : build(parent);
    }

    /**
     * 算出这一代要换的脚本，建只装它们字节码的加载器；别的脚本类名交给原来加载它的那一代。
     * 要换的：字节码表换了的、删了的，再按字节码里引用的类一层层加上依赖它们的（继承、组件字段、调用、注解……都在常量池里）。
     * 第一次（或 {@link #forgetLoaded} 以后）全换。
     */
    private ScriptClassLoader build(ClassLoader parent) {
        Map<String, Map<String, byte[]>> now = new LinkedHashMap<>();
        for (Entry e : entries.values()) if (!e.classes.isEmpty()) now.put(e.id, e.classes);
        Set<String> affected = new HashSet<>();
        if (loadedClasses.isEmpty()) {
            affected.addAll(now.keySet());
        } else {
            Map<String, String> classToEntry = new HashMap<>();
            for (var x : loadedClasses.entrySet()) for (String n : x.getValue().keySet()) classToEntry.put(n, x.getKey());
            for (var x : now.entrySet()) for (String n : x.getValue().keySet()) classToEntry.put(n, x.getKey());
            java.util.ArrayDeque<String> work = new java.util.ArrayDeque<>();
            for (var x : now.entrySet()) if (loadedClasses.get(x.getKey()) != x.getValue()) work.add(x.getKey());
            for (String id : loadedClasses.keySet()) if (!now.containsKey(id)) work.add(id);
            // 反向依赖：被谁引用
            Map<String, Set<String>> users = new HashMap<>();
            for (var x : now.entrySet()) {
                Set<String> rs = refs(x.getValue());
                if (rs.contains("*")) {   // 读不出引用：当它依赖所有脚本
                    for (String other : now.keySet()) if (!other.equals(x.getKey())) users.computeIfAbsent(other, k -> new HashSet<>()).add(x.getKey());
                }
                for (String ref : rs) {
                    String owner = classToEntry.get(ref);
                    if (owner != null && !owner.equals(x.getKey())) users.computeIfAbsent(owner, k -> new HashSet<>()).add(x.getKey());
                }
            }
            while (!work.isEmpty()) {
                String id = work.poll();
                if (!affected.add(id)) continue;
                work.addAll(users.getOrDefault(id, Set.of()));
            }
            affected.retainAll(now.keySet());
            for (String id : loadedClasses.keySet()) if (!now.containsKey(id)) affected.add(id);   // 删了的也算（给运行时摘实例）
        }
        Map<String, byte[]> own = new HashMap<>();
        Map<String, ScriptClassLoader> others = new HashMap<>();
        for (var x : now.entrySet()) {
            if (affected.contains(x.getKey())) own.putAll(x.getValue());
            else for (String n : x.getValue().keySet()) {
                ScriptClassLoader l = classOwner.get(n);
                if (l != null) others.put(n, l);
                else own.put(n, x.getValue().get(n));   // 没加载过（不该发生）：当新的
            }
        }
        ScriptClassLoader loader = new ScriptClassLoader(own, others, parent);
        loader.library = this;
        Map<String, ScriptClassLoader> owners = new HashMap<>(others);
        for (String n : own.keySet()) owners.put(n, loader);
        classOwner = owners;
        loadedClasses = new HashMap<>(now);
        lastAffected = Set.copyOf(affected);
        return loader;
    }

    /** 这份字节码表引用的所有类名（点分），读常量池里的类、描述符、签名、注解。 */
    private static Set<String> refs(Map<String, byte[]> classes) {
        Set<String> cached = REFS.get(classes);
        if (cached != null) return cached;
        Set<String> out = new HashSet<>();
        org.objectweb.asm.commons.Remapper collect = new org.objectweb.asm.commons.Remapper() {
            @Override
            public String map(String internalName) {
                out.add(internalName.replace('/', '.'));
                return internalName;
            }
        };
        for (byte[] bytes : classes.values()) {
            try {
                new org.objectweb.asm.ClassReader(bytes).accept(new org.objectweb.asm.commons.ClassRemapper(
                        new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {}, collect), 0);
            } catch (RuntimeException ex) {
                LOGGER.warn("Could not read class references; treating every script as dependent", ex);
                out.add("*");
            }
        }
        Set<String> result = Set.copyOf(out);
        REFS.put(classes, result);
        return result;
    }

    // ---- 扫描 ----

    private record Found(String id, String origin, String fileName, String text) {}

    /** 远端或改动列表里的一个文件：{@code 包ID/相对路径.java}。 */
    private static Found packFile(String file, String text) {
        int slash = file.indexOf('/');
        if (slash <= 0) throw new IllegalArgumentException("script path must start with the pack id: " + file);
        String pack = file.substring(0, slash);
        String rel = file.substring(slash + 1);
        String id = pack + ":" + rel.substring(0, rel.length() - 5);
        return new Found(id, pack, pack + "/" + rel, text);
    }

    private Map<String, Found> scan(@Nullable String kind) {
        Map<String, Found> out = new LinkedHashMap<>();
        langDirs.clear();
        // 模组内置：每个模组 JAR 的 lordera_scripts/
        for (var info : ModList.get().getModFiles()) {
            if (info.getMods().isEmpty()) {
                continue;
            }
            String modId = info.getMods().get(0).getModId();
            String origin = modId.equals(GdynWorld.MOD_ID) ? CORE : modId;
            Path dir = info.getFile().findResource(RESOURCE_DIR);
            if (Files.isDirectory(dir)) {
                collect(dir, origin, out, dir.resolve("lang"));
            }
        }
        // 脚本包（按依赖顺序）
        if (kind != null) {
            for (var pack : com.gaodynasty.gdynworld.internal.pack.Packs.active()) {
                if (!server && !pack.client()) continue;
                Path dir = pack.dir(kind);
                Path lang = pack.dir(com.gaodynasty.gdynworld.internal.pack.Packs.LANG);
                if (Files.isDirectory(dir)) collect(dir, pack.id(), out, lang);
                else if (Files.isDirectory(lang)) langDirs.add(lang);
            }
        }
        return out;
    }

    private void collect(Path root, String origin, Map<String, Found> out, Path lang) {
        if (Files.isDirectory(lang)) {
            langDirs.add(lang);
        }
        try (var walk = Files.walk(root)) {
            for (Path p : (Iterable<Path>) walk::iterator) {
                if (!p.toString().endsWith(".java") || com.gaodynasty.gdynworld.internal.pack.Packs.ignored(root, p)) {
                    continue;
                }
                String rel = root.relativize(p).toString().replace('\\', '/');
                String id = origin + ":" + rel.substring(0, rel.length() - 5);
                out.put(id, new Found(id, origin, origin + "/" + rel, Files.readString(p, StandardCharsets.UTF_8)));
            }
        } catch (IOException e) {
            LOGGER.error("Could not read scripts under {}", root, e);
        }
    }

    @Nullable
    Entry byMainClass(String className) {
        for (Entry e : entries.values()) {
            if (e.mainClass().equals(className)) {
                return e;
            }
        }
        return null;
    }

    static String packageOf(String source) {
        var m = Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE).matcher(source);
        return m.find() ? m.group(1) : "";
    }
}
