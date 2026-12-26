package core;

import com.gaodynasty.gdynworld.api.script.ChunkArea;
import com.gaodynasty.gdynworld.api.script.ChunkCensus;
import com.gaodynasty.gdynworld.api.script.ChunkScript;
import com.gaodynasty.gdynworld.api.script.Coordinator;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Targeting;
import com.gaodynasty.gdynworld.api.script.Targets;
import com.gaodynasty.gdynworld.internal.exec.Group;
import com.gaodynasty.gdynworld.internal.exec.Groups;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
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
 * 战斗附属内置区块脚本 lordera_combat:BasicBattle：区块里打起来了，就开（或并入）一场跨区块的战斗，由战斗统一指挥。
 * <ul>
 *   <li>区块被叫醒（NPC 受伤、锁定新目标）时看有没有交战。这个区块还没被战斗管着：附近（周围一圈区块）有战斗就并进去，
 *       挨着两场就合并；都没有就以这个区块为中心开一场（3×3 区块）。</li>
 *   <li>战斗（{@link Battle}）是一个上层执行者（{@link Coordinator}），每秒决策一次：区块跟着双方扩张；按血量从低到高集火，
 *       每个目标限制围攻人数；连续 3 秒没交战就结束（派出去的单子撤掉，授权交还给主调度器）。</li>
 *   <li>谁是敌人按当前寻敌策略（{@link Targeting#policy()} 的 {@code candidate}）：寻敌脚本限制了目标（比如只打 NPC），战斗也照着办。</li>
 *   <li>派的单子是自主的（优先级 7：比空闲寻敌急，比被打还手、玩家命令都不急），听令的 NPC 不派。派单前先拿授权：
 *       在战斗里的人，主调度器不会派他去搬砖。</li>
 * </ul>
 * 关掉这个脚本就没有统一指挥，各打各的（空闲寻敌、被打还手照常）。战斗附属可以换成自己的指挥规则。
 */
@Script(defaultOn = true)
public class BasicBattle extends ChunkScript {
    public static final String KIND = "core:battle";
    /** 派单的优先级（和 Autonomy 同一把尺子）。 */
    static final int PRIORITY = 7;

    @Override
    public void onWake(ChunkArea chunk) {
        ServerLevel level = chunk.level();
        if (Coordinator.covering(level, Battle.class, chunk.chunk()) != null || !engaged(chunk)) {
            return;   // 已经有战斗管着，或者没打起来
        }
        // 附近有战斗：并进去（挨着两场就合并）
        Battle joined = null;
        ChunkPos p = chunk.pos();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                Battle b = Coordinator.covering(level, Battle.class, ChunkPos.asLong(p.x + dx, p.z + dz));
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
            Battle b = Coordinator.start(level, new Battle(level));
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    b.addChunk(ChunkPos.asLong(p.x + dx, p.z + dz));
                }
            }
        }
    }

    /** 这个区块里有人在打：锁定了敌人，或者 3 秒内被打过。 */
    private static boolean engaged(ChunkArea chunk) {
        Targeting.Policy policy = Targeting.policy();
        for (GdynNpc npc : chunk.npcs()) {
            Entity locked = Targets.lockedBy(npc);
            if (locked instanceof LivingEntity e && policy.candidate(npc, e)) {
                return true;
            }
            if (npc.getLastHurtByMob() != null && npc.tickCount - npc.getLastHurtByMobTimestamp() < 60) {
                return true;
            }
        }
        return false;
    }

    /** 一场战斗：管着一组区块的上层执行者。 */
    public static class Battle extends Coordinator {
        private int quiet;

        Battle(ServerLevel level) {
            super(level, KIND);
        }

        @Override
        protected void decide() {
            Targeting.Policy policy = Targeting.policy();
            List<LivingEntity> living = living();
            List<GdynNpc> fighters = new ArrayList<>();
            for (LivingEntity e : living) {
                if (e instanceof GdynNpc npc && npc.isAlive() && !npc.obeying()) {
                    fighters.add(npc);
                }
            }
            // 每个人的敌人：自己寻敌范围（至少 24 格，换目标就在这么远里挑）里、按寻敌策略的候选规则。
            // 按区块普查只看附近，不是每人对整场战斗的所有活体各问一遍（大混战里是人数的平方）；
            // 范围外的敌人走近了就进来，跑出战斗区块的会被 follow 扩进来
            Map<GdynNpc, List<LivingEntity>> enemiesOf = new HashMap<>();
            boolean any = false;
            for (GdynNpc npc : fighters) {
                List<LivingEntity> es = ChunkCensus.around(level(), npc.position(), Math.max(24, policy.range(npc)),
                        e -> e != npc && policy.candidate(npc, e));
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
            follow(enemiesOf);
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
        private void follow(Map<GdynNpc, List<LivingEntity>> enemiesOf) {
            Set<Long> wanted = new LinkedHashSet<>();
            for (var e : enemiesOf.entrySet()) {
                wanted.add(ChunkPos.asLong(e.getKey().blockPosition()));
                for (LivingEntity enemy : e.getValue()) {
                    wanted.add(ChunkPos.asLong(enemy.blockPosition()));
                }
            }
            for (long c : wanted) {
                if (!covers(c)) {
                    Battle other = Coordinator.covering(level(), Battle.class, c);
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
            Groups groups = Groups.get(level());
            for (GdynNpc npc : team) {
                if (npc.taskPriority() > PRIORITY) {
                    continue;   // 正在做更急的事（玩家命令、被打还手）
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
                    // 已经有人在打它（比如玩家下的命令）就加入那个分组；没有就新建。分组只是归类，战斗结束时撤的是自己派的单子，
                    // 玩家的命令不受影响
                    Group g = Targets.groups(e).stream().filter(t -> t.key.kind().equals(Groups.ATTACK)).findFirst().orElse(null);
                    if (g == null) {
                        g = groups.create(Groups.attack(e));
                    }
                    if (assign(npc, g, PRIORITY)) {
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
