package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Subscription;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Predicate;

/** Server-thread ownership of outstanding script computations. */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class AsyncScopes {
    private AsyncScopes() {}
    private record Owner(ServerLevel level, Class<?> script) {}
    private static final Map<Subscription, Owner> LIVE = new IdentityHashMap<>();

    public static void add(ServerLevel level, Subscription handle) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Expected server thread");
        LIVE.put(handle, new Owner(level, ScriptClasses.caller()));
    }

    public static void remove(Subscription handle) {
        LIVE.remove(handle);
    }

    private static void closeMatching(Predicate<Owner> test) {
        var handles = LIVE.entrySet().stream().filter(e -> test.test(e.getValue()))
                .map(Map.Entry::getKey).toList();
        handles.forEach(Subscription::close);
    }

    public static void purge(Predicate<Class<?>> stale) {
        closeMatching(o -> o.script != null && stale.test(o.script));
    }

    public static void clear() { closeMatching(o -> true); }

    @SubscribeEvent static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) closeMatching(o -> o.level == level);
    }
}
