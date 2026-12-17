package com.gaodynasty.gdynworld.api.script;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * 有版本号的值：{@link #set} 改了（不相等）版本号加一，并在刻末通知 {@link #changes()}（同一刻改几次只通知一次）。
 * 协程可以 {@code Co.waitUntil(cell, v -> ...)}：值变了才判断，不轮询。
 * <p>
 * {@link #computed} 是惰性的派生值：读的时候按依赖的版本号判断要不要重算，没人读就不算。只在主线程上用。
 */
public class Cell<T> {
    private final Signal<T> raw;
    private final Signal<T> changes;
    private T value;
    private long version;

    public Cell(String name, T initial) {
        this.raw = new Signal<>(name);
        this.changes = raw.coalesce();
        this.value = initial;
    }

    public T get() {
        return value;
    }

    public long version() {
        return version;
    }

    /** 改值；和原来相等（{@code equals}）就什么也不做。 */
    public void set(T v) {
        if (Objects.equals(value, v)) return;
        value = v;
        version++;
        if (raw.listened()) raw.emit(v);
    }

    /** 值变了（刻末合并，带最新的值）。 */
    public Signal<T> changes() {
        return changes;
    }

    /** 派生值：依赖的任何一个版本号变了，下次读时重算。{@link #set} 不能用在派生值上。 */
    public static <R> Cell<R> computed(String name, Supplier<R> compute, Cell<?>... deps) {
        return new Computed<>(name, compute, deps);
    }

    private static final class Computed<R> extends Cell<R> {
        private final Supplier<R> compute;
        private final Cell<?>[] deps;
        private final long[] seen;
        private boolean fresh;

        Computed(String name, Supplier<R> compute, Cell<?>[] deps) {
            super(name, null);
            this.compute = compute;
            this.deps = deps.clone();
            this.seen = new long[deps.length];
            // 依赖变了：自己也算变了（重算后通知）
            for (Cell<?> d : this.deps) {
                d.changes().on(Integer.MIN_VALUE, v -> {
                    if (super.changes().listened()) refresh();
                });
            }
        }

        private void refresh() {
            boolean stale = !fresh;
            for (int i = 0; i < deps.length && !stale; i++) stale = deps[i].version() != seen[i];
            if (!stale) return;
            fresh = false;
            for (int i = 0; i < deps.length; i++) seen[i] = deps[i].version();
            R result = compute.get();
            fresh = true;
            super.set(result);
        }

        @Override
        public R get() {
            refresh();
            return super.get();
        }

        @Override
        public long version() {
            refresh();
            return super.version();
        }

        @Override
        public void set(R v) {
            throw new UnsupportedOperationException("computed cell");
        }
    }
}
