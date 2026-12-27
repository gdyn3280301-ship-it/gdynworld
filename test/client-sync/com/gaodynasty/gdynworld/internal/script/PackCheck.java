package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.ScriptValidation;
import com.gaodynasty.gdynworld.internal.pack.Packs;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 脚本包的依赖、导出名单、权限清单，和只检查不加载：用磁盘上真的包目录走一遍。 */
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
            precheck();
        } finally {
            try (var walk = Files.walk(root)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
        System.out.println("PASS packs: dependencies, exports, permission audit, check without loading");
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
        ReloadCheck.same(errors("game:Bad"), List.of("line 1: uses lib.inner.Secret, which script pack 'lib' does not export"));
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

    // ---- 只检查、不加载 ----

    private static ScriptValidation.Report check(String... pathAndText) {
        Map<String, String> sources = new LinkedHashMap<>();
        for (int i = 0; i < pathAndText.length; i += 2) sources.put(pathAndText[i], pathAndText[i + 1]);
        return ScriptValidation.check(sources);
    }

    /** 正好一条，在这一行，说了这句话。 */
    private static void one(List<ScriptValidation.Diagnostic> list, String path, int line, String part) {
        ReloadCheck.same(list.size() + " " + list, "1 " + list);
        ReloadCheck.same(list.get(0).path() + ":" + list.get(0).line() + " " + list, path + ":" + line + " " + list);
        has(list.get(0).message(), part);
    }

    private static void precheck() throws Exception {
        ScriptCheck.seed = ScriptLibrary::new;
        String target = "game/server_scripts/Target.java", user = "game/server_scripts/User.java", script = "game/server_scripts/Rule.java";
        String good = """
                package game;
                public class Target {
                    static int count() { return 1; }
                    int plan(
                            int a) {
                        return Math.max(a,
                                2);
                    }
                }
                """;
        manifest("lib", ",\"exports\":[\"lib.api.*\"]");
        write("game/server_scripts/Good.java", "package game; public class Good {}");
        write("game/server_scripts/Bad.java", "package game; public class Bad {}");
        write(target, good);
        write(user, "package game;\npublic class User {\n    int n = Target.count();\n}\n");
        ReloadCheck.same(check(target, null).ok(), true);
        ReloadCheck.same(ScriptCheck.run(List.of(target)).get("ok").getAsBoolean(), true);

        // 编译错误：行列和像的名字；磁盘和下一次检查不受影响
        one(check(target, good.replace("Math.max(a", "Math.maxx(a")).diagnostics(), target, 6, "did you mean max");
        ReloadCheck.same(check(target, good.replace("Math.max(a", "Math.maxx(a")).diagnostics().get(0).column(), 21);
        ReloadCheck.same(check(target, null).ok(), true);
        // 签名变了：用到它的单独报；只改方法体、加方法不牵连
        var changed = check(target, good.replace("count()", "counts()"));
        ReloadCheck.same(changed.diagnostics(), List.of());
        one(changed.affected(), user, 3, "did you mean counts");
        ReloadCheck.same(check(target, good.replace("return 1;", "return 2;")).ok(), true);
        ReloadCheck.same(check(target, good.replace("static int count", "int more() { return 0; } static int count")).ok(), true);
        // 两个一起改就没事
        ReloadCheck.same(check(target, good.replace("count()", "total()"), user, "package game; class User { int n = Target.total(); }").ok(), true);

        // 包依赖、导出、重复类、路径
        one(check("game/server_scripts/New.java", "package game;\nclass New {\n    int n = lib.inner.Secret.n;\n}").diagnostics(), "game/server_scripts/New.java", 3, "does not export");
        one(check("game/server_scripts/sub/Good.java", "package game; public class Good {}").diagnostics(), "game/server_scripts/sub/Good.java", 0, "重复类 game.Good");
        one(check("gam/server_scripts/A.java", "").diagnostics(), "gam/server_scripts/A.java", 0, "did you mean game");
        one(check("game/server_scripts/None.java", null).diagnostics(), "game/server_scripts/None.java", 0, "no such file");
        one(check("game/lang/../../x.java", "").diagnostics(), "game/lang/../../x.java", 0, "the path must be");
        one(check("game/tests/T.java", "package game;\nclass T { Strin s; }").diagnostics(), "game/tests/T.java", 2, "Strin");
        one(check("game/client_scripts/C.java", "package game;\nclass C { int n = \"\"; }").diagnostics(), "game/client_scripts/C.java", 2, "Type mismatch");

        // 改写的位置
        String patch = "package game;\nimport com.gaodynasty.gdynworld.api.script.*;\npublic class Rule extends RuleScript {\n"
                + "    @Before(value = \"game:Target#%s\"%s)\n    void patch(Object owner, Args args) {}\n}\n";
        ReloadCheck.same(check(script, patch.formatted("plan", "")).ok(), true);
        ReloadCheck.same(check(script, patch.formatted("plan", ", at = @At(call = \"Math.max(int,int)\")")).ok(), true);
        one(check(script, patch.formatted("plann", "")).diagnostics(), script, 4, "did you mean plan");
        one(check(script, patch.formatted("plan", ", at = @At(call = \"Math.min(int,int)\")")).diagnostics(), script, 4, "anchor not found");
        one(check(script, patch.formatted("plan", "").replace("game:Target", "game:Targe")).diagnostics(), script, 4, "did you mean game:Target");
        one(check(script, patch.formatted("plan", "").replace(", Args args", "")).diagnostics(), script, 4, "wrong signature");
        // 目标带着改写点：错误还是原来的行
        write(script, patch.formatted("plan", ""));
        one(check(target, good.replace("2);", "2x);")).diagnostics().subList(0, 1), target, 7, "");
        one(check(target, good.replace("    }\n}", "    }\n    int bad() { return \"\"; }\n}")).diagnostics(), target, 9, "Type mismatch");
        // 目标把那个方法删了：改写它的脚本受影响
        one(check(target, good.replace("int plan(", "int other(")).affected(), script, 4, "no method plan");

        // 加载时的规则；类不会初始化
        Hooks.register("checkedCallback", void.class);
        String rule = "package game;\nimport com.gaodynasty.gdynworld.api.script.*;\npublic class Rule extends RuleScript {\n"
                + "    static { if (true) throw new Error(\"initialized\"); }\n    %s\n    void m(%s) {}\n    %s\n}\n";
        ReloadCheck.same(check(script, rule.formatted("@Before(\"checkedCallback\")", "Object npc, Args args", "")).diagnostics(), List.of());
        one(check(script, rule.formatted("@Before(\"checkedCallbak\")", "Object npc, Args args", "")).diagnostics(), script, 5, "did you mean checkedCallback");
        one(check(script, rule.formatted("@Before(\"checkedCallback\")", "Object npc", "")).diagnostics(), script, 5, "wrong signature");
        one(check(script, rule.formatted("@Before(\"some:thing\")", "Object npc, Args args", "")).diagnostics(), script, 5, "does nothing");
        one(check(script, rule.formatted("@Update(interval = 0)", "net.minecraft.server.MinecraftServer s", "")).diagnostics(), script, 6, "interval must be > 0");
        one(check(script, rule.formatted("", "", "Param<Integer> p;")).diagnostics(), script, 7, "must be a static final handle");
        one(check(script, rule.formatted("", "", "static class Burst { @Update(interval = 5) void tick(int a, int b, int c) {} } Burst burst;")).diagnostics(), script, 7, "component burst: ");
        var tree = check(script, rule.formatted("@Around(\"tree:lordera:move/pth\")", "Object npc, Orig<Object> orig", ""));
        ReloadCheck.same(tree.diagnostics(), List.of());
        one(tree.warnings(), script, 5, "lordera:move/path");
        one(check("game/server_scripts/deep/Rule.java", rule.formatted("", "", "").replace("package game;", "package game.deep;")).diagnostics(),
                "game/server_scripts/deep/Rule.java", 3, "duplicate script name Rule");
        ReloadCheck.same(LIB.entries().containsKey("game:Target"), false);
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
