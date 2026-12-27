package com.gaodynasty.gdynworld.internal.co;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Signal;
import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** {@link Signal} 的引擎部分：脚本登记的订阅（按登记者撤）、刻末合并的通知。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class Signals {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<Signal.Sub<?>> SCRIPT_SUBS = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final List<Runnable> SERVER_END = new ArrayList<>();
    static final List<Runnable> CLIENT_END = new ArrayList<>();

    private Signals() {}

    public static synchronized java.util.Map<String,Integer> listenerCounts(boolean client) {
        var counts = new java.util.TreeMap<String,Integer>();
        var owned = client ? com.gaodynasty.gdynworld.internal.script.ScriptClasses.clientOwned()
                           : com.gaodynasty.gdynworld.internal.script.ScriptClasses.serverOwned();
        for (var sub : SCRIPT_SUBS) {
            var owner = sub.owner();
            if (owner != null && owned.test(owner)) counts.merge(com.gaodynasty.gdynworld.internal.script.ScriptClasses.sourceOrClass(owner), 1, Integer::sum);
        }
        return java.util.Map.copyOf(counts);
    }

    public record Listener(String source,String signal,int priority,int count) {}

    public static synchronized List<Listener> listeners(boolean client) {
        var owned=client ? com.gaodynasty.gdynworld.internal.script.ScriptClasses.clientOwned()
                         : com.gaodynasty.gdynworld.internal.script.ScriptClasses.serverOwned();
        record Key(String source,String name,int priority) {}
        var counts=new java.util.LinkedHashMap<Key,Integer>();
        for(var sub:SCRIPT_SUBS) {
            var owner=sub.owner();
            if(owner!=null && owned.test(owner)) counts.merge(new Key(
                    com.gaodynasty.gdynworld.internal.script.ScriptClasses.sourceOrClass(owner),
                    sub.signalName(),sub.priority()),1,Integer::sum);
        }
        return counts.entrySet().stream().map(e->new Listener(e.getKey().source(),e.getKey().name(),
                e.getKey().priority(),e.getValue())).sorted(java.util.Comparator.comparing(Listener::source)
                .thenComparing(v->String.valueOf(v.signal())).thenComparingInt(Listener::priority)).toList();
    }

    public static synchronized void trackScript(Signal.Sub<?> s) {
        SCRIPT_SUBS.add(s);
    }

    public static synchronized void untrackScript(Signal.Sub<?> s) {
        SCRIPT_SUBS.remove(s);
    }

    /** 撤掉登记者满足条件的订阅（热重载：被换掉的；整套重载：这个库装的全部）。 */
    public static void purge(Predicate<Class<?>> owner) {
        List<Signal.Sub<?>> gone = new ArrayList<>();
        synchronized (Signals.class) {
            for (Signal.Sub<?> s : SCRIPT_SUBS) if (owner.test(s.owner())) gone.add(s);
        }
        gone.forEach(Signal.Sub::close);
    }

    static boolean onServerThread() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server != null && server.isSameThread();
    }

    /** 这一刻末尾做（服务端线程上排到服务端，否则排到客户端）。刻末执行期间排的也在这一轮做完。 */
    public static void endOfTick(Runnable r) {
        (onServerThread() ? SERVER_END : CLIENT_END).add(r);
    }

    static void flush(List<Runnable> queue) {
        for (int guard = 0; !queue.isEmpty() && guard < 64; guard++) {
            List<Runnable> now = new ArrayList<>(queue);
            queue.clear();
            for (Runnable r : now) {
                try {
                    r.run();
                } catch (Throwable t) {
                    LOGGER.error("End-of-tick notification failed", t);
                }
            }
        }
    }

    @SubscribeEvent
    static void onServerTick(ServerTickEvent.Post event) {
        flush(SERVER_END);
    }

    /** 关服：刻末队列丢掉。 */
    static void clearServer() {
        SERVER_END.clear();
    }
}
