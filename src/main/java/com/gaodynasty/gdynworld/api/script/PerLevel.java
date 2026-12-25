package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 按世界（维度）记东西的表一律用这个建：{@code Map<ServerLevel, X> table = PerLevel.map();}。静态的、脚本字段里的都行。只靠弱引用不够：表里的值多半又指回世界，世界就永远回收不掉，
 * 开关几次临时世界内存就满了。这里在世界卸掉时把每张表里它那一行都删掉。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class PerLevel {
    private static final List<WeakReference<Map<? extends Level, ?>>> ALL = new ArrayList<>();

    private PerLevel() {}

    public static <L extends Level, V> Map<L, V> map() {
        var m = new WeakHashMap<L, V>();
        synchronized (ALL) {
            ALL.removeIf(r -> r.get() == null);
            ALL.add(new WeakReference<>(m));
        }
        return m;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) forget(level);
    }

    /** 关世界的过程里可能又记了一笔，关完再叫一次。 */
    public static void forget(Level level) {
        synchronized (ALL) {
            for (var r : ALL) {
                var m = r.get();
                if (m != null) m.remove(level);
            }
        }
    }
}
