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

    private static final ThreadLocal<java.util.LinkedHashSet<Cell<?>>> READS = new ThreadLocal<>();
    private static final java.util.concurrent.atomic.AtomicInteger TRACKING = new java.util.concurrent.atomic.AtomicInteger();

    final void readDependency() {
        if (TRACKING.get()==0) return;
        var reads=READS.get();
        if (reads!=null) reads.add(this);
    }

    public T get() {
        readDependency();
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

    /** Pure, synchronous calculation. Automatically follows get/getInt/getLong/getDouble
     * reads, including branch changes. External world reads require an explicit cell. */
    public static <R> Cell<R> auto(String name, Supplier<R> compute) {
        return new Computed<>(name, Objects.requireNonNull(compute), null);
    }

    private static final class Computed<R> extends Cell<R> {
        private final Supplier<R> compute;
        private Cell<?>[] deps;
        private final Observed<R> observer;
        private final boolean automatic;
        private final String label;
        private boolean refreshing;
        private static final ThreadLocal<java.util.ArrayDeque<String>> PATH =
                ThreadLocal.withInitial(java.util.ArrayDeque::new);
        private long[] seen;
        private boolean fresh;

        Computed(String name, Supplier<R> compute, Cell<?>[] deps) {
            this(name,compute,deps,new Observed<>(name));
        }

        private Computed(String name, Supplier<R> compute, Cell<?>[] deps, Observed<R> raw) {
            super(name, null, raw);
            this.label=String.valueOf(name);
            this.compute = compute;
            this.automatic = deps==null;
            this.observer = raw;
            this.deps = automatic ? new Cell<?>[0] : deps.clone();
            this.seen = new long[this.deps.length];
            raw.cell = this;
        }

        private static final class Observed<V> extends Signal<V> {
            private Computed<V> cell;
            private Subscription[] links;

            Observed(String name) { super(name); }

            @Override void add(Sub<V> sub) {
                if (!listened()) {
                    cell.refresh();
                    bind(cell.deps);
                }
                super.add(sub);
            }

            private void bind(Cell<?>[] deps) {
                Subscription[] next=new Subscription[deps.length];
                try {
                    for (int i=0;i<deps.length;i++)
                        next[i]=deps[i].changes().subscribe(Integer.MIN_VALUE,v -> cell.refresh(),null);
                } catch (RuntimeException | Error failure) {
                    for (var link:next) if (link!=null) link.close();
                    throw failure;
                }
                unlink();
                links=next;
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
            if (refreshing) throw new IllegalStateException("Circular cell dependency: "
                    +String.join(" -> ",PATH.get())+" -> "+label);
            refreshing=true;
            R result;
            try {
                boolean stale=!fresh;
                for (int i=0;i<deps.length && !stale;i++) stale=deps[i].version()!=seen[i];
                ScriptProfile.event(ScriptProfile.Metric.CELL,!stale);
                if (!stale) return;
                fresh=false;
                var path=PATH.get();
                path.addLast(label);
                try {
                    if (automatic) {
                        var previous=READS.get();
                        var reads=new java.util.LinkedHashSet<Cell<?>>();
                        TRACKING.incrementAndGet();
                        READS.set(reads);
                        try { result=compute.get(); }
                        finally {
                            if (previous==null) READS.remove(); else READS.set(previous);
                            TRACKING.decrementAndGet();
                        }
                        Cell<?>[] next=reads.toArray(Cell<?>[]::new);
                        if (!java.util.Arrays.equals(next,deps)) {
                            if (observer.listened()) observer.bind(next);
                            deps=next;
                            seen=new long[next.length];
                        }
                        for (int i=0;i<deps.length;i++) seen[i]=deps[i].version();
                    } else {
                        for (int i=0;i<deps.length;i++) seen[i]=deps[i].version();
                        result=compute.get();
                    }
                    fresh=true;
                } finally { path.removeLast(); }
            } finally { refreshing=false; }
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
