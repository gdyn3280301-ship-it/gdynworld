package com.gaodynasty.gdynworld.internal.script;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * 公共接口的签名里不许新露出 {@code internal} 的类型。参数一：编译好的类目录；参数二：已经露出来的名单，一行一个。
 * 名单只减不增：真要给脚本用的类型搬到 {@code api}，不是往名单里加。
 */
public final class ApiCheck {
    private static final String ROOT = "com/gaodynasty/gdynworld/";
    private static final Pattern INTERNAL = Pattern.compile("L(" + ROOT + "internal/[\\w/$]+)");

    public static void main(String[] a) throws Exception {
        Map<String, Set<String>> seen = new TreeMap<>();
        try (var files = Files.walk(Path.of(a[0], ROOT + "api"))) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".class"))::iterator) read(Files.readAllBytes(p), seen);
        }
        Path list = Path.of(a[1]);
        if (a.length > 2 && a[2].equals("write")) {
            Files.write(list, seen.keySet());
            System.out.println("wrote " + seen.size());
            return;
        }
        Set<String> known = new TreeSet<>(Files.readAllLines(list));
        known.removeIf(String::isBlank);
        List<String> fresh = seen.keySet().stream().filter(t -> !known.contains(t)).toList();
        List<String> gone = known.stream().filter(t -> !seen.containsKey(t)).toList();
        for (String t : fresh) System.out.println("公共接口露出了内部类型 " + t + "\n    " + String.join("\n    ", seen.get(t)));
        for (String t : gone) System.out.println("名单里可以删掉（已经不露了）：" + t);
        if (!fresh.isEmpty() || !gone.isEmpty()) System.exit(1);
        System.out.println("ApiCheck ok, " + known.size() + " known");
    }

    private static boolean open(int access) {
        return (access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) != 0 && (access & Opcodes.ACC_SYNTHETIC) == 0;
    }

    private static void read(byte[] code, Map<String, Set<String>> seen) {
        new ClassReader(code).accept(new ClassVisitor(Opcodes.ASM9) {
            private String me = "";
            private boolean shown;

            private void look(String member, String... text) {
                if (!shown) return;
                for (String s : text) {
                    if (s == null) continue;
                    var m = INTERNAL.matcher(s);
                    while (m.find()) seen.computeIfAbsent(m.group(1).substring(ROOT.length()).replace('/', '.'), k -> new TreeSet<>()).add(me + member);
                }
            }

            @Override public void visit(int v, int access, String name, String sig, String sup, String[] faces) {
                me = name.substring(ROOT.length());
                shown = open(access);
                look("", sig, "L" + sup + ";");
                for (String f : faces) look("", "L" + f + ";");
            }

            // 嵌套类自己的访问标志不准，protected / private 写在这里
            @Override public void visitInnerClass(String name, String outer, String inner, int access) {
                if (name.equals(ROOT + me)) shown = inner != null && open(access);
            }

            @Override public FieldVisitor visitField(int access, String name, String d, String sig, Object value) {
                if (open(access)) look("." + name, d, sig);
                return null;
            }

            @Override public MethodVisitor visitMethod(int access, String name, String d, String sig, String[] thrown) {
                if (open(access)) look("." + name + "()", d, sig);
                return null;
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }
}
