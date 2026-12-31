package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.script.ScriptClasses;
import java.util.*;

/** Thread-local, bounded diagnostics. Retains strings only, never classes, hosts or throwables. */
public final class ScriptFaults {
    private ScriptFaults() {}
    public record Fault(String source,String callback,String host,String location,String detail,long count) {}
    private record Key(String source,String callback,String location,String type) {}
    private static final ThreadLocal<LinkedHashMap<Key,Fault>> RECENT=ThreadLocal.withInitial(LinkedHashMap::new);
    public static List<Fault> snapshot() { return List.copyOf(RECENT.get().reversed().values()); }
    public static void clear() { RECENT.remove(); }
    private static String trim(String text) {
        return text.length()>300 ? text.substring(0,300) : text;
    }
    /** True for the first occurrence and powers of two thereafter. */
    public static boolean record(Class<?> type,String callback,Object host,Throwable error) {
        try {
            String source=type==null ? "?" : ScriptClasses.sourceOrClass(type);
            String who=ScriptClasses.describe(host);
            StringBuilder trace=new StringBuilder();
            for (var frame:error.getStackTrace()) {
                if (frame.getLineNumber()<0 || frame.getClassName().startsWith("java.")
                        || frame.getClassName().startsWith("com.gaodynasty.gdynworld.")) continue;
                if (!trace.isEmpty()) trace.append(" <- ");
                trace.append(frame.getFileName()).append(':').append(frame.getLineNumber()).append('#').append(frame.getMethodName());
                if (trace.length()>130) break;
            }
            Key key=new Key(trim(source),trim(callback),trim(trace.toString()),error.getClass().getName());
            var table=RECENT.get();
            var previous=table.remove(key);
            long n=previous==null ? 1 : previous.count()+1;
            table.put(key,new Fault(key.source,key.callback,trim(who),key.location,trim(error.toString()),n));
            if (table.size()>128) table.pollFirstEntry();
            return (n & (n-1))==0;
        } catch (RuntimeException | LinkageError ignored) { return true; }
    }
}
