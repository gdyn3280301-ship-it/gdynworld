package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.internal.fx.ShaderIncludes;

import java.util.Map;
import java.util.TreeMap;

/** 着色器跨包引用的展开、报错和行号换算。 */
public final class ShaderIncludeCheck {
    private static final Map<String, String> FILES = new TreeMap<>();
    private static final ShaderIncludes.Files LOOKUP = new ShaderIncludes.Files() {
        @Override
        public String read(String pack, String path) {
            return FILES.get(pack + ":" + path);
        }

        @Override
        public String denied(String from, String pack, String path) {
            return pack.equals("lib") ? null : "not a dependency";
        }
    };

    private static String expand(String text) {
        FILES.put("mine:a/main.fsh", text);
        return ShaderIncludes.expand("mine", "a/main.fsh", false, 65536, LOOKUP);
    }

    private static void has(String text, String part) {
        if (!text.contains(part)) throw new AssertionError("missing [" + part + "] in:\n" + text);
    }

    private static void fails(String text, String part) {
        try {
            expand(text);
        } catch (ShaderIncludes.Failed e) {
            has(e.getMessage(), part);
            return;
        }
        throw new AssertionError("should fail with " + part);
    }

    /** 按 GLSL 的规矩走一遍，返回写着这段文字的那一行报出来的「文件号:行号」。 */
    private static String at(String text, String mark, boolean modern) {
        int line = 1, id = 0;
        for (String l : text.split("\n")) {
            if (l.startsWith("#line ")) {
                String[] p = l.split(" ");
                line = Integer.parseInt(p[1]) + (modern ? 0 : 1);
                id = Integer.parseInt(p[2]);
                continue;
            }
            if (l.contains(mark)) return ShaderIncludes.explain("ERROR: " + id + ":" + line + ": oops", text);
            line++;
        }
        throw new AssertionError(mark);
    }

    public static void main(String[] args) {
        FILES.put("mine:a/local.glsl", "#pragma once\n#include <lib>:noise.glsl\nfloat local() { return noise(); }\n");
        FILES.put("lib:noise.glsl", "#version 150\n#include \"util/hash.glsl\"\nfloat noise() { return hash(); }");
        FILES.put("lib:util/hash.glsl", "float hash() {\n    return 0.5;\n}\n");
        String plain = "#version 150\n// include 只是注释里的字\n#moj_import <fog.glsl>\nvoid main() {}\n";
        ReloadCheck.same(expand(plain), plain);   // 没引用包里的文件：一个字不动
        ReloadCheck.same(ShaderIncludes.expand("mine", "none.vsh", true, 100, LOOKUP), "");

        for (String version : new String[]{"150", "330"}) {
            boolean modern = version.equals("330");
            String out = expand("#version " + version + "\n#include \"local.glsl\"\n#include <lib:noise.glsl>   // 第二次不重复\n/*\n#include <nope>:x.glsl\n*/\n"
                    + "#moj_import <fog.glsl>\n#moj_import \"../a/local.glsl\"\nvoid main() { ROOT; }\n");
            has(out, "#version " + version + "\n");
            ReloadCheck.same(out.split("float noise\\(\\)", -1).length, 2);
            ReloadCheck.same(out.split("#version", -1).length, 2);
            has(out, "#include <nope>:x.glsl");
            has(at(out, "return 0.5", modern), "lib:util/hash.glsl:2: oops");
            has(at(out, "float noise()", modern), "lib:noise.glsl:3: oops");
            has(at(out, "float local()", modern), "mine:a/local.glsl:3: oops");
            has(at(out, "ROOT", modern), "mine:a/main.fsh:9: oops");
            // Sodium 那条路把版本抬到 330：行号跟着调
            String raised = ShaderIncludes.upgraded(out, out.replace("#version 150", "#version 330 core"));
            has(at(raised, "return 0.5", true), "lib:util/hash.glsl:2: oops");
            has(at(raised, "ROOT", true), "mine:a/main.fsh:9: oops");
            String nv = ShaderIncludes.explain("102(3) : error C0000: x, 0(7), 1102(3)", out);
            has(nv, "lib:noise.glsl:3 : error C0000: x, 0(7), 1102(3)");
        }

        FILES.put("lib:x.glsl", "#include \"y.glsl\"\n");
        FILES.put("lib:y.glsl", "\n#include <lib>:x.glsl\n");
        fails("#version 150\n#include <lib>:x.glsl\n", "lib:y.glsl:2: circular include: lib:x.glsl -> lib:y.glsl -> lib:x.glsl");
        fails("#include <other>:x.glsl\n", "mine:a/main.fsh:1: cannot include other:x.glsl: not a dependency");
        fails("\n#include <lib>:none.glsl\n", "mine:a/main.fsh:2: no such file lib:none.glsl");
        fails("#moj_import \"none.glsl\"\n", "no such file mine:a/none.glsl");
        fails("#include \"../../../secret.glsl\"\n", "bad include path");
        fails("#include \"main.fsh\"\n", "bad include path");
        fails("#include lib:x.glsl\n", "write #include");
        FILES.put("lib:big.glsl", "x".repeat(70000));
        fails("#include <lib>:big.glsl\n", "larger than");
        for (int i = 0; i < 70; i++) FILES.put("lib:n" + i + ".glsl", i < 69 ? "#include \"n" + (i + 1) + ".glsl\"\n" : "");
        fails("#include <lib>:n0.glsl\n", "more than 64 files");
        System.out.println("PASS shader includes: packs, once, cycles, dependency, line numbers");
    }
}
