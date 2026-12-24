package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.internal.pack.Packs;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 脚本包的依赖、导出名单和权限清单：用磁盘上真的包目录走一遍。 */
public final class PackCheck {
    private static final ClassLoader PARENT = PackCheck.class.getClassLoader();
    private static Path root;
    private static final ScriptLibrary LIB = new ScriptLibrary();

    private static void write(String file, String text) throws Exception {
        Path p = root.resolve(file);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
        Packs.refresh();
    }

    private static void manifest(String id, String extra) throws Exception {
        write(id + "/pack.json", "{\"id\":\"" + id + "\",\"version\":\"1.0.0\",\"apiVersion\":\"" + Packs.API_VERSION + "\"" + extra + "}");
    }

    private static Set<String> load() {
        var out = LIB.reload(Packs.SERVER_SCRIPTS, PARENT);
        LIB.newGeneration(PARENT);
        return out;
    }

    private static List<String> errors(String id) {
        return LIB.entries().get(id).errors;
    }

    private static void has(Object text, String part) {
        if (!text.toString().contains(part)) throw new AssertionError("missing [" + part + "] in " + text);
    }

    public static void main(String[] args) throws Exception {
        root = Files.createTempDirectory("lordera-packs");
        System.setProperty("lordera.packs", root.toString());
        ReloadBench.noMods();
        try {
            exports();
            audit();
        } finally {
            try (var walk = Files.walk(root)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
        System.out.println("PASS packs: dependencies, exports, permission audit");
    }

    private static void exports() throws Exception {
        manifest("lib", "");
        write("lib/server_scripts/api/Tool.java", "package lib.api; public class Tool { public static class Nested {} public static lib.inner.Secret make() { return new lib.inner.Secret(); } }");
        write("lib/server_scripts/inner/Secret.java", "package lib.inner; public class Secret { public static int n; public int use() { return 1; } }");
        manifest("game", "");
        String good = "package game; public class Good { static Object nested = new lib.api.Tool.Nested(); static int run() { return lib.api.Tool.make().use(); } }";
        write("game/server_scripts/Good.java", good);
        write("game/server_scripts/Bad.java", "package game; public class Bad { static void run() { lib.inner.Secret.n = 2; } }");
        load();
        has(errors("game:Bad"), "uses classes from script pack 'lib'");   // 只在方法体里用到也查得出
        has(errors("game:Good"), "not in this pack's");
        ReloadCheck.same(errors("lib:api/Tool"), List.of());

        manifest("game", ",\"depends\":{\"lib\":\"^1.0.0\"}");
        ReloadCheck.same(load(), Set.of("game:Good", "game:Bad"));        // 脚本没改，清单改了：按新规则重查
        ReloadCheck.same(errors("game:Good"), List.of());
        ReloadCheck.same(errors("game:Bad"), List.of());
        ReloadCheck.same(load(), Set.of());

        manifest("lib", ",\"exports\":[\"lib.api.*\",\"shaders/common/*\"]");
        load();
        ReloadCheck.same(errors("game:Good"), List.of());                 // 返回值是内部类型，但没写它的名字：不算
        ReloadCheck.same(errors("game:Bad"), List.of("uses lib.inner.Secret, which script pack 'lib' does not export"));
        ReloadCheck.same(errors("lib:api/Tool"), List.of());              // 自己用自己的不受限

        var lib = Packs.get("lib");
        ReloadCheck.same(List.of(lib.exported("lib.api.Tool"), lib.exported("lib.api.sub.X"), lib.exported("lib.apix.X"),
                lib.exported("shaders/common/noise.glsl"), lib.exported("shaders/own.glsl")), List.of(true, true, false, true, false));
        manifest("lib", ",\"exports\":[\"lib.inner.Secret\"]");
        lib = Packs.get("lib");
        ReloadCheck.same(List.of(lib.exported("lib.inner.Secret"), lib.exported("lib.inner.Secret$A"), lib.exported("lib.inner.SecretB")), List.of(true, true, false));
        load();
        ReloadCheck.same(errors("game:Bad"), List.of());
        has(errors("game:Good"), "uses lib.api.Tool");

        manifest("lib", ",\"exports\":\"lib.api.*\"");                       // 写错格式：这个包不加载，别的照常
        has(Packs.problems(), "lib: bad pack.json");
        ReloadCheck.same(Packs.get("lib") == null, true);
    }

    private static void audit() throws Exception {
        String code = """
                import java.nio.file.*;
                public class Bold {
                    // ProcessBuilder 只在注释里
                    static String s = "java.net.URL";
                    void run() throws Exception {
                        Files.delete(Path.of("x"));
                        System.exit(1);
                        Class.forName("a");
                        Runtime.getRuntime().exec("x");
                        new Thread(() -> {}).start();
                    }
                }
                """;
        var lib = new ScriptLibrary();
        lib.reload(null, PARENT, Map.of("p/Bold.java", code, "p/Calm.java", "public class Calm { int n = Math.max(1, 2); }"));
        Set<String> want = Set.of("file", "exit", "reflect", "process", "thread");
        ReloadCheck.same(ScriptAudit.bytecode(lib.entries().get("p:Bold").classes), want);
        ReloadCheck.same(ScriptAudit.source(code), want);
        ReloadCheck.same(ScriptAudit.bytecode(lib.entries().get("p:Calm").classes), Set.of());
        ReloadCheck.same(ScriptAudit.source("public class Calm { int n = Math.max(1, 2); }"), Set.of());
        ReloadCheck.same(ScriptAudit.source("import com.gaodynasty.gdynworld.api.render.RenderHooks; class A {}"), Set.of("render"));
        manifest("lib", ",\"permissions\":[\"file\",\"flying\"]");
        has(Packs.problems(), "lib: unknown permission (flying)");
        ReloadCheck.same(Packs.get("lib").permissions(), List.of("file", "flying"));
    }
}
