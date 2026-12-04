package com.gaodynasty.gdynworld.api.script;

/** 钩子拿到的目标参数：可以读、改，{@code @Before} 里还可以取消（直接给出返回值，不调目标）。 */
public final class Args {
    private final Object[] values;
    private boolean cancelled;
    private Object result;

    public Args(Object[] values) {
        this.values = values;
    }

    @SuppressWarnings("unchecked")
    public <T> T get(int i) {
        return (T) values[i];
    }

    public void set(int i, Object value) {
        values[i] = value;
    }

    public int size() {
        return values.length;
    }

    /** 跳过目标（和更内层的钩子），用这个返回值。目标是 void 的传 null。 */
    public void cancel(Object result) {
        this.cancelled = true;
        this.result = result;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public Object result() {
        return result;
    }

    /** 引擎用。 */
    public Object[] values() {
        return values;
    }
}
