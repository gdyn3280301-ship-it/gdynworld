package com.gaodynasty.gdynworld.internal.co;

import com.gaodynasty.gdynworld.api.script.CoCancelled;
import com.gaodynasty.gdynworld.internal.exec.Behavior;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/**
 * 一个协程的帧：状态号、跨挂起点的局部变量（引用按槽位进 {@link #refs}，基本类型按位进 {@link #prims}，不装箱）、
 * 这一次挂起要等什么、醒来时带回的结果。由 {@link CoTransform} 生成的代码读写，驱动它的是 {@link CoBehavior}（行为树节点）
 * 或 {@link CoTask}（调度器协程）。只在主线程上用。
 */
public final class CoFrame {
    public enum Kind { TICK, SLEEP, POLL, CELL, NODE, SIGNAL, FUTURE, JOB, ANY, ALL, LIMIT, VALUE }

    static final int PERSIST = 1;
    static final int RESTART = 2;
    static final int STATIC = 4;

    /** 正在跑的帧（挂起函数靠它找到自己的帧）。 */
    private static final ThreadLocal<CoFrame> CURRENT = new ThreadLocal<>();

    CoBody body;
    /** {@code 类名#方法名描述符}（存档、日志用）。 */
    final String method;
    /** 形状哈希（挂起点和每个点的局部变量类型）：热重载、读档时对得上才接着跑。 */
    long shape;
    final int flags;
    int state;
    Object[] refs;
    long[] prims;
    /** 第一次跑之前的参数（重新开始用）。 */
    @Nullable
    private Object[] initRefs;
    @Nullable
    private long[] initPrims;

    private boolean armed;
    private boolean suspending;
    @Nullable
    Kind kind;
    @Nullable
    Object arg;
    int ticks;
    @Nullable
    Object result;
    @Nullable
    Throwable failure;
    boolean cancelled;

    public CoFrame(CoBody body, String method, long shape, int locals, int flags) {
        this.body = body;
        this.method = method;
        this.shape = shape;
        this.flags = flags;
        this.refs = new Object[locals];
        this.prims = new long[locals];
    }

    // ---- 生成的代码调的 ----

    public void ref(int slot, Object v) {
        refs[slot] = v;
    }

    public Object ref(int slot) {
        return refs[slot];
    }

    public void prim(int slot, long v) {
        prims[slot] = v;
    }

    public long prim(int slot) {
        return prims[slot];
    }

    /** 存这一个挂起点的局部变量之前：别的点留下的引用清掉（不让死掉的对象被帧拉住，也不存进档）。 */
    public void clearRefs() {
        Arrays.fill(refs, null);
    }

    /** 挂起函数调用前：表示下一个调用是这个协程自己的挂起点（不是协程里调的普通方法里漏写的挂起）。 */
    private int sourceLine;
    public void arm(int state, int line) {
        sourceLine = line;
        if (CURRENT.get() != this) throw new IllegalStateException("coroutine frame " + method + " is not running");
        armed = true;
    }

    long checkpoint;
    public void suspendAt(int state,long checkpoint) {
        this.checkpoint=checkpoint;
        this.state = state;
        suspending = true;
    }

    /** 从挂起点醒来：取消了抛 {@link CoCancelled}，等的东西失败了抛它的异常，否则返回结果。 */
    public Object resume() {
        if (cancelled) throw CoCancelled.INSTANCE;
        Throwable f = failure;
        if (f != null) {
            failure = null;
            throw CoFrame.<RuntimeException>sneaky(f);
        }
        Object r = result;
        result = null;
        return r;
    }

    public int state() {
        return state;
    }

    public RuntimeException badState() {
        return new IllegalStateException("coroutine " + method + " has no state " + state);
    }

    @SuppressWarnings("unchecked")
    private static <E extends Throwable> E sneaky(Throwable t) throws E {
        throw (E) t;
    }

    /** {@code Co.*} 用：找到正在跑、而且刚刚 {@link #arm} 过的帧。 */
    public static CoFrame armed() {
        CoFrame f = CURRENT.get();
        if (f == null || !f.armed) {
            throw new IllegalStateException("Co.* can only be called directly inside a @Coroutine method (not in lambdas or helper methods)");
        }
        f.armed = false;
        return f;
    }

    public void request(Kind kind, @Nullable Object arg, int ticks) {
        this.kind = kind;
        this.arg = arg;
        this.ticks = ticks;
    }

    // ---- 改写后的工厂方法的出口 ----

    public Node node() {
        return new CoNode(this);
    }

    public Behavior<?> behavior() {
        return new CoBehavior<>(this);
    }

    private CoFrame caller, leaf, pending;
    private int depth;
    Object returned;
    CoDriver driver;

    public void complete(Object value) { returned = value; }

    public void launch() {
        CoFrame parent = CURRENT.get();
        if (parent == null || !parent.armed) { CoTask.claim(this); return; }
        parent.armed = false;
        if (parent.cancelled) throw CoCancelled.INSTANCE;
        if (parent.depth >= 128) throw new IllegalStateException("Coroutine nesting exceeds 128 calls");
        caller = parent;
        depth = parent.depth+1;
        driver = parent.driver;
        parent.pending = this;
    }

    static CoDriver currentDriver() {
        CoFrame frame = CURRENT.get();
        if (frame == null || frame.driver == null || frame.cancelled)
            throw new IllegalStateException("No running coroutine");
        return frame.driver;
    }

    boolean stale(java.util.function.Predicate<Class<?>> stale) {
        for (CoFrame c = leaf == null ? this : leaf; c != null; c = c.caller)
            if (stale.test(CoSaves.home(c.body))) return true;
        return false;
    }

    boolean nested() { return leaf != null; }

    java.util.List<String> stack() {
        var result = new java.util.ArrayList<String>();
        for (CoFrame cur = leaf == null ? this : leaf; cur != null; cur = cur.caller)
            result.add(cur.method+(cur.sourceLine > 0 ? ":"+cur.sourceLine : "")+" @"+cur.state);
        return java.util.List.copyOf(result);
    }

    // ---- 驱动 ----

    /** 跑到下一个挂起点或结束：返回 true 表示挂起了。异常原样抛出。 */
    boolean step() {
        if (initRefs == null) {
            initRefs = refs.clone();
            initPrims = prims.clone();
        }
        CoFrame prev = CURRENT.get();
        CoFrame cur = leaf == null ? this : leaf;
        leaf = null;
        if (cur != this) {
            cur.result = result; cur.failure = failure;
            result = null; failure = null;
        }
        int transitions = 0;
        try {
            for (;;) {
                CURRENT.set(cur);
                boolean cancelling = cancelled;
                cur.cancelled = cancelling;
                cur.suspending = cur.armed = false;
                cur.pending = null;
                Throwable error = null;
                try { cur.body.run(cur); }
                catch (Throwable e) { error = e; }
                cur.armed = false;
                if (error == null && cur.suspending && cancelled && !cancelling) continue;
                if (error == null && cur.suspending && !cancelled) {
                    if (cur.pending != null) {
                        if (++transitions > 1024) {
                            cur.failure = new IllegalStateException("Too many immediate coroutine calls");
                            continue;
                        }
                        cur = cur.pending;
                        cur.caller.pending = null;
                        continue;
                    }
                    if (cur != this) {
                        leaf = cur;
                        kind = cur.kind; arg = cur.arg; ticks = cur.ticks;
                    }
                    return true;
                }
                if (cur == this) {
                    if (error != null) throw CoFrame.<RuntimeException>sneaky(error);
                    return false;
                }
                cur.caller.result = cur.returned;
                cur.caller.failure = error;
                cur = cur.caller;
            }
        } finally {
            CURRENT.set(prev);
            armed = false;
        }
    }

    void restart() {
        if (initRefs != null) {
            System.arraycopy(initRefs, 0, refs, 0, refs.length);
            System.arraycopy(initPrims, 0, prims, 0, prims.length);
        }
        leaf = pending = null;
        returned = null;
        state = 0;
        kind = null;
        arg = null;
        result = null;
        failure = null;
        cancelled = false;
    }

    boolean retains(java.util.function.Predicate<Class<?>> stale) {
        return retains(refs,stale) || initRefs!=null && retains(initRefs,stale);
    }

    private static boolean retains(Object[] values,java.util.function.Predicate<Class<?>> stale) {
        var pending=new java.util.ArrayDeque<Object>();
        for (var value:values) if (value!=null) pending.add(value);
        if (pending.isEmpty()) return false;
        var seen=new java.util.IdentityHashMap<Object,Boolean>();
        while (!pending.isEmpty()) {
            Object v=pending.removeLast();
            if (seen.put(v,Boolean.TRUE)!=null) continue;
            Class<?> type=v instanceof Class<?> c ? c : v.getClass();
            while (type.isArray()) type=type.componentType();
            if (!type.isPrimitive() && stale.test(type) || v instanceof ClassLoader) return true;
            // Never iterate arbitrary script objects or unbounded user collections on reload.
            if (seen.size()+pending.size()>512) return true;
            if (v instanceof Object[] array) {
                if (array.length>512) return true;
                for (var x:array) if (x!=null) pending.add(x);
            } else if (v.getClass().getClassLoader()==null && v instanceof java.util.Collection<?> list) {
                if (list.size()>512) return true;
                for (var x:list) if (x!=null) pending.add(x);
            } else if (v.getClass().getClassLoader()==null && v instanceof java.util.Map<?,?> map) {
                if (map.size()>256) return true;
                for (var e:map.entrySet()) {
                    if (e.getKey()!=null) pending.add(e.getKey());
                    if (e.getValue()!=null) pending.add(e.getValue());
                }
            }
        }
        return false;
    }

    void migrate(CoStore.Target target) {
        int next=target.state(shape,state,checkpoint);
        if (next<0) throw new IllegalArgumentException("Incompatible coroutine frame");
        state=next;
        body=target.body();
        shape=target.shape();
        if (target.locals()!=refs.length) {
            refs=java.util.Arrays.copyOf(refs,target.locals());
            prims=java.util.Arrays.copyOf(prims,target.locals());
            if (initRefs!=null) initFrom(initRefs,initPrims);
        }
        sourceLine=0;
    }

    boolean started() {
        return initRefs != null;
    }

    @Nullable
    Object[] initRefs() {
        return initRefs;
    }

    @Nullable
    long[] initPrims() {
        return initPrims;
    }

    void initFrom(Object[] refs0, long[] prims0) {
        initRefs = java.util.Arrays.copyOf(refs0,refs.length);
        initPrims = java.util.Arrays.copyOf(prims0,prims.length);
    }
}
