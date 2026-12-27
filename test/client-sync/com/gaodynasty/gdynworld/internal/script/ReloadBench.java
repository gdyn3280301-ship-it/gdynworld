package com.gaodynasty.gdynworld.internal.script;

import net.neoforged.fml.ModList;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.UnaryOperator;

/** 拿仓库里真实的脚本量热重载：改一个文件，重编了几个、花多久。不判对错，数字给人看。 */
public final class ReloadBench {
    private static final ClassLoader PARENT = ReloadBench.class.getClassLoader();
    private static final Map<String, String> SOURCES = new TreeMap<>();

    private static void add(String root, String prefix) throws Exception {
        Path dir = Path.of(root);
        if (!Files.isDirectory(dir)) return;
        try (var walk = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) walk::iterator) {
                if (p.toString().endsWith(".java")) SOURCES.put(prefix + dir.relativize(p).toString().replace('\\', '/'), Files.readString(p));
            }
        }
    }

    /** 装作一个模组都没装，核心问「某模组在不在」时不出错。 */
    static void noMods() throws Exception {
        ModList.of(List.of(), List.of());
        var set = ModList.class.getDeclaredMethod("setLoadedMods", List.class);
        set.setAccessible(true);
        set.invoke(ModList.get(), List.of());
    }

    /** 参数：换一个脚本包目录，只编译它的（服务端、客户端各一遍）看有没有报错。 */
    public static void main(String[] args) throws Exception {
        ReloadBench.noMods();
        String packs = args.length > 0 ? args[0] : "run/gdynworld/packs";
        System.setProperty("lordera.packs", packs);
        net.neoforged.fml.loading.FMLPaths.loadAbsolutePaths(Files.createTempDirectory("lordera-reload"));
        if (args.length > 0) {
            for (String kind : List.of("server_scripts", "client_scripts")) {
                SOURCES.clear();
                add("src/main/resources/lordera_scripts", "core/");
                for (var p : com.gaodynasty.gdynworld.internal.pack.Packs.active()) add(p.dir(kind).toString(), p.id() + "/");
                var lib = new ScriptLibrary(kind.startsWith("server"));
                lib.reload(null, PARENT, SOURCES);
                System.out.println(kind + ": " + SOURCES.size() + " scripts");
                lib.entries().values().forEach(e -> e.errors.forEach(x -> System.out.println("  " + e.id + " " + x)));
            }
            return;
        }
        add("src/main/resources/lordera_scripts", "core/");
        add("creation-expansion/src/main/resources/lordera_scripts/physics", "core/physics/");
        for (String pack : List.of("local", "demo-lib", "demo-arena")) add("run/gdynworld/packs/" + pack + "/server_scripts", pack + "/");
        add("run/gdynworld/packs/local/tests", "local/tests/");
        for (int round = 0; round < 2; round++) {   // 第一轮让 JIT 热起来，看第二轮
            var lib = new ScriptLibrary();
            long t = System.nanoTime();
            lib.reload(null, PARENT, SOURCES);
            lib.newGeneration(PARENT);
            System.out.printf("round %d: %d scripts, first compile %d ms, errors in %d%n", round, SOURCES.size(), (System.nanoTime() - t) / 1_000_000,
                    lib.entries().values().stream().filter(e -> !e.errors.isEmpty()).peek(e -> System.out.println("  " + e.id + " " + e.errors.get(0))).count());
            step(lib, "nothing changed", null, s -> s);
            for (String file : List.of("local/physics/parts/SeatPart.java", "local/demo/machines/DemoCar.java", "local/physics/parts/PanelPart.java", "core/physics/KitItem.java")) {
                if (!SOURCES.containsKey(file)) { System.out.println("missing " + file); continue; }
                step(lib, "comment, same line", file, s -> s.replaceFirst("(?m);[ \\t]*$", "; // x BasicCombat Placing"));
                step(lib, "comment, new line", file, s -> s.replaceFirst("(?m)^import", "// see BasicCombat, Placing\nimport"));
                step(lib, "code", file, s -> s.substring(0, s.lastIndexOf('}')) + "    static int lorderaBench() { return 1; }\n}\n");
            }
        }
    }

    private static void step(ScriptLibrary lib, String what, String file, UnaryOperator<String> edit) {
        var next = new TreeMap<>(SOURCES);
        if (file != null) next.compute(file, (k, v) -> edit.apply(v));
        long t = System.nanoTime();
        int n = lib.reload(null, PARENT, next).size();
        long ms = (System.nanoTime() - t) / 1_000_000;
        lib.newGeneration(PARENT);
        System.out.printf("  %-20s %-40s recompiled %3d, %5d ms, classes replaced for %d%n", what, file == null ? "" : file, n, ms, lib.lastAffected().size());
        lib.reload(null, PARENT, SOURCES);
        lib.newGeneration(PARENT);
    }
}
