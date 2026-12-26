package core;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Damages;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ServerLoad;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 服务器智能自动清理机器人：
 * 1) 定时巡检 + 接入 {@link ServerLoad} 负载自适应应急；
 * 2) 清理无主物理残骸、堆积掉落物（先合并堆叠）、插地箭矢与地图方块裂纹（{@link Damages#clear}）；
 * 3) 保护存档载具、正在乘坐的载具、命名/附魔贵重物品、领地/建筑内物品与玩家近身新掉落物；
 * 4) 视野内可选派发轻量「清洁无人机」彩蛋飞来吸附清理，远处与高压时直接后台静默清理。
 */
@Script(defaultOn = true)
public class AutoCleanup extends RuleScript {
    private static final String DRONE_TAG = "core:cleanup_drone";
    public static volatile AutoCleanup active;

    static final Param<Boolean> ENABLED = Param.bool("enabled", true).label("param.gdynworld.cleanup.enabled").order(0);
    static final Param<Integer> INTERVAL = Param.integer("interval_seconds", 300).range(30, 3600).step(30).label("param.gdynworld.cleanup.interval").order(1);
    static final Param<Double> IDLE_SKIP = Param.decimal("idle_skip_mspt", 15.0).range(0, 50).step(1).label("param.gdynworld.cleanup.idle_skip").order(2);
    static final Param<Double> URGENT_MSPT = Param.decimal("urgent_mspt", 35.0).range(15, 100).step(1).label("param.gdynworld.cleanup.urgent_mspt").order(3);
    static final Param<Integer> MAX_ITEMS = Param.integer("max_items", 500).range(50, 5000).step(50).label("param.gdynworld.cleanup.max_items").order(4);
    static final Param<Integer> MAX_DEBRIS = Param.integer("max_debris", 50).range(10, 500).step(10).label("param.gdynworld.cleanup.max_debris").order(5);
    static final Param<Integer> DEBRIS_AGE = Param.integer("debris_age_seconds", 45).range(5, 600).step(5).label("param.gdynworld.cleanup.debris_age").order(6);
    static final Param<Integer> FRESH_GRACE = Param.integer("fresh_item_grace_seconds", 60).range(0, 600).step(10).label("param.gdynworld.cleanup.fresh_grace").order(7);
    static final Param<Integer> SAFE_RADIUS = Param.integer("player_safe_radius", 16).range(0, 64).step(4).label("param.gdynworld.cleanup.safe_radius").order(8);
    static final Param<Boolean> PROTECT_VALUABLE = Param.bool("protect_valuable", true).label("param.gdynworld.cleanup.protect_valuable").order(9);
    static final Param<Boolean> PROTECT_BUILDINGS = Param.bool("protect_buildings", true).label("param.gdynworld.cleanup.protect_buildings").order(10);
    static final Param<Boolean> MERGE_FIRST = Param.bool("merge_before_delete", true).label("param.gdynworld.cleanup.merge_first").order(11);
    static final Param<Boolean> CLEAR_CRACKS = Param.bool("clear_cracks", true).label("param.gdynworld.cleanup.clear_cracks").order(12);
    static final Param<Boolean> ENABLE_DRONE = Param.bool("enable_drone", true).label("param.gdynworld.cleanup.enable_drone").order(13);
    static final Param<Integer> DRONE_RANGE = Param.integer("drone_view_range", 48).range(12, 128).step(8).label("param.gdynworld.cleanup.drone_range").order(14);
    static final Param<Integer> MAX_DRONES = Param.integer("max_drones", 3).range(1, 10).step(1).label("param.gdynworld.cleanup.max_drones").order(15);
    static final Param<Boolean> ACTIONBAR = Param.bool("announce_actionbar", true).label("param.gdynworld.cleanup.actionbar").order(16);

    /** 记录无主临时刚体首次出现刻，超过阈值才视为可清残骸。 */
    private final Map<RigidBody, Integer> firstSeen = new WeakHashMap<>();

    /** 视野内活跃的轻量清洁无人机。 */
    private static final class Drone {
        final RigidBody body;
        final ServerLevel level;
        final Vec3 target;
        int life;

        Drone(RigidBody body, ServerLevel level, Vec3 target) {
            this.body = body;
            this.level = level;
            this.target = target;
        }
    }

    private final List<Drone> drones = new ArrayList<>();
    private int nextSweepTick = -1;
    private int lastWarned = -1;
    private int urgentTicks = 0;

    @Override
    public void onAttach(MinecraftServer server) {
        active = this;
    }

    @Override
    public void onDetach(MinecraftServer server) {
        if (active == this) active = null;
        clearDrones();
        firstSeen.clear();
        nextSweepTick = -1;
    }

    private void clearDrones() {
        for (Drone d : drones) {
            if (d.body.active()) d.body.close();
        }
        drones.clear();
    }

    /** 驱动视野内的清洁无人机飞行与吸附特效。 */
    @Update(interval = 2)
    public void tickDrones(MinecraftServer server) {
        if (drones.isEmpty()) return;
        boolean overloaded = ServerLoad.atLeast(ServerLoad.Level.OVERLOADED);
        Iterator<Drone> it = drones.iterator();
        while (it.hasNext()) {
            Drone d = it.next();
            d.life += 2;
            if (overloaded || !d.body.active() || d.life > 70) {
                if (d.body.active()) d.body.close();
                it.remove();
                continue;
            }
            Vec3 pos = d.body.position();
            if (d.life < 45) {
                Vec3 to = d.target.add(0, 1.4, 0).subtract(pos);
                double dist = to.length();
                Vec3 vel = dist > 0.4 ? to.scale(Math.min(10.0, dist * 3.5) / dist) : Vec3.ZERO;
                d.body.velocity(vel, new Vec3(0, 3.5, 0));
                if (d.life % 4 == 0) {
                    d.level.sendParticles(ParticleTypes.END_ROD, d.target.x, d.target.y + 0.3, d.target.z, 3, 0.6, 0.3, 0.6, 0.04);
                }
            } else {
                d.body.velocity(new Vec3(0, 7.0, 0), new Vec3(0, 6.0, 0));
                if (d.life == 46) {
                    d.level.sendParticles(ParticleTypes.CLOUD, pos.x, pos.y, pos.z, 6, 0.3, 0.2, 0.3, 0.05);
                }
            }
        }
    }

    /** 每秒巡检一次：维护倒计时、检测负载应急、触发预告与清扫。 */
    @Update(interval = 20)
    public void monitor(MinecraftServer server) {
        if (!ENABLED.get(this)) return;
        int now = server.getTickCount();
        int intervalTicks = Math.max(600, INTERVAL.get(this) * 20);
        if (nextSweepTick < 0) nextSweepTick = now + intervalTicks;

        // 记录当前无主临时刚体的首次出现时间，并统计高压指标
        int totalItems = 0, totalDebris = 0;
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity e : level.getAllEntities()) {
                if (e instanceof ItemEntity) totalItems++;
            }
            for (RigidBody b : Bodies.near(level, Vec3.ZERO, 1e9)) {
                if (isLooseDebris(level, b)) {
                    firstSeen.putIfAbsent(b, now);
                    totalDebris++;
                }
            }
        }

        boolean highPressure = ServerLoad.ms() >= URGENT_MSPT.get(this)
                || totalItems >= MAX_ITEMS.get(this)
                || totalDebris >= MAX_DEBRIS.get(this);
        if (highPressure) urgentTicks += 20;
        else urgentTicks = 0;

        // 连续 3 秒高压则提前触发应急清理（15 秒预告）
        if (urgentTicks >= 60 && nextSweepTick - now > 300) {
            nextSweepTick = now + 300;
            lastWarned = -1;
        }

        int leftSec = Math.max(0, (nextSweepTick - now + 10) / 20);
        if (leftSec == 60 || leftSec == 15 || leftSec == 5) {
            if (lastWarned != leftSec) {
                lastWarned = leftSec;
                announce(server, Component.translatable("message.gdynworld.cleanup.warn", leftSec));
            }
        }

        if (now >= nextSweepTick) {
            nextSweepTick = now + intervalTicks;
            lastWarned = -1;
            urgentTicks = 0;
            // 空闲且垃圾很少时跳过，不打扰玩家
            if (!highPressure && ServerLoad.ms() < IDLE_SKIP.get(this) && totalItems < 40 && totalDebris < 5 && !CLEAR_CRACKS.get(this)) {
                return;
            }
            Result res = sweep(server, false);
            if (res.total() > 0) {
                announce(server, Component.translatable("message.gdynworld.cleanup.done",
                        res.items, res.debris, res.arrows, res.cracks));
            }
        }
    }

    public record Result(int items, int debris, int arrows, int cracks, int merged) {
        public int total() { return items + debris + arrows + cracks; }
    }

    /** 执行一次全服清扫（{@code force = true} 时无视空闲跳过与新落地保护，供测试或管理员立即清扫使用）。 */
    public Result sweep(MinecraftServer server, boolean force) {
        int now = server.getTickCount();
        int debrisMinAge = force ? 0 : DEBRIS_AGE.get(this) * 20;
        int freshGrace = force ? 0 : FRESH_GRACE.get(this) * 20;
        double safeR2 = force ? 0 : (double) SAFE_RADIUS.get(this) * SAFE_RADIUS.get(this);
        boolean protectVal = PROTECT_VALUABLE.get(this);
        boolean protectBld = PROTECT_BUILDINGS.get(this);
        boolean merge = MERGE_FIRST.get(this);
        boolean clearCracks = CLEAR_CRACKS.get(this);
        boolean useDrone = ENABLE_DRONE.get(this) && !ServerLoad.atLeast(ServerLoad.Level.OVERLOADED);
        double droneR2 = (double) DRONE_RANGE.get(this) * DRONE_RANGE.get(this);
        int maxDrones = MAX_DRONES.get(this);

        int removedItems = 0, removedDebris = 0, removedArrows = 0, clearedCracks = 0, mergedStacks = 0;

        for (ServerLevel level : server.getAllLevels()) {
            List<ServerPlayer> players = level.players();
            List<ItemEntity> candidates = new ArrayList<>();
            List<AbstractArrow> arrows = new ArrayList<>();
            Vec3 droneSpot = null;

            for (Entity e : level.getAllEntities()) {
                if (e instanceof ItemEntity item && item.isAlive()) {
                    if (!isProtectedItem(level, item, players, safeR2, freshGrace, protectVal, protectBld)) {
                        candidates.add(item);
                    }
                } else if (e instanceof AbstractArrow arrow && arrow.isAlive() && arrow.tickCount > (force ? 20 : 600)) {
                    arrows.add(arrow);
                }
            }

            if (merge && candidates.size() > 1) {
                mergedStacks += mergeItems(candidates);
            }

            for (ItemEntity item : candidates) {
                if (!item.isAlive() || item.getItem().isEmpty()) continue;
                if (droneSpot == null && nearAnyPlayer(item.position(), players, droneR2)) droneSpot = item.position();
                item.discard();
                removedItems++;
            }

            for (AbstractArrow arrow : arrows) {
                if (arrow.isAlive()) {
                    arrow.discard();
                    removedArrows++;
                }
            }

            List<RigidBody> debris = new ArrayList<>();
            for (RigidBody b : Bodies.near(level, Vec3.ZERO, 1e9)) {
                if (!isLooseDebris(level, b)) continue;
                int born = firstSeen.computeIfAbsent(b, k -> now);
                if (now - born >= debrisMinAge) debris.add(b);
            }
            for (RigidBody b : debris) {
                if (!b.active()) continue;
                if (droneSpot == null && nearAnyPlayer(b.position(), players, droneR2)) droneSpot = b.position();
                b.close();
                firstSeen.remove(b);
                removedDebris++;
            }

            if (clearCracks) {
                clearedCracks += Damages.clear(level);
            }

            if (useDrone && droneSpot != null && drones.size() < maxDrones) {
                spawnDrone(level, droneSpot);
            }
        }
        return new Result(removedItems, removedDebris, removedArrows, clearedCracks, mergedStacks);
    }

    private static boolean isLooseDebris(ServerLevel level, RigidBody b) {
        if (!b.active() || !b.tag().isEmpty() || !b.parts().isEmpty()) return false;
        if (DRONE_TAG.equals(b.tag())) return false;
        // 有玩家坐着的载具绝对不清
        for (ServerPlayer p : level.players()) {
            if (Seats.of(p) == b) return false;
        }
        // 只清体积较小的无主临时碎片/残骸，保护大型未打标签载具
        return b.mass() > 0 && b.mass() <= 30.0 && b.pieces().size() <= 1;
    }

    private static boolean isProtectedItem(ServerLevel level, ItemEntity item, List<ServerPlayer> players,
                                           double safeR2, int freshGrace, boolean protectVal, boolean protectBld) {
        ItemStack stack = item.getItem();
        if (stack.isEmpty()) return false;
        if (protectVal) {
            if (stack.has(DataComponents.CUSTOM_NAME) || stack.isEnchanted()) return true;
        }
        if (protectBld && BuildingManager.get(level).at(item.blockPosition()) != null) return true;
        if (safeR2 > 0 && item.getAge() < freshGrace && nearAnyPlayer(item.position(), players, safeR2)) return true;
        return false;
    }

    private static boolean nearAnyPlayer(Vec3 pos, List<ServerPlayer> players, double maxDistSq) {
        for (ServerPlayer p : players) {
            if (p.position().distanceToSqr(pos) <= maxDistSq) return true;
        }
        return false;
    }

    private static int mergeItems(List<ItemEntity> items) {
        int merged = 0;
        for (int i = 0; i < items.size(); i++) {
            ItemEntity a = items.get(i);
            if (!a.isAlive()) continue;
            ItemStack sa = a.getItem();
            if (sa.isEmpty() || sa.getCount() >= sa.getMaxStackSize()) continue;
            for (int j = i + 1; j < items.size(); j++) {
                ItemEntity b = items.get(j);
                if (!b.isAlive() || a.distanceToSqr(b) > 9.0) continue;
                ItemStack sb = b.getItem();
                if (!ItemStack.isSameItemSameComponents(sa, sb)) continue;
                int room = sa.getMaxStackSize() - sa.getCount();
                if (room <= 0) break;
                int move = Math.min(room, sb.getCount());
                sa.grow(move);
                sb.shrink(move);
                a.setItem(sa);
                if (sb.isEmpty()) {
                    b.discard();
                    merged++;
                } else {
                    b.setItem(sb);
                }
            }
        }
        return merged;
    }

    private void spawnDrone(ServerLevel level, Vec3 target) {
        Vec3 start = target.add(0, 7.5, 0);
        RigidBody body = Bodies.create(this, level, Colliders.box(0.55, 0.35, 0.55))
                .at(start).mass(1.0).gravityScale(0).keep(DRONE_TAG)
                .look(Blocks.SEA_LANTERN.defaultBlockState()).spawn();
        drones.add(new Drone(body, level, target));
        level.playSound(null, target.x, target.y, target.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.AMBIENT, 0.6F, 1.3F);
    }

    private void announce(MinecraftServer server, Component msg) {
        boolean bar = ACTIONBAR.get(this);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            p.displayClientMessage(msg, bar);
        }
    }
}
