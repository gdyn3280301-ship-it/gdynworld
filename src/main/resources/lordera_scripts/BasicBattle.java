package core;

import com.gaodynasty.gdynworld.api.script.AreaTask;
import com.gaodynasty.gdynworld.api.script.ChunkArea;
import com.gaodynasty.gdynworld.api.script.ChunkScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Targets;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.task.Task;
import com.gaodynasty.gdynworld.internal.npc.task.TaskManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 核心内置区块脚本 core:BasicBattle：区块里打起来了，就开（或并入）一场跨区块的战斗，由战斗统一指挥。
 * <ul>
 *   <li>区块被叫醒（NPC 受伤、锁定新目标）时看有没有交战。这个区块还没被战斗管着：附近（周围一圈区块）有战斗就并进去，
 *       挨着两场就合并；都没有就以这个区块为中心开一场（3×3 区块）。</li>
 *   <li>战斗（{@link Battle}，一个上层任务）每秒决策一次：区块跟着双方扩张；按血量从低到高集火，每个目标限制围攻人数；
 *       连续 3 秒没交战就结束（派出去的攻击任务一起收掉）。</li>
 *   <li>派的活是自主的（优先级 7：比空闲寻敌急，比被打还手、玩家命令都不急），听令的 NPC 不管。</li>
 * </ul>
 * 关掉这个脚本就没有统一指挥，各打各的（空闲寻敌、被打还手照常）。战斗附属可以换成自己的指挥规则。
 */
@Script(defaultOn = true)
public class BasicBattle extends ChunkScript {
    public static final String KIND = "core:battle";
    /** 派活的优先级（和 Autonomy 同一把尺子）。 */
    static final int PRIORITY = 7;

    @Override
    public void onWake(ChunkArea chunk) {
        ServerLevel level = chunk.level();
        if (AreaTask.covering(level, Battle.class, chunk.chunk()) != null || !engaged(chunk)) {
            return;   // 已经有战斗管着，或者没打起来
        }
        // 附近有战斗：并进去（挨着两场就合并）
        Battle joined = null;
        ChunkPos p = chunk.pos();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                Battle b = AreaTask.covering(level, Battle.class, ChunkPos.asLong(p.x + dx, p.z + dz));
                if (b == null || b == joined) {
                    continue;
                }
                if (joined == null) {
                    joined = b;
                    b.addChunk(chunk.chunk());
                } else {
                    joined.absorb(b);
                }
            }
        }
        if (joined == null) {
            Set<Long> around = new LinkedHashSet<>();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    around.add(ChunkPos.asLong(p.x + dx, p.z + dz));
                }
            }
            TaskManager.get(level).create(l -> new Battle(l, around));
        }
    }

    /** 这个区块里有人在打：锁定了敌人，或者 3 秒内被打过。 */
    private static boolean engaged(ChunkArea chunk) {
        for (GdynNpc npc : chunk.npcs()) {
            Entity locked = Targets.lockedBy(npc);
            if (locked instanceof LivingEntity e && Fight.isEnemy(npc, e)) {
                return true;
            }
            if (npc.getLastHurtByMob() != null && npc.tickCount - npc.getLastHurtByMobTimestamp() < 60) {
                return true;
            }
        }
        return false;
    }

    /** 一场战斗：管着一组区块。 */
    public static class Battle extends AreaTask {
        private int quiet;

        Battle(ServerLevel level, Set<Long> chunks) {
            super(level, KIND, chunks);
        }

        @Override
        protected void decide() {
            List<LivingEntity> living = living();
            List<GdynNpc> fighters = new ArrayList<>();
            for (LivingEntity e : living) {
                if (e instanceof GdynNpc npc && npc.isAlive() && !npc.obeying()) {
                    fighters.add(npc);
                }
            }
            // 每个人的敌人（只看战斗区块里的）
            Map<GdynNpc, List<LivingEntity>> enemiesOf = new HashMap<>();
            boolean any = false;
            for (GdynNpc npc : fighters) {
                List<LivingEntity> es = new ArrayList<>();
                for (LivingEntity e : living) {
                    if (e != npc && Fight.isEnemy(npc, e)) {
                        es.add(e);
                    }
                }
                if (!es.isEmpty()) {
                    any = true;
                    enemiesOf.put(npc, es);
                }
            }
            quiet = any ? 0 : quiet + 1;
            if (quiet >= 3) {
                end();   // 连续 3 秒没交战：收兵
                return;
            }
            follow(fighters, enemiesOf);
            // 按阵营分开算集火（同一方的人共享「每个目标打的人数」）
            Map<String, List<GdynNpc>> sides = new HashMap<>();
            for (GdynNpc npc : enemiesOf.keySet()) {
                sides.computeIfAbsent(npc.ownerKey(), k -> new ArrayList<>()).add(npc);
            }
            for (var side : sides.entrySet()) {
                command(side.getKey(), side.getValue(), enemiesOf);
            }
        }

        /** 战斗区块跟着双方走：有人跑到外面的区块，就把那个区块加进来（碰到别的战斗就合并）。 */
        private void follow(List<GdynNpc> fighters, Map<GdynNpc, List<LivingEntity>> enemiesOf) {
            Set<Long> wanted = new LinkedHashSet<>();
            for (var e : enemiesOf.entrySet()) {
                wanted.add(ChunkPos.asLong(e.getKey().blockPosition()));
                for (LivingEntity enemy : e.getValue()) {
                    wanted.add(ChunkPos.asLong(enemy.blockPosition()));
                }
            }
            for (long c : wanted) {
                if (!covers(c)) {
                    Battle other = AreaTask.covering(level(), Battle.class, c);
                    if (other != null && other != this) {
                        absorb(other);
                    } else {
                        addChunk(c);
                    }
                }
            }
        }

        private void command(String side, List<GdynNpc> team, Map<GdynNpc, List<LivingEntity>> enemiesOf) {
            // 这一方的敌人，血少的先打
            Set<LivingEntity> enemySet = new LinkedHashSet<>();
            team.forEach(n -> enemySet.addAll(enemiesOf.get(n)));
            List<LivingEntity> enemies = new ArrayList<>(enemySet);
            enemies.sort(Comparator.comparingDouble(LivingEntity::getHealth));
            int cap = Math.max(2, (int) Math.ceil(team.size() / (double) Math.max(1, enemies.size())));
            Map<LivingEntity, Integer> count = new HashMap<>();
            for (LivingEntity e : enemies) {
                int n = 0;
                for (GdynNpc a : Targets.attackers(e)) {
                    if (a.ownerKey().equals(side)) {
                        n++;
                    }
                }
                count.put(e, n);
            }
            for (GdynNpc npc : team) {
                if (npc.taskPriority() > PRIORITY) {
                    continue;   // 正在执行优先级更高的任务
                }
                // 现在打的还没超员就接着打
                Entity locked = Targets.lockedBy(npc);
                if (locked instanceof LivingEntity cur && count.containsKey(cur) && count.get(cur) <= cap) {
                    continue;
                }
                // 换一个：血少、人没满、24 格内的
                for (LivingEntity e : enemies) {
                    if (count.get(e) >= cap || e.distanceToSqr(npc) > 24 * 24) {
                        continue;
                    }
                    Task task = childOf(TaskManager.ATTACK, e.getUUID());
                    if (task == null) {
                        task = Targets.tasks(e).stream().filter(t -> t.key.kind().equals(TaskManager.ATTACK)).findFirst().orElse(null);
                        if (task == null) {   // 已经有人在打它（比如玩家下的命令）就直接加入，不收养：战斗结束时别把玩家的命令也收掉
                            task = child(TaskManager.attack(e));
                        }
                    }
                    if (assign(npc, task, PRIORITY)) {
                        if (locked instanceof LivingEntity old && count.containsKey(old)) {
                            count.merge(old, -1, Integer::sum);
                        }
                        count.merge(e, 1, Integer::sum);
                    }
                    break;
                }
            }
        }

    }
}
