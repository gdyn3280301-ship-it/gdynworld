package com.gaodynasty.gdynworld.internal.script;

import org.objectweb.asm.*;
import java.util.*;

/** Runtime library introspection. Call on the owning game thread only. */
public final class ScriptDiagnostics {
    private ScriptDiagnostics() {}
    public record Symbol(String source,String type,String name,String descriptor,String generic,int line) {}
    private record Member(String type,String name,String descriptor,String generic,int line) {}
    // Identity keys (byte arrays) disappear when the library releases the generation.
    private static final Map<byte[],List<Member>> cache=Collections.synchronizedMap(new WeakHashMap<>());

    public static Set<String> preview(String source) { return ScriptRuntime.library().preview(source); }
    public static List<Symbol> symbols(String query,int limit) {
        return ScriptRuntime.library().symbols(query,limit);
    }

    static List<Symbol> search(Map<String,Map<String,byte[]>> entries,String query,int limit) {
        if(limit<1 || limit>500) throw new IllegalArgumentException("Symbol limit outside 1..500");
        String needle=query.toLowerCase(Locale.ROOT);
        var result=new ArrayList<Symbol>();
        for(var entry:entries.entrySet()) for(byte[] bytes:entry.getValue().values()) {
            var members=cache.get(bytes);
            if(members==null) { members=index(bytes); cache.put(bytes,members); }
            for(Member m:members) {
                if(!needle.isEmpty() && !(m.type+"."+m.name).toLowerCase(Locale.ROOT).contains(needle)) continue;
                result.add(new Symbol(entry.getKey(),m.type,m.name,m.descriptor,m.generic,m.line));
                if(result.size()==limit) return List.copyOf(result);
            }
        }
        return List.copyOf(result);
    }

    private static List<Member> index(byte[] bytes) {
        var out=new ArrayList<Member>();
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            String type;
            @Override public void visit(int version,int access,String name,String signature,String parent,String[] interfaces) {
                type=name.replace('/','.');
                out.add(new Member(type,"",name,signature,0));
            }
            @Override public FieldVisitor visitField(int access,String name,String desc,String sig,Object constant) {
                if((access&Opcodes.ACC_SYNTHETIC)==0) out.add(new Member(type,name,desc,sig,0));
                return null;
            }
            @Override public MethodVisitor visitMethod(int access,String name,String desc,String sig,String[] exceptions) {
                if((access&(Opcodes.ACC_BRIDGE|Opcodes.ACC_SYNTHETIC))!=0 || name.equals("<clinit>")) return null;
                return new MethodVisitor(Opcodes.ASM9) {
                    int line;
                    @Override public void visitLineNumber(int n,Label start) { if(line==0) line=n; }
                    @Override public void visitEnd() { out.add(new Member(type,name,desc,sig,line)); }
                };
            }
        },ClassReader.SKIP_FRAMES);
        return List.copyOf(out);
    }
}
