package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.internal.pack.Packs;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 列出一个包的脚本用到了哪些敏感能力，给管理员决定装不装时参考。
 * <p>
 * 脚本不在沙盒里，这里只认写在明处的用法：经反射、经别的包或核心的方法转一手都看不出来，所以什么也不拦。
 */
public final class ScriptAudit {
    /** 一种能力：引用的类以这些开头，或调了这些方法（{@code 类.方法}），都是内部名。 */
    private record Rule(String id, List<String> classes, List<String> methods) {}

    private static final String API = "com/gaodynasty/gdynworld/api/";
    private static final List<Rule> RULES = List.of(
            new Rule("file", List.of("java/io/File", "java/io/RandomAccessFile", "java/nio/file/", "java/nio/channels/FileChannel"), List.of()),
            new Rule("net", List.of("java/net/", "javax/net/", "io/netty/", "org/apache/http/"), List.of()),
            new Rule("process", List.of("java/lang/ProcessBuilder", "java/lang/ProcessHandle"), List.of("java/lang/Runtime.exec")),
            new Rule("reflect", List.of("java/lang/reflect/", "java/lang/ClassLoader", "java/net/URLClassLoader", "sun/misc/Unsafe", "jdk/internal/"),
                    List.of("java/lang/Class.forName", "java/lang/invoke/MethodHandles.privateLookupIn", "java/lang/Class.getDeclaredMethod",
                            "java/lang/Class.getDeclaredField", "java/lang/Class.getMethod", "java/lang/Class.getField")),
            new Rule("native", List.of("java/lang/foreign/", "com/sun/jna/"), List.of("java/lang/System.load", "java/lang/System.loadLibrary", "java/lang/Runtime.load")),
            new Rule("thread", List.of("java/lang/Thread", "java/util/concurrent/Executor", "java/util/concurrent/ForkJoinPool", "java/util/concurrent/CompletableFuture", "java/util/Timer"),
                    List.of()),
            new Rule("exit", List.of(), List.of("java/lang/System.exit", "java/lang/Runtime.exit", "java/lang/Runtime.halt", "net/minecraft/server/MinecraftServer.halt",
                    "net/minecraft/server/MinecraftServer.stopServer")),
            new Rule("command", List.of(), List.of("net/minecraft/commands/Commands.performPrefixedCommand", "net/minecraft/commands/Commands.performCommand")),
            new Rule("players", List.of("net/minecraft/server/players/"), List.of("net/minecraft/server/level/ServerPlayer.disconnect",
                    "net/minecraft/server/network/ServerCommonPacketListenerImpl.disconnect", "net/minecraft/server/network/ServerGamePacketListenerImpl.disconnect")),
            new Rule("packet", List.of("net/neoforged/neoforge/network/", "net/minecraft/network/protocol/"), List.of()),
            new Rule("chunk", List.of(API + "script/ChunkLoading"), List.of("net/minecraft/server/level/ServerLevel.setChunkForced")),
            new Rule("render", List.of(API + "render/"), List.of()));

    /** pack.json 的 {@code permissions} 里能写的。 */
    public static final Set<String> KNOWN;

    static {
        Set<String> ids = new LinkedHashSet<>();
        RULES.forEach(r -> ids.add(r.id));
        KNOWN = java.util.Collections.unmodifiableSet(ids);
    }

    private ScriptAudit() {}

    /** 能力 → 用到它的脚本 ID。服务端脚本看编译结果；客户端脚本服务端不编译，看源码。 */
    public static Map<String, Set<String>> of(Packs.Pack pack) {
        Map<String, Set<String>> found = new LinkedHashMap<>();
        for (ScriptLibrary.Entry e : ScriptRuntime.library().entries().values()) {
            if (!e.origin.equals(pack.id())) continue;
            // 没编过的也按源码看一眼
            for (String id : e.classes.isEmpty() ? source(e.text) : bytecode(e.classes)) found.computeIfAbsent(id, k -> new TreeSet<>()).add(e.id);
        }
        Path dir = pack.dir(Packs.CLIENT_SCRIPTS);
        if (Files.isDirectory(dir)) {
            try (var walk = Files.walk(dir)) {
                for (Path p : (Iterable<Path>) walk::iterator) {
                    if (!p.toString().endsWith(".java") || Packs.ignored(dir, p)) continue;
                    String at = Packs.CLIENT_SCRIPTS + "/" + dir.relativize(p).toString().replace('\\', '/');
                    for (String id : source(Files.readString(p))) found.computeIfAbsent(id, k -> new TreeSet<>()).add(at);
                }
            } catch (IOException e) {
                com.mojang.logging.LogUtils.getLogger().warn("Could not read client scripts of {}", pack.id(), e);
            }
        }
        Map<String, Set<String>> out = new LinkedHashMap<>();   // 按表里的顺序，要紧的在前
        for (String id : KNOWN) if (found.containsKey(id)) out.put(id, found.get(id));
        return out;
    }

    static Set<String> bytecode(Map<String, byte[]> classes) {
        Set<String> out = new TreeSet<>();
        for (String c : ScriptLibrary.refs(classes)) {
            String n = c.replace('.', '/');
            for (Rule r : RULES) if (r.classes.stream().anyMatch(n::startsWith)) out.add(r.id);
        }
        for (byte[] b : classes.values()) {
            new ClassReader(b).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public void visitMethodInsn(int op, String owner, String n, String d, boolean itf) {
                            call(owner + "." + n);
                        }

                        @Override
                        public void visitInvokeDynamicInsn(String n, String d, Handle bsm, Object... args) {
                            for (Object a : args) if (a instanceof Handle h) call(h.getOwner() + "." + h.getName());
                        }
                    };
                }

                private void call(String what) {
                    for (Rule r : RULES) if (r.methods.contains(what)) out.add(r.id);
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return out;
    }

    /** 只看源码：别的包里的类要写出包名（import 或全名），{@code java.lang} 里的看类名、方法名。 */
    static Set<String> source(String text) {
        String code = ScriptSource.plain(text);
        Set<String> names = new java.util.HashSet<>(List.of(code.split("[^\\w$]+"))), out = new TreeSet<>();
        for (Rule r : RULES) {
            boolean hit = r.classes.stream().anyMatch(c -> c.startsWith("java/lang/") && c.indexOf('/', 10) < 0
                    ? names.contains(c.substring(10)) : code.contains(c.replace('/', '.')));
            if (!hit) hit = r.methods.stream().anyMatch(m -> code.contains(m.substring(m.lastIndexOf('/') + 1) + "(")
                    || m.contains("Runtime.") && names.contains("Runtime") && code.contains(m.substring(m.lastIndexOf('.')) + "(")
                    || !m.startsWith("java/") && code.contains(m.substring(m.lastIndexOf('.')) + "(") && names.contains(m.substring(m.lastIndexOf('/') + 1, m.lastIndexOf('.'))));
            if (hit) out.add(r.id);
        }
        return out;
    }
}
