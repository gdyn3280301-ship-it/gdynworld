package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.TargetIndex;
import com.gaodynasty.gdynworld.internal.npc.task.Task;
import com.gaodynasty.gdynworld.internal.npc.task.TaskManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 「谁在打它」：任务目标的双向索引。分两层——<b>任务登记的目标</b>（普通攻击建好就登记；脚本的任务用 {@link #register}），
 * 和<b>实际锁定</b>（每个 NPC 真的在追、在瞄的那个；攻击、攻击移动、空闲索敌自动报）。
 * <pre>{@code
 * List<GdynNpc> hunters = Targets.attackers(npc);              // 正在实际瞄我的 NPC
 * List<Task> fights = Targets.tasks(enemy);                    // 以这个敌人为目标的任务（A 点地时加入现成的战斗，在 cast 里决定）
 * if (!fights.isEmpty()) casters.join(fights.get(0), casters.all());
 * }</pre>
 * 查询只读这个目标自己的桶。目标死了、离开世界，任务结束、有人退出、换目标时都会自动清掉。
 */
public final class Targets {
    private Targets() {}

    /** 以这个实体为目标、还有效的任务。 */
    public static List<Task> tasks(Entity target) {
        if (!(target.level() instanceof ServerLevel level)) {
            return List.of();
        }
        TaskManager m = TaskManager.get(level);
        List<Task> out = new ArrayList<>();
        for (UUID id : TargetIndex.get(level).tasksTargeting(target.getUUID())) {
            Task t = m.byId(id);
            if (t != null) {
                out.add(t);
            }
        }
        return out;
    }

    /** 正在实际锁定这个实体的 NPC（真的在追、在瞄的；只登记了还没轮到的不算）。 */
    public static List<GdynNpc> attackers(Entity target) {
        if (!(target.level() instanceof ServerLevel level)) {
            return List.of();
        }
        List<GdynNpc> out = new ArrayList<>();
        for (UUID id : TargetIndex.get(level).lockers(target.getUUID())) {
            if (level.getEntity(id) instanceof GdynNpc npc) {
                out.add(npc);
            }
        }
        return out;
    }

    /** 这个 NPC 现在实际锁定的目标（没有就是 null）。 */
    @Nullable
    public static Entity lockedBy(GdynNpc npc) {
        if (!(npc.level() instanceof ServerLevel level)) {
            return null;
        }
        UUID id = TargetIndex.get(level).lockOf(npc.getUUID());
        return id != null ? level.getEntity(id) : null;
    }

    /** 让自己的任务登记一个目标（任务结束时自动撤掉）。 */
    public static void register(Task task, Entity target) {
        if (target.level() instanceof ServerLevel level) {
            TargetIndex.get(level).addTarget(task, target);
        }
    }

    /** 任务换目标：撤掉旧的。 */
    public static void unregister(Task task, Entity target) {
        if (target.level() instanceof ServerLevel level) {
            TargetIndex.get(level).removeTarget(task, target.getUUID());
        }
    }

    /** 自己写的行为报「这个 NPC 现在锁定了谁」（null = 不锁定了）。没变不动，每刻报也便宜；行为停下时记得报 null。 */
    public static void lock(GdynNpc npc, @Nullable Entity target) {
        if (npc.level() instanceof ServerLevel level) {
            TargetIndex.get(level).lock(npc.getUUID(), target);
        }
    }
}
