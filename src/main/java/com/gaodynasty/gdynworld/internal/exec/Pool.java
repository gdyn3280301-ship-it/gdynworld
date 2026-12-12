package com.gaodynasty.gdynworld.internal.exec;

import java.util.ArrayDeque;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 对象池：节点的运行状态、寻路缓冲这类「每次开始都要一份、结束就没用」的东西反复用，不每次 new。
 * 只在服务端主线程用（不加锁）。{@code reset} 在放回时调，清掉上一次的引用（别让池子留着实体、路径）。
 * 池子满了多余的直接丢掉，由 GC 收。
 */
public final class Pool<T> {
    private final ArrayDeque<T> free = new ArrayDeque<>();
    private final Supplier<T> factory;
    private final Consumer<T> reset;
    private final int max;
    private int created;

    public Pool(Supplier<T> factory, Consumer<T> reset, int max) {
        this.factory = factory;
        this.reset = reset;
        this.max = max;
    }

    public T acquire() {
        T t = free.pollFirst();
        if (t == null) {
            created++;
            t = factory.get();
        }
        return t;
    }

    public void release(T t) {
        reset.accept(t);
        if (free.size() < max) {
            free.addFirst(t);
        }
    }

    /** 闲着的个数（采样用）。 */
    public int idle() {
        return free.size();
    }

    /** 一共新建过多少个（采样用：稳定以后不该再涨）。 */
    public int created() {
        return created;
    }
}
