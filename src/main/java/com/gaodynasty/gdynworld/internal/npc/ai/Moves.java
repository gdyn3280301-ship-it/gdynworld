package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

/** Movement steps (vanilla pathfinding underneath). */
public final class Moves {
    private Moves() {}

    /**
     * Walk to a point. Long trips go in legs (vanilla paths are limited by the follow-range
     * attribute); paths refresh now and then; the last bit is walked straight onto the exact point.
     * Fails if it makes no progress for a while (can't get there).
     */
    public static Node goTo(Vec3 target) {
        return new GoTo(target);
    }

    /** Walk toward a (moving) entity; never ends on its own — combine it with a condition. */
    public static Node approach(Function<GdynNpc, LivingEntity> target) {
        return new Node() {
            private int repathIn;

            @Override
            public void start(GdynNpc npc) {
                repathIn = 0;
            }

            @Override
            public Node.Status tick(GdynNpc npc) {
                LivingEntity t = target.apply(npc);
                if (t == null) {
                    return Node.Status.FAILURE;
                }
                npc.getLookControl().setLookAt(t, 30.0F, 30.0F);
                if (--repathIn <= 0 || npc.getNavigation().isDone()) {
                    repathIn = 10;
                    npc.getNavigation().moveTo(t, 1.1);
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
        };
    }

    /** Stand still on guard (hold position). Never ends on its own. */
    public static Node guard() {
        return Nodes.action("guarding", npc -> {
            npc.getNavigation().stop();
            return Node.Status.RUNNING;
        });
    }

    private static final class GoTo implements Node {
        private static final double ARRIVE_DISTANCE = 0.3;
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

        GoTo(Vec3 target) {
            this.target = target;
        }

        @Override
        public void start(GdynNpc npc) {
            stuckTicks = 0;
            bestDistance = Double.MAX_VALUE;
            arriving = false;
            repath(npc);
        }

        @Override
        public Node.Status tick(GdynNpc npc) {
            double distance = horizontal(npc);
            boolean sameLevel = Math.abs(npc.getY() - target.y) < 1.5;
            if (distance < ARRIVE_DISTANCE && sameLevel) {
                return Node.Status.SUCCESS;
            }
            boolean clearing = npc.getNavigation() instanceof com.gaodynasty.gdynworld.internal.npc.ai.path.NpcNavigation nav
                    && nav.currentAction() != null;
            if (clearing || distance < bestDistance - 0.1) { // digging / bridging on the way counts as progress
                bestDistance = distance;
                stuckTicks = 0;
            } else if (++stuckTicks > STUCK_LIMIT) {
                return Node.Status.FAILURE; // can't get there; give up rather than walk into a wall forever
            }
            arriving = distance < FINAL_APPROACH && sameLevel;
            if (arriving) {
                // Pathfinding only gets "into the right block"; walk the last bit straight onto the point.
                npc.getNavigation().stop();
                npc.getMoveControl().setWantedPosition(target.x, target.y, target.z, SPEED);
            } else if (--repathIn <= 0 || npc.getNavigation().isDone()) {
                repath(npc);
            }
            return Node.Status.RUNNING;
        }

        @Override
        public void stop(GdynNpc npc) {
            npc.getNavigation().stop();
        }

        @Override
        public String phase() {
            // Making no progress for a while: say so (it gives up a bit later).
            return Nodes.PREFIX + (stuckTicks > STUCK_LIMIT / 2 ? "blocked" : arriving ? "arriving" : "pathing");
        }

        private void repath(GdynNpc npc) {
            repathIn = REPATH_INTERVAL;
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
