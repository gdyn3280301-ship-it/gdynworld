package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.internal.script.ScriptHost.SkillEntry;
import net.minecraft.server.level.ServerLevel;

import java.util.Arrays;
import java.util.Map;

/** Per-level min heap. Entries carry their own index so detach does not scan the
 * other hosts, and a periodic skill does not allocate a new ticket on every cast. */
final class PassiveSkills {
    private static final Map<ServerLevel, PassiveSkills> LEVELS = PerLevel.map();
    private SkillEntry[] heap = new SkillEntry[16];
    private int size;
    private boolean retired;

    static void schedule(ScriptHost host, SkillEntry entry, long now) {
        if (!host.alive || entry.broken || entry.passiveIndex >= 0 || !entry.skill.spec().passive()) return;
        LEVELS.computeIfAbsent(host.level, ignored -> new PassiveSkills())
                .add(host, entry, now + entry.skill.spec().interval());
    }

    static void cancel(SkillEntry entry) {
        if (entry.passiveIndex < 0) return;
        var queue = LEVELS.get(entry.passiveHost.level);
        if (queue != null && entry.passiveIndex < queue.size && queue.heap[entry.passiveIndex] == entry)
            queue.remove(entry.passiveIndex);
        else {
            entry.passiveHost = null;
            entry.passiveIndex = -1;
        }
    }

    static void tick(ServerLevel level) {
        var queue = LEVELS.get(level);
        if (queue == null) return;
        long now = level.getGameTime();
        while (queue.size != 0 && queue.heap[0].nextFire <= now) {
            SkillEntry entry = queue.heap[0];
            ScriptHost host = entry.passiveHost;
            queue.remove(0);
            if (!host.alive || entry.broken) continue;
            ScriptRuntime.use(host, entry);
            // A callback can disable itself, detach its host or replace the whole level queue.
            if (queue.retired) return;
            if (host.alive && !entry.broken && entry.passiveIndex < 0)
                queue.add(host, entry, now + Math.max(1, entry.skill.spec().interval()));
        }
    }

    static void unload(ServerLevel level) {
        var queue = LEVELS.remove(level);
        if (queue != null) queue.discard();
    }

    static void clear() {
        for (var queue : LEVELS.values()) queue.discard();
        LEVELS.clear();
    }

    private void discard() {
        retired = true;
        while (size > 0) {
            SkillEntry entry = heap[--size];
            entry.passiveIndex = -1;
            entry.passiveHost = null;
            heap[size] = null;
        }
    }

    private void put(int index, SkillEntry entry) {
        heap[index] = entry;
        entry.passiveIndex = index;
    }

    private void add(ScriptHost host, SkillEntry entry, long at) {
        if (size == heap.length) heap = Arrays.copyOf(heap, size * 2);
        entry.nextFire = at;
        entry.passiveHost = host;
        up(size++, entry);
    }

    private void up(int index, SkillEntry entry) {
        while (index > 0) {
            int parent = (index - 1) >>> 1;
            if (heap[parent].nextFire <= entry.nextFire) break;
            put(index, heap[parent]);
            index = parent;
        }
        put(index, entry);
    }

    private void remove(int index) {
        SkillEntry removed = heap[index], last = heap[--size];
        heap[size] = null;
        removed.passiveIndex = -1;
        removed.passiveHost = null;
        if (index == size) return;
        if (index > 0 && last.nextFire < heap[(index - 1) >>> 1].nextFire) {
            up(index, last);
            return;
        }
        while (index < size / 2) {
            int child = index * 2 + 1;
            if (child + 1 < size && heap[child + 1].nextFire < heap[child].nextFire) child++;
            if (last.nextFire <= heap[child].nextFire) break;
            put(index, heap[child]);
            index = child;
        }
        put(index, last);
    }
}
