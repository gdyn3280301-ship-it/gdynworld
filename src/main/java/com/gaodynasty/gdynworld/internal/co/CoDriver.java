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

    CoDriver(CoFrame f) {
        this.f = f;
    }

    /** 跑到一个还没满足的等待为止。返回 true 表示还在跑。 */
    final boolean advance() {
        while (true) {
            boolean suspended;
            try {
                suspended = f.step();
            } catch (CoCancelled c) {
                end(false, null);
                return false;
            } catch (CoFailed e) {
                end(true, e.reason() != null ? e.reason() : ERROR);
                return false;
            } catch (Throwable t) {
                LOGGER.error("Coroutine {} failed", f.method, t);
                end(true, ERROR);
                return false;
            }
            if (!suspended || f.cancelled) {
                end(false, null);
                return false;
            }
            woke = false;
            waitId++;
            if (!rearrange()) {
                return true;
            }
        }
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
        switch (k) {
            case POLL -> {
                if (((BooleanSupplier) f.arg).getAsBoolean()) {
                    f.result = null;
                    return true;
                }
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
                return false;
            }
            case SIGNAL -> {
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
                fu.whenComplete((v, err) -> main.execute(() -> {
                    if (id != waitId || woke || finished) return;
                    take(fu);
                    woke = true;
                    onWake();
                }));
                return false;
            }
            case JOB -> {
                Job j = (Job) f.arg;
                if (j.done()) {
                    f.result = null;
                    return true;
                }
                int id = waitId;
                sub = j.finished().once(v -> {
                    if (id == waitId && !woke) wake(null);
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
        if (finished) return;
        closeSub();
        waitId++;
        if (!f.started()) {
            end(false, null);
            return;
        }
        f.cancelled = true;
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
        closeSub();
        failed = fail;
        failReason = reason;
        finished = true;
        onEnd();
    }

    /** 计时和子行为类的等待（子类决定怎么等）。返回 false：挂起。 */
    abstract boolean schedule();

    /** 等的东西到了（行为树节点等下一刻推进；调度器协程排到刻末接着跑）。 */
    abstract void onWake();

    void onEnd() {}
}
