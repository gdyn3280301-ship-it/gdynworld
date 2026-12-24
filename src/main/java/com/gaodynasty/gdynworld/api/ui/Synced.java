package com.gaodynasty.gdynworld.api.ui;

import com.gaodynasty.gdynworld.internal.uikit.net.SessionValues;

import java.util.Objects;

/** {@link UiSession} 里同步给客户端的一个值，{@code synced(初值)} 声明。只在 {@link #set} 真的变了时才发，一刻里改几次只发最后的。 */
public final class Synced<T> {
    private final UiSession session;
    private final int kind;
    private T value;

    Synced(UiSession session, T initial) {
        this.session = session;
        value = SessionValues.copy(initial);
        kind = SessionValues.kind(value);
    }

    public T get() { return value; }

    /** 列表存的是副本：改原来的列表不会同步，要再 set 一次。超出大小上限抛异常，值不变。 */
    public void set(T next) {
        T v = SessionValues.copy(next);
        if (Objects.equals(v, value)) return;
        if (!SessionValues.fits(kind, v)) throw new IllegalArgumentException("Synced value changed type: " + value.getClass().getSimpleName() + " -> " + v.getClass().getSimpleName());
        session.changing(this, v);
        value = v;
        session.changed(this);
    }
}
