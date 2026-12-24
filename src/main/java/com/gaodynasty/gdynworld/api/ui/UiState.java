package com.gaodynasty.gdynworld.api.ui;

import com.gaodynasty.gdynworld.internal.client.uikit.tree.StateTracker;

import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * 响应式界面状态。
 * <ul>
 *   <li>在 {@link View#build(Build)} 中调用 {@link #get()} 会自动登记依赖；</li>
 *   <li>状态变化时只把读过它的那一段排入下一帧重建，不整棵重来，也不每刻轮询；</li>
 *   <li>在 {@code build()} 过程中调用 {@link #set(Object)} 会立刻抛错并指出调用位置。</li>
 * </ul>
 */
public final class UiState<T> {
    private T value;
    private int version;

    public UiState(T initial) {
        this.value = initial;
    }

    public T get() {
        StateTracker.recordRead(this);
        return value;
    }

    /** 读取当前值但不建立依赖（用于事件回调或热重载状态迁移）。 */
    public T peek() {
        return value;
    }

    public void set(T next) {
        StateTracker.checkWritable(this);
        if (Objects.equals(this.value, next)) {
            return;
        }
        this.value = next;
        this.version++;
        StateTracker.notifyChanged(this);
    }

    public void update(UnaryOperator<T> updater) {
        Objects.requireNonNull(updater, "updater");
        set(updater.apply(peek()));
    }

    public int version() {
        return version;
    }

    public int subscriberCount() {
        return StateTracker.subscriberCount(this);
    }

    @Override
    public String toString() {
        return "UiState(" + value + ")";
    }
}
