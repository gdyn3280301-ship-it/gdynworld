package com.gaodynasty.gdynworld.api.script;

/** Owner-thread FIFO by identity. Re-enqueue during a callback schedules the next drain. */
public final class ReactiveQueue<T> {
    private final it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet<T> pending =
            new it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet<>();
    private boolean draining;
    public boolean offer(T item) { return pending.add(java.util.Objects.requireNonNull(item)); }
    public boolean remove(T item) { return item != null && pending.remove(item); }
    public int size() { return pending.size() - (draining ? 1 : 0); }
    public void clear() { pending.clear(); if (draining) pending.add(null); }
    public int drain(int budget, java.util.function.Consumer<? super T> work) {
        if (draining || budget <= 0 || pending.isEmpty()) return 0;
        java.util.Objects.requireNonNull(work);
        draining = true;
        int done = 0;
        // Null separates the original batch from additions, even when listeners cancel other items.
        pending.add(null);
        try {
            while (done < budget && !pending.isEmpty() && pending.first() != null) {
                work.accept(pending.removeFirst());
                done++;
            }
            return done;
        } finally { pending.remove(null); draining = false; }
    }
}
