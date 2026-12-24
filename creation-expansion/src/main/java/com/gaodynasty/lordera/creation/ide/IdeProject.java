package com.gaodynasty.lordera.creation.ide;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * 把脚本包写成一个能直接打开的工程：一个包一个模块，只看得到自己依赖的包。
 * <p>
 * 只有 {@code lordera/} 里的东西和 {@code .idea/libraries/lordera_api.xml} 归这里管，每次重写；
 * 外面的工程文件没有才建，有了就不动（{@code modules.xml} 只增减我们自己的那几行）。
 */
public final class IdeProject {
    /** 一个包：源码目录和能用到的其他模块。 */
    public record Module(String id, List<Path> sources, List<String> depends) {}

    private static final String OWN = "lordera", LIBRARY = "lordera_api";
    private static final Pattern OUR_MODULE = Pattern.compile("\\h*<module [^>]*\\$PROJECT_DIR\\$/" + OWN + "/[^>]*/>\\R?");

    private IdeProject() {}

    /** 写 IDEA 工程，返回没动的用户文件。 */
    public static List<String> idea(Path out, List<Path> jars, List<Module> modules) throws IOException {
        List<String> kept = new ArrayList<>();
        Path own = out.resolve(OWN), idea = out.resolve(".idea");
        clean(own, modules, ".iml");
        for (Module m : modules) {
            StringBuilder s = new StringBuilder(XML + "<module type=\"JAVA_MODULE\" version=\"4\">\n"
                    + "  <component name=\"NewModuleRootManager\" LANGUAGE_LEVEL=\"JDK_21\" inherit-compiler-output=\"true\">\n    <exclude-output />\n");
            for (Path p : m.sources) {
                String url = xml("file://" + slashes(p));
                s.append("    <content url=\"").append(url).append("\">\n      <sourceFolder url=\"").append(url).append("\" isTestSource=\"false\" />\n    </content>\n");
            }
            s.append("    <orderEntry type=\"inheritedJdk\" />\n    <orderEntry type=\"sourceFolder\" forTests=\"false\" />\n    <orderEntry type=\"library\" name=\"")
                    .append(LIBRARY).append("\" level=\"project\" />\n");
            for (String d : m.depends) s.append("    <orderEntry type=\"module\" module-name=\"").append(xml(d)).append("\" />\n");
            Files.writeString(own.resolve(m.id + ".iml"), s + "  </component>\n</module>\n");
        }
        StringBuilder lib = new StringBuilder("<component name=\"libraryTable\">\n  <library name=\"" + LIBRARY + "\">\n    <CLASSES>\n");
        for (Path j : jars) lib.append(root(j));
        lib.append("    </CLASSES>\n    <JAVADOC />\n    <SOURCES>\n");
        for (Path j : jars) {
            Path src = j.resolveSibling(j.getFileName().toString().replaceFirst("(-merged)?[.]jar$", "") + "-sources.jar");
            if (Files.isRegularFile(src)) lib.append(root(src));
        }
        Files.createDirectories(idea.resolve("libraries"));
        Files.writeString(idea.resolve("libraries/" + LIBRARY + ".xml"), lib + "    </SOURCES>\n  </library>\n</component>\n");

        StringBuilder entries = new StringBuilder();
        for (Module m : modules) {
            String f = "$PROJECT_DIR$/" + OWN + "/" + xml(m.id) + ".iml";
            entries.append("      <module fileurl=\"file://").append(f).append("\" filepath=\"").append(f).append("\" />\n");
        }
        Path list = idea.resolve("modules.xml");
        String old = Files.exists(list) ? OUR_MODULE.matcher(Files.readString(list)).replaceAll("") : "";
        if (old.contains("</modules>")) {
            Files.writeString(list, old.replace("</modules>", "\n" + entries + "    </modules>").replaceAll("\\n\\h*\\n", "\n"));
        } else if (old.isBlank()) {
            Files.writeString(list, XML + "<project version=\"4\">\n  <component name=\"ProjectModuleManager\">\n    <modules>\n" + entries
                    + "    </modules>\n  </component>\n</project>\n");
        } else {
            kept.add(".idea/modules.xml");
        }
        create(out, ".idea/misc.xml", XML + "<project version=\"4\">\n  <component name=\"ProjectRootManager\" version=\"2\" languageLevel=\"JDK_21\" "
                + "project-jdk-name=\"21\" project-jdk-type=\"JavaSDK\">\n    <output url=\"file://$PROJECT_DIR$/out\" />\n  </component>\n</project>\n", kept);
        return kept;
    }

    /** 写 Gradle 工程，返回没动的用户文件。 */
    public static List<String> gradle(Path out, List<Path> jars, List<Module> modules) throws IOException {
        List<String> kept = new ArrayList<>();
        Path own = out.resolve(OWN);
        clean(own, modules, null);
        StringBuilder settings = new StringBuilder(), build = new StringBuilder("""
                def api = new File(rootDir, 'lordera/classpath.txt').readLines('UTF-8')
                subprojects {
                    apply plugin: 'java-library'
                    java.toolchain.languageVersion = JavaLanguageVersion.of(21)
                    tasks.withType(JavaCompile).configureEach { options.encoding = 'UTF-8' }
                    dependencies { compileOnly files(api) }
                }
                """);
        for (Module m : modules) {
            Files.createDirectories(own.resolve("modules").resolve(m.id));
            settings.append("include ").append(quote(":" + m.id)).append("\nproject(").append(quote(":" + m.id))
                    .append(").projectDir = new File(rootDir, ").append(quote("lordera/modules/" + m.id)).append(")\n");
            build.append("project(").append(quote(":" + m.id)).append(") {\n    sourceSets.main.java.srcDirs = [")
                    .append(String.join(", ", m.sources.stream().map(p -> quote(slashes(p))).toList())).append("]\n    dependencies {\n");
            for (String d : m.depends) build.append("        compileOnly project(").append(quote(":" + d)).append(")\n");
            build.append("    }\n}\n");
        }
        Files.write(own.resolve("classpath.txt"), jars.stream().map(IdeProject::slashes).toList());
        Files.writeString(own.resolve("settings.gradle"), settings);
        Files.writeString(own.resolve("build.gradle"), build);
        create(out, "settings.gradle", "rootProject.name = 'lordera-scripts'\napply from: 'lordera/settings.gradle'\n", kept);
        create(out, "build.gradle", "apply from: 'lordera/build.gradle'\n", kept);
        return kept;
    }

    private static final String XML = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n";

    /** 没有才写；有了、内容又不是我们会写的，记进 kept。 */
    private static void create(Path out, String name, String text, List<String> kept) throws IOException {
        Path p = out.resolve(name);
        if (Files.notExists(p)) Files.writeString(p, text);
        else if (!Files.readString(p).equals(text)) kept.add(name);
    }

    /** 已经没有的包，去掉它的模块文件。 */
    private static void clean(Path own, List<Module> modules, String suffix) throws IOException {
        Files.createDirectories(own);
        if (suffix == null) return;
        Set<String> want = new TreeSet<>();
        modules.forEach(m -> want.add(m.id + suffix));
        try (var files = Files.list(own)) {
            for (Path p : files.filter(f -> f.toString().endsWith(suffix)).toList()) {
                if (!want.contains(p.getFileName().toString())) Files.delete(p);
            }
        }
    }

    private static String root(Path jar) {
        return "      <root url=\"" + xml(Files.isDirectory(jar) ? "file://" + slashes(jar) : "jar://" + slashes(jar) + "!/") + "\" />\n";
    }

    private static String slashes(Path p) {
        return p.toAbsolutePath().normalize().toString().replace('\\', '/');
    }

    private static String quote(String s) {
        return "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'";
    }

    private static String xml(String s) {
        return s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
