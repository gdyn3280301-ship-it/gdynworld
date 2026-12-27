package com.gaodynasty.gdynworld.api.script;

import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Synchronous NeoForge game-bus events. Subscribe on the owning game thread in onAttach or init.
 * Background posts and posts on the other logical side are skipped, never queued.
 * Use own(on(...)) on a ScriptBase to bind a listener to an individual attachment.
 * Cancel or change an event inside the callback, before the event bus returns.
 * Lifecycle/registration events on the mod bus are outside this API.
 */
public final class VanillaEvents {
    private VanillaEvents() {}

    public static <E extends Event> Subscription on(Class<E> type, Consumer<? super E> handler) {
        return stream(type).on(Objects.requireNonNull(handler));
    }

    public static <E extends Event> Subscription on(Class<E> type, EventPriority priority,
                                                    boolean receiveCanceled, Consumer<? super E> handler) {
        return stream(type, priority, receiveCanceled).on(Objects.requireNonNull(handler));
    }

    public static <E extends Event> Subscription once(Class<E> type, Consumer<? super E> handler) {
        return stream(type).once(Objects.requireNonNull(handler));
    }

    /** A read-only signal. A shared stream installs one bus listener until its last subscriber leaves. */
    public static <E extends Event> Signal<E> stream(Class<E> type) {
        return stream(type, EventPriority.NORMAL, false);
    }

    public static <E extends Event> Signal<E> stream(Class<E> type, EventPriority priority, boolean receiveCanceled) {
        return new Channel<>(Objects.requireNonNull(type), Objects.requireNonNull(priority), receiveCanceled);
    }

    private static final class Channel<E extends Event> extends Signal<E> {
        private final Class<E> type;
        private final EventPriority priority;
        private final boolean receiveCanceled;
        private Forwarder active;

        Channel(Class<E> type, EventPriority priority, boolean receiveCanceled) {
            super(type.getName());
            this.type = type;
            this.priority = priority;
            this.receiveCanceled = receiveCanceled;
        }

        private final class Forwarder implements Consumer<E> {
            private final Thread thread = Thread.currentThread();

            @Override public void accept(E event) {
                // The bus may still be traversing an older listener snapshot.
                if (Thread.currentThread() == thread && active == this) forward(event);
            }
        }

        private void forward(E event) { super.emit(event); }

        @Override boolean accepts(E event) {
            // An earlier subscriber of this same channel may just have cancelled the event.
            return receiveCanceled || !(event instanceof ICancellableEvent e) || !e.isCanceled();
        }

        @Override void add(Sub<E> sub) {
            if (active == null) {
                Forwarder next = new Forwarder();
                NeoForge.EVENT_BUS.addListener(priority, receiveCanceled, type, next);
                active = next;
            } else if (active.thread != Thread.currentThread()) {
                throw new IllegalStateException("An event stream cannot span game threads");
            }
            super.add(sub);
        }

        @Override void remove(Sub<E> sub) {
            super.remove(sub);
            if (!listened() && active != null) {
                Forwarder old = active;
                active = null;
                NeoForge.EVENT_BUS.unregister(old);
            }
        }

        @Override public void emit(E event) {
            throw new UnsupportedOperationException("Game event streams are read-only");
        }
    }
}
