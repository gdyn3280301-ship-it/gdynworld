package com.gaodynasty.gdynworld.internal.profile;

import com.gaodynasty.gdynworld.GdynWorld;
import com.sun.management.GarbageCollectionNotificationInfo;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

import javax.management.NotificationEmitter;
import javax.management.NotificationListener;
import javax.management.openmbean.CompositeData;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.LockSupport;

/**
 * 每 4 毫秒抄一次线程的调用栈，留最近一段。不用 JFR：它在 Windows 上每秒只采得到十几二十次，卡一下的那一帧抓不到。
 * 关着时只有几个空判断。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class Sampler {
    static final int SERVER = 0, RENDER = 1, WORKERS = 2, KINDS = 3;
    static final String[] NAMES = {"server", "render", "workers"};
    private static final long GAP = 4_000_000;

    /** 一刻或一帧，从哪到哪。 */
    static final class Spans {
        final long[] from, to;
        volatile int n;

        Spans(int size) {
            from = new long[size];
            to = new long[size];
        }

        void add(long a, long b) {
            int i = n % from.length;
            from[i] = a;
            to[i] = b;
            n++;
        }
    }

    record Gc(String name, long end, long ms) {}

    /** 某一秒两个主线程各一共分配过多少字节。 */
    record Bytes(long time, long server, long render) {}

    /** 一次记录里的全部东西。停了还能接着读。 */
    static final class Data {
        final long[] time;
        final byte[] kind;
        final int[][] stack;
        volatile int n;
        final List<StackTraceElement> frames = new ArrayList<>();
        private final Map<StackTraceElement, Integer> ids = new HashMap<>();
        final Spans ticks, draws;
        final List<Gc> gcs = java.util.Collections.synchronizedList(new ArrayList<>());
        final List<Bytes> bytes = java.util.Collections.synchronizedList(new ArrayList<>());
        final long began = System.nanoTime();

        Data(int seconds) {
            int size = seconds * 250 * 3;
            time = new long[size];
            kind = new byte[size];
            stack = new int[size][];
            ticks = new Spans(seconds * 25);
            draws = new Spans(seconds * 400);
        }

        /** 只有采样线程调，读的人拿同一把锁。 */
        synchronized void add(long at, int what, StackTraceElement[] trace) {
            int[] s = new int[trace.length];
            for (int i = 0; i < s.length; i++) {
                Integer id = ids.get(trace[i]);
                if (id == null) {
                    ids.put(trace[i], id = frames.size());
                    frames.add(trace[i]);
                }
                s[i] = id;
            }
            int i = n % time.length;
            time[i] = at;
            kind[i] = (byte) what;
            stack[i] = s;
            n++;
        }
    }

    private static volatile @Nullable Data data;
    private static @Nullable Thread worker;
    private static volatile @Nullable Thread server, render;
    private static long tickBegan, drawEnded;

    private Sampler() {}

    public static boolean running() {
        return data != null;
    }

    /** 开始记，留最近这么多秒。已经在记就从头来。 */
    public static synchronized void start(int seconds) {
        stop();
        var d = new Data(Math.clamp(seconds, 1, 300));
        data = d;
        listen(true);
        worker = Thread.ofPlatform().daemon().name("Lordera sampler").priority(Thread.MAX_PRIORITY).start(() -> run(d));
    }

    public static synchronized @Nullable Data stop() {
        Data d = data;
        data = null;
        if (worker != null) {
            LockSupport.unpark(worker);
            worker = null;
            listen(false);
        }
        return d;
    }

    static @Nullable Data data() {
        return data;
    }

    private static void run(Data d) {
        var me = Thread.currentThread();
        var beans = ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean b && b.isThreadAllocatedMemorySupported() ? b : null;
        List<Thread> pool = List.of();
        long next = System.nanoTime(), second = 0;
        while (data == d) {
            next = Math.max(next + GAP, System.nanoTime());
            for (long left; (left = next - System.nanoTime()) > 0 && data == d; ) LockSupport.parkNanos(d, left);
            Thread s = server, r = render;
            long now = System.nanoTime();
            if (now - second > 1_000_000_000L) {
                second = now;
                pool = pool(me, s, r);
                if (beans != null) d.bytes.add(new Bytes(now, s == null ? 0 : beans.getThreadAllocatedBytes(s.threadId()), r == null ? 0 : beans.getThreadAllocatedBytes(r.threadId())));
                if (d.bytes.size() > 400) d.bytes.removeFirst();
            }
            if (s != null) take(d, SERVER, s);
            if (r != null) take(d, RENDER, r);
            for (Thread t : pool) if (t.getState() == Thread.State.RUNNABLE) take(d, WORKERS, t);
        }
    }

    private static void take(Data d, int kind, Thread t) {
        long at = System.nanoTime();
        var trace = t.getStackTrace();
        if (trace.length > 0) d.add(at, kind, trace);
    }

    /** 原版和我们自己的后台线程。 */
    private static List<Thread> pool(Thread me, @Nullable Thread s, @Nullable Thread r) {
        ThreadGroup g = me.getThreadGroup();
        while (g.getParent() != null) g = g.getParent();
        var all = new Thread[g.activeCount() + 32];
        int n = g.enumerate(all);
        var out = new ArrayList<Thread>();
        for (int i = 0; i < n; i++) {
            Thread t = all[i];
            String name = t.getName();
            if (t != me && t != s && t != r && (name.startsWith("Lordera") || name.startsWith("Lord Era ")
                    || name.startsWith("Worker-") || name.startsWith("IO-Worker"))) out.add(t);
        }
        return out;
    }

    // ---- 一刻一帧的起止 ----

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void before(ServerTickEvent.Pre event) {
        if (data == null) return;
        server = Thread.currentThread();
        tickBegan = System.nanoTime();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void after(ServerTickEvent.Post event) {
        Data d = data;
        if (d != null && tickBegan >= d.began) d.ticks.add(tickBegan, System.nanoTime());
    }

    /** 每帧画完时在渲染线程上调。从上一帧画完算起，等显卡的时间也在里面。 */
    public static void drawn() {
        Data d = data;
        if (d == null) return;
        render = Thread.currentThread();
        long now = System.nanoTime();
        if (drawEnded >= d.began) d.draws.add(drawEnded, now);
        drawEnded = now;
    }

    // ---- 垃圾回收 ----

    private static final NotificationListener GC = (note, back) -> {
        Data d = data;
        if (d == null || !GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION.equals(note.getType())) return;
        var info = GarbageCollectionNotificationInfo.from((CompositeData) note.getUserData());
        String name = info.getGcName();
        if (name.contains("Concurrent") || name.contains("Cycles")) return;   // 这些不停游戏
        long ago = System.currentTimeMillis() - ManagementFactory.getRuntimeMXBean().getStartTime() - info.getGcInfo().getEndTime();
        d.gcs.add(new Gc(name, System.nanoTime() - Math.max(0, ago) * 1_000_000, info.getGcInfo().getDuration()));
        if (d.gcs.size() > 500) d.gcs.removeFirst();
    };

    private static void listen(boolean on) {
        for (var bean : ManagementFactory.getGarbageCollectorMXBeans()) if (bean instanceof NotificationEmitter e) {
            try {
                e.removeNotificationListener(GC);
            } catch (javax.management.ListenerNotFoundException none) { /* 本来就没挂 */ }
            if (on) e.addNotificationListener(GC, null, null);
        }
    }
}
