package com.gaodynasty.gdynworld.internal.script;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 增量编译和分代加载：改了什么该重编谁、编不过时新旧版接不接得上。 */
public final class ReloadCheck {
    private static final ClassLoader PARENT = ReloadCheck.class.getClassLoader();
    private final ScriptLibrary lib = new ScriptLibrary();
    private final Map<String, String> files = new LinkedHashMap<>();
    private ScriptClassLoader loader;

    static void same(Object got, Object want) {
        if (!want.equals(got)) throw new AssertionError("got " + got + ", want " + want);
    }

    private ReloadCheck put(String file, String text) {
        files.put("p/" + file + ".java", text);
        return this;
    }

    private Set<String> load() {
        var out = lib.reload(null, PARENT, files);
        loader = lib.newGeneration(PARENT);
        return out;
    }

    private Object call(String cls) throws Exception {
        return loader.loadClass(cls).getMethod("get").invoke(null);
    }

    private List<String> errors(String id) {
        return lib.entries().get("p:" + id).errors;
    }

    private static String cls(String name, String body) {
        return "public class " + name + " {\n" + body + "\n}\n";
    }

    public static void main(String[] args) throws Exception {
        ReloadBench.noMods();
        references();
        packages();
        hooks();
        failures();
        packagePrivate();
        baseKept();
        clientParts();
        System.out.println("PASS reload: comments and strings are not references, transitive edits, hook targets, failed groups, package-private access");
    }

    private static void references() throws Exception {
        var t = new ReloadCheck();
        String a = cls("A", "public static String get() { return \"a1\"; }");
        String d = cls("D", "// 参考 A 的写法\n/** {@link A} */ public static String get() { return \"A\" + 1; } String t = \"\"\"\n A \"\"\";");
        t.put("A", a).put("B", cls("B", "public static String get() { return A.get() + 'b'; }"))
                .put("C", cls("C", "public static String get() { return B.get() + 'c'; }")).put("D", d);
        same(t.load().size(), 4);
        same(t.load(), Set.of());
        Class<?> a1 = t.loader.loadClass("A");
        same(t.put("A", a.replace("{ return", "{ /* 看 D */ return")).load(), Set.of());          // 同一行里改注释：谁都不编
        same(t.loader.loadClass("A") == a1, true);
        same(t.put("A", "// 说明\n" + a).load(), Set.of("p:A"));                                  // 行号变了：只编自己
        same(t.put("A", a.replace("a1", "a2")).load(), Set.of("p:A", "p:B", "p:C"));              // 注释、字符串里提到的 D 不动
        same(t.call("C"), "a2bc");
        // 删掉：用到它的报错；加回来：重编
        t.files.remove("p/A.java");
        same(t.load(), Set.of("p:B", "p:C"));
        same(t.errors("B").isEmpty(), false);
        same(t.put("A", a.replace("a1", "a3")).load(), Set.of("p:A", "p:B", "p:C"));
        same(t.call("C"), "a3bc");
        // 同一文件里另外的顶层类型也算
        t.put("A", a + "class Extra { static int n = 1; }\n").put("E", cls("E", "public static Object get() { return Extra.n; }")).load();
        same(t.call("E"), 1);
        same(t.put("A", a + "class Extra { static int n = 2; }\n").load().contains("p:E"), true);
        same(t.call("E"), 2);
        same(t.put("A", a).load().contains("p:E"), true);
        same(t.errors("E").isEmpty(), false);
        // 词都切不开的文件：照样按单词找，不漏
        t.put("F", cls("F", "Object o = A.get(); String s = \"没写完;")).load();
        same(t.errors("F").isEmpty(), false);
        same(t.put("A", a.replace("a1", "a4")).load().contains("p:F"), true);
        // 声明里带转义的名字
        t.put("G", cls("G", "public static String get() { return \\u0041.get(); }")).load();
        same(t.put("A", a.replace("a1", "a5")).load().contains("p:G"), true);
        same(t.call("G"), "a5");
    }

    private static void packages() throws Exception {
        var t = new ReloadCheck();
        String item = "package one; public class Item { public static String get() { return \"1\"; } }";
        t.put("one/Item", item)
                .put("two/Item", "package two; public class Item { public static String get() { return \"2\"; } }")
                .put("two/User", "package two; public class User { public static String get() { return Item.get(); } }")
                .put("Star", "import one.*; public class Star { public static String get() { return Item.get(); } }")
                .put("Full", "public class Full { public static String get() { return one.Item.get(); } }").load();
        same(t.put("one/Item", item.replace("\"1\"", "\"x\"")).load(), Set.of("p:one/Item", "p:Star", "p:Full"));   // 重名的另一个包不受牵连
        same(t.call("Star"), "x");
        same(t.call("two.User"), "2");
    }

    /** 钩子的目标写在字符串里：目标改了改写方不重编；多了改写点才重编目标，用到目标的不动。 */
    private static void hooks() throws Exception {
        var t = new ReloadCheck();
        String target = cls("T", "public static String get() { return \"t\"; }\npublic static String other() { return \"o\"; }");
        String patch = """
                import com.gaodynasty.gdynworld.api.script.*;
                public class P { @After("p:T#get") public void patch() {} }
                """;
        t.put("T", target).put("U", cls("U", "public static String get() { return T.get(); }")).put("Z", cls("Z", "")).load();
        same(t.put("P", patch).load(), Set.of("p:P", "p:T"));
        same(t.errors("P"), List.of());
        same(t.lib.entries().get("p:P").notes, List.of());
        same(t.lib.entries().get("p:T").anchors, Set.of("p:T#get@method"));
        same(t.call("U"), "t");
        same(t.put("T", target.replace("\"t\"", "\"t2\"")).load(), Set.of("p:T", "p:U"));
        same(t.lib.entries().get("p:T").anchors, Set.of("p:T#get@method"));
        same(t.call("U"), "t2");
        same(t.put("P", patch.replace("T#get", "T#none")).load(), Set.of("p:P"));                // 没这个方法：报给改写方，目标不动
        same(t.lib.entries().get("p:P").notes.size(), 1);
        same(t.put("Z", cls("Z", "int n;")).load(), Set.of("p:Z"));                               // 用缓存的改写结果，诊断还在
        same(t.lib.entries().get("p:P").notes.size(), 1);
        same(t.put("P", patch).load(), Set.of("p:P"));                                            // 改写点已经在字节码里
        same(t.lib.fork().reload(null, PARENT, t.files), Set.of());
    }

    private static void failures() throws Exception {
        var t = new ReloadCheck();
        String a = cls("A", "public static String foo() { return \"a1\"; }"), c = cls("C", "public static String get() { return A.foo(); }");
        String b = cls("B", "public static String get() { return A.foo() + 'b'; }");
        t.put("A", a).put("B", b).put("C", c).put("D", cls("D", "public static int n; public static String get() { return \"d1\"; }")).load();
        // A 换了签名，C 跟着改了，B 忘了改：三个一起留在旧版，无关的 D 照常换
        String a2 = a.replace("foo()", "foo(int n)"), c2 = c.replace("foo()", "foo(1)");
        t.put("A", a2).put("C", c2).put("D", cls("D", "public static String get() { return \"d2\"; }")).load();
        same(List.of(t.call("B"), t.call("C"), t.call("D")), List.of("a1b", "a1", "d2"));
        same(List.of(t.errors("A").size(), t.errors("C").size(), t.errors("D").size()), List.of(1, 1, 0));
        same(t.load(), Set.of());
        same(t.put("B", b.replace("foo()", "foo(2)")).load(), Set.of("p:A", "p:B", "p:C"));       // 改好 B：退回的也一起再编
        same(List.of(t.call("B"), t.call("C"), t.errors("A"), t.errors("C")), List.of("a1b", "a1", List.of(), List.of()));
        // 自己编不过、但旧版还接得上：别人照常换
        t.put("B", b.replace("foo()", "foo(2)").replace("return", "retrun")).put("A", a2.replace("a1", "a9")).load();
        same(t.errors("B").isEmpty(), false);
        same(List.of(t.call("B"), t.call("C"), t.errors("A")), List.of("a9b", "a9", List.of()));
        // 改坏的是被用的那个，新写的脚本要它的新方法：没有旧版可退，只报错
        t.put("B", b.replace("foo()", "foo(2)")).load();
        t.put("A", a2.replace("return", "retrun") + "\n").put("N", cls("N", "public static String get() { return A.foo(3); }")).load();
        same(t.call("N"), "a9");
        // 接口加了方法，实现它的没跟上
        var i = new ReloadCheck();
        String shape = "public interface Shape { int area(); }", box = "public class Box implements Shape { public int area() { return 4; } public static Object get() { return ((Shape) new Box()).area(); } }";
        i.put("Shape", shape).put("Box", box).load();
        i.put("Shape", shape.replace("area();", "area(); int size();")).load();
        same(i.errors("Shape").size(), 1);
        same(i.call("Box"), 4);
        i.put("Shape", shape.replace("area();", "area(); default int size() { return 1; }")).load();
        same(i.errors("Shape"), List.of());
        same(i.errors("Box"), List.of());
        // 整库回滚（导入失败时用）
        var snap = i.lib.fork();
        i.put("Shape", "oops").load();
        i.lib.restore(snap);
        i.put("Shape", shape).load();
        same(i.call("Box"), 4);
    }

    /** 同包里不公开的成员：两边在不同的加载器里会被拒绝访问，得一起换。 */
    /** 只改子类：没改的基类还在上一代，它的参数、定时回调照样要认，旧子类的参数列不留着。 */
    private static void baseKept() throws Exception {
        String head = "import com.gaodynasty.gdynworld.api.script.*; ";
        var t = new ReloadCheck();
        String s = head + "public class S extends B { static final Param<Integer> OWN = Param.integer(\"own\", 1); }";
        t.put("B", head + "public abstract class B extends NpcScript { static final Param<Integer> BASE = Param.integer(\"base\", 1); }").put("S", s).load();
        for (int i = 0; i < 3; i++) {
            Class<?> c = t.loader.loadClass("S");
            same(ScriptInherit.chain(c).stream().map(Class::getSimpleName).toList(), java.util.List.of("S", "B"));
            var defs = ScriptParams.parse(c, com.gaodynasty.gdynworld.internal.npc.GdynNpc.class);
            same(defs.stream().map(ScriptParams.Def::name).sorted().toList(), java.util.List.of("base", "own"));
            same(defs.getFirst().param().slotTable().params().length, 2);
            same(t.put("S", s + "// " + i + "\n").put("S", s.replace(", 1)", ", " + (i + 2) + ")")).load(), Set.of("p:S"));
        }
    }

    /** 去掉客户端内部类：行号不动，字符串、文本块、注释里写的不碰。 */
    private static void clientParts() {
        String text = "\"\"\"\n class X extends ClientScript { }\n \"\"\"", keep = "String t = " + text + "; // class Y extends ClientScript { }\n";
        String got = ClientParts.strip("import com.gaodynasty.gdynworld.api.script.client.*;\nclass A {\n" + keep
                + "@Script\npublic static class C extends ClientScript {\n char q = '\"', b = '}'; String s = \"\\\"}\"; /* } */\n}\nint after;\n}\n");
        same(got.replaceAll(" +\n", "\n"), "\nclass A {\n" + keep.replaceAll(" +\n", "\n") + "\n\n\n\nint after;\n}\n");
    }

    private static void packagePrivate() throws Exception {
        var t = new ReloadCheck();
        String user = "package q; public class User { public static Object get() { return Lib.hidden() + Pub.n; } }";
        t.put("q/Lib", "package q; public class Lib { static int hidden() { return 1; } }")
                .put("q/Pub", "package q; public class Pub { public static int n = 5; }").put("q/User", user).load();
        same(t.call("q.User"), 6);
        Class<?> pub = t.loader.loadClass("q.Pub");
        same(t.put("q/User", user.replace("+ Pub", "* 10 + Pub")).load(), Set.of("p:q/User"));
        same(t.call("q.User"), 15);
        same(t.loader.loadClass("q.Pub") == pub, true);
        same(t.lib.lastAffected(), Set.of("p:q/User", "p:q/Lib"));
    }
}
