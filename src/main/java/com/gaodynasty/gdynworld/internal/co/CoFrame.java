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
    public enum Kind { TICK, SLEEP, POLL, CELL, NODE, SIGNAL, FUTURE, JOB }

    static final int PERSIST = 1;
    static final int RESTART = 2;
    static final int STATIC = 4;

    /** 正在跑的帧（挂起函数靠它找到自己的帧）。 */
    private static final ThreadLocal<CoFrame> CURRENT = new ThreadLocal<>();

    final CoBody body;
    /** {@code 类名#方法名描述符}（存档、日志用）。 */
    final String method;
    /** 形状哈希（挂起点和每个点的局部变量类型）：热重载、读档时对得上才接着跑。 */
    final long shape;
    final int flags;
    int state;
    final Object[] refs;
    final long[] prims;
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
    public void arm(int state) {
        if (CURRENT.get() != this) throw new IllegalStateException("coroutine frame " + method + " is not running");
        armed = true;
    }

    public void suspendAt(int state) {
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

    public void launch() {
        CoTask.claim(this);
    }

    // ---- 驱动 ----

    /** 跑到下一个挂起点或结束：返回 true 表示挂起了。异常原样抛出。 */
    boolean step() {
        if (initRefs == null) {
            initRefs = refs.clone();
            initPrims = prims.clone();
        }
        CoFrame prev = CURRENT.get();
        CURRENT.set(this);
        suspending = false;
        armed = false;
        try {
            body.run(this);
        } finally {
            CURRENT.set(prev);
            armed = false;
        }
        return suspending;
    }

    /** 用最初的参数从头再来（行为树里同一个节点重新开始时）。 */
    void restart() {
        if (initRefs != null) {
            System.arraycopy(initRefs, 0, refs, 0, refs.length);
            System.arraycopy(initPrims, 0, prims, 0, prims.length);
        }
        state = 0;
        kind = null;
        arg = null;
        result = null;
        failure = null;
        cancelled = false;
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
        initRefs = refs0.clone();
        initPrims = prims0.clone();
    }
}
