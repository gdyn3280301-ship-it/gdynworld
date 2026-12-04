package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.api.script.Footing;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

/** 移动台阶(下面的车道调查)。 */
public final class Moves {
    private static final float[] CLEAR_SIDE_ANGLES = {1.2F, -1.2F, 2.4F, -2.4F};

    private Moves() {}

    /**
     * 走到指定点。远距离移动分段进行，因为原版路径受跟随距离属性限制。路径会定期更新，最后一段直接走到精确目标点。持续无法前进时判定失败。
     */
    public static Node goTo(Vec3 target) {
        return new GoTo(target, java.util.Set.of());
    }

    /** 同上，带命令修饰快照：每次开始寻路都发布寻路事件（{@link com.gaodynasty.gdynworld.api.script.PathRequest}），规则脚本据此改这一次的走法。 */
    public static Node goTo(Vec3 target, java.util.Set<String> modifiers) {
        return new GoTo(target, modifiers);
    }

    /** 走向一个 (移动) 实体。永远不会独自结束 */
    public static Node approach(Function<GdynNpc, LivingEntity> target) {
        return new Node() {
            private int repathIn;
            /** 上次算路时目标的位置：目标没怎么动、路还在走就不重算（重算会让 NPC 回头一下）。 */
            private net.minecraft.world.phys.Vec3 lastGoal;

            @Override
            public void start(GdynNpc npc) {
                repathIn = 0;
                lastGoal = null;
            }

            @Override
            public Node.Status tick(GdynNpc npc) {
                LivingEntity t = target.apply(npc);
                if (t == null) {
                    return Node.Status.FAILURE;
                }
                npc.getLookControl().setLookAt(t, 30.0F, 30.0F);
                boolean moved = lastGoal == null || lastGoal.distanceToSqr(t.position()) > 1.5 * 1.5;
                if (--repathIn <= 0 && (npc.getNavigation().isDone() || moved)) {
                    repathIn = 10;
                    lastGoal = t.position();
                    Vec3 delta = t.position().subtract(npc.position());
                    if (delta.lengthSqr() > 56 * 56) {
                        // 远距离追击分段寻路，把这次搜索留在导航范围内。
                        Vec3 waypoint = npc.position().add(delta.normalize().scale(32));
                        npc.getNavigation().moveTo(waypoint.x, waypoint.y, waypoint.z, 1.1);
                    } else if (delta.lengthSqr() > 36 || npc.getSensing().hasLineOfSight(t) || !moveToClearSide(npc, t)) {
                        npc.getNavigation().moveTo(t, 1.1);
                    }
                }
                return Node.Status.RUNNING;
            }

            @Override
            public void stop(GdynNpc npc) {
                npc.getNavigation().stop();
            }

            @Override
            public String phase() {
                return Nodes.PREFIX + "approaching";
            }

            @Override
            public long body() {
                return com.gaodynasty.gdynworld.api.script.BodyParts.LEGS.bit();
            }
        };
    }

    private static boolean moveToClearSide(GdynNpc npc, LivingEntity target) {
        Vec3 side = npc.position().subtract(target.position()).multiply(1, 0, 1).normalize();
        if (side.lengthSqr() < 0.01) {
            return false;
        }
        var level = npc.level();
        var navigation = npc.getNavigation();
        for (float angle : CLEAR_SIDE_ANGLES) {
            BlockPos feet = BlockPos.containing(target.position().add(side.yRot(angle).scale(1.65)));
            if (!level.isLoaded(feet) || !level.getWorldBorder().isWithinBounds(feet)) {
                continue;
            }
            Vec3 stand = Footing.snap(level, Vec3.atBottomCenterOf(feet));
            if (stand == null) {
                continue;
            }
            Vec3 eyes = stand.add(0, npc.getEyeHeight(), 0);
            if (!level.noCollision(npc, npc.getBoundingBox().move(stand.subtract(npc.position())))
                    || level.clip(new ClipContext(eyes, target.getEyePosition(), ClipContext.Block.COLLIDER,
                            ClipContext.Fluid.NONE, npc)).getType() != HitResult.Type.MISS) {
                continue;
            }
            if (navigation.moveTo(stand.x, stand.y, stand.z, 0, 1.1)
                    && navigation.getPath() != null && navigation.getPath().canReach()) {
                return true;
            }
        }
        return false;
    }

    /** 永远不会自行结束。 */
    public static Node guard() {
        return Nodes.action("guarding", npc -> {
            npc.getNavigation().stop();
            return Node.Status.RUNNING;
        });
    }

    private static final class GoTo implements Node {
        private static final double ARRIVE_DISTANCE = 0.3;
        private static final double ARRIVE_HEIGHT = 0.6;
        private static final double FINAL_APPROACH = 2.0;
        private static final double MAX_LEG = 40.0;
        private static final int REPATH_INTERVAL = 20;
        private static final int STUCK_LIMIT = 100;
        private static final double SPEED = 1.0;

        private final Vec3 target;
        private int repathIn;
        private int stuckTicks;
        private double bestDistance;
        private boolean arriving;

        private final java.util.Set<String> modifiers;
        /** 这一次寻路覆盖前的代价（结束时恢复）。 */
        private final java.util.Map<net.minecraft.world.level.pathfinder.PathType, Float> previousMalus =
                new java.util.EnumMap<>(net.minecraft.world.level.pathfinder.PathType.class);

        GoTo(Vec3 target, java.util.Set<String> modifiers) {
            this.target = target;
            this.modifiers = java.util.Set.copyOf(modifiers);
        }

        /** 发布寻路事件：从任务给的基础走法出发，规则脚本按修饰改，然后用到这一次寻路上。 */
        private void plan(GdynNpc npc) {
            restore(npc);
            var base = basePolicy != null ? basePolicy : npc.pathPolicy();
            var req = new com.gaodynasty.gdynworld.api.script.PathRequest(npc, target, modifiers);
            req.dig = base.dig;
            req.place = base.place;
            com.gaodynasty.gdynworld.internal.script.ScriptRuntime.firePath(req);
            npc.setPathPolicy(req.dig ? com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.DIG_AND_BRIDGE
                    : req.place ? com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.BRIDGE : com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.NONE);
            if (req.swim) {
                req.malus.putIfAbsent(net.minecraft.world.level.pathfinder.PathType.WATER, 0.0F);
            }
            req.malus.forEach((type, cost) -> {
                previousMalus.put(type, npc.getPathfindingMalus(type));
                npc.setPathfindingMalus(type, cost);
            });
            if (npc.getNavigation() instanceof com.gaodynasty.gdynworld.internal.npc.ai.path.NpcNavigation nav) {
                nav.setOpenDoors(req.openDoors);
            }
        }

        private void restore(GdynNpc npc) {
            for (var entry : previousMalus.entrySet()) {
                npc.setPathfindingMalus(entry.getKey(), entry.getValue());
            }
            previousMalus.clear();
        }

        @Override
        public void start(GdynNpc npc) {
            if (basePolicy == null) {
                basePolicy = npc.pathPolicy();   // 任务给的基础走法（之后每次重算都从它出发，不叠加上次改过的）
            }
            // 寻路事件在 repath 里发：每次开始（含恢复）和每次重算都按修饰重新问一遍
            lastPlan = -1;
            lastCheckDistance = Double.MAX_VALUE;
            clearing = false;
            if (npc.getNavigation() instanceof com.gaodynasty.gdynworld.internal.npc.ai.path.NpcNavigation nav) {
                nav.allowHands(false);   // 先只拿腿，路上要动手时再申请
            }
            stuckTicks = 0;
            bestDistance = Double.MAX_VALUE;
            arriving = false;
            repath(npc);
        }

        @Override
        public Node.Status tick(GdynNpc npc) {
            double distance = horizontal(npc);
            double height = Math.abs(npc.getY() - target.y);
            boolean sameLevel = height <= ARRIVE_HEIGHT;
            if (distance < ARRIVE_DISTANCE && sameLevel) {
                return Node.Status.SUCCESS;
            }
            double remaining = Math.hypot(distance, height);
            // 这一刻能跑说明上一刻声明的部位都拿到了：上一刻在清路（声明了手）才放行动手
            if (npc.getNavigation() instanceof com.gaodynasty.gdynworld.internal.npc.ai.path.NpcNavigation nav) {
                nav.allowHands(clearing);
                clearing = nav.currentAction() != null;
            } else {
                clearing = false;
            }
            if (clearing || remaining < bestDistance - 0.1) { // 上台阶也算有进展
                bestDistance = remaining;
                stuckTicks = 0;
            } else if (++stuckTicks > STUCK_LIMIT) {
                return Node.Status.FAILURE; // 不能到达那里。放弃，而不是永远走进墙上
            }
            arriving = !clearing && distance < FINAL_APPROACH && sameLevel
                    && npc.level().noCollision(npc, npc.getBoundingBox().expandTowards(target.x - npc.getX(), 0, target.z - npc.getZ()));
            if (arriving) {
                // 寻路只负责走到目标方块内，最后一小段直接走到精确目标点。
                npc.getNavigation().stop();
                npc.getMoveControl().setWantedPosition(target.x, target.y, target.z, SPEED);
            } else if (npc.getNavigation().isDone()) {
                repath(npc);   // 这一段走完了（或者没路）：算下一段
            } else if (--repathIn <= 0) {
                // 路还在走：有进展就不重算。每次重算新路径都从脚下那格的中心开始，已经走过中心的话会回头一下，看着像走着走着停一下、往回退
                if (remaining < lastCheckDistance - 0.5 || clearing) {
                    repathIn = REPATH_INTERVAL;
                } else {
                    repath(npc);   // 一整个间隔没进展：重算
                }
                lastCheckDistance = remaining;
            }
            return Node.Status.RUNNING;
        }

        @Override
        public void stop(GdynNpc npc) {
            npc.getNavigation().stop();
            if (npc.getNavigation() instanceof com.gaodynasty.gdynworld.internal.npc.ai.path.NpcNavigation nav) {
                nav.allowHands(true);
            }
            clearing = false;
            restore(npc);
        }

        @Override
        public String phase() {
            // 一段时间没有进步：说吧 (稍后就放弃了).
            return Nodes.PREFIX + (stuckTicks > STUCK_LIMIT / 2 ? "blocked" : arriving ? "arriving" : "pathing");
        }

        /** 走路占腿；路上在挖障碍、垫方块时再加上手。 */
        @Override
        public long body() {
            long legs = com.gaodynasty.gdynworld.api.script.BodyParts.LEGS.bit();
            return clearing ? legs | com.gaodynasty.gdynworld.api.script.BodyParts.HANDS.bit() : legs;
        }

        /** 这一刻在不在挖 / 垫（由 tick 更新）。 */
        private boolean clearing;
        /** start 时任务给的基础走法。 */
        private com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy basePolicy;
        /** 上次发寻路事件的 tickCount（-1 = 这次开始后还没发过）。 */
        private int lastPlan = -1;
        /** 上次检查进展时离目标的距离。 */
        private double lastCheckDistance = Double.MAX_VALUE;

        private void repath(GdynNpc npc) {
            repathIn = REPATH_INTERVAL;
            if (lastPlan < 0 || npc.tickCount - lastPlan >= REPATH_INTERVAL) {   // 重新发寻路事件（找不到路时 repath 每刻都来，事件按间隔发）
                lastPlan = npc.tickCount;
                plan(npc);
            }
            Vec3 goal = target;
            double distance = horizontal(npc);
            if (distance > MAX_LEG) {
                double f = MAX_LEG / distance;
                double x = npc.getX() + (target.x - npc.getX()) * f;
                double z = npc.getZ() + (target.z - npc.getZ()) * f;
                BlockPos column = BlockPos.containing(x, npc.getY(), z);
                double y = npc.level().isLoaded(column)
                        ? npc.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ())
                        : npc.getY();
                goal = new Vec3(x, y, z);
            }
            npc.getNavigation().moveTo(goal.x, goal.y, goal.z, goal == target ? 0 : 2, SPEED);
        }

        private double horizontal(GdynNpc npc) {
            double dx = target.x - npc.getX();
            double dz = target.z - npc.getZ();
            return Math.sqrt(dx * dx + dz * dz);
        }
    }
}
