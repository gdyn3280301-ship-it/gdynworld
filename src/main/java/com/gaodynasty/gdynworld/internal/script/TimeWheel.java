package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.NpcClock;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 内核的时间轮（每个维度一个，按游戏刻）：到某一刻做某件事。256 格的哈希时间轮，每刻只看当前这一格，
 * 超过一圈的记圈数，所以登记和到期都是常数时间，不用每刻扫所有等着的东西。技能冷却、协程的 {@code sleep}、{@code Gdyn.later} 按它计时；
 * 游戏刻和 NPC 时钟各一个轮。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class TimeWheel {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int SLOTS = 256;

    private record Item(long at, Runnable action) {}

    private static final class Wheel {
        @SuppressWarnings("unchecked")
        final List<Item>[] slots = new List[SLOTS];
        long last = Long.MIN_VALUE;

        void add(long now, long at, Runnable action) {
            long when = Math.max(at, now + 1);
            int slot = (int) Math.floorMod(when, (long) SLOTS);
            if (slots[slot] == null) {
                slots[slot] = new ArrayList<>();
            }
            slots[slot].add(new Item(when, action));
        }

        void advance(long now) {
            long from = last == Long.MIN_VALUE ? now : Math.min(last + 1, now);
            if (now - from >= SLOTS) {
                from = now - SLOTS + 1;   // 跳了很多刻（时间被改）：每格最多看一遍
            }
            last = now;
            for (long t = from; t <= now; t++) {
                List<Item> list = slots[(int) Math.floorMod(t, (long) SLOTS)];
                if (list == null || list.isEmpty()) {
                    continue;
                }
                List<Item> due = null;
                for (var it = list.iterator(); it.hasNext(); ) {
                    Item item = it.next();
                    if (item.at() <= now) {
                        it.remove();
                        if (due == null) {
                            due = new ArrayList<>();
                        }
                        due.add(item);
                    }
                }
                if (due != null) {
                    for (Item item : due) {
                        try {
                            item.action().run();
                        } catch (Throwable ex) {
                            LOGGER.error("Time wheel action failed", ex);
                        }
                    }
                }
            }
        }
    }

    private static final Map<ServerLevel, Wheel> WHEELS = new WeakHashMap<>();
    /** 按 NPC 时钟的（OP 暂停 NPC 时间时不走）：NPC、建筑的协程和延时。 */
    private static final Map<ServerLevel, Wheel> NPC_WHEELS = new WeakHashMap<>();

    private TimeWheel() {}

    /** 在游戏刻 {@code at} 做 {@code action}（已经过了就下一刻做）。 */
    public static void schedule(ServerLevel level, long at, Runnable action) {
        WHEELS.computeIfAbsent(level, l -> new Wheel()).add(level.getGameTime(), at, action);
    }

    /** 在 NPC 时钟 {@code at}（{@link NpcClock#now}）做 {@code action}。 */
    public static void scheduleNpc(ServerLevel level, long at, Runnable action) {
        NPC_WHEELS.computeIfAbsent(level, l -> new Wheel()).add(NpcClock.now(level), at, action);
    }

    @SubscribeEvent
    static void onTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Wheel w = WHEELS.get(level);
        if (w != null) {
            w.advance(level.getGameTime());
        }
        Wheel n = NPC_WHEELS.get(level);
        if (n != null) {
            n.advance(NpcClock.now(level));
        }
    }
}
