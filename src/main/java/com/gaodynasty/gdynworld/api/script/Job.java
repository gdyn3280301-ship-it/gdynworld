package com.gaodynasty.gdynworld.api.script;

/** {@link Coroutines#launch}、{@code Gdyn.later} 排下的事。 */
public interface Job extends AutoCloseable {
    /** 取消（协程的 {@code finally} 照常执行）；已经结束的什么也不做。 */
    void cancel();

    /** 结束了没有（做完、失败、取消都算）。 */
    boolean done();

    /** 结束时发一次（订阅时已经结束的不会再发，先看 {@link #done}）。 */
    Signal<Job> finished();

    /** 同 {@link #cancel}（{@code ScriptBase.own(job)} 用：挂载摘掉时取消）。 */
    @Override
    default void close() {
        cancel();
    }
}
