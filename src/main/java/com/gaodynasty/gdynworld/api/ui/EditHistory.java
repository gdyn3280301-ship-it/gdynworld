package com.gaodynasty.gdynworld.api.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 统一撤销/重做栈（纯 Java，所有编辑器面板共用一条历史）。
 * <p>连续相同 {@code mergeKey} 且在合并窗口（默认 600ms）内的编辑会自动合并为一条记录（如拖动滑块一整段算一次）。
 */
public final class EditHistory {
    public interface Edit {
        String label();
        void apply();
        void revert();
        default String mergeKey() { return null; }
        default boolean tryMerge(Edit newer) { return false; }
    }

    /** 通用值变更编辑条目，支持同键自动合并。 */
    public static final class ValueEdit<T> implements Edit {
        private final String label;
        private final String mergeKey;
        private final T oldVal;
        private T newVal;
        private final java.util.function.Consumer<T> setter;

        public ValueEdit(String label, String mergeKey, T oldVal, T newVal, java.util.function.Consumer<T> setter) {
            this.label = label == null ? "" : label;
            this.mergeKey = mergeKey;
            this.oldVal = oldVal;
            this.newVal = newVal;
            this.setter = Objects.requireNonNull(setter, "setter");
        }

        @Override public String label() { return label; }
        @Override public String mergeKey() { return mergeKey; }
        @Override public void apply() { setter.accept(newVal); }
        @Override public void revert() { setter.accept(oldVal); }

        @SuppressWarnings("unchecked")
        @Override
        public boolean tryMerge(Edit newer) {
            if (mergeKey == null || !(newer instanceof ValueEdit<?> other)) return false;
            if (!mergeKey.equals(other.mergeKey)) return false;
            this.newVal = (T) other.newVal;
            return true;
        }
    }

    private record Entry(Edit edit, long timestampMs) {}

    private final List<Entry> stack = new ArrayList<>();
    private int cursor = 0; // next write index; undoable items are [0, cursor)
    private final int maxEntries;
    private final long mergeWindowMs;
    private final List<Runnable> listeners = new ArrayList<>();

    public EditHistory() {
        this(200, 600L);
    }

    public EditHistory(int maxEntries, long mergeWindowMs) {
        this.maxEntries = Math.max(10, maxEntries);
        this.mergeWindowMs = Math.max(0L, mergeWindowMs);
    }

    /** 执行并压入一条编辑记录（支持在窗口内合并同键编辑）。 */
    public void execute(Edit edit) {
        execute(edit, System.currentTimeMillis());
    }

    public void execute(Edit edit, long nowMs) {
        Objects.requireNonNull(edit, "edit");
        edit.apply();
        // Drop any redo branch
        while (stack.size() > cursor) {
            stack.remove(stack.size() - 1);
        }
        // Try merging with top entry
        if (cursor > 0 && mergeWindowMs > 0) {
            Entry top = stack.get(cursor - 1);
            if ((nowMs - top.timestampMs) <= mergeWindowMs && top.edit.tryMerge(edit)) {
                stack.set(cursor - 1, new Entry(top.edit, nowMs));
                fireChanged();
                return;
            }
        }
        stack.add(new Entry(edit, nowMs));
        cursor++;
        if (stack.size() > maxEntries) {
            stack.remove(0);
            cursor--;
        }
        fireChanged();
    }

    public boolean canUndo() { return cursor > 0; }
    public boolean canRedo() { return cursor < stack.size(); }
    public int size() { return stack.size(); }
    public int cursor() { return cursor; }

    public String nextUndoLabel() {
        return canUndo() ? stack.get(cursor - 1).edit.label() : "";
    }

    public String nextRedoLabel() {
        return canRedo() ? stack.get(cursor).edit.label() : "";
    }

    public boolean undo() {
        if (!canUndo()) return false;
        cursor--;
        stack.get(cursor).edit.revert();
        fireChanged();
        return true;
    }

    public boolean redo() {
        if (!canRedo()) return false;
        stack.get(cursor).edit.apply();
        cursor++;
        fireChanged();
        return true;
    }

    public void clear() {
        stack.clear();
        cursor = 0;
        fireChanged();
    }

    public void onChange(Runnable r) {
        if (r != null) listeners.add(r);
    }

    private void fireChanged() {
        for (Runnable r : listeners) r.run();
    }
}
