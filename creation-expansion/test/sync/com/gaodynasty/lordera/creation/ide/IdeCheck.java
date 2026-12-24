package com.gaodynasty.lordera.creation.ide;

import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

/** 脚本工程的生成：两种工程、重复生成、不碰用户的文件。参数给了目录就把 Gradle 工程留在那里。 */
public final class IdeCheck {
    private static void check(boolean ok, Object what) {
        if (!ok) throw new AssertionError(what);
    }

    private static org.w3c.dom.Document xml(Path p) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(p.toFile());
    }

    public static void main(String[] args) throws Exception {
        Path root = args.length > 0 ? Path.of(args[0]).toAbsolutePath() : Files.createTempDirectory("lordera ide & '");
        Path lib = Files.createDirectories(root.resolve("packs/lib/server_scripts")), game = Files.createDirectories(root.resolve("packs/game.x/server_scripts"));
        Files.writeString(lib.resolve("Tool.java"), "public class Tool { public static int n; }");
        Files.writeString(game.resolve("Use.java"), "public class Use { int n = Tool.n; org.w3c.dom.Document d; }");
        Path jar = Path.of(IdeProject.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var modules = List.of(new IdeProject.Module("lib", List.of(lib), List.of()), new IdeProject.Module("game.x", List.of(game), List.of("lib")));

        Path a = root.resolve("ide");
        check(IdeProject.idea(a, List.of(jar), modules).isEmpty(), "fresh");
        check(IdeProject.idea(a, List.of(jar), modules).isEmpty(), "again");
        check(xml(a.resolve(".idea/modules.xml")).getElementsByTagName("module").getLength() == 2, "modules");
        check(xml(a.resolve(".idea/libraries/lordera_api.xml")).getElementsByTagName("root").getLength() == 1, "library");
        var iml = xml(a.resolve("lordera/game.x.iml"));
        String url = iml.getElementsByTagName("sourceFolder").item(0).getAttributes().getNamedItem("url").getNodeValue();
        check(Files.isDirectory(Path.of(url.substring(7))), url);
        check(Files.readString(a.resolve("lordera/game.x.iml")).contains("module-name=\"lib\""), "dependency");
        check(!Files.readString(a.resolve("lordera/lib.iml")).contains("module-name"), "no dependency");

        // 用户加了自己的模块、改了 misc.xml；包少了一个
        Path list = a.resolve(".idea/modules.xml"), misc = a.resolve(".idea/misc.xml");
        Files.writeString(list, Files.readString(list).replace("<modules>", "<modules>\n      <module fileurl=\"file://$PROJECT_DIR$/mine.iml\" filepath=\"$PROJECT_DIR$/mine.iml\" />"));
        Files.writeString(misc, "<project version=\"4\" />");
        check(IdeProject.idea(a, List.of(jar), modules.subList(0, 1)).equals(List.of(".idea/misc.xml")), "kept");
        check(Files.readString(misc).equals("<project version=\"4\" />"), "misc untouched");
        check(xml(list).getElementsByTagName("module").getLength() == 2 && Files.readString(list).contains("mine.iml"), Files.readString(list));
        check(Files.notExists(a.resolve("lordera/game.x.iml")), "stale module");

        Path g = root.resolve("ide-gradle");
        check(IdeProject.gradle(g, List.of(jar), modules).isEmpty(), "gradle fresh");
        check(Files.readString(g.resolve("lordera/build.gradle")).contains("compileOnly project(':lib')"), "gradle dependency");
        String user = Files.readString(g.resolve("build.gradle")) + "// mine\n";
        Files.writeString(g.resolve("build.gradle"), user);
        check(IdeProject.gradle(g, List.of(jar), modules).equals(List.of("build.gradle")), "gradle kept");
        check(Files.readString(g.resolve("build.gradle")).equals(user), "gradle untouched");

        if (args.length == 0) {
            try (var walk = Files.walk(root)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
        System.out.println("PASS script IDE projects: modules, dependencies, regeneration, user files kept");
    }
}
