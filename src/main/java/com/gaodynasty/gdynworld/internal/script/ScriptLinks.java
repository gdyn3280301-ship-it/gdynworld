package com.gaodynasty.gdynworld.internal.script;

import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Function;

/**
 * 编译好的脚本类之间接不接得上：引用的方法、字段还在不在，接口新加的方法实现了没有，是不是用了只对同包开放的东西。
 * 一批里有脚本没编过、留着旧版时，靠它判断旧版还能不能和别人的新版一起用。
 */
final class ScriptLinks {
    private record Ref(String owner, String member) {}

    private record Info(String name, int access, @Nullable String parent, List<String> interfaces, Map<String, Integer> members, Set<Ref> refs) {
        String pkg() {
            return name.substring(0, name.lastIndexOf('/') + 1);
        }
    }

    private record Found(Info in, int access) {}

    private static final Map<byte[], Info> CACHE = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Info UNKNOWN = new Info("", 0, null, List.of(), Map.of(), Set.of());

    /** 内部名 → 字节码；没有返回 null。 */
    private final Function<String, byte[]> classes;
    /** 是不是脚本类（内部名）。 */
    private final java.util.function.Predicate<String> script;
    private final Map<String, Info> infos = new HashMap<>();

    ScriptLinks(Function<String, byte[]> classes, java.util.function.Predicate<String> script) {
        this.classes = classes;
        this.script = script;
    }

    private Info info(String internal) {
        return infos.computeIfAbsent(internal, n -> {
            byte[] b = classes.apply(n);
            return b == null ? UNKNOWN : read(b);
        });
    }

    /** 沿父类和接口找一个成员。null = 确实没有；{@link #UNKNOWN} 里找到 = 有读不到的上级，说不准。 */
    @Nullable
    private Found find(String owner, String member) {
        Info i = info(owner);
        if (i == UNKNOWN) return new Found(UNKNOWN, 0);
        Integer a = i.members.get(member);
        if (a != null) return new Found(i, a);
        Found up = i.parent == null ? null : find(i.parent, member);
        if (up != null && up.in != UNKNOWN) return up;
        for (String s : i.interfaces) {
            Found f = find(s, member);
            // 几个接口都有时，要有方法体的那个
            if (f != null && (up == null || up.in == UNKNOWN || (up.access & Opcodes.ACC_ABSTRACT) != 0 && f.in != UNKNOWN)) up = f;
        }
        return up;
    }

    /** 这份类用到的、现在对不上的第一处：{有问题的脚本类（内部名）, 说明}；都对得上返回 null。 */
    @Nullable
    String[] broken(Map<String, byte[]> user) {
        for (byte[] b : user.values()) {
            Info u = read(b);
            for (Ref r : u.refs) {
                if (!script.test(r.owner)) continue;
                if (info(r.owner) == UNKNOWN) return new String[]{r.owner, r.owner.replace('/', '.')};
                if (r.member.isEmpty()) continue;
                Found f = find(r.owner, r.member);
                if (f == null || f.in != UNKNOWN && (f.access & Opcodes.ACC_PRIVATE) != 0 && !outer(f.in.name).equals(outer(u.name))) {
                    return new String[]{r.owner, r.owner.replace('/', '.') + "." + r.member.replaceAll("[(:].*", "")};
                }
            }
            if ((u.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE)) == 0) {
                String[] missing = unimplemented(u, u, new HashSet<>());
                if (missing != null) return missing;
            }
        }
        return null;
    }

    /** 具体类没实现脚本上级里的抽象方法。 */
    @Nullable
    private String[] unimplemented(Info u, Info at, Set<String> seen) {
        List<String> ups = new java.util.ArrayList<>(at.interfaces);
        if (at.parent != null) ups.add(at.parent);
        for (String s : ups) {
            if (!script.test(s) || !seen.add(s)) continue;
            Info i = info(s);
            for (var m : i.members.entrySet()) {
                if ((m.getValue() & Opcodes.ACC_ABSTRACT) == 0) continue;
                Found f = find(u.name, m.getKey());
                if (f != null && f.in != UNKNOWN && (f.access & Opcodes.ACC_ABSTRACT) != 0) return new String[]{s, s.replace('/', '.') + "." + m.getKey().replaceAll("\\(.*", "")};
            }
            String[] r = unimplemented(u, i, seen);
            if (r != null) return r;
        }
        return null;
    }

    /** 这份类用到了哪些同包里不公开的脚本类或成员：两边必须在同一个加载器里，不然运行时不让访问。返回类的内部名。 */
    Set<String> packagePrivate(Map<String, byte[]> user) {
        Set<String> out = new HashSet<>();
        for (byte[] b : user.values()) {
            Info u = read(b);
            for (Ref r : u.refs) {
                if (!script.test(r.owner)) continue;
                Info o = info(r.owner);
                if (o == UNKNOWN || !o.pkg().equals(u.pkg())) continue;
                if ((o.access & Opcodes.ACC_PUBLIC) == 0) out.add(o.name);
                if (r.member.isEmpty()) continue;
                Found f = find(r.owner, r.member);
                if (f != null && f.in != UNKNOWN && f.in.pkg().equals(u.pkg()) && script.test(f.in.name)
                        && (f.access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PRIVATE)) == 0) out.add(f.in.name);
            }
        }
        return out;
    }

    private static String outer(String name) {
        int d = name.indexOf('$', name.lastIndexOf('/') + 1);
        return d < 0 ? name : name.substring(0, d);
    }

    private static Info read(byte[] bytes) {
        Info old = CACHE.get(bytes);
        if (old != null) return old;
        Map<String, Integer> members = new HashMap<>();
        Set<Ref> refs = new HashSet<>();
        Object[] head = new Object[4];
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
                head[0] = name;
                head[1] = access;
                head[2] = superName;
                head[3] = interfaces == null ? List.of() : List.of(interfaces);
                if (superName != null) refs.add(new Ref(superName, ""));
                if (interfaces != null) for (String i : interfaces) refs.add(new Ref(i, ""));
            }

            @Override
            public FieldVisitor visitField(int access, String name, String desc, String signature, Object value) {
                members.put(name + ":" + desc, access);
                return null;
            }

            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                members.put(name + desc, access);
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitFieldInsn(int op, String owner, String n, String d) {
                        refs.add(new Ref(owner, n + ":" + d));
                    }

                    @Override
                    public void visitMethodInsn(int op, String owner, String n, String d, boolean itf) {
                        if (!owner.startsWith("[")) refs.add(new Ref(owner, n + d));
                    }

                    @Override
                    public void visitTypeInsn(int op, String type) {
                        if (!type.startsWith("[")) refs.add(new Ref(type, ""));
                    }

                    @Override
                    public void visitInvokeDynamicInsn(String n, String d, Handle bsm, Object... args) {
                        for (Object a : args) if (a instanceof Handle h) {
                            boolean field = h.getTag() <= Opcodes.H_PUTSTATIC;
                            refs.add(new Ref(h.getOwner(), h.getName() + (field ? ":" : "") + h.getDesc()));
                        }
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        @SuppressWarnings("unchecked")
        Info i = new Info((String) head[0], (int) head[1], (String) head[2], (List<String>) head[3], members, refs);
        CACHE.put(bytes, i);
        return i;
    }
}
