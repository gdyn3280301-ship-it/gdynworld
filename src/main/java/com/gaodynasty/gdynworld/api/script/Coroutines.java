package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.co.CoTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * 启动不挂在执行者上的协程（服务端）。{@code starter} 里调一次返回 void 的 {@link Coroutine} 方法：
 * <pre>{@code Coroutines.launch(this, level, () -> cutscene(level, pos));}</pre>
 * 挂起在 {@code sleep} 的进时间轮，等事件、值、后台结果的只挂订阅，挂起期间不占每刻开销。拥有者决定它活多久、按哪个时钟：
 * <ul>
 *   <li>脚本实例：这份挂载摘掉（脚本卸下、宿主没了、热重载换掉）时取消；挂在 NPC、建筑脚本上的按 NPC 时钟；</li>
 *   <li>实体：死了、被移除时取消；卸载进区块时，{@code @Coroutine(persist = true)} 的存档、回来接着跑，其余取消；</li>
 *   <li>维度：一直跑；{@code persist = true} 的跟着存档。</li>
 * </ul>
 * 带键的同一个拥有者同一个键只跑一份：已经在跑就返回那一份（不再调 {@code starter}）。只能在服务端主线程上调。
 */
public final class Coroutines {
    private Coroutines() {}

    public static Job launch(ScriptBase owner, ServerLevel level, Runnable starter) {
        return start(owner, level, null, starter);
    }

    public static Job launch(ScriptBase owner, ServerLevel level, String key, Runnable starter) {
        return start(owner, level, key, starter);
    }

    public static Job launch(Entity owner, Runnable starter) {
        return start(owner, (ServerLevel) owner.level(), null, starter);
    }

    /** 跟着实体；可以存档（方法标 {@code persist = true}）。 */
    public static Job launch(Entity owner, String key, Runnable starter) {
        return start(owner, (ServerLevel) owner.level(), key, starter);
    }

    /** 跟着维度；可以存档（方法标 {@code persist = true}）。 */
    public static Job launch(ServerLevel level, String key, Runnable starter) {
        return start(level, level, key, starter);
    }

    /** 这个拥有者这个键正在跑的那一份；没有返回 null。 */
    @Nullable
    public static Job running(Object owner, String key) {
        return CoTask.find(owner, key, false);
    }

    private static Job start(Object owner, ServerLevel level, @Nullable String key, Runnable starter) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Coroutines.launch must be called on the server thread");
        return CoTask.launch(owner, level, key, starter, false);
    }
}
