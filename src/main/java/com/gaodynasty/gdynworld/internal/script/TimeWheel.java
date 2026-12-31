package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.NpcClock;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.slf4j.Logger;

import java.util.Map;

/**
 * 内核的时间轮（每个维度一个，按游戏刻）：到某一刻做某件事。256 格的哈希时间轮，每刻只看当前这一格，
 * 超过一圈的记圈数，所以登记和到期都是常数时间，不用每刻扫所有等着的东西。技能冷却、协程的 {@code sleep}、{@code Gdyn.later} 按它计时；
 * 游戏刻和 NPC 时钟各一个轮。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class TimeWheel {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int SLOTS = 256;

    /** 排在轮子里的一件事。不等了要 {@link #cancel}，不然它连着的脚本类要到原定那一刻才放得掉。 */
    public static final class Item {
        private final long at;
        private Slot slot;
        private Item previous, next;
        private Runnable action;

        private Item(long at, Slot slot, Runnable action) {
            this.at = at;
            this.slot = slot;
            this.action = action;
        }

        /** 做过了、撤过了再调没有事。 */
        public void cancel() {
            if (action == null) return;
            action = null;
            if (slot != null) slot.remove(this);
        }
    }

    // Intrusive FIFO: unlink in constant time without changing same-tick order.
    private static final class Slot {
        Item first, last;
        void add(Item item) {
            item.previous = last;
            if (last == null) first = item;
            else last.next = item;
            last = item;
        }
        void remove(Item item) {
            if (item.previous == null) first = item.next;
            else item.previous.next = item.next;
            if (item.next == null) last = item.previous;
            else item.next.previous = item.previous;
            item.previous = item.next = null;
            item.slot = null;
        }
    }

    private static final class Wheel {
        final Slot[] slots = new Slot[SLOTS];
        long last = Long.MIN_VALUE;

        Wheel() {
            for (int i = 0; i < SLOTS; i++) slots[i] = new Slot();
        }

        Item add(long now, long at, Runnable action) {
            long when = Math.max(at, now + 1);
            int slot = (int) Math.floorMod(when, (long) SLOTS);
            Item item = new Item(when, slots[slot], action);
            slots[slot].add(item);
            return item;
        }

        void advance(long now) {
            long from = last == Long.MIN_VALUE ? now : Math.min(last + 1, now);
            if (now - from >= SLOTS) {
                from = now - SLOTS + 1;   // 跳了很多刻（时间被改）：每格最多看一遍
            }
            last = now;
            for (long t = from; t <= now; t++) {
                Slot slot = slots[(int) Math.floorMod(t, (long) SLOTS)];
                Item due = null, tail = null;
                for (Item item = slot.first, next; item != null; item = next) {
                    next = item.next;
                    if (item.at > now) continue;
                    slot.remove(item);
                    if (tail == null) due = item;
                    else tail.next = item;
                    tail = item;
                }
                // Detach before callbacks. A callback can cancel another due item.
                while (due != null) {
                    Item item = due;
                    due = item.next;
                    item.next = null;
                    Runnable action = item.action;
                    if (action == null) continue;
                    item.action = null;
                    try {
                        action.run();
                    } catch (Throwable ex) {
                        LOGGER.error("Time wheel action failed", ex);
                    }
                }
            }
        }
    }

    private static final Map<ServerLevel, Wheel> WHEELS = PerLevel.map();
    /** 按 NPC 时钟的（OP 暂停 NPC 时间时不走）：NPC、建筑的协程和延时。 */
    private static final Map<ServerLevel, Wheel> NPC_WHEELS = PerLevel.map();

    private TimeWheel() {}

    /** 在游戏刻 {@code at} 做 {@code action}（已经过了就下一刻做）。 */
    public static Item schedule(ServerLevel level, long at, Runnable action) {
        return WHEELS.computeIfAbsent(level, l -> new Wheel()).add(level.getGameTime(), at, action);
    }

    /** 在 NPC 时钟 {@code at}（{@link NpcClock#now}）做 {@code action}。 */
    public static Item scheduleNpc(ServerLevel level, long at, Runnable action) {
        return NPC_WHEELS.computeIfAbsent(level, l -> new Wheel()).add(NpcClock.now(level), at, action);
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
