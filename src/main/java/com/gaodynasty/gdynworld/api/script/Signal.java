package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.co.Signals;
import com.gaodynasty.gdynworld.internal.script.ScriptClasses;
import com.mojang.logging.LogUtils;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * 事件流：核心和脚本都可以发（{@link #emit}），谁都可以订阅（{@link #on}）。协程可以直接等它（{@code Co.await(signal)}）。
 * <ul>
 *   <li>订阅记下登记它的脚本类：热重载时只撤被换掉的脚本登记的；整套重载全撤。要跟着某一份挂载走（挂载摘掉就撤），
 *       在脚本里写 {@code own(signal.on(...))}。</li>
 *   <li>按优先级从高到低、同优先级按登记先后调；发送期间增删订阅，下一次发送才生效。发送时不分配、不复制。</li>
 *   <li>{@link #filter} / {@link #map} 只是包一层：订阅时把监听包好登记到原来的流上，发送时多一层函数调用。</li>
 *   <li>没人听时 {@link #listened} 为 false，发送方可以连事件对象都不造。</li>
 * </ul>
 * 只在主线程上发和订阅（服务端、客户端各自的主线程）。
 */
public class Signal<T> {
    private static final Logger LOGGER = LogUtils.getLogger();
    @SuppressWarnings("rawtypes")
    private static final Sub[] NONE = new Sub[0];

    private final String name;
    @SuppressWarnings("unchecked")
    private Sub<T>[] subs = NONE;

    public Signal(String name) {
        this.name = name;
    }

    public String name() {
        return name;
    }

    /** 订阅（优先级 0）。 */
    public Subscription on(Consumer<? super T> listener) {
        return on(0, listener);
    }

    /** 订阅，优先级高的先调。 */
    public Subscription on(int priority, Consumer<? super T> listener) {
        return subscribe(priority, listener, ScriptClasses.caller());
    }

    Subscription subscribe(int priority, Consumer<? super T> listener, @Nullable Class<?> owner) {
        Sub<T> s = new Sub<>(this, priority, listener, owner);
        add(s);
        return s;
    }

    /** 只收一次（收到就自动关掉）。 */
    public Subscription once(Consumer<? super T> listener) {
        Sub<T>[] holder = newHolder();
        Sub<T> s = new Sub<>(this, 0, v -> {
            holder[0].close();
            listener.accept(v);
        }, ScriptClasses.caller());
        holder[0] = s;
        add(s);
        return s;
    }

    @SuppressWarnings("unchecked")
    private static <T> Sub<T>[] newHolder() {
        return new Sub[1];
    }

    public boolean listened() {
        return subs.length > 0;
    }

    boolean accepts(T value) { return true; }

    /** 发一次。 */
    public void emit(T value) {
        Sub<T>[] now = subs;
        for (Sub<T> s : now) {
            if (s.closed || !accepts(value)) continue;
            try (var span = com.gaodynasty.gdynworld.internal.script.CallbackProfiler.enter(s.owner, "signal", name)) {
                s.listener.accept(value);
            } catch (Throwable t) {
                if (t instanceof CoCancelled) throw t;
                if (com.gaodynasty.gdynworld.api.script.ScriptFaults.record(s.owner,name,null,t)) LOGGER.error("Listener of {} failed", name, t);
            }
        }
    }

    /** 只要满足条件的。 */
    public Signal<T> filter(Predicate<? super T> keep) {
        return new Derived<>(name, (prio, l, owner) -> subscribe(prio, v -> {
            if (keep.test(v)) l.accept(v);
        }, owner));
    }

    /** 换成别的值。 */
    public <R> Signal<R> map(Function<? super T, ? extends R> f) {
        return new Derived<>(name, (prio, l, owner) -> subscribe(prio, v -> l.accept(f.apply(v)), owner));
    }

    /**
     * 同一刻发了好几次，只在刻末发最后一次（版本号这类变化频繁、只关心「变了」的）。有人订阅时才登记到原来的流上，
     * 最后一个订阅关掉就撤。
     */
    public Signal<T> coalesce() {
        return new Coalesced<>(this);
    }

    // ---- 实现 ----

    void add(Sub<T> s) {
        Sub<T>[] old = subs;
        int at = old.length;
        while (at > 0 && old[at - 1].priority < s.priority) at--;
        @SuppressWarnings("unchecked")
        Sub<T>[] n = new Sub[old.length + 1];
        System.arraycopy(old, 0, n, 0, at);
        n[at] = s;
        System.arraycopy(old, at, n, at + 1, old.length - at);
        subs = n;
        if (s.owner != null) Signals.trackScript(s);
    }

    void remove(Sub<T> s) {
        Sub<T>[] old = subs;
        for (int i = 0; i < old.length; i++) {
            if (old[i] == s) {
                if (old.length == 1) {
                    @SuppressWarnings("unchecked")
                    Sub<T>[] none = NONE;
                    subs = none;
                } else {
                    @SuppressWarnings("unchecked")
                    Sub<T>[] n = new Sub[old.length - 1];
                    System.arraycopy(old, 0, n, 0, i);
                    System.arraycopy(old, i + 1, n, i, old.length - i - 1);
                    subs = n;
                }
                return;
            }
        }
    }

    /** 一次订阅（供引擎按登记者撤）。 */
    public static final class Sub<T> implements Subscription {
        final Signal<T> signal;
        final int priority;
        final Consumer<? super T> listener;
        @Nullable
        private final Class<?> owner;
        boolean closed;
        ManagedScript manager;

        Sub(Signal<T> signal, int priority, Consumer<? super T> listener, @Nullable Class<?> owner) {
            this.signal = signal;
            this.priority = priority;
            this.listener = listener;
            this.owner = owner;
        }

        /** 登记它的脚本类（引擎登记的是 null）。 */
        @Nullable
        public Class<?> owner() {
            return owner;
        }
        public String signalName() { return signal.name(); }
        public int priority() { return priority; }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            if (manager!=null) manager.disown(this);
            signal.remove(this);
            if (owner != null) Signals.untrackScript(this);
        }
    }

    private interface Register<T> {
        Subscription on(int priority, Consumer<? super T> listener, @Nullable Class<?> owner);
    }

    /** 包了一层的流：订阅转到原来的流上，自己不能发。 */
    private static final class Derived<T> extends Signal<T> {
        private final Register<T> register;

        Derived(String name, Register<T> register) {
            super(name);
            this.register = register;
        }

        @Override
        Subscription subscribe(int priority, Consumer<? super T> listener, @Nullable Class<?> owner) {
            return register.on(priority, listener, owner);
        }

        @Override
        public Subscription once(Consumer<? super T> listener) {
            Subscription[] holder = new Subscription[1];
            boolean[] fired = new boolean[1];
            holder[0] = on(0, v -> {
                if (fired[0]) return;
                fired[0] = true;
                if (holder[0] != null) holder[0].close();
                listener.accept(v);
            });
            if (fired[0]) holder[0].close();
            return holder[0];
        }

        @Override
        public boolean listened() {
            return true;
        }

        @Override
        public void emit(T value) {
            throw new UnsupportedOperationException("derived signal " + name() + " cannot emit");
        }
    }

    /** 刻末合并。 */
    private static final class Coalesced<T> extends Signal<T> {
        private final Signal<T> source;
        @Nullable
        private Subscription upstream;
        @Nullable
        private T last;
        private boolean queued;
        private int generation;

        Coalesced(Signal<T> source) {
            super(source.name());
            this.source = source;
        }

        @Override
        void add(Sub<T> s) {
            super.add(s);
            if (upstream == null) {
                // 引擎自己的订阅（不记脚本登记者：撤的是外面那些订阅，最后一个撤了这里跟着撤）
                upstream = source.subscribe(Integer.MIN_VALUE, v -> {
                    last = v;
                    if (!queued) {
                        queued = true;
                        int registered = generation;
                        Signals.endOfTick(() -> {
                            if (registered != generation) return;
                            queued = false;
                            T value = last;
                            last = null;
                            super.emit(value);
                        });
                    }
                }, null);
            }
        }

        @Override
        void remove(Sub<T> s) {
            super.remove(s);
            if (!super.listened() && upstream != null) {
                generation++;
                queued = false;
                last = null;
                upstream.close();
                upstream = null;
            }
        }

        @Override
        public void emit(T value) {
            throw new UnsupportedOperationException("coalesced signal " + name() + " cannot emit");
        }
    }
}
