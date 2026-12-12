package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.api.script.ViewData;
import com.gaodynasty.gdynworld.api.script.ViewTarget;
import com.gaodynasty.gdynworld.internal.script.ViewNet;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 客户端的视图数据：面板显示时调 {@link #get}，拿到最近一份；离上次要数据超过半秒就再要一次。没人显示就不要（不会每刻同步）。
 */
public final class ClientViews {
    private static final long REFRESH_MS = 500;
    private static final long FORGET_MS = 10_000;

    private record Key(String view, ViewTarget target) {}

    private static final class Entry {
        ViewData data = ViewData.EMPTY;
        long requested;
        long used;
    }

    private static final Map<Key, Entry> CACHE = new HashMap<>();
    /** 每个视图最近在看谁（{@link #act} 发给它）。 */
    private static final Map<String, ViewTarget> LAST = new HashMap<>();

    private ClientViews() {}

    /** 这个视图的最近一份数据（第一次是空的，过一会儿到）。调用就算「正在显示」，按间隔自动刷新。 */
    public static ViewData get(String view, ViewTarget target) {
        long now = net.minecraft.Util.getMillis();
        Entry e = CACHE.computeIfAbsent(new Key(view, target), k -> new Entry());
        e.used = now;
        LAST.put(view, target);
        if (now - e.requested >= REFRESH_MS) {
            e.requested = now;
            PacketDistributor.sendToServer(new ViewNet.Request(view, target.entity(), Optional.ofNullable(target.building()), ""));
        }
        if (CACHE.size() > 64) {
            CACHE.values().removeIf(x -> now - x.used > FORGET_MS);
        }
        return e.data;
    }

    /** 在面板上点了一个操作：发给服务端规则脚本的 {@code viewAction}（对象是这个视图最近显示的那个），回来一份新数据。 */
    public static void act(String view, String action) {
        ViewTarget target = LAST.get(view);
        if (target != null) {
            PacketDistributor.sendToServer(new ViewNet.Request(view, target.entity(), Optional.ofNullable(target.building()), action));
        }
    }

    /** 引擎用：服务端回来的数据。 */
    public static void receive(String view, ViewTarget target, ViewData data) {
        Entry e = CACHE.get(new Key(view, target));
        if (e != null) {
            e.data = data;
        }
    }

    public static void clear() {
        CACHE.clear();
        LAST.clear();
    }
}
