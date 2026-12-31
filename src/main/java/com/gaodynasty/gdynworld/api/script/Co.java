package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.co.CoFrame;
import com.gaodynasty.gdynworld.internal.exec.Behavior;

import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * 协程的挂起函数，只能在 {@link Coroutine} 方法里调（编译时改写成状态机的挂起点）。{@code import static ...Co.*;} 之后直接写。
 * <p>
 * 挂在 NPC、建筑、玩家身上的协程（行为树节点）按执行器的刻走：执行器暂停（NPC 时钟停、被更急的分支抢走）时不数刻。
 * {@link Coroutines#launch} 的协程按拥有者的时钟（NPC、建筑是 NPC 时钟，其余是游戏刻），挂起期间不占每刻开销。
 */
public final class Co {
    private Co() {}

    /** 让出这一刻，下一刻接着走（Java 里 {@code yield} 是保留字，所以叫这个名字）。 */
    public static void nextTick() {
        CoFrame.armed().request(CoFrame.Kind.TICK, null, 0);
    }

    /** 等 {@code ticks} 刻。 */
    public static void sleep(int ticks) {
        CoFrame.armed().request(CoFrame.Kind.SLEEP, null, Math.max(0, ticks));
    }

    /** 每刻判断一次，成立了再往下走（已经成立就不等）。 */
    public static void waitUntil(BooleanSupplier condition) {
        CoFrame.armed().request(CoFrame.Kind.POLL, condition, -1);
    }

    /** 值变了才判断（不轮询），成立时返回当时的值（已经成立就不等）。 */
    public static <T> T waitUntil(Cell<T> cell, Predicate<? super T> condition) {
        CoFrame.armed().request(CoFrame.Kind.CELL, new Object[]{cell, condition}, -1);
        return null;
    }

    /** 跑一个子行为直到结束：失败抛 {@link CoFailed}。只能在行为树协程里用（{@code launch} 的协程没有执行者）。 */
    public static void await(Behavior<?> child) {
        CoFrame.armed().request(CoFrame.Kind.NODE, child, 0);
    }

    /** 等下一次事件，返回事件的值。 */
    public static <T> T await(Signal<T> signal) {
        CoFrame.armed().request(CoFrame.Kind.SIGNAL, signal, -1);
        return null;
    }

    /** 最多等 {@code timeout} 刻的下一次事件，超时返回 null。 */
    public static <T> T await(Signal<T> signal, int timeout) {
        CoFrame.armed().request(CoFrame.Kind.SIGNAL, signal, Math.max(0, timeout));
        return null;
    }

    /** 等后台结果（{@code Async.run}、计算线程），结果交回主线程再往下走；后台出错抛 {@link CoFailed}。 */
    public static <T> T await(CompletableFuture<T> future) {
        CoFrame.armed().request(CoFrame.Kind.FUTURE, future, 0);
        return null;
    }

    /** Suspend for pure computation on a detached snapshot. Cancellation discards late results. */
    public static <T> T compute(Supplier<T> work) {
        CoFrame.armed().request(CoFrame.Kind.FUTURE, Workers.async(work), 0);
        return null;
    }

    /** Blocking I/O runs outside the compute pool. Checked failures resume as CoFailed. */
    public static <T> T io(Callable<T> work) {
        CoFrame.armed().request(CoFrame.Kind.FUTURE, Workers.io(() -> {
            try { return work.call(); }
            catch (Exception e) { throw new CompletionException(e); }
        }), 0);
        return null;
    }

    /** Ordered parallel map. Only the list structure is copied; items must be detached snapshots. */
    public static <S,T> List<T> parallel(List<S> items, Function<? super S, ? extends T> solve) {
        CoFrame.armed().request(CoFrame.Kind.FUTURE, Async.mapLater(items, solve), 0);
        return null;
    }


    /** 等另一个 {@link Coroutines#launch} 的协程（或 {@code Gdyn.later}）结束。 */
    public static void await(Job job) {
        CoFrame.armed().request(CoFrame.Kind.JOB, job, 0);
    }

    /** The condition is checked immediately, then once per owner tick, including the deadline. */
    public static boolean waitUntil(BooleanSupplier condition, int timeout) {
        CoFrame.armed().request(CoFrame.Kind.POLL, condition, Math.max(0, timeout));
        return false;
    }

    public static <T> T waitUntil(Cell<T> cell, Predicate<? super T> condition, int timeout) {
        CoFrame.armed().request(CoFrame.Kind.CELL, new Object[]{cell, condition}, Math.max(0, timeout));
        return null;
    }

    /** A signal can carry null. Only a missing source denotes a timeout. */
    public record First(Signal<?> source, Object value) {
        public boolean timedOut() { return source == null; }
        public boolean is(Signal<?> signal) { return signal != null && source == signal; }
        @SuppressWarnings("unchecked") public <T> T get(Signal<T> signal) {
            if (!is(signal)) throw new IllegalStateException("A different signal won");
            return (T)value;
        }
    }

    public static First awaitAny(Signal<?>... signals) {
        CoFrame.armed().request(CoFrame.Kind.ANY, java.util.List.of(signals), -1);
        return null;
    }

    public static First awaitAny(int timeout, Signal<?>... signals) {
        CoFrame.armed().request(CoFrame.Kind.ANY, java.util.List.of(signals), Math.max(0, timeout));
        return null;
    }

    public static void awaitAll(Job... jobs) {
        CoFrame.armed().request(CoFrame.Kind.ALL, java.util.List.of(jobs), -1);
    }

    public static <T> T await(Task<T> task) {
        CoFrame.armed().request(CoFrame.Kind.VALUE, task, -1);
        return null;
    }

    /** Start one void coroutine under the current scheduled task. */
    public static Job launchChild(Runnable body) {
        return com.gaodynasty.gdynworld.internal.co.CoTask.child(body);
    }

    /** The supplier must directly invoke one value-returning coroutine. */
    @SuppressWarnings("unchecked")
    public static <T> Task<T> async(java.util.function.Supplier<T> body) {
        return (Task<T>)(Task<?>)com.gaodynasty.gdynworld.internal.co.CoTask.child(body::get);
    }

    /** Run a child within the parent's time budget. Timeout cancels the child including finally. */
    public static boolean withTimeout(int ticks, Runnable body) {
        CoFrame.armed().request(CoFrame.Kind.LIMIT, body, Math.max(0, ticks));
        return false;
    }

    public static <T extends AutoCloseable> T own(T resource) {
        return com.gaodynasty.gdynworld.internal.co.CoTask.own(resource);
    }
}
