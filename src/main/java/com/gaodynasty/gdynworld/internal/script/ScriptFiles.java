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

import com.gaodynasty.gdynworld.internal.pack.Packs;

/**
 * 外置脚本都在脚本包里（{@link Packs}）。首次使用生成 {@code packs/README.md} 和可写包 {@code packs/local/}（带语言文件）。
 * 启动时在 {@code packs/} 下重新生成 IntelliJ 项目配置（每个包的 {@code server_scripts/}、{@code client_scripts/} 是源码目录，
 * 依赖指向当前游戏的 JAR），在 IntelliJ 里打开 {@code packs/} 就有代码补全。
 */
final class ScriptFiles {
    private static final Logger LOGGER = LogUtils.getLogger();

    private ScriptFiles() {}

    static Path root() {
        return Packs.globalRoot();
    }

    /** 跳过隐藏目录和工具输出目录。 */
    static boolean isIgnored(Path root, Path file) {
        return Packs.ignored(root, file);
    }

    static void ensure() throws IOException {
        if (com.gaodynasty.gdynworld.internal.testing.TestMode.ON) return;   // 直接读仓库里的包，不往里写东西
        Path root = root();
        Files.createDirectories(root);
        copyIfMissing("README.md", root.resolve("README.md"));
        Path local = Packs.writable();
        if (Files.notExists(local.resolve(Packs.LANG))) {
            copyIfMissing("lang/zh_cn.json", local.resolve("lang/zh_cn.json"));
            copyIfMissing("lang/en_us.json", local.resolve("lang/en_us.json"));
        }
        try {
            writeIdeProject(root);
        } catch (Exception e) {
            LOGGER.warn("Could not write the IntelliJ project for scripts", e);
        }
    }

    private static void copyIfMissing(String name, Path target) throws IOException {
        if (Files.exists(target)) return;
        try (InputStream in = ScriptFiles.class.getResourceAsStream("/gdynworld_scripts/" + name)) {
            if (in != null) {
                Files.createDirectories(target.getParent());
                Files.copy(in, target);
            }
        }
    }

    /** 有效包的这一种脚本和所有语言文件的指纹，加上有效包的集合：变了才重载。 */
    static long stamp(String kind, boolean clientSide) {
        long h = Packs.active().hashCode();
        h = h * 31 + Packs.stamp(kind, clientSide, ".java");
        return h * 31 + Packs.stamp(Packs.LANG, false, ".json");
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
""" + sources(root) + """
                      <excludeFolder url="file://$MODULE_DIR$/.idea" />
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

    /** 每个包（文件夹形式的）的 server_scripts / client_scripts 各是一个源码目录。 */
    private static String sources(Path root) throws IOException {
        StringBuilder out = new StringBuilder();
        try (var list = Files.list(root)) {
            for (Path p : list.sorted().toList()) {
                if (!Files.isDirectory(p) || p.getFileName().toString().startsWith(".")) continue;
                for (String kind : new String[] {Packs.SERVER_SCRIPTS, Packs.CLIENT_SCRIPTS, Packs.TESTS}) {
                    if (Files.isDirectory(p.resolve(kind))) {
                        out.append("      <sourceFolder url=\"file://$MODULE_DIR$/").append(xml(p.getFileName() + "/" + kind))
                                .append("\" isTestSource=\"false\" />\n");
                    }
                }
            }
        }
        return out.toString();
    }

    private static String xml(String s) {
        return s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
    }
}
