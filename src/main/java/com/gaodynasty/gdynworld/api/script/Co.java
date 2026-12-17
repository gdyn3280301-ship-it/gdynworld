package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.co.CoFrame;
import com.gaodynasty.gdynworld.internal.exec.Behavior;

import java.util.concurrent.CompletableFuture;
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
        CoFrame.armed().request(CoFrame.Kind.POLL, condition, 0);
    }

    /** 值变了才判断（不轮询），成立时返回当时的值（已经成立就不等）。 */
    public static <T> T waitUntil(Cell<T> cell, Predicate<? super T> condition) {
        CoFrame.armed().request(CoFrame.Kind.CELL, new Object[]{cell, condition}, 0);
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

    /** 等另一个 {@link Coroutines#launch} 的协程（或 {@code Gdyn.later}）结束。 */
    public static void await(Job job) {
        CoFrame.armed().request(CoFrame.Kind.JOB, job, 0);
    }
}
