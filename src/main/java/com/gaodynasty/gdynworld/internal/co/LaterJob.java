package com.gaodynasty.gdynworld.internal.co;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Job;
import com.gaodynasty.gdynworld.api.script.Signal;
import com.gaodynasty.gdynworld.internal.script.ScriptClasses;
import com.gaodynasty.gdynworld.internal.script.TimeWheel;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * {@code Gdyn.later} 排下的一次性任务：进时间轮，到点执行。登记它的脚本类被热重载换掉、关服时撤掉；
 * 要跟着一份挂载走，在脚本里 {@code own(Gdyn.later(...))}。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class LaterJob implements Job {
    private static final Set<LaterJob> PENDING = Collections.newSetFromMap(new IdentityHashMap<>());

    @Nullable
    private Runnable action;
    @Nullable
    private final Class<?> owner;
    private boolean done;
    @Nullable
    private TimeWheel.Item timer;
    @Nullable
    private Signal<Job> finished;

    private LaterJob(Runnable action, @Nullable Class<?> owner) {
        this.action = action;
        this.owner = owner;
    }

    public static Job schedule(ServerLevel level, int ticks, Runnable action) {
        LaterJob j = new LaterJob(action, ScriptClasses.caller());
        PENDING.add(j);
        j.timer = TimeWheel.schedule(level, level.getGameTime() + Math.max(1, ticks), j::fire);
        return j;
    }

    private void fire() {
        Runnable a = action;
        if (done || a == null) return;
        finish();
        try {
            a.run();
        } catch (Throwable t) {
            LogUtils.getLogger().error("Gdyn.later task failed", t);
        }
    }

    private void finish() {
        done = true;
        action = null;
        if (timer != null) timer.cancel();
        PENDING.remove(this);
        if (finished != null) finished.emit(this);
    }

    @Override
    public void cancel() {
        if (!done) finish();
    }

    @Override
    public boolean done() {
        return done;
    }

    @Override
    public Signal<Job> finished() {
        if (finished == null) finished = new Signal<>("lordera:job_finished");
        return finished;
    }

    /** 热重载：撤掉被换掉的脚本排的。 */
    public static void purge(Predicate<Class<?>> stale) {
        for (LaterJob j : List.copyOf(PENDING)) if (j.owner != null && stale.test(j.owner)) j.cancel();
    }

    @SubscribeEvent
    static void onStopped(ServerStoppedEvent event) {
        for (LaterJob j : List.copyOf(PENDING)) j.cancel();
    }
}
