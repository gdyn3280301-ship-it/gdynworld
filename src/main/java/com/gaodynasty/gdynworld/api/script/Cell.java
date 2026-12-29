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
    private static final ThreadLocal<java.util.LinkedHashMap<Cell<?>,Object>> BATCH=new ThreadLocal<>();

    /** Writes are immediately readable. Only the outermost batch schedules change notifications.
     * Returns to the initial value are silent. Exceptions do not roll back already-visible writes. */
    public static void batch(Runnable edits) {
        Objects.requireNonNull(edits);
        if(BATCH.get()!=null) { edits.run(); return; }
        var pending=new java.util.LinkedHashMap<Cell<?>,Object>();
        BATCH.set(pending);
        try { edits.run(); }
        finally {
            BATCH.remove();
            pending.forEach((cell,initial)->cell.publish(initial));
        }
    }

    private void publish(Object initial) {
        if (raw.listened()) {
            T current = stored();
            if (!Objects.equals(initial, current)) raw.emit(current);
        }
    }

    T stored() { return value; }
    final boolean observed() { return raw.listened(); }
    final void primitiveChanged(T previous) {
        version++;
        if (!raw.listened()) return;
        var batch = BATCH.get();
        if (batch == null) raw.emit(stored());
        else if (!batch.containsKey(this)) batch.put(this, previous);
    }

    private final Signal<T> raw;
    private final Signal<T> changes;
    private T value;
    private long version;

    public Cell(String name, T initial) {
        this(name,initial,new Signal<>(name));
    }

    private Cell(String name, T initial, Signal<T> raw) {
        this.raw = raw;
        this.changes = raw.coalesce();
        this.value = initial;
    }

    public T update(java.util.function.UnaryOperator<T> change) {
        T next = change.apply(get());
        set(next);
        return next;
    }

    public <R> Cell<R> map(String name, java.util.function.Function<? super T, ? extends R> fn) {
        return computed(name, () -> fn.apply(get()), this);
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
        var batch=raw.listened()?BATCH.get():null;
        if(batch!=null && !batch.containsKey(this)) batch.put(this,value);
        value = v;
        version++;
        if (batch==null && raw.listened()) raw.emit(v);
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
            this(name,compute,deps,new Observed<>(name));
        }

        private Computed(String name, Supplier<R> compute, Cell<?>[] deps, Observed<R> raw) {
            super(name, null, raw);
            this.compute = compute;
            this.deps = deps.clone();
            this.seen = new long[deps.length];
            raw.cell = this;
        }

        private static final class Observed<V> extends Signal<V> {
            private Computed<V> cell;
            private Subscription[] links;

            Observed(String name) { super(name); }

            @Override void add(Sub<V> sub) {
                if (!listened()) {
                    cell.refresh();
                    links = new Subscription[cell.deps.length];
                    try {
                        for (int i = 0; i < links.length; i++)
                            links[i] = cell.deps[i].changes().subscribe(Integer.MIN_VALUE, v -> cell.refresh(), null);
                    } catch (RuntimeException | Error e) {
                        unlink();
                        throw e;
                    }
                }
                super.add(sub);
            }

            @Override void remove(Sub<V> sub) {
                super.remove(sub);
                if (!listened()) unlink();
            }

            private void unlink() {
                if (links == null) return;
                for (var link : links) if (link != null) link.close();
                links = null;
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
