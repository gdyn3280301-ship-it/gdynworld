package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.api.script.Job;
import com.gaodynasty.gdynworld.internal.co.CoTask;
import org.jetbrains.annotations.Nullable;

/**
 * 客户端协程：按客户端刻走，挂起在 {@code sleep} 的不占每刻开销。{@code starter} 里调一次返回 void 的
 * {@code @Coroutine} 方法。客户端协程不存档；登记它的客户端脚本被热重载换掉、整套重新 init、断开连接时取消。
 * 不能 {@code await(子行为)}（客户端没有执行者）。
 */
public final class ClientCoroutines {
    private ClientCoroutines() {}

    public static java.util.List<com.gaodynasty.gdynworld.api.script.Coroutines.Info> active() {
        return CoTask.diagnostics(true);
    }
    public static com.gaodynasty.gdynworld.api.script.CoScope scope(ClientScript owner) {
        return new com.gaodynasty.gdynworld.api.script.CoScope(body -> launch(owner,body), supplier -> async(owner,supplier));
    }

    /** Invoke on the client thread. The supplier must directly call one @Coroutine method. */
    public static <T> com.gaodynasty.gdynworld.api.script.Task<T> async(
            ClientScript owner, java.util.function.Supplier<T> body) {
        return CoTask.async(owner, null, body, true);
    }

    public static Job launch(ClientScript owner, Runnable starter) {
        return CoTask.launch(owner, null, null, starter, true);
    }

    /** 同一个脚本同一个键只跑一份（已经在跑就返回那一份）。 */
    public static Job launch(ClientScript owner, String key, Runnable starter) {
        return CoTask.launch(owner, null, key, starter, true);
    }

    @Nullable
    public static Job running(ClientScript owner, String key) {
        return CoTask.find(owner, key, true);
    }

    /** Script-owned Signal subscriptions by source ID, sampled only on request. */
    public static java.util.Map<String,Integer> listenerCounts() {
        return com.gaodynasty.gdynworld.internal.co.Signals.listenerCounts(true);
    }
    public static java.util.Map<String,com.gaodynasty.gdynworld.api.script.Coroutines.Usage> usage() {
        return com.gaodynasty.gdynworld.api.script.Coroutines.summarize(active(), listenerCounts());
    }
}
