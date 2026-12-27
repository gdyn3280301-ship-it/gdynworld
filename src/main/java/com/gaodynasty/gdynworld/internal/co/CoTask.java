package com.gaodynasty.gdynworld.internal.co;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.CoFailed;
import com.gaodynasty.gdynworld.api.script.Job;
import com.gaodynasty.gdynworld.api.script.Task;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.Signal;
import com.gaodynasty.gdynworld.internal.npc.NpcClock;
import com.gaodynasty.gdynworld.internal.script.ScriptClasses;
import com.gaodynasty.gdynworld.internal.script.TimeWheel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * 不挂在执行者上的协程（{@code Coroutines.launch}）：挂起在 {@code sleep} 的进时间轮，等事件、值、后台结果的只挂订阅，
 * 只有 {@code nextTick} / {@code waitUntil(条件)} 进每刻表；挂起期间不占每刻开销。
 * <p>
 * 拥有者：脚本实例（挂载摘掉就取消）、实体（死了、移除了取消；卸载时可存档的转入存档等它回来）、维度。
 * 同一个拥有者同一个键只跑一份。热重载时协程方法所在的类被换掉：静态方法形状没变就在新类上接着跑，否则按
 * {@code onReload} 重来或取消。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class CoTask extends CoDriver implements Task<Object> {
    private static final class Launch {
        @Nullable
        CoFrame frame;
    }

    private static final ThreadLocal<Launch> LAUNCHING = new ThreadLocal<>();

    /** 服务端、客户端各一张（单人游戏两端在同一个进程的不同线程上，不能共用）。 */
    private static final class Table {
        long sequence;
        final Set<CoTask> live = Collections.newSetFromMap(new IdentityHashMap<>());
        final Map<Object, List<CoTask>> byOwner = new HashMap<>();
    }

    private static final Table SERVER = new Table();
    private static final Table CLIENT = new Table();
    private record Due(CoTask task, int id) {}
    private static List<Due> serverTicks = new ArrayList<>();
    private static List<Due> clientTicks = new ArrayList<>();
    private static long timerSequence;
    private record Timer(long at,long sequence,Runnable action) {}
    // Stable ordering for equal deadlines, logarithmic cancellation during mass reloads.
    private static final TreeSet<Timer> CLIENT_TIMERS=new TreeSet<>(
            java.util.Comparator.comparingLong(Timer::at).thenComparingLong(Timer::sequence));
    private static long clientNow;

    private long diagnosticId, started;
    final Object owner;
    @Nullable
    final ServerLevel level;
    @Nullable
    final String key;
    final boolean npcClock;
    final boolean client;
    /** {@code sleep} / 超时的到点时刻（拥有者的时钟）。 */
    long wakeAt;
    /** 撤掉正等着的计时。 */
    @Nullable
    private Runnable stopTimer;
    @Nullable
    private Signal<Job> completion;

    /** 存档、找新类上的方法。 */
    static final CoStore store = new CoSaves();

    CoTask(CoFrame f, Object owner, @Nullable ServerLevel level, @Nullable String key, boolean client) {
        super(f);
        this.owner = owner;
        this.level = level;
        this.key = key;
        this.client = client;
        this.npcClock = !client && (owner instanceof com.gaodynasty.gdynworld.internal.npc.GdynNpc
                || owner instanceof ScriptBase b && b.engineHost() != null && hostIsNpcOrBuilding(b));
    }

    private static boolean hostIsNpcOrBuilding(ScriptBase b) {
        return b instanceof com.gaodynasty.gdynworld.api.script.NpcScript || b instanceof com.gaodynasty.gdynworld.api.script.BuildingScript;
    }

    // ---- 启动 ----

    /** 改写后的 void 协程方法调的：交给正在 launch 的那一次。 */
    static void claim(CoFrame f) {
        Launch l = LAUNCHING.get();
        if (l == null || l.frame != null) {
            throw new IllegalStateException("Call one @Coroutine method directly in a launch or async starter, or from another @Coroutine method");
        }
        l.frame = f;
    }

    /** 跑 {@code starter} 拿到它造出的协程帧。 */
    static CoFrame capture(Runnable starter) {
        Launch prev = LAUNCHING.get();
        Launch l = new Launch();
        LAUNCHING.set(l);
        try {
            starter.run();
        } finally {
            LAUNCHING.set(prev);
        }
        if (l.frame == null) throw new IllegalStateException("Coroutines.launch: the runnable must call a void @Coroutine method");
        return l.frame;
    }

    private CoTask parent;
    private Set<CoTask> children;
    private boolean paused, manualPause, parentPause;
    private boolean typedHandle;

    /** Typed handles must never appear to succeed with a null value when the frame is migrated. */
    @SuppressWarnings("unchecked")
    public static <T> Task<T> async(Object owner, @Nullable ServerLevel level,
                                     java.util.function.Supplier<T> body, boolean client) {
        if (!client && (level == null || !level.getServer().isSameThread()))
            throw new IllegalStateException("Coroutines.async must be called on the server thread");
        CoTask task = (CoTask) launch(owner,level,null,body::get,client);
        task.typedHandle = true;
        return (Task<T>)(Task<?>)task;
    }
    private int left, pausedTimer = -1;

    public static <T extends AutoCloseable> T own(T resource) {
        CoDriver driver = CoFrame.currentDriver();
        if ((driver.f.flags & CoFrame.PERSIST) != 0)
            throw new IllegalStateException("Persistent jobs cannot own transient resources");
        if (driver.resources == null) driver.resources = new java.util.ArrayDeque<>();
        driver.resources.push(resource);
        return resource;
    }

    public static CoTask child(Runnable starter) {
        if (!(CoFrame.currentDriver() instanceof CoTask t))
            throw new IllegalStateException("launchChild requires a scheduled task");
        return t.spawn(starter);
    }

    CoTask spawn(Runnable starter) {
        if (finished || f.cancelled || (f.flags & CoFrame.PERSIST) != 0)
            throw new IllegalStateException("Cannot attach a child to a cancelled or persistent job");
        CoFrame frame = capture(starter);
        if ((frame.flags & CoFrame.PERSIST) != 0) throw new IllegalStateException("Child tasks cannot persist independently");
        CoTask t = new CoTask(frame,owner,level,null,client);
        t.parent = this;
        if (children == null) children = new java.util.LinkedHashSet<>();
        children.add(t);
        t.register();
        t.advance();
        return t;
    }

    private void detach() {
        if (parent != null) { parent.children.remove(this); parent = null; }
        if (children != null) for (CoTask child : List.copyOf(children)) child.cancel();
    }

    @Override public Task.State status() {
        if (finished) return failed ? Task.State.FAILED : f.cancelled ? Task.State.CANCELLED : Task.State.SUCCEEDED;
        return paused ? Task.State.PAUSED : f.kind == null ? Task.State.RUNNING : Task.State.WAITING;
    }

    @Override public Object result() {
        if (!finished) throw new IllegalStateException("Await the task before reading its result");
        if (failed || f.cancelled) throw new CoFailed(failReason != null ? failReason : ERROR);
        return f.returned;
    }

    @Override public void pause() { setPaused(true,false); }
    @Override public void resume() { setPaused(false,false); }

    private void setPaused(boolean value,boolean inherited) {
        if(finished) return;
        if(value && (f.flags & CoFrame.PERSIST)!=0) throw new IllegalStateException("Persistent tasks cannot be paused");
        if(inherited) parentPause=value;
        else manualPause=value;
        boolean next=manualPause || parentPause;
        if(paused==next) return;
        paused=next;
        if(!next) {
            if(children!=null) for(CoTask child:List.copyOf(children)) child.setPaused(false,true);
            if(finished || paused) return;
            int remaining=pausedTimer;
            pausedTimer=-1;
            if(woke) onWake();
            else if(remaining>=0) timer(remaining);
            return;
        }
        if (stopTimer != null) {
            pausedTimer = (int)Math.max(1,wakeAt-now());
            stopTimer();
        }
        if(children!=null) for(CoTask child:children) child.setPaused(true,true);
    }

    public static List<com.gaodynasty.gdynworld.api.script.Coroutines.Info> diagnostics(boolean client) {
        var out = new ArrayList<com.gaodynasty.gdynworld.api.script.Coroutines.Info>();
        for (var task : (client ? CLIENT : SERVER).live) {
            out.add(new com.gaodynasty.gdynworld.api.script.Coroutines.Info(
                    com.gaodynasty.gdynworld.internal.script.ScriptClasses.sourceOrClass(CoSaves.home(task.f.body)),
                    task.key,task.status(),
                    task.waiting(), Math.max(0,task.now()-task.waitingSince), task.f.stack(),
                    task.children == null ? 0 : task.children.size(), task.resumes, task.runNanos, task.allocated,
                    task.diagnosticId,task.parent==null?0:task.parent.diagnosticId,Math.max(0,task.now()-task.started),
                    task.f.kind==CoFrame.Kind.POLL ? task.left : task.pausedTimer>=0?task.pausedTimer:task.stopTimer==null?-1:Math.max(0,task.wakeAt-task.now())));
        }
        out.sort(java.util.Comparator.comparingLong(com.gaodynasty.gdynworld.api.script.Coroutines.Info::id));
        return List.copyOf(out);
    }

    public static Job launch(Object owner, @Nullable ServerLevel level, @Nullable String key, Runnable starter, boolean client) {
        if (key != null) {
            CoTask existing = find(owner, key, client);
            if (existing != null) return existing;
        }
        CoFrame frame = capture(starter);
        if ((frame.flags & CoFrame.PERSIST) != 0 && (client || key == null || !(owner instanceof Entity || owner instanceof ServerLevel))) {
            throw new IllegalStateException("@Coroutine(persist = true) must be launched with a stable key and owned by an entity or a dimension "
                    + "(Coroutines.launch(entity, key, ...) / Coroutines.launch(level, key, ...))");
        }
        CoTask t = new CoTask(frame, owner, level, key, client);
        t.register();
        t.advance();
        return t;
    }

    /** 测试用：{@code starter} 可以是协程，也可以是跑完就完的普通方法（返回 null）。 */
    @Nullable
    public static CoTask launchTest(Object owner, ServerLevel level, Runnable starter) {
        Launch prev = LAUNCHING.get();
        Launch l = new Launch();
        LAUNCHING.set(l);
        try {
            starter.run();
        } finally {
            LAUNCHING.set(prev);
        }
        if (l.frame == null) return null;
        CoTask t = new CoTask(l.frame, owner, level, null, false);
        t.register();
        t.advance();
        return t;
    }

    /** 抛了异常结束的：失败原因；正常结束或还在跑是 null。 */
    @Nullable
    public String failure() {
        return failed ? failReason : null;
    }

    /** 停在哪种等待上（超时报告用）。 */
    public String waiting() {
        return String.valueOf(f.kind);
    }

    @Nullable
    public static CoTask find(Object owner, String key, boolean client) {
        List<CoTask> list = (client ? CLIENT : SERVER).byOwner.get(ownerKey(owner));
        if (list != null) for (CoTask t : list) if (key.equals(t.key) && !t.finished) return t;
        return null;
    }

    static Object ownerKey(Object owner) {
        return owner instanceof Entity e ? e.getUUID() : owner;
    }

    private Table table() {
        return client ? CLIENT : SERVER;
    }

    void register() {
        Table t = table();
        diagnosticId=++t.sequence;
        started=now();
        t.live.add(this);
        t.byOwner.computeIfAbsent(ownerKey(owner), k -> new ArrayList<>()).add(this);
        // 拥有它的脚本实例摘掉时取消；协程先结束的，结束时把这一条从脚本那边撤掉（长驻脚本反复启动短协程不堆积）
        if (owner instanceof com.gaodynasty.gdynworld.api.script.ManagedScript b) b.own(this);
    }

    private void unregister() {
        Table t = table();
        t.live.remove(this);
        List<CoTask> list = t.byOwner.get(ownerKey(owner));
        if (list != null) {
            list.remove(this);
            if (list.isEmpty()) t.byOwner.remove(ownerKey(owner));
        }
        if (owner instanceof com.gaodynasty.gdynworld.api.script.ManagedScript b) b.disown(this);
    }

    /** {@link ScriptBase#own}：摘掉脚本时关。 */
    @Override
    public void close() {
        cancel();
    }

    // ---- 推进 ----

    void resumeNow() {
        if (!finished && !paused) advance();
    }

    long now() {
        if (client) return clientNow;
        return npcClock ? NpcClock.now(level) : level.getGameTime();
    }

    @Override
    boolean schedule() {
        switch (f.kind) {
            case TICK, POLL -> {
                left = f.ticks;
                (client ? clientTicks : serverTicks).add(new Due(this, waitId));
            }
            case SLEEP -> {
                if (f.ticks <= 0) {
                    f.result = null;
                    return true;
                }
                timer(f.ticks);
            }
            case SIGNAL, CELL, ANY, LIMIT -> {
                if (f.ticks >= 0) timer(f.ticks);
            }
            case NODE -> {
                f.failure = new CoFailed("fail.gdynworld.coroutine_no_actor");
                return true;
            }
            default -> {}
        }
        return false;
    }

    private void timer(int ticks) {
        int id = waitId;
        wakeAt = now() + ticks;
        Runnable r = () -> {
            if (id != waitId || finished || woke) return;
            stopTimer = null;
            timeout();
            resumeNow();
        };
        stopTimer();
        if (client) {
            Timer t = new Timer(wakeAt,++timerSequence,r);
            CLIENT_TIMERS.add(t);
            stopTimer = () -> CLIENT_TIMERS.remove(t);
        } else {
            stopTimer = (npcClock ? TimeWheel.scheduleNpc(level, wakeAt, r) : TimeWheel.schedule(level, wakeAt, r))::cancel;
        }
    }

    /** 不等了（先等到了别的，或者整个取消）：计时留着会一直拽住这个协程和它的脚本类。 */
    private void stopTimer() {
        Runnable stop = stopTimer;
        stopTimer = null;
        if (stop != null) stop.run();
    }

    @Override
    void onWake() {
        stopTimer();
        if (paused || finished) return;
        int id = waitId;
        if (client) clientTicks.add(new Due(this, id));
        else Signals.endOfTick(() -> { if (id == waitId) resumeNow(); });
    }

    @Override
    void beforeRelease() {
        stopTimer();
        detach();
    }

    @Override void onEnd() {
        unregister();
        Signal<Job> s = completion;
        if (s != null) s.emit(this);
    }

    // ---- Job ----

    @Override
    public void cancel() {
        cancelFrame();
    }

    @Override
    public boolean done() {
        return finished;
    }

    @Override
    public Signal<Job> finished() {
        if (completion == null) completion = new Signal<>("lordera:job_finished");
        return completion;
    }

    /** 不跑 finally、直接扔掉（关服；或者已经搬到新类上）。 */
    void drop() {
        stopTimer();
        closeSub();
        waitId++;
        finished = true;
        detach();
        releaseResources();
        unregister();
    }

    // ---- 每刻 ----

    private static void runTicks(boolean client) {
        List<Due> now = client ? clientTicks : serverTicks;
        if (now.isEmpty()) return;
        if (client) clientTicks = new ArrayList<>();
        else serverTicks = new ArrayList<>();
        List<Due> keep = client ? clientTicks : serverTicks;
        for (Due d : now) {
            CoTask t = d.task;
            if (t.finished || d.id != t.waitId) continue;
            if (t.paused && t.woke) continue;
            if (t.paused || t.npcClock && NpcClock.paused()) {
                keep.add(d);
                continue;
            }
            CoFrame.Kind k = t.f.kind;
            if (k == CoFrame.Kind.POLL) {
                boolean ok;
                try {
                    ok = ((BooleanSupplier) t.f.arg).getAsBoolean();
                } catch (Throwable e) {
                    LOGGER.error("Coroutine {} condition failed", t.f.method, e);
                    t.f.failure = new CoFailed(ERROR);
                    ok = true;
                }
                if (!ok && (t.f.ticks < 0 || --t.left > 0)) {
                    keep.add(d);
                    continue;
                }
                t.f.result = ok;
            }
            if (k == CoFrame.Kind.TICK) t.f.result = null;
            t.resumeNow();
        }
    }

    @SubscribeEvent
    static void onServerTick(ServerTickEvent.Post event) {
        runTicks(false);
    }

    /** 客户端每刻（客户端脚本的刻事件调）；{@code main} 是客户端主线程（后台结果交回这里）。 */
    public static void tickClient(java.util.concurrent.Executor main) {
        clientMain = main;
        clientNow++;
        while (!CLIENT_TIMERS.isEmpty() && CLIENT_TIMERS.first().at <= clientNow) {
            try {
                CLIENT_TIMERS.pollFirst().action.run();
            } catch (Throwable t) {
                LOGGER.error("Client coroutine timer failed", t);
            }
        }
        runTicks(true);
        Signals.flush(Signals.CLIENT_END);
    }

    // ---- 拥有者的生命周期 ----

    @SubscribeEvent
    static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        Entity e = event.getEntity();
        List<CoTask> list = SERVER.byOwner.get(e.getUUID());
        if (list == null) return;
        Entity.RemovalReason why = e.getRemovalReason();
        boolean unloaded = why == Entity.RemovalReason.UNLOADED_TO_CHUNK || why == Entity.RemovalReason.UNLOADED_WITH_PLAYER;
        for (CoTask t : List.copyOf(list)) {
            if (unloaded && (t.f.flags & CoFrame.PERSIST) != 0 && store.sleep(t)) {
                t.drop();   // 存进档里等它回来
            } else {
                t.cancel();
            }
        }
    }

    @SubscribeEvent
    static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level) store.wake(level, event.getEntity());
    }

    @SubscribeEvent
    static void onStopped(ServerStoppedEvent event) {
        for (CoTask t : List.copyOf(SERVER.live)) if (!t.finished) { if ((t.f.flags & CoFrame.PERSIST) != 0) t.drop(); else t.cancel(); }
        serverTicks = new ArrayList<>();
        Signals.clearServer();
        store.clear();
    }

    /** 可存档的服务端协程（存档时写进去）。 */
    static List<CoTask> persistent() {
        List<CoTask> out = new ArrayList<>();
        for (CoTask t : SERVER.live) if (!t.finished && (t.f.flags & CoFrame.PERSIST) != 0) out.add(t);
        return out;
    }

    // ---- 热重载 ----

    /** 服务端脚本重载后：协程方法所在的类被换掉的，搬到新类上、重来或取消。 */
    public static void afterReload(Predicate<Class<?>> stale) {
        for (CoTask t : List.copyOf(SERVER.live)) {
            if (t.finished || !t.f.stale(stale)) continue;
            if (t.typedHandle || t.parent != null || t.children != null || t.resources != null || t.f.nested() || t.paused
                    || t.completion != null || t.f.kind != CoFrame.Kind.SLEEP && t.f.kind != CoFrame.Kind.TICK) {
                t.cancel();
                continue;
            }
            CoStore.Target target = (t.f.flags & CoFrame.STATIC) != 0 ? store.target(t.f.method) : null;
            if (target != null && target.shape() == t.f.shape) {
                CoTask moved = t.copyTo(target, false);
                t.drop();
                moved.register();
                moved.rearm(t);
            } else if (target != null && (t.f.flags & CoFrame.RESTART) != 0) {
                CoTask fresh = t.copyTo(target, true);
                t.cancel();
                fresh.register();
                fresh.advance();
            } else {
                t.cancel();
            }
        }
    }

    /** 服务端脚本（重新）装好以后：读档后等着的接着跑。 */
    public static void scriptsReady() {
        store.scriptsReloaded();
    }

    /** 客户端脚本重载：被换掉的客户端协程取消（客户端协程不存档，也不搬）。 */
    public static void purgeClient(Predicate<Class<?>> stale) {
        for (CoTask t : List.copyOf(CLIENT.live)) if (t.f.stale(stale)) t.cancel();
    }

    /** 新类上的同一个协程（{@code fresh}：从头来）。 */
    CoTask copyTo(CoStore.Target target, boolean fresh) {
        CoFrame n = new CoFrame(target.body(), f.method, target.shape(), target.locals(), f.flags);
        Object[] ir = f.initRefs();
        long[] ip = f.initPrims();
        if (fresh) {
            if (ir != null) {
                System.arraycopy(ir, 0, n.refs, 0, Math.min(ir.length, n.refs.length));
                System.arraycopy(ip, 0, n.prims, 0, Math.min(ip.length, n.prims.length));
            }
        } else {
            System.arraycopy(f.refs, 0, n.refs, 0, Math.min(f.refs.length, n.refs.length));
            System.arraycopy(f.prims, 0, n.prims, 0, Math.min(f.prims.length, n.prims.length));
            n.state = f.state;
            n.kind = f.kind;
            n.arg = f.arg;
            n.ticks = f.ticks;
            if (ir != null) n.initFrom(ir, ip);
        }
        return new CoTask(n, owner, level, key, client);
    }

    /** 搬过来以后接着等原来等的东西（计时按剩下的）。 */
    void rearm(CoTask old) {
        markStarted();
        if (f.kind == CoFrame.Kind.SLEEP || f.kind == CoFrame.Kind.SIGNAL && f.ticks >= 0) {
            f.ticks = (int) Math.max(0, old.wakeAt - old.now());
        }
        resumeWait();
    }

    /** 从存档恢复：计时接着数，等事件、值、后台结果的当作超时（结果 null）醒来。 */
    void restoreWait(int remaining) {
        markStarted();
        if (f.kind == CoFrame.Kind.SLEEP) {
            f.ticks = remaining;
            resumeWait();
        } else if (f.kind == CoFrame.Kind.TICK) {
            resumeWait();
        } else {
            f.result = null;
            Signals.endOfTick(this::resumeNow);
        }
    }

    private void markStarted() {
        if (!f.started()) f.initFrom(f.refs, f.prims);
    }

    private void resumeWait() {
        woke = false;
        waitId++;
        if (rearrange()) Signals.endOfTick(this::resumeNow);
    }
}
