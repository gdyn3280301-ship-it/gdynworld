package com.gaodynasty.gdynworld.internal.script;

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

/**
 * Compiles script sources in memory with ECJ (shipped in the mod, since the game's Java usually has
 * no javac). Referenced classes (Minecraft, NeoForge, this mod, the JDK) are read straight from the
 * running game's class loader, so scripts compile against exactly what is running.
 */
final class ScriptCompiler {
    record Result(Map<String, byte[]> classes, Map<Path, List<String>> errors) {}

    private ScriptCompiler() {}

    static Result compile(List<Path> sources, Path root, ClassLoader loader) throws IOException {
        List<ICompilationUnit> units = new ArrayList<>();
        Set<String> ownTypes = new HashSet<>();
        Map<String, Path> fileByName = new HashMap<>();
        for (Path source : sources) {
            String text = Files.readString(source, StandardCharsets.UTF_8);
            String fileName = root.relativize(source).toString().replace('\\', '/');
            units.add(new CompilationUnit(text.toCharArray(), fileName, "UTF-8"));
            fileByName.put(fileName, source);
            String pkg = packageOf(text);
            String simple = source.getFileName().toString().replace(".java", "");
            ownTypes.add(pkg.isEmpty() ? simple : pkg + "." + simple);
        }

        Map<String, byte[]> classes = new HashMap<>();
        Map<Path, List<String>> errors = new HashMap<>();
        ICompilerRequestor requestor = (CompilationResult result) -> {
            Path file = fileByName.get(new String(result.getFileName()));
            if (result.hasErrors()) {
                for (CategorizedProblem p : result.getErrors()) {
                    errors.computeIfAbsent(file, f -> new ArrayList<>())
                            .add("line " + p.getSourceLineNumber() + ": " + p.getMessage());
                }
            }
            for (ClassFile cf : result.getClassFiles()) {
                classes.put(join(cf.getCompoundName(), '.'), cf.getBytes());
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

        Compiler compiler = new Compiler(new Environment(loader, ownTypes), DefaultErrorHandlingPolicies.proceedWithAllProblems(),
                options, requestor, new DefaultProblemFactory(Locale.ENGLISH));
        compiler.compile(units.toArray(new ICompilationUnit[0]));
        return new Result(classes, errors);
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

    /** Finds referenced classes in the running game (and the JDK's modules as a fallback). */
    private static final class Environment implements INameEnvironment {
        private final ClassLoader loader;
        private final Set<String> ownTypes;
        private final Map<String, NameEnvironmentAnswer> cache = new HashMap<>();
        private final Set<String> missing = new HashSet<>();

        Environment(ClassLoader loader, Set<String> ownTypes) {
            this.loader = loader;
            this.ownTypes = ownTypes;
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
            if (ownTypes.contains(internalName.replace('/', '.'))) {
                return null; // being compiled right now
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
            try (InputStream in = loader.getResourceAsStream(resource)) {
                if (in != null) {
                    return in.readAllBytes();
                }
            } catch (IOException ignored) {
            }
            for (Module module : ModuleLayer.boot().modules()) {
                try (InputStream in = module.getResourceAsStream(resource)) {
                    if (in != null) {
                        return in.readAllBytes();
                    }
                } catch (IOException ignored) {
                }
            }
            return null;
        }

        @Override
        public boolean isPackage(char[][] parentPackageName, char[] packageName) {
            String name = parentPackageName == null || parentPackageName.length == 0
                    ? new String(packageName) : join(parentPackageName, '/') + "/" + new String(packageName);
            if (packageName.length == 0 || Character.isUpperCase(packageName[0])) {
                return false;
            }
            return find(name) == null; // a lower-case name that is not a class: treat as a package
        }

        @Override
        public void cleanup() {}
    }
}
