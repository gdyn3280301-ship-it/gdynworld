package com.gaodynasty.gdynworld.internal.co;

import com.gaodynasty.gdynworld.api.script.Cell;
import com.gaodynasty.gdynworld.api.script.CoCancelled;
import com.gaodynasty.gdynworld.api.script.CoFailed;
import com.gaodynasty.gdynworld.api.script.Job;
import com.gaodynasty.gdynworld.api.script.Signal;
import com.gaodynasty.gdynworld.api.script.Subscription;
import com.mojang.logging.LogUtils;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * 两种协程（行为树节点、调度器协程）共用的推进逻辑：跑到挂起点，按挂起的种类登记等待；已经满足的等待不挂起、直接接着跑。
 * 计时（{@code nextTick}、{@code sleep}、超时）和子行为由子类管。
 */
abstract class CoDriver {
    static final Logger LOGGER = LogUtils.getLogger();
    static final String ERROR = "fail.gdynworld.coroutine_error";
    /** 客户端的主线程执行器（客户端初始化时设）。 */
    @Nullable
    static Executor clientMain;

    final CoFrame f;
    boolean finished;
    boolean failed;
    @Nullable
    String failReason;
    /** 这次等待的编号：等待换了以后，旧等待的回调作废。 */
    int waitId;
    @Nullable
    private Subscription sub;
    /** 等待的东西到了（事件、值、后台结果、另一个协程结束）。 */
    boolean woke;
    private static final com.sun.management.ThreadMXBean ALLOC = allocationCounter();

    private static com.sun.management.ThreadMXBean allocationCounter() {
        if (!Boolean.getBoolean("lordera.profileCoroutines")) return null;
        try {
            if (java.lang.management.ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean bean
                    && bean.isThreadAllocatedMemorySupported() && bean.isThreadAllocatedMemoryEnabled()) return bean;
        } catch (RuntimeException | LinkageError ignored) {}
        return null;
    }

    long allocated = ALLOC == null ? -1 : 0;
    long waitingSince, runNanos, resumes;
    private boolean executing;
    java.util.ArrayDeque<AutoCloseable> resources;
    private CoTask limited;

    final void releaseResources() {
        if (resources == null) return;
        while (!resources.isEmpty()) {
            try { resources.pop().close(); }
            catch (Exception e) { LOGGER.error("Coroutine resource cleanup failed for {}", f.method,e); }
        }
        resources = null;
    }

    final void timeout() {
        closeSub();
        if (f.kind == CoFrame.Kind.LIMIT && limited != null) {
            limited.cancel();
            limited = null;
        }
        f.result = switch (f.kind) {
            case POLL, LIMIT -> Boolean.FALSE;
            case ANY -> new com.gaodynasty.gdynworld.api.script.Co.First(null,null);
            default -> null;
        };
    }

    private void checkJob(Job job) {
        if (job instanceof com.gaodynasty.gdynworld.api.script.Task<?> task) {
            try { task.result(); } catch (RuntimeException e) { f.failure = e; }
        }
    }

    private void value(com.gaodynasty.gdynworld.api.script.Task<?> task) {
        try { f.result = task.result(); }
        catch (RuntimeException e) { f.failure = e; }
    }


    CoDriver(CoFrame f) {
        this.f = f;
        f.driver = this;
    }

    /** 跑到一个还没满足的等待为止。返回 true 表示还在跑。 */
    final boolean advance() {
        int immediate = 0;
        while (!finished) {
            boolean suspended;
            try {
                executing = true;
                long before = ALLOC == null ? -1 : ALLOC.getCurrentThreadAllocatedBytes();
                long start = System.nanoTime();
                try { suspended = f.step(); }
                finally {
                    runNanos += System.nanoTime() - start;
                    if (before >= 0) allocated += Math.max(0, ALLOC.getCurrentThreadAllocatedBytes() - before);
                    resumes++;
                    executing = false;
                }
            } catch (CoCancelled c) {
                end(false, null);
                return false;
            } catch (CoFailed e) {
                end(true, e.reason() != null ? e.reason() : ERROR);
                return false;
            } catch (Throwable t) {
                if (com.gaodynasty.gdynworld.api.script.ScriptFaults.record(f.body==null ? null : CoSaves.home(f.body),f.method,this instanceof CoTask task ? task.owner : null,t)) LOGGER.error("Coroutine {} failed", f.method, t);
                end(true, ERROR);
                return false;
            }
            if (!suspended || f.cancelled) {
                end(false, null);
                return false;
            }
            woke = false;
            waitId++;
            if (++immediate > 1024) {
                LOGGER.error("Too many immediate waits at {}", f.method);
                cancelFrame();
                return false;
            }
            if (!rearrange()) return true;
        }
        return false;
    }

    /** 重新登记当前帧上记着的等待（热重载搬到新类以后）。返回 true 表示已经满足。 */
    final boolean rearrange() {
        try {
            return arrange();
        } catch (RuntimeException e) {
            closeSub();
            // 交回挂起点，让脚本的 catch / finally 和正常收尾都能执行。
            f.failure = e;
            return true;
        }
    }

    /** 按这次挂起登记等待。返回 true 表示已经满足（结果放好了），接着跑。 */
    private boolean arrange() {
        CoFrame.Kind k = f.kind;
        if (k == null) throw new IllegalStateException("coroutine " + f.method + " suspended without a request");
        if (this instanceof CoTask t) waitingSince = t.now();
        switch (k) {
            case ANY -> {
                var sources = (java.util.List<?>) f.arg;
                if (sources.isEmpty()) throw new IllegalArgumentException("awaitAny requires a signal");
                if (f.ticks == 0) { timeout(); return true; }
                var group = new java.util.ArrayList<Subscription>();
                sub = () -> group.forEach(Subscription::close);
                int id = waitId;
                for (Object item : sources) {
                    Signal<?> source = (Signal<?>) item;
                    group.add(source.once(v -> {
                        if (id != waitId || woke || finished) return;
                        closeSub();
                        wake(new com.gaodynasty.gdynworld.api.script.Co.First(source, v));
                    }));
                }
                return schedule();
            }
            case ALL -> {
                var jobs = (java.util.List<?>) f.arg;
                int id = waitId;
                var group = new java.util.ArrayList<Subscription>();
                sub = () -> group.forEach(Subscription::close);
                int[] left = {0};
                for (Object item : jobs) {
                    Job job = (Job)item;
                    if (job == this) throw new IllegalArgumentException("Cannot await self");
                    if (job.done()) { checkJob(job); continue; }
                    left[0]++;
                    group.add(job.finished().once(v -> {
                        if (id != waitId || woke || finished) return;
                        checkJob(job);
                        if (--left[0] == 0) { closeSub(); wake(null); }
                    }));
                }
                if (left[0] == 0) { closeSub(); return true; }
                return false;
            }
            case VALUE -> {
                var task = (com.gaodynasty.gdynworld.api.script.Task<?>)f.arg;
                if (task == this) throw new IllegalArgumentException("Cannot await self");
                if (task.done()) { value(task); return true; }
                int id = waitId;
                sub = task.finished().once(v -> {
                    if (id != waitId || woke || finished) return;
                    value(task);
                    woke = true;
                    onWake();
                });
                return false;
            }
            case LIMIT -> {
                if (!(this instanceof CoTask t)) throw new IllegalStateException("withTimeout requires a scheduled coroutine");
                if (f.ticks == 0) { timeout(); return true; }
                limited = t.spawn((Runnable)f.arg);
                if (limited.done()) { checkJob(limited); limited = null; f.result = true; return true; }
                int id = waitId;
                sub = limited.finished().once(v -> {
                    if (id != waitId || woke || finished) return;
                    checkJob(v);
                    limited = null;
                    wake(true);
                });
                return schedule();
            }
            case POLL -> {
                if (((BooleanSupplier) f.arg).getAsBoolean()) {
                    f.result = true;
                    return true;
                }
                if (f.ticks == 0) { timeout(); return true; }
                return schedule();
            }
            case CELL -> {
                Object[] a = (Object[]) f.arg;
                @SuppressWarnings("unchecked") Cell<Object> cell = (Cell<Object>) a[0];
                @SuppressWarnings("unchecked") Predicate<Object> p = (Predicate<Object>) a[1];
                Object v = cell.get();
                if (p.test(v)) {
                    f.result = v;
                    return true;
                }
                if (f.ticks == 0) { timeout(); return true; }
                int id = waitId;
                sub = cell.changes().on(nv -> {
                    if (id != waitId || woke) return;
                    try {
                        if (!p.test(nv)) return;
                    } catch (RuntimeException e) {
                        f.failure = e;
                    }
                    closeSub();
                    wake(nv);
                });
                return schedule();
            }
            case SIGNAL -> {
                if (f.ticks == 0) { timeout(); return true; }
                @SuppressWarnings("unchecked") Signal<Object> s = (Signal<Object>) f.arg;
                int id = waitId;
                sub = s.once(v -> {
                    if (id == waitId && !woke) wake(v);
                });
                return schedule();   // 超时由计时管
            }
            case FUTURE -> {
                CompletableFuture<?> fu = (CompletableFuture<?>) f.arg;
                if (fu.isDone()) {
                    take(fu);
                    return true;
                }
                int id = waitId;
                Executor main = Signals.onServerThread() ? com.gaodynasty.gdynworld.internal.concurrent.Workers::onServer : clientMain;
                if (main == null) throw new IllegalStateException("no main thread executor");
                var ref = new java.lang.ref.WeakReference<>(this);
                fu.whenComplete((v, err) -> main.execute(() -> {
                    var driver = ref.get();
                    if (driver == null || id != driver.waitId || driver.woke || driver.finished) return;
                    driver.take(fu);
                    driver.woke = true;
                    driver.onWake();
                }));
                return false;
            }
            case JOB -> {
                Job j = (Job) f.arg;
                if (j == this) throw new IllegalArgumentException("Cannot await self");
                if (j.done()) {
                    checkJob(j);
                    f.result = null;
                    return true;
                }
                int id = waitId;
                sub = j.finished().once(v -> {
                    if (id == waitId && !woke) { checkJob(j); wake(null); }
                });
                return false;
            }
            default -> {
                return schedule();
            }
        }
    }

    private void take(CompletableFuture<?> fu) {
        try {
            f.result = fu.join();
        } catch (CompletionException | java.util.concurrent.CancellationException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            LOGGER.warn("Coroutine {} awaited a failed future", f.method, cause);
            f.failure = new CoFailed(ERROR);
        }
    }

    final void wake(@Nullable Object value) {
        f.result = value;
        woke = true;
        onWake();
    }

    final void closeSub() {
        Subscription s = sub;
        sub = null;
        if (s != null) s.close();
    }

    /** 取消：撤掉等待，从挂起点抛取消（{@code finally} 都执行）。 */
    final void cancelFrame() {
        if (finished || f.cancelled) return;
        f.cancelled = true;
        if (executing) return;
        closeSub();
        waitId++;
        if (!f.started()) {
            end(false, null);
            return;
        }
        try {
            f.step();
        } catch (CoCancelled ignored) {
            // 正常
        } catch (Throwable t) {
            LOGGER.error("Coroutine {} failed while cancelling", f.method, t);
        }
        end(false, null);
    }

    private void end(boolean fail, @Nullable String reason) {
        if (finished) return;
        waitId++;
        closeSub();
        failed = fail;
        failReason = reason;
        finished = true;
        beforeRelease();
        releaseResources();
        onEnd();
    }

    /** 计时和子行为类的等待（子类决定怎么等）。返回 false：挂起。 */
    abstract boolean schedule();

    /** 等的东西到了（行为树节点等下一刻推进；调度器协程排到刻末接着跑）。 */
    abstract void onWake();

    void beforeRelease() {}
    void onEnd() {}
}
