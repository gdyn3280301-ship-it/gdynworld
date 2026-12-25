package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 任务目标的双向索引（每个维度一份），两层：
 * <ul>
 *   <li><b>任务 ↔ 目标</b>：任务登记自己的目标（普通攻击建好时登记被打的那个；脚本的任务可以自己登记）。任务结束时一起撤掉。</li>
 *   <li><b>NPC ↔ 目标</b>：每个 NPC 实际锁定了谁（真的在追、在瞄的那个）。同一批人各打各的、某人换目标只改他自己那条。
 *       攻击、攻击移动、空闲索敌的行为每刻报一次（没变不动），停下时撤掉。</li>
 * </ul>
 * 按目标的 UUID 一次查出「哪些任务以它为目标」和「哪些 NPC 正在实际瞄它」，只读这个目标自己的桶，不扫全部任务。
 * 目标死了、离开世界时整个桶清掉。被选择树预览、扫描到的候选不登记。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class TargetIndex {
    private static final Map<ServerLevel, TargetIndex> BY_LEVEL = PerLevel.map();

    /** 目标 → 以它为目标的任务。 */
    private final Map<UUID, Set<UUID>> tasksOf = new HashMap<>();
    /** 任务 → 它登记的目标。 */
    private final Map<UUID, Set<UUID>> targetsOf = new HashMap<>();
    /** 目标 → 实际锁定它的 NPC。 */
    private final Map<UUID, Set<UUID>> lockersOf = new HashMap<>();
    /** NPC → 它实际锁定的目标。 */
    private final Map<UUID, UUID> lockOf = new HashMap<>();

    private TargetIndex() {}

    public static TargetIndex get(ServerLevel level) {
        return BY_LEVEL.computeIfAbsent(level, l -> new TargetIndex());
    }

    // ---- 任务 ↔ 目标 ----

    /** 任务登记一个目标（同一个任务可以登记几个）。 */
    public void addTarget(com.gaodynasty.gdynworld.internal.exec.Group task, Entity target) {
        tasksOf.computeIfAbsent(target.getUUID(), k -> new LinkedHashSet<>()).add(task.id);
        targetsOf.computeIfAbsent(task.id, k -> new LinkedHashSet<>()).add(target.getUUID());
    }

    /** 任务不再以它为目标（切换目标时）。 */
    public void removeTarget(com.gaodynasty.gdynworld.internal.exec.Group task, UUID target) {
        remove(tasksOf, target, task.id);
        remove(targetsOf, task.id, target);
    }

    /** 任务结束：它登记的目标全撤掉。 */
    public void groupEnded(com.gaodynasty.gdynworld.internal.exec.Group task) {
        Set<UUID> targets = targetsOf.remove(task.id);
        if (targets != null) {
            for (UUID t : targets) {
                remove(tasksOf, t, task.id);
            }
        }
    }

    // ---- NPC ↔ 目标 ----

    /** 这个 NPC 现在实际锁定了谁（null = 没锁定）。没变就什么都不做，所以每刻报也便宜。返回变了没有。 */
    public boolean lock(net.minecraft.world.entity.Mob mob, @Nullable Entity target) {
        UUID npc = mob.getUUID();
        UUID now = target != null ? target.getUUID() : null;
        UUID old = lockOf.get(npc);
        if (java.util.Objects.equals(old, now)) {
            return false;
        }
        if (old != null) {
            remove(lockersOf, old, npc);
        }
        if (now == null) {
            lockOf.remove(npc);
        } else {
            lockOf.put(npc, now);
            lockersOf.computeIfAbsent(now, k -> new LinkedHashSet<>()).add(npc);
        }
        // 和原版 setTarget 走同一个通知（Targeting.onTargetChanged）：只锁定不 setTarget 的攻击也能收到
        com.gaodynasty.gdynworld.internal.npc.ai.TargetChanges.locked(mob, old, target);
        return true;
    }

    public void unlock(net.minecraft.world.entity.Mob mob) {
        lock(mob, null);
    }

    // ---- 查询 ----

    /** 以这个实体为目标的任务（已登记的，不管有没有人真的开始追）。 */
    public Set<UUID> groupsTargeting(UUID target) {
        return Collections.unmodifiableSet(tasksOf.getOrDefault(target, Set.of()));
    }

    /** 实际锁定这个实体的 NPC（真的在追、在瞄的）。 */
    public Set<UUID> lockers(UUID target) {
        return Collections.unmodifiableSet(lockersOf.getOrDefault(target, Set.of()));
    }

    /** 这个 NPC 实际锁定的目标。 */
    @Nullable
    public UUID lockOf(UUID npc) {
        return lockOf.get(npc);
    }

    /** 这个任务登记的目标。 */
    public Set<UUID> targetsOf(UUID task) {
        return Collections.unmodifiableSet(targetsOf.getOrDefault(task, Set.of()));
    }

    // ---- 失效 ----

    /** 一个实体离开世界（死了、卸载、换维度）：它作为目标的桶清掉；它自己是 NPC 的话，撤掉它的锁定。 */
    private void forget(UUID id) {
        Set<UUID> tasks = tasksOf.remove(id);
        if (tasks != null) {
            for (UUID t : tasks) {
                remove(targetsOf, t, id);
            }
        }
        Set<UUID> lockers = lockersOf.remove(id);
        if (lockers != null) {
            for (UUID n : lockers) {
                lockOf.remove(n);
            }
        }
        UUID own = lockOf.remove(id);   // 它自己走了：不发通知
        if (own != null) {
            remove(lockersOf, own, id);
        }
    }

    @SubscribeEvent
    static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            TargetIndex index = BY_LEVEL.get(level);
            if (index != null) {
                index.forget(event.getEntity().getUUID());
            }
        }
    }

    private static void remove(Map<UUID, Set<UUID>> map, UUID key, UUID value) {
        Set<UUID> s = map.get(key);
        if (s != null && s.remove(value) && s.isEmpty()) {
            map.remove(key);
        }
    }
}
