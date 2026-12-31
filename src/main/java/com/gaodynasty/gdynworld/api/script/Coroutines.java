package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.co.CoTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * 启动不挂在执行者上的协程（服务端）。{@code starter} 里调一次返回 void 的 {@link Coroutine} 方法：
 * <pre>{@code Coroutines.launch(this, level, () -> cutscene(level, pos));}</pre>
 * 挂起在 {@code sleep} 的进时间轮，等事件、值、后台结果的只挂订阅，挂起期间不占每刻开销。拥有者决定它活多久、按哪个时钟：
 * <ul>
 *   <li>脚本实例：这份挂载摘掉（脚本卸下、宿主没了、热重载换掉）时取消；挂在 NPC、建筑脚本上的按 NPC 时钟；</li>
 *   <li>实体：死了、被移除时取消；卸载进区块时，{@code @Coroutine(persist = true)} 的存档、回来接着跑，其余取消；</li>
 *   <li>维度：一直跑；{@code persist = true} 的跟着存档。</li>
 * </ul>
 * 带键的同一个拥有者同一个键只跑一份：已经在跑就返回那一份（不再调 {@code starter}）。只能在服务端主线程上调。
 */
public final class Coroutines {
    private Coroutines() {}

    public record Info(String source, String key, Task.State status, String waiting, long ticks,
                       java.util.List<String> stack, int children, long resumes, long runNanos, long allocatedBytes,
                       long id,long parentId,long ageTicks,long timerTicks,String host,String dimension) {}

    /** Active scheduler jobs only. Timings are inclusive, not total server thread time. */
    public record Usage(int jobs, int listeners, long resumes, long runNanos, long allocatedBytes) {}

    public static java.util.Map<String,Usage> usage() {
        return summarize(active(), listenerCounts());
    }

    public static java.util.Map<String,Usage> summarize(java.util.List<Info> tasks,
                                                        java.util.Map<String,Integer> subscriptions) {
        var out = new java.util.TreeMap<String,Usage>();
        subscriptions.forEach((id,n) -> out.put(id,new Usage(0,n,0,0,0)));
        for (Info t : tasks) {
            Usage prev = out.getOrDefault(t.source(),new Usage(0,0,0,0,0));
            long bytes = prev.allocatedBytes() < 0 || t.allocatedBytes() < 0
                    ? -1 : prev.allocatedBytes() + t.allocatedBytes();
            out.put(t.source(),new Usage(prev.jobs()+1,prev.listeners(),prev.resumes()+t.resumes(),
                    prev.runNanos()+t.runNanos(),bytes));
        }
        return java.util.Collections.unmodifiableMap(out);
    }

    /** Immutable diagnostics, taken on the server thread. */
    public static java.util.List<Info> active() { return CoTask.diagnostics(false); }

    public static CoScope scope(Entity owner) {
        return new CoScope(body -> launch(owner,body), supplier -> async(owner,supplier));
    }
    public static CoScope scope(ServerLevel level) {
        return new CoScope(body -> start(level,level,null,body), supplier -> async(level,supplier));
    }
    public static CoScope scope(ScriptBase owner, ServerLevel level) {
        return new CoScope(body -> launch(owner,level,body), supplier -> async(owner,level,supplier));
    }

    /** Start a transient, typed task. The supplier must invoke one @Coroutine method directly. */
    public static <T> Task<T> async(ServerLevel level, java.util.function.Supplier<T> body) {
        return CoTask.async(level, level, body, false);
    }

    public static <T> Task<T> async(Entity owner, java.util.function.Supplier<T> body) {
        return CoTask.async(owner, (ServerLevel) owner.level(), body, false);
    }

    public static <T> Task<T> async(ScriptBase owner, ServerLevel level, java.util.function.Supplier<T> body) {
        return CoTask.async(owner, level, body, false);
    }

    public static Job launch(ScriptBase owner, ServerLevel level, Runnable starter) {
        return start(owner, level, null, starter);
    }

    public static Job launch(ScriptBase owner, ServerLevel level, String key, Runnable starter) {
        return start(owner, level, key, starter);
    }

    public static Job launch(Entity owner, Runnable starter) {
        return start(owner, (ServerLevel) owner.level(), null, starter);
    }

    /** 跟着实体；可以存档（方法标 {@code persist = true}）。 */
    public static Job launch(Entity owner, String key, Runnable starter) {
        return start(owner, (ServerLevel) owner.level(), key, starter);
    }

    /** 跟着维度；可以存档（方法标 {@code persist = true}）。 */
    public static Job launch(ServerLevel level, String key, Runnable starter) {
        return start(level, level, key, starter);
    }

    /** 这个拥有者这个键正在跑的那一份；没有返回 null。 */
    @Nullable
    public static Job running(Object owner, String key) {
        return CoTask.find(owner, key, false);
    }

    private static Job start(Object owner, ServerLevel level, @Nullable String key, Runnable starter) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Coroutines.launch must be called on the server thread");
        return CoTask.launch(owner, level, key, starter, false);
    }

    /** Script-owned Signal subscriptions by source ID, sampled only on request. */
    public static java.util.Map<String,Integer> listenerCounts() {
        return com.gaodynasty.gdynworld.internal.co.Signals.listenerCounts(false);
    }
}
