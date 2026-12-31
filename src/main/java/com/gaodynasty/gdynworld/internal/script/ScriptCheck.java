package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.HookPoints;
import com.gaodynasty.gdynworld.api.script.ScriptValidation.Diagnostic;
import com.gaodynasty.gdynworld.api.script.ScriptValidation.Report;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.internal.pack.Packs;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;
import org.eclipse.jdt.core.compiler.IProblem;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 只检查、不加载：改了的脚本编不编得过、钩子挂不挂得上、有没有用不该用的包。
 * <p>
 * 用自己的一份脚本库（服务端、客户端各一份，第一次从运行中的库复制），所以不碰正在用的脚本、不初始化类、不占改写点编号。
 * 只编改了的；对外的签名变了（少了、改了）才接着编用到它的，那边的错误单独列。库留着，下次检查只补磁盘上变了的。
 */
public final class ScriptCheck {
    private ScriptCheck() {}

    private static final ClassLoader PARENT = ScriptCheck.class.getClassLoader();
    /** 第一次检查时的底：运行中的库的副本。离线测试换成空的。 */
    static Function<Boolean, ScriptLibrary> seed = server -> {
        if (!server) return ClientScriptLoader.copyLibrary();
        synchronized (ScriptRuntime.class) {   // 正在重载就等它做完
            return ScriptRuntime.library().fork();
        }
    };
    @Nullable
    private static ScriptLibrary serverBase, clientBase;

    /** 要检查的一个文件。 */
    private record Asked(String path, String id, boolean server, @Nullable String text) {}

    /** 查 {@code 包/server_scripts|client_scripts|tests/路径.java}（磁盘上的内容），给测试进程用，结果见 {@link Report#json}。 */
    public static JsonObject run(List<String> paths) {
        Map<String, String> sources = new LinkedHashMap<>();
        for (String p : paths) sources.put(p, null);
        return json(check(sources));
    }

    public static JsonObject json(Report report) {
        var out = new JsonObject();
        out.addProperty("ok", report.ok());
        out.addProperty("ms", report.ms());
        out.add("diagnostics", list(report.diagnostics()));
        out.add("affected", list(report.affected()));
        out.add("warnings", list(report.warnings()));
        return out;
    }

    private static JsonArray list(List<Diagnostic> all) {
        var out = new JsonArray();
        for (Diagnostic d : all) {
            var one = new JsonObject();
            one.addProperty("path", d.path());
            if (d.line() > 0) one.addProperty("line", d.line());
            if (d.column() > 0) one.addProperty("column", d.column());
            one.addProperty("message", d.message());
            out.add(one);
        }
        return out;
    }

    /** @param sources 路径 → 内容，内容是 null 就读磁盘上的 */
    public static synchronized Report check(Map<String, String> sources) {
        long start = System.nanoTime();
        var diagnostics = new LinkedHashSet<Diagnostic>();
        var affected = new LinkedHashSet<Diagnostic>();
        var warnings = new LinkedHashSet<Diagnostic>();
        List<Asked> asked = new ArrayList<>();
        sources.forEach((path, text) -> {
            String[] p = path.replace('\\', '/').split("/", 3);
            boolean known = p.length == 3 && p[2].endsWith(".java") && Set.of(Packs.SERVER_SCRIPTS, Packs.CLIENT_SCRIPTS, Packs.TESTS).contains(p[1]);
            if (!known) {
                diagnostics.add(new Diagnostic(path, 0, 0, "the path must be <pack>/server_scripts|client_scripts|tests/<path>.java"));
            } else if (Packs.get(p[0]) == null) {
                diagnostics.add(new Diagnostic(path, 0, 0, "no active script pack '" + p[0] + "'" + hint(p[0], Packs.active().stream().map(Packs.Pack::id).toList())));
            } else {
                String rel = p[2].substring(0, p[2].length() - 5);
                asked.add(new Asked(String.join("/", p), p[0] + ":" + (p[1].equals(Packs.TESTS) ? "tests/" : "") + rel, !p[1].equals(Packs.CLIENT_SCRIPTS), text));
            }
        });
        for (boolean server : new boolean[] {true, false}) {
            List<Asked> side = asked.stream().filter(a -> a.server == server).toList();
            if (!side.isEmpty()) new Trial(server, side, diagnostics, affected, warnings).run();
        }
        return new Report((System.nanoTime() - start) / 1_000_000, List.copyOf(diagnostics), List.copyOf(affected), List.copyOf(warnings));
    }

    private static ScriptLibrary base(boolean server) {
        ScriptLibrary lib = server ? serverBase : clientBase;
        if (lib == null) {
            lib = seed.apply(server);
            lib.forgetLoaded();   // 不拿着运行中的类
            lib.slots = key -> 0;
            lib.quiet = true;
            lib.checkPacks = true;
            if (server) serverBase = lib;
            else clientBase = lib;
        }
        return lib;
    }

    /** 一次检查：在底的副本上换上要查的源码。 */
    private static final class Trial {
        private final boolean server;
        private final List<Asked> asked;
        private final Collection<Diagnostic> diagnostics, affected, warnings;
        private final Set<String> ids = new LinkedHashSet<>();
        private ScriptLibrary lib;
        private ScriptRewriter.Result rewrite;
        /** 现在每个类的字节码：编过的用新的，其余用编好的。 */
        private final Map<String, byte[]> classes = new HashMap<>();

        Trial(boolean server, List<Asked> asked, Collection<Diagnostic> diagnostics, Collection<Diagnostic> affected, Collection<Diagnostic> warnings) {
            this.server = server;
            this.asked = asked;
            this.diagnostics = diagnostics;
            this.affected = affected;
            this.warnings = warnings;
        }

        void run() {
            ScriptLibrary base = base(server);
            base.withTests |= asked.stream().anyMatch(a -> a.id.contains(":tests/"));
            Map<String, ScriptLibrary.Found> found = base.scan(server ? Packs.SERVER_SCRIPTS : Packs.CLIENT_SCRIPTS);
            Map<String, ScriptLibrary.Found> edits = new LinkedHashMap<>();
            for (Asked a : asked) {
                ScriptLibrary.Found f = a.text == null ? found.get(a.id) : ScriptLibrary.packFile(a.id.replaceFirst(":", "/") + ".java", a.text);
                if (f == null) diagnostics.add(new Diagnostic(a.path, 0, 0, "no such file"));
                else edits.put(a.id, f);
            }
            // 底里先补上别的文件在磁盘上的变化；要查的保持底里原来的样子，才比得出签名变没变
            for (String id : edits.keySet()) {
                ScriptLibrary.Entry old = base.entries().get(id);
                if (old != null) found.put(id, new ScriptLibrary.Found(id, old.origin, old.fileName, old.text));
            }
            base.compileSources(found, PARENT);
            if (edits.isEmpty()) return;

            ids.addAll(edits.keySet());
            lib = base.fork();
            found.putAll(edits);
            List<ScriptSource> changed = new ArrayList<>();
            lib.apply(found, changed);
            Set<String> round = new LinkedHashSet<>(ids);
            rewrite = lib.patch(round);
            lib.entries().values().forEach(e -> classes.putAll(e.classes));

            boolean clean = compile(round, base);
            patches(base);
            Set<String> loaded = new LinkedHashSet<>(ids);
            if (clean) {
                // 签名少了、改了的，才去编用到它们的
                List<ScriptSource> broken = new ArrayList<>();
                for (String id : ids) {
                    ScriptLibrary.Entry old = base.entries().get(id), now = lib.entries().get(id);
                    if (old != null && !old.classes.isEmpty() && breaks(old.classes, now.classes)) broken.addAll(List.of(old.source, now.source));
                }
                Set<String> users = new LinkedHashSet<>();
                if (!broken.isEmpty()) lib.spread(broken, users);
                users.removeAll(round);
                if (!users.isEmpty()) {
                    compile(users, base);
                    loaded.addAll(users);
                }
            }
            inspect(loaded, base);
        }

        /** 编这几个、报错误，编过的换上新字节码。返回要查的脚本是不是都编过了。 */
        private boolean compile(Set<String> round, ScriptLibrary base) {
            var result = lib.compile(round, rewrite.rewritten(), PARENT);
            var problems = lib.problems(result);
            // 改写过的编不过：再编一次原文，分清是它自己错了还是改写它的那段接不上
            Set<String> doubt = new HashSet<>(result.problems().keySet());
            doubt.retainAll(rewrite.rewritten().keySet());
            Map<String, List<ScriptCompiler.Problem>> own = doubt.isEmpty() ? Map.of() : lib.compile(doubt, Map.of(), PARENT).problems();
            boolean clean = true;
            for (String id : round) {
                ScriptLibrary.Entry e = lib.entries().get(id), old = base.entries().get(id);
                List<ScriptCompiler.Problem> list = problems.getOrDefault(id, List.of());
                if (doubt.contains(id)) {
                    if (own.containsKey(id)) {
                        list = own.get(id);
                    } else {
                        String why = list.get(0).message();
                        for (Asked a : asked) {
                            for (var anchor : sourceAnchors(a.id)) {
                                if (anchor.target().equals(id)) diagnostics.add(new Diagnostic(a.path, anchor.line(), 0, "patching " + id + " makes it fail to compile: " + why));
                            }
                        }
                    }
                }
                for (var p : list) {
                    if (!ids.contains(id) && old != null && old.errors.contains(p.text())) continue;   // 本来就有的错
                    (ids.contains(id) ? diagnostics : affected).add(new Diagnostic(path(id), p.line(), p.column(), p.message() + suggest(p)));
                }
                if (!list.isEmpty()) {
                    clean &= !ids.contains(id);
                    continue;
                }
                e.classes.keySet().forEach(classes::remove);
                e.classes = Map.copyOf(result.classes().getOrDefault(id, Map.of()));
                classes.putAll(e.classes);
            }
            return clean;
        }

        private List<ScriptRewriter.Anchor> sourceAnchors(String id) {
            ScriptLibrary.Entry e = lib.entries().get(id);
            return e == null ? List.of() : e.source.anchors;
        }

        /** 改写别的脚本的：位置找不到、有歧义。别人改写它的位置没了，算受影响。 */
        private void patches(ScriptLibrary base) {
            Set<String> before = new HashSet<>();
            base.entries().values().forEach(e -> before.addAll(e.notes));
            Map<String, String> bad = new HashMap<>();   // 几个脚本改同一处时，改写器只报给第一个
            for (ScriptLibrary.Entry e : lib.entries().values()) {
                for (String note : e.notes) for (var a : e.source.anchors) {
                    if (note.startsWith("patch " + a.key() + ": ")) bad.put(a.key(), note);
                }
            }
            if (bad.isEmpty()) return;
            for (ScriptLibrary.Entry e : lib.entries().values()) {
                for (var a : e.source.anchors) {
                    String note = bad.get(a.key());
                    if (note == null) continue;
                    boolean mine = ids.contains(e.id);
                    if (!mine && before.contains(note)) continue;
                    String more = "";
                    if (note.contains(": no script ")) more = hint(a.target(), lib.entries().keySet());
                    else if (note.contains(": no method ")) more = hint(a.method(), members(lib.entries().get(a.target()).classes.get(lib.entries().get(a.target()).mainClass()), true));
                    (mine ? diagnostics : affected).add(new Diagnostic(path(e.id), a.line(), 0, note + more));
                }
            }
        }

        /** 加载时才会报的错，照加载用的规则查（不初始化类、不建对象）。 */
        private void inspect(Set<String> loaded, ScriptLibrary base) {
            var loader = new ScriptClassLoader(classes, PARENT);
            Map<String, List<ScriptLibrary.Entry>> bySimpleName = new HashMap<>();
            lib.entries().values().forEach(e -> bySimpleName.computeIfAbsent(e.simpleName(), k -> new ArrayList<>()).add(e));
            for (String id : loaded) {
                ScriptLibrary.Entry e = lib.entries().get(id);
                boolean mine = ids.contains(id), test = id.contains(":tests/");
                if (e.classes.isEmpty() || mine && diagnostics.stream().anyMatch(d -> d.path().equals(path(id)) && d.column() > 0)) continue;
                if (mine && server) warn(e, test);
                Collection<Diagnostic> out = mine ? diagnostics : affected;
                try {
                    if (server) {
                        Class<?> main = main(e, loader);
                        if (main == null || test && ScriptType.kindOf(main) == null) continue;
                        for (ScriptType.Fault f : ScriptType.inspect(main)) out.add(fault(e, main, f));
                        if (mine && ScriptType.kindOf(main) != null) for (var other : bySimpleName.get(e.simpleName())) {
                            if (other == e || other.mainClass().equals(e.mainClass())) continue;
                            Class<?> c = main(other, loader);
                            if (c != null && ScriptType.kindOf(c) != null) out.add(new Diagnostic(path(id), line(e, main), 0,
                                    "duplicate script name " + e.simpleName() + ": " + path(other.id) + " has the same name"));
                        }
                    } else {
                        for (String name : new TreeSet<>(e.classes.keySet())) client(e, Class.forName(name, false, loader), out);
                    }
                } catch (ClassNotFoundException | LinkageError | RuntimeException ex) {
                    // 它用到的脚本自己没编过，类就装不起来：那边已经报了；说不出原因的才报
                    out.add(new Diagnostic(path(id), 0, 0, "could not be loaded: " + ex));
                }
            }
        }

        @Nullable
        private static Class<?> main(ScriptLibrary.Entry e, ClassLoader loader) throws ClassNotFoundException {
            return e.classes.containsKey(e.mainClass()) ? Class.forName(e.mainClass(), false, loader) : null;
        }

        private void client(ScriptLibrary.Entry e, Class<?> c, Collection<Diagnostic> out) {
            if (!ClientScript.class.isAssignableFrom(c) || Modifier.isAbstract(c.getModifiers()) || c.isAnonymousClass() || c.isLocalClass()) return;
            if (c.isMemberClass() && !Modifier.isStatic(c.getModifiers())) {
                out.add(new Diagnostic(path(e.id), line(e, c), 0, "client script " + c.getSimpleName() + " must be a static class, it is never loaded like this"));
                return;
            }
            for (ScriptType.Fault f : ScriptType.inspectClient(c)) out.add(fault(e, c, f));
        }

        private Diagnostic fault(ScriptLibrary.Entry e, Class<?> main, ScriptType.Fault f) {
            int line = line(e, f.where());
            String text = f.message();
            if (f.part() != null) {
                text = "component " + f.part().name() + ": " + text;
                if (line == 0) line = line(e, f.part().path()[0]);
            }
            // 写在别的文件的基类、组件里的，指到这个脚本的类上
            if (line == 0) line = line(e, main);
            if (text.contains("no such hookable callback")) text += hint(StringUtils.substringBetween(text, "\""), Hooks.names());
            return new Diagnostic(path(e.id), line, 0, text);
        }

        private static int line(ScriptLibrary.Entry e, AnnotatedElement where) {
            Class<?> c = where instanceof Class<?> k ? k : ((java.lang.reflect.Member) where).getDeclaringClass();
            return e.classes.containsKey(c.getName()) ? ScriptRewriter.lineOf(e.text, where) : 0;
        }

        private static final Pattern TREE = Pattern.compile("@(?:Before|After|Around|Replace)\\s*\\(\\s*(?:value\\s*=\\s*)?\"tree:([^\"]*)\"");

        /** 说不准的：没见过的行为树节点 ID，服务端脚本里用了客户端的类。 */
        private void warnLifecycle(ScriptLibrary.Entry e) {
            for (byte[] bytes : e.classes.values()) new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
                final Set<String> levels = new HashSet<>();

                @Override public FieldVisitor visitField(int flags,String name,String desc,String signature,Object value) {
                    if ((flags & Opcodes.ACC_STATIC)!=0 && signature!=null
                            && signature.contains("Map<Lnet/minecraft/server/level/ServerLevel;")) levels.add(name);
                    return null;
                }

                @Override public MethodVisitor visitMethod(int flags,String method,String desc,String signature,String[] exceptions) {
                    boolean init = method.equals("<init>");
                    if (!init && !method.equals("<clinit>")) return null;
                    return new MethodVisitor(Opcodes.ASM9) {
                        int line=1;
                        boolean perLevel;
                        @Override public void visitLineNumber(int current,org.objectweb.asm.Label start) { line=current; }
                        @Override public void visitMethodInsn(int opcode,String owner,String name,String descriptor,boolean itf) {
                            if (owner.equals("com/gaodynasty/gdynworld/api/script/PerLevel") && name.equals("map")) perLevel=true;
                            if (init && (name.equals("listen") || name.equals("addListener")
                                    || owner.endsWith("/WorldWatch") && name.equals("onChange")
                                    || owner.endsWith("/VanillaEvents") && name.equals("on"))) {
                                warnings.add(new Diagnostic(path(e.id),line,0,
                                        "Listener registered during construction. Register it in onAttach and own its subscription."));
                            }
                        }
                        @Override public void visitFieldInsn(int opcode,String owner,String name,String desc) {
                            if (opcode!=Opcodes.PUTSTATIC) return;
                            if (!perLevel && levels.contains(name)) warnings.add(new Diagnostic(path(e.id),line,0,
                                    "Static level map " + name + " requires unload cleanup. Consider PerLevel.map()."));
                            perLevel=false;
                        }
                    };
                }
            }, ClassReader.SKIP_FRAMES);
        }

        private void warn(ScriptLibrary.Entry e, boolean test) {
            if (!test) warnLifecycle(e);
            Set<String> trees = null;
            for (Matcher m = TREE.matcher(e.text); m.find(); ) {
                String id = m.group(1);
                if (trees == null) {
                    trees = new TreeSet<>(Patches.TREES);
                    trees.addAll(HookPoints.all().keySet());
                }
                if (trees.contains(id) || lib.entries().values().stream().anyMatch(o -> o != e && o.text.contains("\"" + id + "\""))) continue;
                warnings.add(new Diagnostic(path(e.id), 1 + StringUtils.countMatches(e.text.substring(0, m.start()), '\n'), 0,
                        "no behaviour tree node or hook point called " + id + " has been seen yet (it may only exist once an NPC runs that tree)" + hint(id, trees)));
            }
            if (test) return;   // 测试里用到客户端的部分只在带画面时跑
            for (String ref : new TreeSet<>(ScriptLibrary.refs(e.classes))) {
                if (!ref.startsWith("net.minecraft.client.")) continue;
                int line = e.source.lineOf(StringUtils.substringAfterLast(ref.replace('$', '.'), "."));
                if (line == 0) continue;
                warnings.add(new Diagnostic(path(e.id), line, 0, ref.replace('$', '.') + " does not exist on a dedicated server; move this to client_scripts"));
                break;
            }
        }

        private String path(String id) {
            for (Asked a : asked) if (a.id.equals(id)) return a.path;
            int cut = id.indexOf(':');
            String origin = id.substring(0, cut), rel = id.substring(cut + 1) + ".java";
            if (!ScriptLibrary.external(origin)) return origin + "/lordera_scripts/" + rel;
            return origin + "/" + (!server ? Packs.CLIENT_SCRIPTS + "/" : rel.startsWith("tests/") ? "" : Packs.SERVER_SCRIPTS + "/") + rel;
        }

        // ---- 你是不是想写 ----

        private String suggest(ScriptCompiler.Problem p) {
            if (p.raw() == null) return "";
            String[] args = p.raw().getArguments();
            try {
                return switch (p.raw().getID()) {
                    case IProblem.UndefinedMethod -> hint(args[1], members(classBytes(args[0]), true));
                    case IProblem.UndefinedField -> hint(args[args.length - 1], args.length > 1 ? members(classBytes(args[0]), false) : Set.of());
                    case IProblem.UndefinedType, IProblem.UnresolvedVariable, IProblem.UndefinedName -> type(args[0]);
                    case IProblem.ImportNotFound -> type(args[0].substring(args[0].lastIndexOf('.') + 1));
                    default -> "";
                };
            } catch (RuntimeException e) {
                return "";   // 只是提示，猜不出来就算了
            }
        }

        private static final Pattern IMPORT = Pattern.compile("(?m)^\\s*import\\s+([\\w.]+\\.([A-Z]\\w*))\\s*;");

        /** 类名没找到：别的脚本里的类，或者别的脚本 import 过的同名类。 */
        private String type(String name) {
            Map<String, Set<String>> known = new TreeMap<>();
            for (ScriptLibrary.Entry e : lib.entries().values()) {
                if (e.simpleName().equals(name) && e.classes.isEmpty()) return " (" + path(e.id) + " has that class but does not compile"
                        + (e.errors.isEmpty() ? "" : ": " + e.errors.get(0)) + ")";
                known.computeIfAbsent(e.simpleName(), k -> new TreeSet<>()).add(e.mainClass());
                for (Matcher m = IMPORT.matcher(e.text); m.find(); ) known.computeIfAbsent(m.group(2), k -> new TreeSet<>()).add(m.group(1));
            }
            Set<String> same = new TreeSet<>(known.getOrDefault(name, Set.of()));
            same.removeIf(full -> ScriptCompiler.readClass(full.replace('.', '/') + ".class", classes, PARENT) == null);
            return same.isEmpty() ? hint(name, known.keySet()) : " (missing import " + String.join(" or ", same) + "?)";
        }

        /** 报错里的类型名（内部类写成点、可能带泛型）→ 字节码。 */
        private byte @Nullable [] classBytes(String readable) {
            String name = readable.replaceAll("<.*", "").replace('.', '/');
            while (true) {
                byte[] b = ScriptCompiler.readClass(name + ".class", classes, PARENT);
                int cut = name.lastIndexOf('/');
                if (b != null || cut < 0) return b;
                name = name.substring(0, cut) + "$" + name.substring(cut + 1);
            }
        }

        /** 这个类和它上级的方法名（或字段名）。 */
        private Set<String> members(byte @Nullable [] bytes, boolean methods) {
            Set<String> out = new TreeSet<>(), seen = new HashSet<>();
            var work = new java.util.ArrayDeque<byte[]>();
            if (bytes != null) work.add(bytes);
            while (!work.isEmpty()) {
                List<String> up = new ArrayList<>();
                new ClassReader(work.poll()).accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
                        if (superName != null) up.add(superName);
                        up.addAll(Arrays.asList(interfaces));
                    }

                    @Override
                    public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                        if (methods && (access & Opcodes.ACC_SYNTHETIC) == 0 && !name.startsWith("<")) out.add(name);
                        return null;
                    }

                    @Override
                    public FieldVisitor visitField(int access, String name, String desc, String signature, Object value) {
                        if (!methods && (access & Opcodes.ACC_SYNTHETIC) == 0) out.add(name);
                        return null;
                    }
                }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
                for (String s : up) {
                    byte[] b = seen.add(s) ? ScriptCompiler.readClass(s + ".class", classes, PARENT) : null;
                    if (b != null) work.add(b);
                }
            }
            return out;
        }
    }

    /** 最像的几个名字，写成 {@code " (did you mean a, b?)"}；没有像的返回空串。 */
    private static String hint(@Nullable String name, Collection<String> known) {
        if (name == null || name.isEmpty()) return "";
        String low = name.toLowerCase(java.util.Locale.ROOT);
        int limit = Math.max(1, name.length() / 3);
        Map<String, Integer> near = new HashMap<>();
        for (String k : known) {
            String other = k.toLowerCase(java.util.Locale.ROOT);
            int d = StringUtils.getLevenshteinDistance(low, other, limit);
            if (d < 0 && low.length() > 3 && (other.startsWith(low) || other.endsWith(low))) d = limit + 1;
            if (d >= 0 && !k.equals(name)) near.put(k, d);
        }
        List<String> best = near.keySet().stream().sorted(java.util.Comparator.<String>comparingInt(near::get).thenComparing(k -> k)).limit(3).toList();
        return best.isEmpty() ? "" : " (did you mean " + String.join(", ", best) + "?)";
    }

    /** 新版会不会让用到它的脚本编不过：少了或改了对外的东西，或者多了要实现的抽象方法。 */
    private static boolean breaks(Map<String, byte[]> old, Map<String, byte[]> now) {
        Set<String> before = surface(old), after = surface(now);
        return !after.containsAll(before) || after.stream().anyMatch(s -> s.startsWith("abstract ") && !before.contains(s));
    }

    /** 对外看得见的东西：类头、不是私有的字段和方法。 */
    private static Set<String> surface(Map<String, byte[]> classes) {
        Set<String> out = new HashSet<>();
        classes.forEach((cls, bytes) -> {
            if (cls.matches(".*\\$\\d+.*")) return;   // 匿名类、局部类
            new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
                private void add(int access, String what, String... parts) {
                    if ((access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC)) != 0) return;
                    int seen = access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_ABSTRACT);
                    out.add((what.equals("method") && (access & Opcodes.ACC_ABSTRACT) != 0 ? "abstract " : what + " ") + cls + " " + seen + " " + Arrays.toString(parts));
                }

                @Override
                public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
                    add(access, "class", signature, superName, Arrays.toString(interfaces));
                }

                @Override
                public FieldVisitor visitField(int access, String name, String desc, String signature, Object value) {
                    add(access, "field", name, desc, signature, String.valueOf(value));
                    return null;
                }

                @Override
                public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                    if (!name.startsWith("<clinit")) add(access, "method", name, desc, signature, Arrays.toString(exceptions));
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
        });
        return out;
    }
}
