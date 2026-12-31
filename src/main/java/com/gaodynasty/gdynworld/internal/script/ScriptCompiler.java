package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.ScriptValidation;

import org.eclipse.jdt.core.compiler.CategorizedProblem;
import org.eclipse.jdt.internal.compiler.ClassFile;
import org.eclipse.jdt.internal.compiler.CompilationResult;
import org.eclipse.jdt.internal.compiler.Compiler;
import org.eclipse.jdt.internal.compiler.DefaultErrorHandlingPolicies;
import org.eclipse.jdt.internal.compiler.ICompilerRequestor;
import org.eclipse.jdt.internal.compiler.batch.CompilationUnit;
import org.eclipse.jdt.internal.compiler.classfmt.ClassFileReader;
import org.eclipse.jdt.internal.compiler.env.ICompilationUnit;
import org.eclipse.jdt.internal.compiler.env.INameEnvironment;
import org.eclipse.jdt.internal.compiler.env.NameEnvironmentAnswer;
import org.eclipse.jdt.internal.compiler.impl.CompilerOptions;
import org.eclipse.jdt.internal.compiler.problem.DefaultProblemFactory;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 使用 ECJ 在内存中编译脚本源码。游戏随附的 Java 通常没有 javac，因此模组内置了 ECJ。Minecraft、NeoForge、本模组和 JDK 的依赖类直接从运行中的类加载器读取，
 * 脚本因此会针对当前游戏环境编译。
 */
public final class ScriptCompiler {
    /** 一个要编译的源文件：脚本 ID、显示用的文件名（带包路径，唯一）、源码。 */
    record Unit(String id, String fileName, String text) {}

    /** 一处错误。行、列从 1 数，0 表示说不准；{@code raw} 是 ECJ 原来的错误（别处查出来的没有）。 */
    record Problem(int line, int column, String message, @Nullable CategorizedProblem raw) {
        static Problem at(int line, String message) {
            return new Problem(line, 0, message, null);
        }

        /** {@code line N: 说明} 拆开。 */
        static Problem parse(String text) {
            Matcher m = LINE.matcher(text);
            return m.matches() ? at(Integer.parseInt(m.group(1)), m.group(2)) : at(0, text);
        }

        String text() {
            return line > 0 ? "line " + line + ": " + message : message;
        }
    }

    private static final Pattern LINE = Pattern.compile("line (\\d+): (.*)", Pattern.DOTALL);

    /** 每个脚本编出来的类（类名 → 字节码）和它的错误。 */
    record Result(Map<String, Map<String, byte[]>> classes, Map<String, List<Problem>> problems) {
        Map<String, List<String>> errors() {
            Map<String, List<String>> out = new HashMap<>();
            problems.forEach((id, list) -> out.put(id, list.stream().map(Problem::text).toList()));
            return out;
        }
    }

    private ScriptCompiler() {}

    /**
     * 编译这些脚本。没改的脚本不在 {@code units} 里，它们上次编好的类放在 {@code cached}（类名 → 字节码），
     * 编译时当作已有的类引用，不重编。
     */
    static Result compile(List<Unit> units, Map<String, byte[]> cached, ClassLoader loader) {
        return compile(units, cached, loader, false);
    }

    public static ScriptValidation.Result validate(ScriptValidation.Side side, Map<String,String> sources) {
        var diagnostics = new ArrayList<ScriptValidation.Diagnostic>();
        var units = new ArrayList<Unit>();
        sources.forEach((path, source) -> units.add(new Unit(path, path, source)));
        if (!units.isEmpty()) compile(units, Map.of(), ScriptCompiler.class.getClassLoader(), side == ScriptValidation.Side.SERVER).problems()
                .forEach((id, list) -> list.forEach(p -> diagnostics.add(new ScriptValidation.Diagnostic(id, p.line(), p.column(), p.message()))));
        return new ScriptValidation.Result(diagnostics);
    }

    static Result compile(List<Unit> units, Map<String, byte[]> cached, ClassLoader loader,
                                  boolean serverOnly) {
        List<ICompilationUnit> ecjUnits = new ArrayList<>();
        Set<String> ownTypes = new HashSet<>();
        // 编译结果按编译单元对象本身对回脚本（不靠文件名：ECJ 报回来的文件名可能和传进去的写法不一样）
        Map<ICompilationUnit, String> idByUnit = new java.util.IdentityHashMap<>();
        Map<String, String> idByFile = new HashMap<>();
        for (Unit u : units) {
            ICompilationUnit cu = new CompilationUnit(u.text().toCharArray(), u.fileName(), "UTF-8");
            ecjUnits.add(cu);
            idByUnit.put(cu, u.id());
            idByFile.put(u.fileName(), u.id());
            String pkg = packageOf(u.text());
            String file = u.fileName().substring(u.fileName().lastIndexOf('/') + 1);
            String simple = file.endsWith(".java") ? file.substring(0, file.length() - 5) : file;
            ownTypes.add(pkg.isEmpty() ? simple : pkg + "." + simple);
        }

        Map<String, Map<String, byte[]>> classes = new HashMap<>();
        Map<String, List<Problem>> errors = new HashMap<>();
        ICompilerRequestor requestor = (CompilationResult result) -> {
            String id = idByUnit.get(result.getCompilationUnit());
            if (id == null) {
                id = idByFile.get(new String(result.getFileName()).replace('\\', '/'));
            }
            if (id == null) {
                com.mojang.logging.LogUtils.getLogger().warn("Script compiler returned a result for an unknown file {}", new String(result.getFileName()));
                return;
            }
            final String sid = id;
            if (result.hasErrors()) {
                char[] text = result.getCompilationUnit().getContents();
                for (CategorizedProblem p : result.getErrors()) {
                    int start = Math.clamp(p.getSourceStart(), 0, text.length), column = 1;
                    while (column <= start && text[start - column] != '\n') column++;
                    errors.computeIfAbsent(sid, f -> new ArrayList<>()).add(new Problem(p.getSourceLineNumber(), column, p.getMessage(), p));
                }
            }
            for (ClassFile cf : result.getClassFiles()) {
                classes.computeIfAbsent(sid, k -> new HashMap<>()).put(join(cf.getCompoundName(), '.'), cf.getBytes());
            }
        };

        Map<String, String> settings = new HashMap<>();
        settings.put(CompilerOptions.OPTION_Source, "21");
        settings.put(CompilerOptions.OPTION_Compliance, "21");
        settings.put(CompilerOptions.OPTION_TargetPlatform, "21");
        settings.put(CompilerOptions.OPTION_LineNumberAttribute, CompilerOptions.GENERATE);
        settings.put(CompilerOptions.OPTION_SourceFileAttribute, CompilerOptions.GENERATE);
        settings.put(CompilerOptions.OPTION_LocalVariableAttribute, CompilerOptions.GENERATE);
        settings.put(CompilerOptions.OPTION_MethodParametersAttribute, CompilerOptions.GENERATE);
        settings.put(CompilerOptions.OPTION_ReportDeprecation, CompilerOptions.IGNORE);
        settings.put(CompilerOptions.OPTION_ReportUnusedImport, CompilerOptions.IGNORE);
        settings.put(CompilerOptions.OPTION_ReportRawTypeReference, CompilerOptions.IGNORE);
        settings.put(CompilerOptions.OPTION_ReportUncheckedTypeOperation, CompilerOptions.IGNORE);
        CompilerOptions options = new CompilerOptions(settings);

        Compiler compiler = new Compiler(new Environment(loader, ownTypes, cached, serverOnly), DefaultErrorHandlingPolicies.proceedWithAllProblems(),
                options, requestor, new DefaultProblemFactory(Locale.ENGLISH));
        compiler.compile(ecjUnits.toArray(new ICompilationUnit[0]));
        coroutines(classes, errors, cached, loader);
        return new Result(classes, errors);
    }

    /** 协程方法改写成状态机（编译后、装类前）；类继承关系从这一批、没重编的脚本和类路径读。 */
    private static void coroutines(Map<String, Map<String, byte[]>> classes, Map<String, List<Problem>> errors,
                                   Map<String, byte[]> cached, ClassLoader loader) {
        Map<String, byte[]> batch = new HashMap<>();
        for (Map<String, byte[]> m : classes.values()) batch.putAll(m);
        com.gaodynasty.gdynworld.internal.co.CoTransform.Classes lookup = new com.gaodynasty.gdynworld.internal.co.CoTransform.Classes() {
            public boolean script(String internal) {
                String name = internal.replace('/', '.');
                return batch.containsKey(name) || cached.containsKey(name);
            }
            public byte[] bytes(String internal) {
                byte[] b = batch.get(internal.replace('/', '.'));
                return b != null ? b : readClass(internal + ".class", cached, loader);
            }
        };
        for (Map.Entry<String, Map<String, byte[]>> e : classes.entrySet()) {
            List<String> errs = new ArrayList<>();
            for (Map.Entry<String, byte[]> c : e.getValue().entrySet()) {
                try {
                    int first=errs.size();
                    c.setValue(com.gaodynasty.gdynworld.internal.co.CoTransform.transform(c.getValue(), lookup, errs));
                    for (int k=first;k<errs.size();k++) {
                        var problem=Problem.parse(errs.get(k));
                        errs.set(k,Problem.at(problem.line(),c.getKey()+": "+problem.message()).text());
                    }
                } catch (RuntimeException ex) {
                    errs.add(c.getKey() + ": coroutine rewrite failed: " + ex);
                }
            }
            if (!errs.isEmpty()) errors.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).addAll(errs.stream().map(Problem::parse).toList());
        }
    }

    // A package index also covers JDK modules outside java.* (org.w3c, org.xml, ...).
    private static final class BootPackages {
        static final Map<String,Module> OWNERS = new HashMap<>();
        static {
            for (Module module : ModuleLayer.boot().modules())
                for (String pkg : module.getPackages()) OWNERS.put(pkg.replace('.', '/'),module);
        }
    }

    static byte[] readClass(String resource, Map<String, byte[]> cached, ClassLoader loader) {
        byte[] mine = cached.get(resource.substring(0, resource.length() - 6).replace('/', '.'));   // 没重编的脚本类
        if (mine != null) {
            return mine;
        }
        try (InputStream in = loader.getResourceAsStream(resource)) {
            if (in != null) {
                return in.readAllBytes();
            }
        } catch (IOException ignored) {
        }
        int slash = resource.lastIndexOf('/');
        if (slash < 0) return null;
        Module module = BootPackages.OWNERS.get(resource.substring(0, slash));
        if (module != null) {
            try (InputStream in = module.getResourceAsStream(resource)) {
                if (in != null) return in.readAllBytes();
            } catch (IOException ignored) {
            }
        }
        return null;
    }

    private static String packageOf(String source) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;", java.util.regex.Pattern.MULTILINE)
                .matcher(source);
        return m.find() ? m.group(1) : "";
    }

    private static String join(char[][] parts, char sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                sb.append(sep);
            }
            sb.append(parts[i]);
        }
        return sb.toString();
    }

    /** 从运行中的游戏查找引用的类，找不到时再查 JDK 模块。 */
    private static final class Environment implements INameEnvironment {
        private final ClassLoader loader;
        private final Set<String> ownTypes;
        private final Map<String, byte[]> cached;
        private final Map<String, NameEnvironmentAnswer> cache = new HashMap<>();
        private final Set<String> missing = new HashSet<>();

        private final boolean serverOnly;

        Environment(ClassLoader loader, Set<String> ownTypes, Map<String, byte[]> cached, boolean serverOnly) {
            this.serverOnly = serverOnly;
            this.loader = loader;
            this.ownTypes = ownTypes;
            this.cached = cached;
        }

        @Override
        public NameEnvironmentAnswer findType(char[][] compoundTypeName) {
            return find(join(compoundTypeName, '/'));
        }

        @Override
        public NameEnvironmentAnswer findType(char[] typeName, char[][] packageName) {
            String pkg = join(packageName, '/');
            return find(pkg.isEmpty() ? new String(typeName) : pkg + "/" + new String(typeName));
        }

        private NameEnvironmentAnswer find(String internalName) {
            if (serverOnly && internalName.startsWith("net/minecraft/client/")) return null;
            if (ownTypes.contains(internalName.replace('/', '.'))) {
                return null; // 此类正在本次编译中。
            }
            if (cache.containsKey(internalName)) {
                return cache.get(internalName);
            }
            if (missing.contains(internalName)) {
                return null;
            }
            byte[] bytes = read(internalName + ".class");
            if (bytes == null) {
                missing.add(internalName);
                return null;
            }
            try {
                NameEnvironmentAnswer answer = new NameEnvironmentAnswer(new ClassFileReader(bytes, (internalName + ".class").toCharArray()), null);
                cache.put(internalName, answer);
                return answer;
            } catch (Exception e) {
                missing.add(internalName);
                return null;
            }
        }

        private byte[] read(String resource) {
            return readClass(resource, cached, loader);
        }

        @Override
        public boolean isPackage(char[][] parentPackageName, char[] packageName) {
            String name = parentPackageName == null || parentPackageName.length == 0
                    ? new String(packageName) : join(parentPackageName, '/') + "/" + new String(packageName);
            if (packageName.length == 0 || Character.isUpperCase(packageName[0])) {
                return false;
            }
            return find(name) == null; // 将小写开头且未找到对应类的名称视为包名。
        }

        @Override
        public void cleanup() {}
    }
}
