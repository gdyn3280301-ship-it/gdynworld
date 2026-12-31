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
 *   <li>包的代码只能用到自己声明过的依赖包里的类，依赖包写了 {@code exports} 时还得是它导出的，编译后按字节码引用检查。</li>
 *   <li>增量：只重编改了的和代码里用到它们的（见 {@link ScriptSource}，注释和字符串不算用到）。没变的直接用上次的字节码。</li>
 *   <li>编译失败的脚本保留上一份能用的字节码，只报错。别的脚本的新版和这份旧版接不上时一起退回旧版（见 {@link #rollBack}）。</li>
 * </ul>
 * 换类必须换类加载器，所以每次重载都会生成新一代加载器；但没改的脚本不调用编译器，只是把缓存的字节码装进去。
 */
final class ScriptLibrary {
    private static final Logger LOGGER = LogUtils.getLogger();
    static final String CORE = "core";
    /** 不是模组内置的来源就是脚本包（来源 = 包 ID）。 */
    static boolean external(String origin) {
        ModList mods = ModList.get();
        return !CORE.equals(origin) && (mods == null || !mods.isLoaded(origin) && com.gaodynasty.gdynworld.internal.pack.Packs.externalNamespace(origin));
    }
    private static final String RESOURCE_DIR = "lordera_scripts";

    /** 一个脚本源文件和它上次编译成功的结果。 */
    static final class Entry {
        final String id;
        final String origin;
        final String fileName;
        String text;
        ScriptSource source;
        /** 上次编译成功的类（类名 → 字节码）；从没成功过就是空的。 */
        Map<String, byte[]> classes = Map.of();
        List<String> errors = List.of();
        /** 改写诊断（这个脚本作为改写方，哪些锚点没生效）。不影响它自己加载。 */
        List<String> notes = List.of();
        /** 作为目标，上次改写时的锚点集合。 */
        Set<String> anchors = Set.of();
        /** 自己编得过，但被别人连累退回了旧版：下次有改动时再编一次。 */
        boolean retry;
        /** 编译时这个包能用什么（{@code Packs.rules}），变了要重查。 */
        String rules = "";

        Entry copy() {
            var next = new Entry(id, origin, fileName);
            next.text = text;
            next.source = source;
            next.classes = classes;
            next.errors = errors;
            next.notes = notes;
            next.anchors = anchors;
            next.retry = retry;
            next.rules = rules;
            return next;
        }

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
    /** 按本机的包清单查依赖和导出。用服务器发来的源码时不查：本机装的包和它的不是一回事。 */
    boolean checkPacks;
    /** 改写点的键 → 编号。只检查时换成假的，不占运行时的号。 */
    java.util.function.ToIntFunction<String> slots = Patches::slot;
    /** 编的时候不往日志写（只检查时）。 */
    boolean quiet;
    /** 测试脚本也扫（{@code tests/}）。测试进程里本来就扫。 */
    boolean withTests;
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
            copy.checkPacks = kind != null;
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

    // A preload fork belongs to the same logical side, but must not keep its entire source snapshot alive.
    private final Object identity;
    ScriptLibrary(boolean server) { this(server,new Object()); }

    private ScriptLibrary(boolean server,Object identity) {
        this.server=server;
        this.identity=identity;
    }

    /** 候选编译只改副本。类字节数组只读，复用未变化的编译结果。 */
    ScriptLibrary fork() {
        var copy = new ScriptLibrary(server,identity);
        copy.candidate=true;
        copy.epoch = epoch;
        copy.langDirs.addAll(langDirs);
        copy.checkPacks = checkPacks;
        copy.slots = slots;
        copy.quiet = quiet;
        copy.withTests = withTests;
        copy.classOwner = new HashMap<>(classOwner);
        copy.loadedClasses = new HashMap<>(loadedClasses);
        copy.rewrites.putAll(rewrites);
        entries.forEach((id, e) -> copy.entries.put(id, e.copy()));
        return copy;
    }

    void restore(ScriptLibrary snapshot) {
        generation++;
        entries.clear();
        entries.putAll(snapshot.entries);
        rewrites.clear();
        rewrites.putAll(snapshot.rewrites);
        langDirs.clear();
        langDirs.addAll(snapshot.langDirs);
        preloaded=null;
        if (snapshot.identity==identity && snapshot.epoch==epoch) {
            trackRetired(snapshot.classOwner);
            classOwner=new HashMap<>(snapshot.classOwner);
            loadedClasses=new HashMap<>(snapshot.loadedClasses);
            lastAffected=snapshot.lastAffected;
        }
    }

    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Map<String, ScriptRewriter.Rewrite> rewrites = new HashMap<>();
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
        checkPacks = kind != null;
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
            rewrites.clear();
            rewrites.putAll(prepared.compiled.rewrites);
            if (prepared.loader!=null && prepared.loader.getParent()==parent && prepared.compiled.epoch==epoch) {
                preloaded=prepared.loader;   // 后台按副本的分代状态建好的：一起接过来
                trackRetired(prepared.compiled.classOwner);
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

    /** 换上这批源码，只编受影响的，返回编了哪些。 */
    Set<String> compileSources(Map<String,Found> found, ClassLoader parent) {
        // 内容真的变了的（新的、改的、删掉的）：代码里用到它们的脚本也要重编
        List<ScriptSource> changed = new ArrayList<>();
        Set<String> dirty = apply(found, changed);
        if (dirty.isEmpty() && changed.isEmpty()) return dirty;
        for (Entry e : entries.values()) {
            if (e.retry && dirty.add(e.id)) changed.add(e.source);
        }
        ScriptRewriter.Result rw = patch(dirty);
        spread(changed, dirty);
        if (dirty.isEmpty()) {
            return dirty;
        }
        ScriptCompiler.Result r = compile(dirty, rw.rewritten(), parent);
        Map<String, List<ScriptCompiler.Problem>> problems = problems(r);
        Map<String, Entry> before = new HashMap<>();
        for (String id : dirty) {
            Entry e = entries.get(id);
            before.put(id, e.copy());
            e.retry = false;
            e.errors = problems.getOrDefault(id, List.of()).stream().map(ScriptCompiler.Problem::text).toList();
            if (e.errors.isEmpty()) {
                e.classes = Map.copyOf(r.classes().getOrDefault(id, Map.of()));
                e.anchors = rw.anchorsByTarget().getOrDefault(id, Set.of());   // 这次编进去的点
            } else if (!e.classes.isEmpty() && !quiet) {
                LOGGER.warn("Script {} failed to compile; keeping the previous version", id);
            }
        }
        rollBack(before, parent);
        return dirty;
    }

    /** 换上这批源码，返回自己要重编的；代码真变了的（连同旧的）记进 {@code changed}。 */
    Set<String> apply(Map<String, Found> found, List<ScriptSource> changed) {
        Set<String> dirty = new HashSet<>();
        for (var it = entries.values().iterator(); it.hasNext(); ) {
            Entry e = it.next();
            if (!found.containsKey(e.id)) {
                changed.add(e.source);
                it.remove();
            }
        }
        for (Found f : found.values()) {
            Entry e = entries.get(f.id);
            String text = server ? ClientParts.strip(f.text) : f.text;
            if (e == null) {
                e = new Entry(f.id, f.origin, f.fileName);
                entries.put(f.id, e);
            } else if (text.equals(e.text) && (!e.classes.isEmpty() || !e.errors.isEmpty())) {
                continue;
            }
            ScriptSource old = e.source, now = ScriptSource.of(f.id, text);
            e.text = text;
            e.source = now;
            if (old != null && old.code.equals(now.code) && !e.classes.isEmpty() && e.errors.isEmpty()) {
                if (!old.lines.equals(now.lines)) dirty.add(f.id);   // 只有注释、空行变了：自己重编一次让报错行号对得上
                continue;
            }
            dirty.add(f.id);
            if (old != null) changed.add(old);   // 顶层类型可能删了、改名了
            changed.add(now);
        }
        if (checkPacks) {
            Map<String, String> rules = new HashMap<>();
            for (Entry e : entries.values()) {
                String now = external(e.origin) ? rules.computeIfAbsent(e.origin, com.gaodynasty.gdynworld.internal.pack.Packs::rules) : "";
                if (!now.equals(e.rules)) dirty.add(e.id);
                e.rules = now;
            }
        }
        return dirty;
    }

    /** 按现在的源码把改写点写进目标，要重编的目标加进 {@code dirty}。 */
    ScriptRewriter.Result patch(Set<String> dirty) {
        // 编译期改写：目标只在需要新的点时重编：已经生成过的点（函数池里有编号）直接复用，
        // 改写方加、删、改方法体都只改运行时绑定；没人改了的点留在字节码里，空链直接走原逻辑，也不重编。
        Map<String, ScriptSource> sources = new LinkedHashMap<>();
        entries.values().forEach(e -> sources.put(e.id, e.source));
        ScriptRewriter.Result rw = ScriptRewriter.run(sources, rewrites, slots);
        for (Entry e : entries.values()) {
            Set<String> now = rw.anchorsByTarget().getOrDefault(e.id, Set.of());
            if (!e.anchors.containsAll(now)) {
                dirty.add(e.id);   // 多了改写点，对外没变，用到它的不用重编
            }
            e.notes = rw.problems().getOrDefault(e.id, List.of());
        }
        return rw;
    }

    /** 用到这些源码的脚本加进 {@code dirty}。 */
    void spread(List<ScriptSource> changed, Set<String> dirty) {
        // 一直传下去（A 用 B、B 用 C，C 改了 A、B 都重编）
        java.util.ArrayDeque<ScriptSource> work = new java.util.ArrayDeque<>(changed);
        Set<ScriptSource> spread = new HashSet<>(changed);
        while (!work.isEmpty()) {
            ScriptSource c = work.poll();
            for (Entry e : entries.values()) {
                if (spread.contains(e.source)) continue;
                for (String type : c.types) {
                    if (e.source.uses(c.pkg, type)) {
                        dirty.add(e.id);
                        spread.add(e.source);
                        work.add(e.source);
                        break;
                    }
                }
            }
        }
    }

    /** 编这几个，别的用编好的字节码。 */
    ScriptCompiler.Result compile(Set<String> ids, Map<String, String> rewritten, ClassLoader parent) {
        List<ScriptCompiler.Unit> units = new ArrayList<>();
        Map<String, byte[]> cached = new HashMap<>();
        for (Entry e : entries.values()) {
            if (ids.contains(e.id)) {
                units.add(new ScriptCompiler.Unit(e.id, e.fileName, rewritten.getOrDefault(e.id, e.text)));
            } else {
                cached.putAll(e.classes);
            }
        }
        // View tests may use the physical client. Compile them downstream, never relax
        // the environment of production scripts sharing the same compilation request.
        boolean full = ids.size() == entries.size() && parent == ScriptLibrary.class.getClassLoader();
        if (server && (withTests || com.gaodynasty.gdynworld.internal.testing.TestMode.ON)) {
            var tests = new ArrayList<ScriptCompiler.Unit>();
            for (var it=units.iterator();it.hasNext();) {
                var unit=it.next();
                if (!unit.id().contains(":tests/")) continue;
                tests.add(unit);
                it.remove();
            }
            Map<String,byte[]> fixtures = new HashMap<>();
            for (Entry e : entries.values()) if (e.id.contains(":tests/") && !ids.contains(e.id)) {
                fixtures.putAll(e.classes);
                e.classes.keySet().forEach(cached::remove);
            }
            var main = units.isEmpty() ? new ScriptCompiler.Result(Map.of(),Map.of())
                    : full ? ScriptBytecode.compile(units,parent,true)
                    : ScriptCompiler.compile(units,cached,parent,true);
            if (tests.isEmpty()) return main;
            fixtures.putAll(cached);
            main.classes().values().forEach(fixtures::putAll);
            var extra = ScriptCompiler.compile(tests,fixtures,parent,false);
            var classes = new HashMap<>(main.classes());
            classes.putAll(extra.classes());
            var problems = new HashMap<>(main.problems());
            problems.putAll(extra.problems());
            return new ScriptCompiler.Result(classes,problems);
        }
        if (!units.isEmpty() && full) return ScriptBytecode.compile(units, parent, server);
        return ScriptCompiler.compile(units, cached, parent, server);
    }

    /** 这次编的每个脚本的错误：类重名、编译错误、用了不该用的包。 */
    Map<String, List<ScriptCompiler.Problem>> problems(ScriptCompiler.Result r) {
        Map<String, List<ScriptCompiler.Problem>> out = new HashMap<>(), leaks = dependencyLeaks(r);
        Map<String, List<Entry>> byMainClass = new HashMap<>();
        for (Entry entry : entries.values()) {
            byMainClass.computeIfAbsent(entry.mainClass(), k -> new ArrayList<>()).add(entry);
        }
        Set<String> compiled = new HashSet<>(r.classes().keySet());
        compiled.addAll(r.problems().keySet());
        for (List<Entry> same : byMainClass.values()) {
            if (same.size() > 1) same.forEach(e -> compiled.add(e.id));
        }
        for (String id : compiled) {
            Entry e = entries.get(id);
            List<ScriptCompiler.Problem> errs = new ArrayList<>();
            String mc = e.mainClass();
            List<Entry> same = byMainClass.getOrDefault(mc, List.of());
            if (same.size() > 1) {
                List<String> others = same.stream().filter(o -> !o.id.equals(e.id)).map(o -> o.fileName).toList();
                errs.add(ScriptCompiler.Problem.at(0, "重复类 " + mc + "：与已有文件 " + String.join(", ", others)
                        + " 冲突（同一类名不能放在两个路径下）。请删掉旧路径文件，或放到同一路径覆盖。"));
            }
            for (ScriptCompiler.Problem err : r.problems().getOrDefault(id, List.of())) {
                if (same.size() > 1 && err.message().contains("is already defined")) continue;
                errs.add(err);
            }
            errs.addAll(leaks.getOrDefault(id, List.of()));
            if (!errs.isEmpty()) out.put(id, errs);
        }
        return out;
    }

    /**
     * 有脚本没编过、还留着旧版时，这一批里和它接不上的新版一起退回旧版，不让新旧混着跑出 NoSuchMethodError。
     * 接得上的（只改了方法体、加了方法）照常换。退回的下次有改动时自动再编。
     *
     * @param before 这一批每个脚本编译前的样子
     */
    private void rollBack(Map<String, Entry> before, ClassLoader parent) {
        if (before.keySet().stream().allMatch(id -> entries.get(id).errors.isEmpty())) return;
        while (true) {
            Map<String, byte[]> all = new HashMap<>();
            Map<String, String> owner = new HashMap<>();
            for (Entry e : entries.values()) {
                all.putAll(e.classes);
                e.classes.keySet().forEach(n -> owner.put(n, e.id));
            }
            before.values().forEach(e -> e.classes.keySet().forEach(n -> owner.putIfAbsent(n, e.id)));
            var links = new ScriptLinks(n -> ScriptCompiler.readClass(n + ".class", all, parent), n -> owner.containsKey(n.replace('/', '.')));
            Entry back = null;
            String why = null;
            for (String id : before.keySet()) {
                Entry user = entries.get(id);
                String[] bad = user.classes.isEmpty() ? null : links.broken(user.classes);
                if (bad == null) continue;
                String provider = owner.get(bad[0].replace('/', '.'));
                boolean held = !user.errors.isEmpty();   // 它自己是旧版：退回它用到的那个；它是新版：退回它
                Entry p = held ? newerBase(provider, before) : user;
                if (p == null || !p.errors.isEmpty()) continue;
                back = p;
                why = held ? id + " failed to compile and its previous version still needs " + bad[1]
                        : provider + " was not replaced and its previous version has no " + bad[1];
                break;
            }
            if (back == null) return;
            Entry old = before.get(back.id);
            back.classes = old.classes;
            back.anchors = old.anchors;
            back.retry = true;
            back.errors = List.of("not replaced: " + why);
            if (!quiet) LOGGER.warn("Script {} not replaced: {}", back.id, why);
        }
    }

    /** 这个脚本，或它继承的脚本里，这一批刚换了新版的第一个。 */
    @Nullable
    private Entry newerBase(String id, Map<String, Entry> before) {
        Set<String> seen = new HashSet<>();
        java.util.ArrayDeque<String> work = new java.util.ArrayDeque<>(List.of(id));
        while (!work.isEmpty()) {
            String s = work.poll();
            if (!seen.add(s)) continue;
            Entry e = entries.get(s), old = before.get(s);
            if (e != null && old != null && e.errors.isEmpty() && !old.classes.isEmpty()) return e;
            Set<String> refs = new HashSet<>(old == null ? Set.of() : refs(old.classes));
            for (Entry o : entries.values()) if (before.containsKey(o.id) && before.get(o.id).classes.keySet().stream().anyMatch(refs::contains)) work.add(o.id);
        }
        return null;
    }

    /**
     * 包只能用自己、声明过的依赖（和装了的可选依赖）里导出的类。按这次编出来的字节码里引用的类名查，
     * 引用了别的包的类就报错（这个脚本这次不换）。内置脚本不查。
     * 没导出的类只在代码里写了它的名字才算：接口方法返回的内部类型，调用的人躲不开。
     */
    private Map<String, List<ScriptCompiler.Problem>> dependencyLeaks(ScriptCompiler.Result r) {
        if (!checkPacks) return Map.of();
        Map<String, String> classOrigin = new HashMap<>();
        for (Entry e : entries.values()) {
            Map<String, byte[]> cls = r.classes().containsKey(e.id) ? r.classes().get(e.id) : e.classes;
            for (String n : cls.keySet()) classOrigin.put(n, e.origin);
        }
        Map<String, List<ScriptCompiler.Problem>> out = new HashMap<>();
        for (var x : r.classes().entrySet()) {
            Entry e = entries.get(x.getKey());
            if (e == null) continue;
            Set<String> allowed = null;   // 只有真引用了别的包才去问包的依赖
            Map<String, Integer> bad = new java.util.TreeMap<>();   // 包 → 第一次写它的类的行
            List<ScriptCompiler.Problem> hidden = new ArrayList<>();
            for (String ref : new java.util.TreeSet<>(refs(x.getValue()))) {
                String o = classOrigin.get(ref);
                if (o == null || o.equals(e.origin) || !external(e.origin) || !external(o)) continue;
                if (allowed == null) allowed = com.gaodynasty.gdynworld.internal.pack.Packs.visibleFrom(e.origin);
                int line = lineOf(e.source, ref);
                if (!allowed.contains(o)) {
                    bad.merge(o, line, (p, q) -> p == 0 ? q : q == 0 ? p : Math.min(p, q));
                    continue;
                }
                var pack = com.gaodynasty.gdynworld.internal.pack.Packs.get(o);
                if (pack != null && !pack.exported(ref) && line > 0) {
                    hidden.add(ScriptCompiler.Problem.at(line, "uses " + ref.replace('$', '.') + ", which script pack '" + o + "' does not export"));
                }
            }
            if (!hidden.isEmpty()) out.computeIfAbsent(e.id, k -> new ArrayList<>()).addAll(hidden);
            bad.forEach((o, line) -> out.computeIfAbsent(e.id, k -> new ArrayList<>()).add(ScriptCompiler.Problem.at(line,
                    "uses classes from script pack '" + o + "', which is not in this pack's \"depends\" or \"optionalDepends\"")));
        }
        return out;
    }

    /** 代码里第一次写这个类（或它外层的类）的名字的行，没写返回 0。 */
    private static int lineOf(ScriptSource source, String cls) {
        for (String s : cls.substring(cls.lastIndexOf('.') + 1).split("\\$")) if (source.names.contains(s)) return Math.max(1, source.lineOf(s));
        return 0;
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
    private boolean candidate;
    private void trackRetired(Map<String,ScriptClassLoader> next) {
        if (candidate) return;
        var old=new java.util.HashSet<>(classOwner.values());
        old.removeAll(new java.util.HashSet<>(next.values()));
        for (var loader:old) com.gaodynasty.gdynworld.internal.profile.Leaks.Loaders.retire(loader,
                server?"server":"client",loader.ownNames().size(),loader.ownNames().stream().limit(4).toList());
        for (var current:new java.util.HashSet<>(next.values()))
            com.gaodynasty.gdynworld.internal.profile.Leaks.Loaders.activate(current);
    }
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
        return c.getNestHost().getClassLoader() instanceof ScriptClassLoader l && l.libraryIdentity == identity;
    }

    /** 换世界（服务器停了）：下一次全换，静态状态不带到别的存档。 */
    void forgetLoaded() {
        generation++;
        prepared=null;
        epoch++;
        trackRetired(Map.of());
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

    private static void expand(Map<String,Map<String,byte[]>> now,Map<String,String> classToEntry,
                               java.util.ArrayDeque<String> work,Set<String> affected) {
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
            var links = new ScriptLinks(n -> {
                String owner = classToEntry.get(n.replace('/', '.'));
                return owner == null || !now.containsKey(owner) ? null : now.get(owner).get(n.replace('/', '.'));
            }, n -> classToEntry.containsKey(n.replace('/', '.')));
            while (!work.isEmpty()) {
                String id = work.poll();
                if (!affected.add(id)) continue;
                work.addAll(users.getOrDefault(id, Set.of()));
                // 用了同包里不公开的东西：换了加载器就访问不到了，对方也得跟着换
                if (now.containsKey(id)) for (String n : links.packagePrivate(now.get(id))) work.add(classToEntry.get(n.replace('/', '.')));
            }
    }

    // Existing bytecode only. Never compiles, loads classes or runs static initializers.
    Set<String> preview(String source) {
        if(!loadedClasses.containsKey(source)) return Set.of();
        Map<String,String> owners=new HashMap<>();
        loadedClasses.forEach((id,classes)->classes.keySet().forEach(name->owners.put(name,id)));
        var result=new java.util.TreeSet<String>();
        expand(loadedClasses,owners,new java.util.ArrayDeque<>(List.of(source)),result);
        return result;
    }

    List<ScriptDiagnostics.Symbol> symbols(String query,int limit) {
        return ScriptDiagnostics.search(loadedClasses,query,limit);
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
            expand(now,classToEntry,work,affected);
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
        // Keep only source IDs for this generation. Never retain old entries or their byte arrays.
        Map<String,String> sources = new HashMap<>();
        for (var x : now.entrySet())
            for (String n : x.getValue().keySet()) if (own.containsKey(n)) sources.put(n, x.getKey());
        ScriptClassLoader loader = new ScriptClassLoader(own, others, sources, parent);
        loader.libraryIdentity = identity;
        Map<String, ScriptClassLoader> owners = new HashMap<>(others);
        for (String n : own.keySet()) owners.put(n, loader);
        trackRetired(owners);
        classOwner = owners;
        loadedClasses = new HashMap<>(now);
        lastAffected = Set.copyOf(affected);
        return loader;
    }

    /** 什么都不存，但每一层都要返回东西：返回 null 时 ASM 会跳过方法体、字段和注解，里面的引用就漏了。 */
    private static final class Sink extends org.objectweb.asm.ClassVisitor {
        private static final org.objectweb.asm.AnnotationVisitor ANNOTATION = new org.objectweb.asm.AnnotationVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.AnnotationVisitor visitAnnotation(String name, String desc) {
                return this;
            }

            @Override
            public org.objectweb.asm.AnnotationVisitor visitArray(String name) {
                return this;
            }
        };

        Sink() {
            super(org.objectweb.asm.Opcodes.ASM9);
        }

        @Override
        public org.objectweb.asm.AnnotationVisitor visitAnnotation(String desc, boolean visible) {
            return ANNOTATION;
        }

        @Override
        public org.objectweb.asm.FieldVisitor visitField(int access, String name, String desc, String signature, Object value) {
            return new org.objectweb.asm.FieldVisitor(org.objectweb.asm.Opcodes.ASM9) {
                @Override
                public org.objectweb.asm.AnnotationVisitor visitAnnotation(String d, boolean visible) {
                    return ANNOTATION;
                }
            };
        }

        @Override
        public org.objectweb.asm.MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
            return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                @Override
                public org.objectweb.asm.AnnotationVisitor visitAnnotation(String d, boolean visible) {
                    return ANNOTATION;
                }
            };
        }
    }

    /** 这份字节码表引用的所有类名（点分），读常量池里的类、描述符、签名、注解。 */
    static Set<String> refs(Map<String, byte[]> classes) {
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
                        new Sink(), collect), 0);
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

    record Found(String id, String origin, String fileName, String text) {}

    /** 远端或改动列表里的一个文件：{@code 包ID/相对路径.java}。 */
    static Found packFile(String file, String text) {
        int slash = file.indexOf('/');
        if (slash <= 0) throw new IllegalArgumentException("script path must start with the pack id: " + file);
        String pack = file.substring(0, slash);
        String rel = file.substring(slash + 1);
        String id = pack + ":" + rel.substring(0, rel.length() - 5);
        return new Found(id, pack, pack + "/" + rel, text);
    }

    Map<String, Found> scan(@Nullable String kind) {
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
                collect(dir, origin, "", out, dir.resolve("lang"));
            }
        }
        // 测试进程平时只加载本体，附属带的内置脚本从源码目录读：附属ID=目录
        String extra = com.gaodynasty.gdynworld.internal.testing.TestMode.ON ? System.getProperty("lordera.extraScripts") : null;
        if (extra != null) {
            int cut = extra.indexOf('=');
            if (!net.neoforged.fml.ModList.get().isLoaded(extra.substring(0, cut))) for (String one : extra.substring(cut + 1).split(java.io.File.pathSeparator)) {   // 可以给几个文件夹
                Path dir = Path.of(one);
                collect(dir, extra.substring(0, cut), dir.getFileName() + "/", out, dir.resolve("lang"));
            }
        }
        // 脚本包（按依赖顺序）
        if (kind != null) {
            for (var pack : com.gaodynasty.gdynworld.internal.pack.Packs.active()) {
                if (!server && !pack.client()) continue;
                Path dir = pack.dir(kind);
                Path lang = pack.dir(com.gaodynasty.gdynworld.internal.pack.Packs.LANG);
                if (Files.isDirectory(dir)) collect(dir, pack.id(), "", out, lang);
                else if (Files.isDirectory(lang)) langDirs.add(lang);
                if (server && (withTests || com.gaodynasty.gdynworld.internal.testing.TestMode.ON)) {
                    Path tests = pack.dir(com.gaodynasty.gdynworld.internal.pack.Packs.TESTS);
                    if (Files.isDirectory(tests)) collect(tests, pack.id(), "tests/", out, tests.resolve("lang"));
                }
            }
        }
        return out;
    }

    private void collect(Path root, String origin, String prefix, Map<String, Found> out, Path lang) {
        if (Files.isDirectory(lang)) {
            langDirs.add(lang);
        }
        try (var walk = Files.walk(root)) {
            for (Path p : (Iterable<Path>) walk::iterator) {
                if (!p.toString().endsWith(".java") || com.gaodynasty.gdynworld.internal.pack.Packs.ignored(root, p)) {
                    continue;
                }
                String rel = prefix + root.relativize(p).toString().replace('\\', '/');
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
