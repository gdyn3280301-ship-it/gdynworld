package com.gaodynasty.gdynworld.internal.script;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 脚本目录为 {@code <game dir>/gdynworld/scripts}。首次使用会生成示例、语言文件和 README。启动时会重新生成 IntelliJ 项目配置，并引用当前游戏的 JAR，
 * 以便在 IntelliJ 中打开目录后使用代码补全。
 */
final class ScriptFiles {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 内置起步文件仅在缺失时复制，保留用户已有的文件。 */
    private static final String[] STARTER = {
            "README.md",
            "examples/Regeneration.java",
            "examples/EnergyOutput.java",
            "examples/Courier.java",
            "examples/Medic.java",
            "examples/TrainingCamp.java",
            "examples/Empty.java",
            "custom/CanteenMeals.java",
            "custom/BlacksmithForge.java",
            "custom/WatchtowerMorale.java",
            "custom/HospitalCare.java",
            "lang/zh_cn.json",
            "lang/en_us.json"
    };

    private ScriptFiles() {}

    static Path root() {
        return FMLPaths.GAMEDIR.get().resolve("gdynworld").resolve("scripts");
    }

    /** 跳过隐藏目录和工具输出目录。 */
    static boolean isIgnored(Path root, Path file) {
        for (Path part : root.relativize(file)) {
            if (part.toString().startsWith(".") || part.toString().equals("out") || part.toString().equals("build")) {
                return true;
            }
        }
        return false;
    }

    static void ensure(Path root) throws IOException {
        Files.createDirectories(root);
        for (String name : STARTER) {
            Path target = root.resolve(name);
            if (Files.exists(target)) {
                continue;
            }
            try (InputStream in = ScriptFiles.class.getResourceAsStream("/gdynworld_scripts/" + name)) {
                if (in != null) {
                    Files.createDirectories(target.getParent());
                    Files.copy(in, target);
                }
            }
        }
        try {
            writeIdeProject(root);
        } catch (Exception e) {
            LOGGER.warn("Could not write the IntelliJ project for scripts", e);
        }
    }

    /** 脚本或语言文件新增、删除、修改时，文件指纹随之变化。 */
    static long stamp(Path root) {
        if (!Files.isDirectory(root)) {
            return 0L;
        }
        long stamp = 17L;
        try (var walk = Files.walk(root)) {
            for (Path p : (Iterable<Path>) walk::iterator) {
                String s = p.toString();
                if ((s.endsWith(".java") || s.endsWith(".json")) && !isIgnored(root, p)) {
                    stamp = stamp * 31 + Files.getLastModifiedTime(p).toMillis() + s.hashCode();
                }
            }
        } catch (IOException ignored) {
        }
        return stamp;
    }

    // ---- IntelliJ 项目配置 ----

    private static void writeIdeProject(Path root) throws IOException {
        Set<Path> jars = new LinkedHashSet<>();
        ModList.get().getModFiles().forEach(info -> jars.add(info.getFile().getFilePath()));
        for (String property : new String[] {"java.class.path", "legacyClassPath"}) {
            String value = System.getProperty(property);
            if (value != null) {
                for (String entry : value.split(File.pathSeparator)) {
                    if (!entry.isBlank()) {
                        jars.add(Path.of(entry));
                    }
                }
            }
        }
        StringBuilder libs = new StringBuilder();
        for (Path jar : jars) {
            if (!Files.exists(jar)) {
                continue;
            }
            String abs = jar.toAbsolutePath().toString().replace('\\', '/');
            String url = Files.isDirectory(jar) ? "file://" + abs : "jar://" + abs + "!/";
            libs.append("    <orderEntry type=\"module-library\">\n      <library>\n        <CLASSES>\n          <root url=\"")
                    .append(xml(url)).append("\" />\n        </CLASSES>\n      </library>\n    </orderEntry>\n");
        }
        String iml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <!-- 由 GdynWorld 启动时生成。依赖指向当前运行中的游戏 JAR。 -->
                <module type="JAVA_MODULE" version="4">
                  <component name="NewModuleRootManager" LANGUAGE_LEVEL="JDK_21" inherit-compiler-output="false">
                    <output url="file://$MODULE_DIR$/.out" />
                    <exclude-output />
                    <content url="file://$MODULE_DIR$">
                      <sourceFolder url="file://$MODULE_DIR$" isTestSource="false" />
                      <excludeFolder url="file://$MODULE_DIR$/.idea" />
                      <excludeFolder url="file://$MODULE_DIR$/lang" />
                    </content>
                    <orderEntry type="inheritedJdk" />
                    <orderEntry type="sourceFolder" forTests="false" />
                """ + libs + """
                  </component>
                </module>
                """;
        Files.writeString(root.resolve("scripts.iml"), iml, StandardCharsets.UTF_8);
        Path idea = root.resolve(".idea");
        Files.createDirectories(idea);
        Files.writeString(idea.resolve("modules.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="ProjectModuleManager">
                    <modules>
                      <module fileurl="file://$PROJECT_DIR$/scripts.iml" filepath="$PROJECT_DIR$/scripts.iml" />
                    </modules>
                  </component>
                </project>
                """, StandardCharsets.UTF_8);
        Path misc = idea.resolve("misc.xml");
        if (!Files.exists(misc)) {
            Files.writeString(misc, """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <project version="4">
                      <component name="ProjectRootManager" version="2" languageLevel="JDK_21" project-jdk-name="21" project-jdk-type="JavaSDK" />
                    </project>
                    """, StandardCharsets.UTF_8);
        }
    }

    private static String xml(String s) {
        return s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
    }
}
