package com.gaodynasty.gdynworld.internal.co;

import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicValue;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SimpleVerifier;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 编译后、装类前把 {@code @Coroutine} 方法改写成状态机（和 Kotlin 的挂起函数一个思路）：
 * <ol>
 *   <li>方法体搬到合成方法 {@code 名字$co$哈希(CoFrame)}，原方法只建帧、存参数、返回协程对象；</li>
 *   <li>每个 {@code Co.*} 调用（挂起点）后面：把这一点活着的局部变量存进帧（基本类型按位存，不装箱）→ 记状态号 → 返回；</li>
 *   <li>方法开头按状态号跳到对应的恢复标签：取回局部变量 → {@code resume()}（取消、失败从这里抛出，原来的 try/catch/finally 照常生效）。</li>
 * </ol>
 * 挂起点下面的操作数栈必须是空的（只剩挂起函数自己的参数），所以挂起调用不能在算了一半的表达式中间。
 * 局部变量的类型由 ASM 的类型推导得出（类继承关系从这一批编译结果、没重编的脚本和类路径读，不装类），活跃性自己算。
 */
public final class CoTransform {
    static final String CO = "com/gaodynasty/gdynworld/api/script/Co";
    static final String ANN = "Lcom/gaodynasty/gdynworld/api/script/Coroutine;";
    static final String FRAME = "com/gaodynasty/gdynworld/internal/co/CoFrame";
    static final String BODY = "com/gaodynasty/gdynworld/internal/co/CoBody";
    static final String NODE = "com/gaodynasty/gdynworld/internal/npc/ai/Node";
    static final String BEHAVIOR = "com/gaodynasty/gdynworld/internal/exec/Behavior";
    private static final byte[] MARK = "com/gaodynasty/gdynworld/api/script/Co".getBytes(StandardCharsets.UTF_8);

    /** 按内部名读类文件（这一批的、没重编的脚本、类路径）；找不到返回 null。 */
    public interface Classes {
        @Nullable
        byte[] bytes(String internalName);
        default boolean script(String name) { return true; }
    }

    private CoTransform() {}

    /** 合成方法名（由原方法名和描述符定，重载各自一个；存档、热重载按它找）。 */
    public static String bodyName(String name, String desc) {
        return name + "$co$" + Integer.toHexString(desc.hashCode());
    }

    /** 改写一个类。没有协程、也没有挂起调用时原样返回。错误按 {@code line N: ...} 追加到 {@code errors}。 */
    public static byte[] transform(byte[] in, Classes classes, List<String> errors) {
        if (!contains(in, MARK)) return in;
        ClassNode cn = new ClassNode();
        new ClassReader(in).accept(cn, ClassReader.SKIP_FRAMES);
        Hierarchy h = new Hierarchy(classes, cn);
        boolean changed = false;
        int before = errors.size();
        for (MethodNode m : List.copyOf(cn.methods)) {
            AnnotationNode ann = annotation(m);
            if (ann == null) {
                for (AbstractInsnNode i : m.instructions) {
                    if (isSuspend(i)) {
                        errors.add(at(i) + "Co." + ((MethodInsnNode) i).name
                                + " can only be called directly inside a @Coroutine method (not in lambdas, anonymous classes or helper methods)");
                        break;
                    }
                }
                continue;
            }
            if (transformMethod(cn, m, ann, h, errors)) changed = true;
        }
        if (!changed || errors.size() != before) return in;
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES) {
            @Override
            protected String getCommonSuperClass(String a, String b) {
                return h.common(a, b);
            }
        };
        cn.accept(cw);
        return cw.toByteArray();
    }

    private static boolean contains(byte[] hay, byte[] needle) {
        outer:
        for (int i = 0, n = hay.length - needle.length; i <= n; i++) {
            for (int j = 0; j < needle.length; j++) if (hay[i + j] != needle[j]) continue outer;
            return true;
        }
        return false;
    }

    @Nullable
    private static AnnotationNode annotation(MethodNode m) {
        if (m.invisibleAnnotations != null) for (AnnotationNode a : m.invisibleAnnotations) if (ANN.equals(a.desc)) return a;
        if (m.visibleAnnotations != null) for (AnnotationNode a : m.visibleAnnotations) if (ANN.equals(a.desc)) return a;
        return null;
    }

    private static boolean isSuspend(AbstractInsnNode i) {
        return i instanceof MethodInsnNode mi && CO.equals(mi.owner) && switch (mi.name) {
            case "sleep", "nextTick", "waitUntil", "await", "awaitAny", "awaitAll", "withTimeout", "compute", "parallel", "io" -> true;
            default -> false;
        };
    }

    private static String wrapper(Type t) {
        return switch (t.getSort()) {
            case Type.BOOLEAN -> "java/lang/Boolean";
            case Type.CHAR -> "java/lang/Character";
            case Type.INT -> "java/lang/Integer";
            case Type.BYTE -> "java/lang/Byte";
            case Type.SHORT -> "java/lang/Short";
            case Type.LONG -> "java/lang/Long";
            case Type.FLOAT -> "java/lang/Float";
            case Type.DOUBLE -> "java/lang/Double";
            default -> null;
        };
    }

    private static void unpack(InsnList out, Type t) {
        String box = wrapper(t);
        if (t.getSort() == Type.VOID) out.add(new InsnNode(Opcodes.POP));
        else if (box == null) out.add(new TypeInsnNode(Opcodes.CHECKCAST, t.getInternalName()));
        else {
            out.add(new TypeInsnNode(Opcodes.CHECKCAST, box));
            out.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, box, t.getClassName()+"Value", "()"+t.getDescriptor(), false));
        }
    }

    private static String at(AbstractInsnNode i) {
        for (AbstractInsnNode p = i; p != null; p = p.getPrevious()) {
            if (p instanceof LineNumberNode ln) return "line " + ln.line + ": ";
        }
        return "";
    }

    private static String line(MethodNode m) {
        for (AbstractInsnNode i : m.instructions) if (i instanceof LineNumberNode ln) return "line " + ln.line + ": ";
        return "";
    }

    // ---- 一个方法 ----

    private record Saved(int slot, Type type) {}

    private record Point(MethodInsnNode call, List<Saved> saved, List<Saved> operands, long key) {}

    private static boolean transformMethod(ClassNode cn, MethodNode m, AnnotationNode ann, Hierarchy h, List<String> errors) {
        String where = line(m) + "@Coroutine " + m.name + ": ";
        List<?> checkpoints = List.of();
        boolean persist = false;
        boolean restart = false;
        if (ann.values != null) {
            for (int i = 0; i + 1 < ann.values.size(); i += 2) {
                String k = (String) ann.values.get(i);
                Object v = ann.values.get(i + 1);
                if ("checkpoints".equals(k) && v instanceof List<?> names) checkpoints=names;
                if ("persist".equals(k)) persist = Boolean.TRUE.equals(v);
                if ("onReload".equals(k) && v instanceof String[] e) restart = "RESTART".equals(e[1]);
            }
        }
        boolean isStatic = (m.access & Opcodes.ACC_STATIC) != 0;
        Type ret = Type.getReturnType(m.desc);
        String rk = ret.getSort() == Type.VOID ? "V" : ret.getSort() == Type.OBJECT ? ret.getInternalName() : "?";
        if (m.name.startsWith("<")) {
            errors.add(where + "constructors cannot be coroutines");
            return false;
        }
        if ((m.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
            errors.add(where + "put @Coroutine on the method that has the body (it is not inherited by overrides)");
            return false;
        }
        if ((cn.access & Opcodes.ACC_INTERFACE) != 0) {
            errors.add(where + "coroutines cannot be declared in interfaces");
            return false;
        }
        if ((m.access & Opcodes.ACC_SYNCHRONIZED) != 0) {
            errors.add(where + "a coroutine cannot be synchronized");
            return false;
        }
        if (persist && !isStatic) {
            errors.add(where + "persist = true needs a static method (the instance is not saved)");
            return false;
        }
        if (persist && !rk.equals("V")) {
            errors.add(where + "persist = true only applies to void coroutines started by Coroutines.launch");
            return false;
        }
        for (AbstractInsnNode i : m.instructions) {
            int op = i.getOpcode();
            if (op == Opcodes.MONITORENTER || op == Opcodes.MONITOREXIT) {
                errors.add(at(i) + "cannot use synchronized blocks inside a coroutine");
                return false;
            }
            if (op == Opcodes.JSR || op == Opcodes.RET) {
                errors.add(where + "old-style subroutines are not supported");
                return false;
            }
        }

        // ---- 分析：类型、控制流、活跃性 ----
        AbstractInsnNode[] insns = m.instructions.toArray();
        int n = insns.length;
        @SuppressWarnings("unchecked") List<Integer>[] succ = new List[n];
        Analyzer<BasicValue> an = new Analyzer<>(new Verifier(h, cn)) {
            @Override
            protected void newControlFlowEdge(int insn, int successor) {
                edge(succ, insn, successor);
            }

            @Override
            protected boolean newControlFlowExceptionEdge(int insn, int successor) {
                edge(succ, insn, successor);
                return true;
            }
        };
        Frame<BasicValue>[] frames;
        try {
            frames = an.analyze(cn.name, m);
        } catch (AnalyzerException e) {
            errors.add((e.node != null ? at(e.node) : where) + "could not analyse coroutine " + m.name + ": " + e.getMessage());
            return false;
        }
        BitSet[] live = liveness(insns, succ, m.maxLocals);

        List<Point> points = new ArrayList<>();
        StringBuilder shapeKey = new StringBuilder(m.desc).append(persist).append(restart);
        int locals=m.maxLocals;
        int constructing=0;
        var labels=new java.util.HashSet<String>();
        for (int idx = 0; idx < n; idx++) {
            if (insns[idx].getOpcode()==Opcodes.NEW) constructing++;
            if (!(insns[idx] instanceof MethodInsnNode mi)) continue;
            if ("<init>".equals(mi.name) && constructing>0) constructing--;
            boolean helper = !isSuspend(mi) && h.helper(mi);
            if (!helper && !isSuspend(mi)) continue;
            if (persist && (helper || mi.name.equals("compute") || mi.name.equals("parallel") || mi.name.equals("io")
                    || mi.name.equals("awaitAny") || mi.name.equals("awaitAll")
                    || mi.name.equals("withTimeout") || Type.getReturnType(mi.desc).getSort() == Type.BOOLEAN)) {
                errors.add(at(mi) + "persistent coroutines cannot save a nested call or a composite wait");
                return false;
            }
            Frame<BasicValue> fr = frames[idx];
            if (fr == null) continue;   // 走不到的代码
            MethodInsnNode call = (MethodInsnNode) insns[idx];
            int argc = Type.getArgumentTypes(call.desc).length + (call.getOpcode()==Opcodes.INVOKESTATIC ? 0 : 1);
            if (constructing>0 || fr.getStackSize()<argc) {
                errors.add(at(call)+m.name+" cannot suspend while constructing an object. Evaluate "+call.name+" into a local before new.");
                return false;
            }
            List<Saved> saved = new ArrayList<>(), operands = new ArrayList<>();
            int slot=m.maxLocals;
            for (int k=0;k<fr.getStackSize()-argc;k++) {
                Type t=fr.getStack(k).getType();
                if (t==null || persist && !storable(h,t)) {
                    errors.add(at(call)+m.name+" cannot preserve expression operand "+(k+1)+" across "+call.name+"; assign the result to a local first");
                    return false;
                }
                operands.add(new Saved(slot,t));
                slot+=t.getSize();
            }
            locals=Math.max(locals,slot);
            String label=points.size()<checkpoints.size() ? checkpoints.get(points.size()).toString() : "";
            if (!checkpoints.isEmpty() && (label.isBlank() || !labels.add(label))) {
                errors.add(at(call)+m.name+" requires a distinct nonblank checkpoint for "+call.name+" (point "+(points.size()+1)+")");
                return false;
            }
            int start=shapeKey.length();
            shapeKey.append('|').append(label.length()).append(':').append(label).append(call.owner).append(call.name).append(call.desc);
            BitSet lv = live[idx];
            for (int s = lv.nextSetBit(0); s >= 0; s = lv.nextSetBit(s + 1)) {
                if (!isStatic && s == 0) continue;   // this 由 lambda 捕获
                BasicValue v = fr.getLocal(s);
                if (v == null || v.getType() == null) continue;
                Type t = v.getType();
                if (persist && !storable(h, t)) {
                    errors.add(at(call) + "a local variable of type " + t.getClassName() + " is alive across this suspension, "
                            + "but persist = true only allows primitives, String, UUID, enums, entities, BlockPos, Vec3, ResourceLocation, "
                            + "ItemStack, CompoundTag and ServerLevel");
                    return false;
                }
                saved.add(new Saved(s, t));
                shapeKey.append(':').append(s).append('=').append(t.getDescriptor());
            }
            for (Saved op:operands) shapeKey.append('@').append(op.slot).append('=').append(op.type.getDescriptor());
            saved.addAll(operands);
            long key=label.isEmpty() ? 0 : fnv(m.desc+persist+restart+shapeKey.substring(start));
            points.add(new Point(call,saved,operands,key));
        }
        long shape = fnv(shapeKey.toString());
        int flags = (persist ? CoFrame.PERSIST : 0) | (restart ? CoFrame.RESTART : 0) | (isStatic ? CoFrame.STATIC : 0);
        if (!checkpoints.isEmpty() && checkpoints.size()!=points.size()) {
            errors.add(where+"expected "+points.size()+" checkpoint names, found "+checkpoints.size());
            return false;
        }

        // 每个挂起点落在哪些 try 范围里（按原来的顺序算）
        Map<AbstractInsnNode, Integer> order = new IdentityHashMap<>();
        for (int i = 0; i < n; i++) order.put(insns[i], i);
        Map<TryCatchBlockNode, List<Integer>> covering = new IdentityHashMap<>();
        if (m.tryCatchBlocks != null) {
            for (TryCatchBlockNode tc : m.tryCatchBlocks) {
                int a = order.get(tc.start);
                int b = order.get(tc.end);
                for (int k = 0; k < points.size(); k++) {
                    int c = order.get(points.get(k).call);
                    if (a <= c && c < b) covering.computeIfAbsent(tc, x -> new ArrayList<>()).add(k);
                }
            }
        }

        // ---- 搬到合成方法 ----
        String original = m.name;
        String originalDesc = m.desc;
        String coName = bodyName(original, originalDesc);
        int fslot = isStatic ? 0 : 1;
        MethodNode factory = new MethodNode(m.access, original, originalDesc, m.signature,
                m.exceptions == null ? null : m.exceptions.toArray(new String[0]));
        factory.visibleAnnotations = m.visibleAnnotations;
        factory.invisibleAnnotations = m.invisibleAnnotations;
        factory.visibleParameterAnnotations = m.visibleParameterAnnotations;
        factory.invisibleParameterAnnotations = m.invisibleParameterAnnotations;
        factory.visibleAnnotableParameterCount = m.visibleAnnotableParameterCount;
        factory.invisibleAnnotableParameterCount = m.invisibleAnnotableParameterCount;
        factory.parameters = m.parameters;
        factory.annotationDefault = null;

        for (AbstractInsnNode i : insns) {
            if (i instanceof VarInsnNode v) v.var = map(v.var, fslot);
            else if (i instanceof IincInsnNode v) v.var = map(v.var, fslot);
        }
        if (m.localVariables != null) for (LocalVariableNode lv : m.localVariables) lv.index = map(lv.index, fslot);
        m.name = coName;
        m.desc = "(L" + FRAME + ";)V";
        m.signature = null;
        m.access = (m.access & (Opcodes.ACC_STATIC | Opcodes.ACC_STRICT)) | Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC;
        m.visibleAnnotations = null;
        m.invisibleAnnotations = null;
        m.visibleParameterAnnotations = null;
        m.invisibleParameterAnnotations = null;
        m.visibleAnnotableParameterCount = 0;
        m.invisibleAnnotableParameterCount = 0;
        m.visibleTypeAnnotations = null;
        m.invisibleTypeAnnotations = null;
        m.visibleLocalVariableAnnotations = null;
        m.invisibleLocalVariableAnnotations = null;
        m.parameters = null;
        m.maxLocals = locals + 1;

        for (AbstractInsnNode i : insns) {
            int op = i.getOpcode();
            if (op < Opcodes.IRETURN || op > Opcodes.ARETURN) continue;
            InsnList out = new InsnList();
            if (rk.equals(NODE) || rk.equals(BEHAVIOR)) out.add(new InsnNode(Opcodes.POP));
            else {
                String box = wrapper(ret);
                if (box != null) out.add(new MethodInsnNode(Opcodes.INVOKESTATIC,box,"valueOf",
                        "("+ret.getDescriptor()+")L"+box+";",false));
                out.add(new VarInsnNode(Opcodes.ALOAD, fslot));
                out.add(new InsnNode(Opcodes.SWAP));
                out.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "complete", "(Ljava/lang/Object;)V", false));
            }
            m.instructions.insertBefore(i,out);
            m.instructions.set(i,new InsnNode(Opcodes.RETURN));
        }

        LabelNode[] resume = new LabelNode[points.size()];
        LabelNode[] restoreStart = new LabelNode[points.size()];
        LabelNode[] restoreEnd = new LabelNode[points.size()];
        for (int k = 0; k < points.size(); k++) {
            Point p = points.get(k);
            int state = k + 1;
            InsnList pre = new InsnList();
            pre.add(new VarInsnNode(Opcodes.ALOAD, fslot));
            pre.add(push(state));
            int sourceLine = 0;
            for (var ins = p.call.getPrevious(); ins != null; ins = ins.getPrevious()) {
                if (ins instanceof org.objectweb.asm.tree.LineNumberNode line) {
                    sourceLine = line.line;
                    break;
                }
            }
            pre.add(push(sourceLine));
            pre.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "arm", "(II)V", false));
            m.instructions.insertBefore(p.call, pre);

            InsnList post = new InsnList();
            boolean voidCall = Type.getReturnType(p.call.desc).getSort() == Type.VOID;
            if (!voidCall) post.add(new InsnNode(Type.getReturnType(p.call.desc).getSize()==2 ? Opcodes.POP2 : Opcodes.POP));
            for (int i=p.operands.size()-1;i>=0;i--) {
                Saved op=p.operands.get(i);
                post.add(new VarInsnNode(op.type.getOpcode(Opcodes.ISTORE),map(op.slot,fslot)));
            }
            post.add(new VarInsnNode(Opcodes.ALOAD, fslot));
            post.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "clearRefs", "()V", false));
            for (Saved s : p.saved) save(post, fslot, s.slot, map(s.slot, fslot), s.type);
            post.add(new VarInsnNode(Opcodes.ALOAD, fslot));
            post.add(push(state));
            post.add(new LdcInsnNode(p.key));
            post.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "suspendAt", "(IJ)V", false));
            post.add(new InsnNode(Opcodes.RETURN));
            resume[k] = new LabelNode();
            restoreStart[k] = resume[k];
            post.add(resume[k]);
            for (Saved s : p.saved) restore(post, fslot, s.slot, map(s.slot, fslot), s.type);
            for (Saved op:p.operands)
                post.add(new VarInsnNode(op.type.getOpcode(Opcodes.ILOAD),map(op.slot,fslot)));
            restoreEnd[k] = new LabelNode();
            post.add(restoreEnd[k]);
            post.add(new VarInsnNode(Opcodes.ALOAD, fslot));
            post.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "resume", "()Ljava/lang/Object;", false));
            unpack(post,Type.getReturnType(p.call.desc));
            m.instructions.insert(p.call, post);
        }

        // 恢复变量那一段移出 try 范围（跳进来时别的局部还没取回，异常处理器不能从这里进）；resume() 留在里面
        if (!covering.isEmpty()) {
            List<TryCatchBlockNode> out = new ArrayList<>();
            for (TryCatchBlockNode tc : m.tryCatchBlocks) {
                List<Integer> ks = covering.get(tc);
                if (ks == null) {
                    out.add(tc);
                    continue;
                }
                LabelNode start = tc.start;
                for (int k : ks) {
                    out.add(new TryCatchBlockNode(start, restoreStart[k], tc.handler, tc.type));
                    start = restoreEnd[k];
                }
                out.add(new TryCatchBlockNode(start, tc.end, tc.handler, tc.type));
            }
            m.tryCatchBlocks = out;
        }

        // 入口：按状态号跳
        InsnList entry = new InsnList();
        LabelNode bad = new LabelNode();
        LabelNode first = new LabelNode();
        LabelNode[] targets = new LabelNode[points.size() + 1];
        targets[0] = first;
        System.arraycopy(resume, 0, targets, 1, resume.length);
        entry.add(new VarInsnNode(Opcodes.ALOAD, fslot));
        entry.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "state", "()I", false));
        entry.add(new TableSwitchInsnNode(0, points.size(), bad, targets));
        entry.add(bad);
        entry.add(new VarInsnNode(Opcodes.ALOAD, fslot));
        entry.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "badState", "()Ljava/lang/RuntimeException;", false));
        entry.add(new InsnNode(Opcodes.ATHROW));
        entry.add(first);
        Type[] args = Type.getArgumentTypes(originalDesc);
        int slot = isStatic ? 0 : 1;
        for (Type a : args) {
            restore(entry, fslot, slot, map(slot, fslot), a);
            slot += a.getSize();
        }
        m.instructions.insert(entry);

        // ---- 工厂：原方法 ----
        InsnList f = factory.instructions;
        f.add(new TypeInsnNode(Opcodes.NEW, FRAME));
        f.add(new InsnNode(Opcodes.DUP));
        Handle meta = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;"
                        + "Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false);
        Type sam = Type.getMethodType("(L" + FRAME + ";)V");
        if (isStatic) {
            f.add(new InvokeDynamicInsnNode("run", "()L" + BODY + ";", meta, sam,
                    new Handle(Opcodes.H_INVOKESTATIC, cn.name, coName, m.desc, false), sam));
        } else {
            f.add(new VarInsnNode(Opcodes.ALOAD, 0));
            f.add(new InvokeDynamicInsnNode("run", "(L" + cn.name + ";)L" + BODY + ";", meta, sam,
                    new Handle(Opcodes.H_INVOKESPECIAL, cn.name, coName, m.desc, false), sam));
        }
        f.add(new LdcInsnNode(cn.name.replace('/', '.') + "#" + original + originalDesc));
        f.add(new LdcInsnNode(shape));
        f.add(push(locals));
        f.add(push(flags));
        f.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, FRAME, "<init>", "(L" + BODY + ";Ljava/lang/String;JII)V", false));
        int tmp = isStatic ? 0 : 1;
        for (Type a : args) tmp += a.getSize();
        f.add(new VarInsnNode(Opcodes.ASTORE, tmp));
        slot = isStatic ? 0 : 1;
        for (Type a : args) {
            save(f, tmp, slot, slot, a);
            slot += a.getSize();
        }
        f.add(new VarInsnNode(Opcodes.ALOAD, tmp));
        switch (rk) {
            case "V" -> {
                f.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "launch", "()V", false));
                f.add(new InsnNode(Opcodes.RETURN));
            }
            case NODE -> {
                f.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "node", "()L" + NODE + ";", false));
                f.add(new InsnNode(Opcodes.ARETURN));
            }
            case BEHAVIOR -> {
                f.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "behavior", "()L" + BEHAVIOR + ";", false));
                f.add(new InsnNode(Opcodes.ARETURN));
            }
            default -> {
                f.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "launch", "()V", false));
                f.add(new InsnNode(switch(ret.getSort()) {
                    case Type.OBJECT, Type.ARRAY -> Opcodes.ACONST_NULL;
                    case Type.LONG -> Opcodes.LCONST_0;
                    case Type.FLOAT -> Opcodes.FCONST_0;
                    case Type.DOUBLE -> Opcodes.DCONST_0;
                    default -> Opcodes.ICONST_0;
                }));
                f.add(new InsnNode(ret.getOpcode(Opcodes.IRETURN)));
            }
        }
        factory.maxLocals = tmp + 1;
        factory.maxStack = 8;
        cn.methods.add(cn.methods.indexOf(m), factory);
        int access = Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC;
        cn.fields.add(new FieldNode(access, coName + "$shape", "J", null, shape));
        String keys=checkpoints.isEmpty() ? "" : points.stream().map(point->Long.toString(point.key)).collect(java.util.stream.Collectors.joining(","));
        cn.fields.add(new FieldNode(access,coName+"$keys","Ljava/lang/String;",null,keys));
        cn.fields.add(new FieldNode(access, coName + "$locals", "I", null, locals));
        return true;
    }

    private static int map(int var, int fslot) {
        return var < fslot ? var : var + 1;
    }

    private static AbstractInsnNode push(int v) {
        if (v >= -1 && v <= 5) return new InsnNode(Opcodes.ICONST_0 + v);
        if (v >= Byte.MIN_VALUE && v <= Byte.MAX_VALUE) return new IntInsnNode(Opcodes.BIPUSH, v);
        if (v >= Short.MIN_VALUE && v <= Short.MAX_VALUE) return new IntInsnNode(Opcodes.SIPUSH, v);
        return new LdcInsnNode(v);
    }

    /** 局部变量 {@code var} 存进帧的 {@code slot}。 */
    private static void save(InsnList out, int frameVar, int slot, int var, Type t) {
        out.add(new VarInsnNode(Opcodes.ALOAD, frameVar));
        out.add(push(slot));
        switch (t.getSort()) {
            case Type.BOOLEAN, Type.BYTE, Type.CHAR, Type.SHORT, Type.INT -> {
                out.add(new VarInsnNode(Opcodes.ILOAD, var));
                out.add(new InsnNode(Opcodes.I2L));
                out.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "prim", "(IJ)V", false));
            }
            case Type.FLOAT -> {
                out.add(new VarInsnNode(Opcodes.FLOAD, var));
                out.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Float", "floatToRawIntBits", "(F)I", false));
                out.add(new InsnNode(Opcodes.I2L));
                out.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "prim", "(IJ)V", false));
            }
            case Type.LONG -> {
                out.add(new VarInsnNode(Opcodes.LLOAD, var));
                out.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "prim", "(IJ)V", false));
            }
            case Type.DOUBLE -> {
                out.add(new VarInsnNode(Opcodes.DLOAD, var));
                out.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Double", "doubleToRawLongBits", "(D)J", false));
                out.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "prim", "(IJ)V", false));
            }
            default -> {
                out.add(new VarInsnNode(Opcodes.ALOAD, var));
                out.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "ref", "(ILjava/lang/Object;)V", false));
            }
        }
    }

    /** 帧的 {@code slot} 取回到局部变量 {@code var}。 */
    private static void restore(InsnList out, int frameVar, int slot, int var, Type t) {
        if (t.getSort() == Type.OBJECT && "null".equals(t.getInternalName())) {
            out.add(new InsnNode(Opcodes.ACONST_NULL));
            out.add(new VarInsnNode(Opcodes.ASTORE, var));
            return;
        }
        out.add(new VarInsnNode(Opcodes.ALOAD, frameVar));
        out.add(push(slot));
        switch (t.getSort()) {
            case Type.BOOLEAN, Type.BYTE, Type.CHAR, Type.SHORT, Type.INT -> {
                out.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "prim", "(I)J", false));
                out.add(new InsnNode(Opcodes.L2I));
                out.add(new VarInsnNode(Opcodes.ISTORE, var));
            }
            case Type.FLOAT -> {
                out.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "prim", "(I)J", false));
                out.add(new InsnNode(Opcodes.L2I));
                out.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Float", "intBitsToFloat", "(I)F", false));
                out.add(new VarInsnNode(Opcodes.FSTORE, var));
            }
            case Type.LONG -> {
                out.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "prim", "(I)J", false));
                out.add(new VarInsnNode(Opcodes.LSTORE, var));
            }
            case Type.DOUBLE -> {
                out.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "prim", "(I)J", false));
                out.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Double", "longBitsToDouble", "(J)D", false));
                out.add(new VarInsnNode(Opcodes.DSTORE, var));
            }
            default -> {
                out.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FRAME, "ref", "(I)Ljava/lang/Object;", false));
                String cast = t.getSort() == Type.ARRAY ? t.getDescriptor() : t.getInternalName();
                if (!"java/lang/Object".equals(cast)) out.add(new TypeInsnNode(Opcodes.CHECKCAST, cast));
                out.add(new VarInsnNode(Opcodes.ASTORE, var));
            }
        }
    }

    private static final Set<String> STORABLE = Set.of(
            "java/lang/String", "java/util/UUID", "java/lang/Integer", "java/lang/Long", "java/lang/Double", "java/lang/Float",
            "java/lang/Boolean", "java/lang/Short", "java/lang/Byte", "java/lang/Character",
            "net/minecraft/core/BlockPos", "net/minecraft/world/phys/Vec3", "net/minecraft/resources/ResourceLocation",
            "net/minecraft/world/item/ItemStack", "net/minecraft/nbt/CompoundTag", "net/minecraft/server/level/ServerLevel");

    private static boolean storable(Hierarchy h, Type t) {
        if (t.getSort() != Type.OBJECT) return t.getSort() != Type.ARRAY;
        String name = t.getInternalName();
        return "null".equals(name) || STORABLE.contains(name)
                || h.assignable("java/lang/Enum", name) || h.assignable("net/minecraft/world/entity/Entity", name);
    }

    private static long fnv(String s) {
        long x = 0xcbf29ce484222325L;
        for (int i = 0; i < s.length(); i++) {
            x ^= s.charAt(i);
            x *= 0x100000001b3L;
        }
        return x;
    }

    private static void edge(List<Integer>[] succ, int from, int to) {
        if (succ[from] == null) succ[from] = new ArrayList<>(2);
        succ[from].add(to);
    }

    /** 每条指令执行前活着的局部变量槽位。 */
    private static BitSet[] liveness(AbstractInsnNode[] insns, List<Integer>[] succ, int maxLocals) {
        int n = insns.length;
        BitSet[] in = new BitSet[n];
        for (int i = 0; i < n; i++) in[i] = new BitSet(maxLocals);
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int i = n - 1; i >= 0; i--) {
                BitSet out = new BitSet(maxLocals);
                if (succ[i] != null) for (int s : succ[i]) out.or(in[s]);
                AbstractInsnNode insn = insns[i];
                int op = insn.getOpcode();
                if (insn instanceof VarInsnNode v) {
                    if (op >= Opcodes.ISTORE && op <= Opcodes.ASTORE) out.clear(v.var);
                    else out.set(v.var);
                } else if (insn instanceof IincInsnNode v) {
                    out.set(v.var);
                }
                if (!out.equals(in[i])) {
                    in[i] = out;
                    changed = true;
                }
            }
        }
        return in;
    }

    // ---- 类继承关系（不装类） ----

    static final class Hierarchy {
        private record Info(@Nullable String sup, boolean itf, String[] interfaces) {}

        private final Classes classes;
        private final Map<String, Info> cache = new HashMap<>();

        private final Map<String, ClassNode> scripts = new HashMap<>();

        boolean helper(MethodInsnNode call) {
            if (call.name.startsWith("<") || call.owner.equals(CO)) return false;
            Type result = Type.getReturnType(call.desc);
            if (result.getSort() == Type.OBJECT && (NODE.equals(result.getInternalName())
                    || BEHAVIOR.equals(result.getInternalName()))) return false;
            String name = call.owner;
            while (name != null && (scripts.containsKey(name) || classes.script(name))) {
                ClassNode node = scripts.get(name);
                if (node == null) {
                    byte[] bytes = classes.bytes(name);
                    if (bytes == null) return false;
                    node = new ClassNode();
                    new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                    scripts.put(name,node);
                }
                for (MethodNode method : node.methods)
                    if (method.name.equals(call.name) && method.desc.equals(call.desc)) return annotation(method)!=null;
                name = node.superName;
            }
            return false;
        }

        Hierarchy(Classes classes, ClassNode self) {
            this.classes = classes;
            scripts.put(self.name,self);
            cache.put(self.name, new Info(self.superName, (self.access & Opcodes.ACC_INTERFACE) != 0,
                    self.interfaces.toArray(new String[0])));
        }

        @Nullable
        private Info info(String name) {
            if (cache.containsKey(name)) return cache.get(name);
            Info i = null;
            byte[] b = classes.bytes(name);
            if (b != null) {
                ClassReader r = new ClassReader(b);
                i = new Info(r.getSuperName(), (r.getAccess() & Opcodes.ACC_INTERFACE) != 0, r.getInterfaces());
            }
            cache.put(name, i);
            return i;
        }

        boolean known(String name) {
            return info(name) != null;
        }

        boolean isInterface(String name) {
            Info i = info(name);
            return i != null && i.itf;
        }

        @Nullable
        String superOf(String name) {
            Info i = info(name);
            return i == null ? "java/lang/Object".equals(name) ? null : "java/lang/Object" : i.sup;
        }

        /** {@code from} 能不能当 {@code to} 用。 */
        boolean assignable(String to, String from) {
            if (to.equals(from) || "java/lang/Object".equals(to)) return true;
            Info i = info(from);
            if (i == null) return false;
            if (i.sup != null && assignable(to, i.sup)) return true;
            for (String itf : i.interfaces) if (assignable(to, itf)) return true;
            return false;
        }

        String common(String a, String b) {
            if (assignable(a, b)) return a;
            if (assignable(b, a)) return b;
            if (isInterface(a) || isInterface(b)) return "java/lang/Object";
            String c = a;
            while (c != null && !assignable(c, b)) c = superOf(c);
            return c == null ? "java/lang/Object" : c;
        }
    }

    private static final class Verifier extends SimpleVerifier {
        private final Hierarchy h;

        Verifier(Hierarchy h, ClassNode cn) {
            super(Opcodes.ASM9, Type.getObjectType(cn.name), cn.superName == null ? null : Type.getObjectType(cn.superName),
                    cn.interfaces.stream().map(Type::getObjectType).toList(), (cn.access & Opcodes.ACC_INTERFACE) != 0);
            this.h = h;
        }

        @Override
        protected boolean isInterface(Type type) {
            return type.getSort() == Type.OBJECT && h.isInterface(type.getInternalName());
        }

        @Override
        protected Type getSuperClass(Type type) {
            if (type.getSort() == Type.ARRAY) return Type.getObjectType("java/lang/Object");
            String s = h.superOf(type.getInternalName());
            return s == null ? null : Type.getObjectType(s);
        }

        @Override
        protected boolean isAssignableFrom(Type to, Type from) {
            if (to.equals(from)) return true;
            if (to.getSort() == Type.OBJECT && "java/lang/Object".equals(to.getInternalName())) return true;
            if (to.getSort() == Type.ARRAY) {
                if (from.getSort() != Type.ARRAY || to.getDimensions() != from.getDimensions()) {
                    return from.getSort() == Type.ARRAY && to.getDimensions() < from.getDimensions()
                            && to.getElementType().getSort() == Type.OBJECT && "java/lang/Object".equals(to.getElementType().getInternalName());
                }
                Type te = to.getElementType();
                Type fe = from.getElementType();
                if (te.getSort() != Type.OBJECT || fe.getSort() != Type.OBJECT) return te.equals(fe);
                return isAssignableFrom(te, fe);
            }
            if (from.getSort() == Type.ARRAY) {
                String n = to.getInternalName();
                return "java/lang/Cloneable".equals(n) || "java/io/Serializable".equals(n);
            }
            if (to.getSort() != Type.OBJECT || from.getSort() != Type.OBJECT) return false;
            // 不认识的类（读不到类文件）放过，不因此报错
            if (!h.known(from.getInternalName())) return true;
            return h.assignable(to.getInternalName(), from.getInternalName());
        }

        @Override
        protected Class<?> getClass(Type type) {
            throw new UnsupportedOperationException("CoTransform does not load classes");
        }
    }
}
