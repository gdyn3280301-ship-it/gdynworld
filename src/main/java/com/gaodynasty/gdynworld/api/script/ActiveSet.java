package com.gaodynasty.gdynworld.api.script;

/** Owner-thread identity set. Iteration uses a stable snapshot rebuilt only after membership changes. */
public final class ActiveSet<T> {
    private final it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet<T> members =
            new it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet<>();
    private Object[] snapshot;
    public boolean add(T item) {
        if (!members.add(java.util.Objects.requireNonNull(item))) return false;
        snapshot = null;
        return true;
    }
    public boolean remove(T item) {
        if (!members.remove(item)) return false;
        snapshot = null;
        return true;
    }
    public boolean contains(T item) { return members.contains(item); }
    public int size() { return members.size(); }
    public void clear() { members.clear(); snapshot = null; }
    @SuppressWarnings("unchecked")
    public void forEach(java.util.function.Consumer<? super T> action) {
        if (snapshot == null) snapshot = members.toArray();
        for (Object entry : snapshot) action.accept((T)entry);
    }
}
