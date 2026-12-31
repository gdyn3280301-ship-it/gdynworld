package com.gaodynasty.gdynworld.internal.script;

import org.eclipse.jdt.internal.compiler.ASTVisitor;
import org.eclipse.jdt.internal.compiler.CompilationResult;
import org.eclipse.jdt.internal.compiler.DefaultErrorHandlingPolicies;
import org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.Argument;
import org.eclipse.jdt.internal.compiler.ast.CompilationUnitDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.IntLiteral;
import org.eclipse.jdt.internal.compiler.ast.MemberValuePair;
import org.eclipse.jdt.internal.compiler.ast.MessageSend;
import org.eclipse.jdt.internal.compiler.ast.MethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.StringLiteral;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.ast.UnaryExpression;
import org.eclipse.jdt.internal.compiler.batch.CompilationUnit;
import org.eclipse.jdt.internal.compiler.classfmt.ClassFileConstants;
import org.eclipse.jdt.internal.compiler.impl.CompilerOptions;
import org.eclipse.jdt.internal.compiler.lookup.BlockScope;
import org.eclipse.jdt.internal.compiler.lookup.ClassScope;
import org.eclipse.jdt.internal.compiler.lookup.CompilationUnitScope;
import org.eclipse.jdt.internal.compiler.parser.Parser;
import org.eclipse.jdt.internal.compiler.problem.DefaultProblemFactory;
import org.eclipse.jdt.internal.compiler.problem.ProblemReporter;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.ToIntFunction;

/**
 * 脚本之间的编译期改写（{@code @Before / @After / @Around / @Replace / @Remove("脚本ID#方法", at = ...)}）。
 * <p>
 * 编译前用 ECJ 解析所有脚本源码：收集改写方要改的位置（锚点），在目标脚本的源码里把这些位置换成对 {@link Patches} 的调用，
 * 再交给编译器。改写后的目标仍然是普通的 Java 方法：
 * <ul>
 *   <li>调用点 {@code Tasks.follow(p)} → {@code Patches.site(this, 编号, new Object[]{p}, __a -> Tasks.follow((Path) __a[0]))}：
 *       参数按原顺序只求值一次；没有改写方绑定时只多一次查表。</li>
 *   <li>步骤 {@code Step.mark("id", x)} → 同样包成一个点，值就是参数。</li>
 *   <li>整个方法 → 方法体搬到 {@code 方法名$lordera}，原方法调 {@code Patches.site}。</li>
 *   <li>{@code @Remove} 的语句 → {@code if (!Patches.removed(this, 编号)) { 原语句 }}。</li>
 * </ul>
 * 找不到锚点、有歧义、或者接收者太复杂（只支持类型名、变量名、this）时报给改写方脚本，这个改写不生效，目标照常编译。
 */
final class ScriptRewriter {
    /** 一个改写方声明的锚点，{@code line} 是注解在它源码里的行。 */
    record Anchor(String patchScript, String target, String method, @Nullable List<String> methodParams,
                  String call, String step, int ordinal, boolean remove, int line) {
        String key() {
            return keyOf(target + "#" + method, call, step, ordinal, remove);
        }
    }

    /** 运行时和改写时共用的点的键。 */
    static String keyOf(String targetAndMethod, String call, String step, int ordinal, boolean remove) {
        String base = targetAndMethod.contains("(") ? targetAndMethod.substring(0, targetAndMethod.indexOf('(')) : targetAndMethod;
        if (!step.isEmpty()) {
            return base + "@step:" + step;
        }
        if (!call.isEmpty()) {
            return base + (remove ? "@remove:" : "@call:") + call + ":" + ordinal;
        }
        return base + "@method";
    }

    /** 结果：改写后的源码（只有被改的目标），每个目标的锚点集合（判断要不要重编用），给改写方的诊断。 */
    record Result(Map<String, String> rewritten, Map<String, Set<String>> anchorsByTarget, Map<String, List<String>> problems) {}

    private ScriptRewriter() {}

    /** 一个目标上次改写的结果：源码和要改的位置都没变就直接用。{@code out} 为 null 表示和原文一样。 */
    record Rewrite(String text, List<Anchor> anchors, @Nullable String out, Map<String, List<String>> problems) {}

    /** @param slots 改写点的键 → 编号（{@link Patches#slot}；只检查时给假的，不占号） */
    static Result run(Map<String, ScriptSource> sources, Map<String, Rewrite> cache, ToIntFunction<String> slots) {
        Map<String, List<Anchor>> byTarget = new LinkedHashMap<>();
        Map<String, List<String>> problems = new HashMap<>();
        for (ScriptSource s : sources.values()) {
            for (Anchor a : s.anchors) {
                byTarget.computeIfAbsent(a.target, k -> new ArrayList<>()).add(a);
            }
        }
        cache.keySet().retainAll(byTarget.keySet());
        Map<String, String> rewritten = new HashMap<>();
        Map<String, Set<String>> keys = new HashMap<>();
        for (var e : byTarget.entrySet()) {
            String target = e.getKey();
            ScriptSource source = sources.get(target);
            if (source == null) {
                for (Anchor a : e.getValue()) {
                    problem(problems, a, "no script " + target);
                }
                continue;
            }
            Rewrite rw = cache.get(target);
            if (rw == null || !rw.text.equals(source.text) || !rw.anchors.equals(e.getValue())) {
                Map<String, List<String>> bad = new HashMap<>();
                String out = rewrite(source.text, parse(target, source.text), e.getValue(), bad, slots);
                rw = new Rewrite(source.text, List.copyOf(e.getValue()), out.equals(source.text) ? null : out, bad);
                cache.put(target, rw);
            }
            if (rw.out != null) rewritten.put(target, rw.out);
            Set<String> ks = new TreeSet<>();   // 没找到位置的不算，不为它重编目标
            for (Anchor a : e.getValue()) {
                if (rw.problems.getOrDefault(a.patchScript, List.of()).stream().noneMatch(m -> m.startsWith("patch " + a.key() + ": "))) ks.add(a.key());
            }
            keys.put(target, ks);
            rw.problems.forEach((id, list) -> problems.computeIfAbsent(id, k -> new ArrayList<>()).addAll(list));
        }
        return new Result(rewritten, keys, problems);
    }

    private static void problem(Map<String, List<String>> problems, Anchor a, String msg) {
        problems.computeIfAbsent(a.patchScript, k -> new ArrayList<>()).add("patch " + a.key() + ": " + msg);
    }

    // ---- 解析 ----

    private static CompilationUnitDeclaration parse(String id, String text) {
        CompilerOptions options = new CompilerOptions(Map.of(CompilerOptions.OPTION_Source, "21", CompilerOptions.OPTION_Compliance, "21"));
        ProblemReporter reporter = new ProblemReporter(DefaultErrorHandlingPolicies.proceedWithAllProblems(), options,
                new DefaultProblemFactory(Locale.ENGLISH));
        Parser parser = new Parser(reporter, false);
        CompilationUnit unit = new CompilationUnit(text.toCharArray(), id + ".java", "UTF-8");
        return parser.parse(unit, new CompilationResult(unit, 0, 1, options.maxProblemsPerUnit));
    }

    /** 这份源码作为改写方声明的所有位置。 */
    static List<Anchor> anchors(String patchScript, String text) {
        List<Anchor> out = new ArrayList<>();
        CompilationUnitDeclaration cud = parse(patchScript, text);
        cud.traverse(new ASTVisitor() {
            @Override
            public boolean visit(MethodDeclaration md, ClassScope scope) {
                if (md.annotations == null) {
                    return true;
                }
                for (Annotation an : md.annotations) {
                    String name = new String(an.type.getLastToken());
                    boolean remove = name.equals("Remove");
                    if (!remove && !Set.of("Before", "After", "Around", "Replace").contains(name)) {
                        continue;
                    }
                    String value = "", call = "", step = "";
                    int ordinal = -1;
                    for (MemberValuePair p : an.memberValuePairs()) {
                        String key = new String(p.name);
                        if (key.equals("value") && p.value instanceof StringLiteral s) {
                            value = new String(s.source());
                        } else if (key.equals("at") && p.value instanceof Annotation at) {
                            for (MemberValuePair q : at.memberValuePairs()) {
                                String k = new String(q.name);
                                if (k.equals("call") && q.value instanceof StringLiteral s) {
                                    call = new String(s.source());
                                } else if (k.equals("step") && q.value instanceof StringLiteral s) {
                                    step = new String(s.source());
                                } else if (k.equals("ordinal")) {
                                    ordinal = intOf(q.value);
                                }
                            }
                        }
                    }
                    int hash = value.indexOf('#');
                    if (hash < 0) {
                        continue; // 原版回调的钩子，不是改写
                    }
                    String target = value.substring(0, hash);
                    String method = value.substring(hash + 1);
                    List<String> params = null;
                    if (method.contains("(")) {
                        String inside = method.substring(method.indexOf('(') + 1, method.lastIndexOf(')') < 0 ? method.length() : method.lastIndexOf(')')).trim();
                        params = inside.isEmpty() ? List.of() : List.of(inside.replace(" ", "").split(","));
                        method = method.substring(0, method.indexOf('('));
                    }
                    out.add(new Anchor(patchScript, target, method, params, call, step, ordinal, remove,
                            1 + newlines(text, 0, an.sourceStart)));
                }
                return true;
            }
        }, (CompilationUnitScope) null);
        return List.copyOf(out);
    }

    private static int newlines(String text, int from, int to) {
        int n = 0;
        for (int i = from; i < to; i++) if (text.charAt(i) == '\n') n++;
        return n;
    }

    /** 反射拿到的类、方法、字段写在源码的哪一行（钩子方法给注解那行）。不在这份源码里、找不到返回 0。 */
    static int lineOf(String text, java.lang.reflect.AnnotatedElement where) {
        Class<?> cls = where instanceof Class<?> c ? c : ((java.lang.reflect.Member) where).getDeclaringClass();
        TypeDeclaration[] types = parse("line", text).types;
        TypeDeclaration at = null;
        for (String name : cls.getName().substring(cls.getName().lastIndexOf('.') + 1).split("\\$")) {
            at = null;
            if (types != null) for (TypeDeclaration t : types) if (name.contentEquals(new String(t.name))) at = t;
            if (at == null) return 0;
            types = at.memberTypes;
        }
        int pos = at.sourceStart;
        if (where instanceof java.lang.reflect.Field f && at.fields != null) {
            for (var d : at.fields) if (d.name != null && f.getName().contentEquals(new String(d.name))) pos = d.sourceStart;
        } else if (where instanceof java.lang.reflect.Method m && at.methods != null) {
            List<String> params = java.util.Arrays.stream(m.getParameterTypes()).map(Class::getSimpleName).toList();
            MethodDeclaration best = null;
            for (var d : at.methods) {
                if (!(d instanceof MethodDeclaration md) || !m.getName().contentEquals(new String(md.selector))) continue;
                if (best == null || paramsMatch(md, params)) best = md;
            }
            if (best != null) pos = Hooks.annotated(m) && best.annotations != null ? best.annotations[0].sourceStart : best.sourceStart;
        }
        return 1 + newlines(text, 0, pos);
    }

    private static int intOf(Expression e) {
        if (e instanceof IntLiteral i) {
            return Integer.parseInt(new String(i.source()));
        }
        if (e instanceof UnaryExpression u && u.expression instanceof IntLiteral i) {
            return -Integer.parseInt(new String(i.source()));
        }
        return -1;
    }

    // ---- 改写 ----

    private record Edit(int start, int end, String with) {}

    private static String rewrite(String text, CompilationUnitDeclaration cud, List<Anchor> anchors, Map<String, List<String>> problems,
                                  ToIntFunction<String> slots) {
        // 按方法分组：同一个方法里的点一起改，整个方法的包装最后做
        Map<AbstractMethodDeclaration, List<Anchor>> perMethod = new LinkedHashMap<>();
        for (Anchor a : anchors) {
            List<MethodDeclaration> found = findMethods(cud, a);
            if (found.size() != 1) {
                String name = a.method + (a.methodParams != null ? a.methodParams : "");
                problem(problems, a, found.isEmpty() ? "no method " + name + " in " + a.target
                        : found.size() + " methods called " + name + " in " + a.target + ", give the parameter types: " + a.method + "(Type, ...)");
                continue;
            }
            perMethod.computeIfAbsent(found.get(0), k -> new ArrayList<>()).add(a);
        }
        List<Edit> edits = new ArrayList<>();
        for (var e : perMethod.entrySet()) {
            MethodDeclaration md = (MethodDeclaration) e.getKey();
            boolean isStatic = (md.modifiers & ClassFileConstants.AccStatic) != 0;
            String self = isStatic ? "null" : "this";
            Set<String> done = new LinkedHashSet<>();
            List<Edit> inner = new ArrayList<>();
            boolean wrapMethod = false;
            String methodKey = null;
            for (Anchor a : e.getValue()) {
                if (!done.add(a.key())) {
                    continue; // 同一个点有多个改写方：只改一次，运行时按优先级串起来
                }
                if (a.call.isEmpty() && a.step.isEmpty()) {
                    wrapMethod = true;
                    methodKey = a.key();
                    continue;
                }
                if (CO_CALL.matcher(a.call).matches()) {
                    problem(problems, a, "suspension calls (Co.await / sleep / waitUntil / nextTick) cannot be anchors; anchor a named step instead");
                    continue;
                }
                if (a.step.isEmpty() && !a.call.matches("[^()]+\\(.*\\)")) {
                    problem(problems, a, "at.call must look like Type.method(ParamType, ...)");
                    continue;
                }
                List<MessageSend> hits = findCalls(md, a, text);
                if (hits.isEmpty()) {
                    problem(problems, a, "anchor not found");
                    continue;
                }
                MessageSend ms;
                if (a.ordinal >= 0) {
                    if (a.ordinal >= hits.size()) {
                        problem(problems, a, "only " + hits.size() + " match(es) for ordinal " + a.ordinal);
                        continue;
                    }
                    ms = hits.get(a.ordinal);
                } else if (hits.size() > 1) {
                    problem(problems, a, hits.size() + " matches, give at.ordinal");
                    continue;
                } else {
                    ms = hits.get(0);
                }
                Edit site = siteEdit(text, ms, a, self, slots);
                if (site == null) {
                    problem(problems, a, a.remove ? "the call is not a standalone statement (use @Replace)"
                            : "receiver must be a type name, a variable or this");
                    continue;
                }
                // 调用原来占几行，改完还占几行：后面代码的行号不变
                long lines = newlines(text, site.start, site.end) - newlines(site.with, 0, site.with.length());
                Edit ed = new Edit(site.start, site.end, site.with + "\n".repeat((int) Math.max(0, lines)));
                boolean overlaps = inner.stream().anyMatch(o -> ed.start < o.end && o.start < ed.end);
                if (overlaps) {
                    problem(problems, a, "nested anchors are not supported yet; anchor the outer call instead");
                    continue;
                }
                inner.add(ed);
            }
            if (wrapMethod) {
                // 协程方法整个被改写：@Coroutine 跟着方法体搬到 $lordera 上，原方法只转发
                String co = null;
                if (md.annotations != null) {
                    for (var an : md.annotations) {
                        String t = text.substring(an.type.sourceStart, an.type.sourceEnd + 1);
                        if (t.equals("Coroutine") || t.endsWith(".Coroutine")) {
                            co = text.substring(an.sourceStart, an.declarationSourceEnd + 1);
                            edits.add(new Edit(an.sourceStart, an.declarationSourceEnd + 1, ""));
                        }
                    }
                }
                edits.add(methodEdit(text, md, inner, slots.applyAsInt(methodKey), self, isStatic, co));
            } else {
                edits.addAll(inner);
            }
        }
        edits.sort((x, y) -> Integer.compare(y.start, x.start));
        StringBuilder sb = new StringBuilder(text);
        for (Edit ed : edits) {
            sb.replace(ed.start, ed.end, ed.with);
        }
        return sb.toString();
    }

    private static List<MethodDeclaration> findMethods(CompilationUnitDeclaration cud, Anchor a) {
        List<MethodDeclaration> found = new ArrayList<>();
        if (cud.types == null) {
            return found;
        }
        for (TypeDeclaration t : cud.types) {
            if (t.methods == null) {
                continue;
            }
            for (AbstractMethodDeclaration m : t.methods) {
                if (m instanceof MethodDeclaration md && new String(md.selector).equals(a.method) && paramsMatch(md, a.methodParams)) {
                    found.add(md);
                }
            }
        }
        return found;
    }

    private static boolean paramsMatch(MethodDeclaration md, @Nullable List<String> params) {
        if (params == null) {
            return true;
        }
        Argument[] args = md.arguments == null ? new Argument[0] : md.arguments;
        if (args.length != params.size()) {
            return false;
        }
        for (int i = 0; i < args.length; i++) {
            if (!new String(args[i].type.getLastToken()).equals(simple(params.get(i)))) {
                return false;
            }
        }
        return true;
    }

    private static String simple(String type) {
        String t = type.contains("<") ? type.substring(0, type.indexOf('<')) : type;
        return t.substring(t.lastIndexOf('.') + 1);
    }

    /** 方法体里匹配锚点的调用（按出现顺序）。 */
    private static List<MessageSend> findCalls(MethodDeclaration md, Anchor a, String text) {
        List<MessageSend> out = new ArrayList<>();
        String[] spec = parseCall(a.step.isEmpty() ? a.call : "Step.mark(String,Object)");
        md.traverse(new ASTVisitor() {
            @Override
            public boolean visit(MessageSend ms, BlockScope scope) {
                if (!new String(ms.selector).equals(spec[1])) {
                    return true;
                }
                int argc = ms.arguments == null ? 0 : ms.arguments.length;
                if (argc != spec.length - 2) {
                    return true;
                }
                if (!spec[0].isEmpty()) {
                    if (ms.receiver == null || ms.receiver.isImplicitThis()) {
                        return true;
                    }
                    String recv = text.substring(ms.receiver.sourceStart, ms.receiver.sourceEnd + 1).trim();
                    if (!recv.equals(spec[0]) && !recv.endsWith("." + spec[0])) {
                        return true;
                    }
                }
                if (!a.step.isEmpty()) {
                    if (!(ms.arguments[0] instanceof StringLiteral s) || !new String(s.source()).equals(a.step)) {
                        return true;
                    }
                }
                out.add(ms);
                return true;
            }
        }, (ClassScope) null);
        out.sort((x, y) -> Integer.compare(start(x), start(y)));
        return out;
    }

    /** "Tasks.follow(Path)" → [接收者, 方法名, 参数类型...]（接收者可以为空）。 */
    private static String[] parseCall(String call) {
        String head = call.substring(0, call.indexOf('('));
        String inside = call.substring(call.indexOf('(') + 1, call.lastIndexOf(')')).replace(" ", "");
        String recv = head.contains(".") ? head.substring(0, head.lastIndexOf('.')) : "";
        String name = head.substring(head.lastIndexOf('.') + 1);
        List<String> out = new ArrayList<>();
        out.add(recv);
        out.add(name);
        if (!inside.isEmpty()) {
            out.addAll(splitTopLevel(inside));
        }
        return out.toArray(new String[0]);
    }

    private static List<String> splitTopLevel(String s) {
        List<String> out = new ArrayList<>();
        int depth = 0, from = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '<') depth++;
            else if (c == '>') depth--;
            else if (c == ',' && depth == 0) {
                out.add(s.substring(from, i));
                from = i + 1;
            }
        }
        out.add(s.substring(from));
        return out;
    }

    private static int start(MessageSend ms) {
        return ms.receiver != null && !ms.receiver.isImplicitThis() ? Math.min(ms.receiver.sourceStart, ms.sourceStart) : ms.sourceStart;
    }

    private static final String PATCHES = "com.gaodynasty.gdynworld.internal.script.Patches";

    @Nullable
    private static Edit siteEdit(String text, MessageSend ms, Anchor a, String self, ToIntFunction<String> slots) {
        int start = start(ms), end = ms.sourceEnd + 1;
        String recv = "";
        if (ms.receiver != null && !ms.receiver.isImplicitThis()) {
            recv = text.substring(ms.receiver.sourceStart, ms.receiver.sourceEnd + 1).trim();
            if (!recv.matches("[A-Za-z_][\\w.]*")) {
                return null; // 接收者是表达式：放进 lambda 会改变求值顺序，不支持
            }
            recv += ".";
        }
        String[] spec = parseCall(a.step.isEmpty() ? a.call : "Step.mark(String,Object)");
        Expression[] args = ms.arguments == null ? new Expression[0] : ms.arguments;
        StringBuilder arr = new StringBuilder("new Object[]{");
        StringBuilder call = new StringBuilder();
        for (int i = 0; i < args.length; i++) {
            if (i > 0) {
                arr.append(", ");
                call.append(", ");
            }
            arr.append(text, args[i].sourceStart, args[i].sourceEnd + 1);
            call.append("(").append(spec[i + 2]).append(") __a[").append(i).append("]");
        }
        arr.append("}");
        String key = String.valueOf(slots.applyAsInt(a.key()));   // 编号直接写进代码
        boolean statement = isStatement(text, start, end);
        if (a.remove) {
            if (!statement) {
                return null;
            }
            int semi = text.indexOf(';', end);
            return new Edit(start, semi + 1, "if (!" + PATCHES + ".removed(" + self + ", " + key + ")) { "
                    + text.substring(start, semi + 1) + " }");
        }
        String inner = !a.step.isEmpty() ? "__a[1]" : recv + new String(ms.selector) + "(" + call + ")";
        if (statement) {
            // 单独成句的 Step.mark(...)：值没人用，参数已经在数组里求过一次，原逻辑什么都不用做（__a[1]; 不是合法语句）
            String body = !a.step.isEmpty() ? "" : inner + ";";
            int semi = text.indexOf(';',end);
            return new Edit(start, semi + 1, "if (" + PATCHES + ".has(" + self + ", " + key + ")) { "
                    + PATCHES + ".siteVoid(" + self + ", " + key + ", " + arr + ", __a -> { " + body
                    + " }); } else { " + text.substring(start, semi + 1) + " }");
        }
        return new Edit(start, end, PATCHES + ".site(" + self + ", " + key + ", " + arr + ", __a -> " + inner + ")");
    }

    /** 调用单独作为一条语句（前面是 ; { }，后面紧跟 ;）。 */
    private static boolean isStatement(String text, int start, int end) {
        int i = start - 1;
        while (i >= 0 && Character.isWhitespace(text.charAt(i))) {
            i--;
        }
        int j = end;
        while (j < text.length() && Character.isWhitespace(text.charAt(j))) {
            j++;
        }
        return (i < 0 || ";{}".indexOf(text.charAt(i)) >= 0) && j < text.length() && text.charAt(j) == ';';
    }

    /** 整个方法：原来的方法体（已经改过里面的点）搬到 名字$lordera，原方法走 Patches。 */
    private static final java.util.regex.Pattern CO_CALL =
            java.util.regex.Pattern.compile("(?:(?:[\\w.]*\\.)?Co\\.)?(?:await|sleep|waitUntil|nextTick)");

    private static String qualify(String annotation) {
        return annotation.startsWith("@Coroutine")
                ? "@com.gaodynasty.gdynworld.api.script.Coroutine" + annotation.substring("@Coroutine".length()) : annotation;
    }

    private static Edit methodEdit(String text, MethodDeclaration md, List<Edit> inner, int slot, String self, boolean isStatic,
                                   @Nullable String co) {
        int bodyStart = md.bodyStart;                    // '{' 之后
        int bodyEnd = text.lastIndexOf('}', md.declarationSourceEnd);   // 最后的 '}'
        StringBuilder body = new StringBuilder(text.substring(bodyStart, bodyEnd));
        inner.sort((x, y) -> Integer.compare(y.start, x.start));
        for (Edit ed : inner) {
            body.replace(ed.start - bodyStart, ed.end - bodyStart, ed.with);
        }
        String name = new String(md.selector);
        String ret = text.substring(md.returnType.sourceStart, md.returnType.sourceEnd + 1);
        boolean isVoid = ret.equals("void");
        Argument[] args = md.arguments == null ? new Argument[0] : md.arguments;
        StringBuilder params = new StringBuilder(), arr = new StringBuilder("new Object[]{"), call = new StringBuilder();
        java.util.StringJoiner names = new java.util.StringJoiner(", ");
        for (int i = 0; i < args.length; i++) {
            String type = text.substring(args[i].type.sourceStart, args[i].type.sourceEnd + 1);
            String pname = new String(args[i].name);
            if (i > 0) {
                params.append(", ");
                arr.append(", ");
                call.append(", ");
            }
            params.append(type).append(' ').append(pname);
            arr.append(pname);
            names.add(pname);
            call.append("(").append(type).append(") __a[").append(i).append("]");
        }
        arr.append("}");
        String direct = name + "$lordera(" + names + ");";
        String forward = isVoid
                ? PATCHES + ".siteVoid(" + self + ", " + slot + ", " + arr + ", __a -> { " + name + "$lordera(" + call + "); });"
                : "return " + PATCHES + ".site(" + self + ", " + slot + ", " + arr + ", __a -> " + name + "$lordera(" + call + "));";
        // 不加换行：后面的代码还在原来的行上，报错和堆栈的行号才对得上
        forward = "if (!" + PATCHES + ".has(" + self + ", " + slot + ")) { "
                + (isVoid ? direct + " return;" : "return " + direct) + " } " + forward;
        String extra = " " + (co != null ? qualify(co) + " " : "") + "private " + (isStatic ? "static " : "") + ret + " " + name + "$lordera(" + params + ") {" + body + "}";
        // 换掉原方法体，并在原方法后面加上搬出来的方法
        return new Edit(bodyStart, md.declarationSourceEnd + 1, " " + forward + " }" + extra);
    }
}
