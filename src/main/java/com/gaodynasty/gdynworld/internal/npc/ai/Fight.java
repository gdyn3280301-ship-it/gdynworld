package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;

/**
 * Fighting as steps. A fight is: "repeat { if the target is in reach of my weapon → attack it
 * (the weapon's own cycle), otherwise → approach it }" — written below exactly like that.
 */
public final class Fight {
    /** How far units notice enemies on their own. */
    public static final double NOTICE_RANGE = 10.0;

    private Fight() {}

    /** Who counts as an enemy. TODO: faction attack relations once factions exist. */
    public static boolean isEnemy(GdynNpc npc, Entity e) {
        return e instanceof LivingEntity living && living.isAlive() && e instanceof Enemy && !(e instanceof GdynNpc)
                && !(e instanceof Player);
    }

    @Nullable
    public static LivingEntity nearestEnemy(GdynNpc npc, double range) {
        AABB box = npc.getBoundingBox().inflate(range);
        return npc.level().getEntitiesOfClass(LivingEntity.class, box, e -> isEnemy(npc, e) && npc.hasLineOfSight(e)
                        && e.distanceToSqr(npc) <= range * range).stream()
                .min(Comparator.comparingDouble(e -> e.distanceToSqr(npc))).orElse(null);
    }

    /** A target that may come and go (picked by a scan, or fixed by an order). */
    public static final class Target {
        private int id = -1;

        public void set(@Nullable LivingEntity entity) {
            id = entity != null ? entity.getId() : -1;
        }

        @Nullable
        public LivingEntity get(GdynNpc npc) {
            return id >= 0 && npc.level().getEntity(id) instanceof LivingEntity e && e.isAlive() ? e : null;
        }

        public boolean present(GdynNpc npc) {
            return get(npc) != null;
        }
    }

    /**
     * Fight the target: attack when in reach, otherwise approach ({@code mayMove = false}: only
     * attack, never approach — hold position). Runs while the target lives; never succeeds by itself.
     */
    public static Node engage(Target target, boolean mayMove) {
        Node weaponCycle = new Node() {
            private Node current;

            @Override
            public void start(GdynNpc npc) {
                current = Weapons.of(npc).attack(target::get); // weapon picked fresh for every attack
                current.start(npc);
            }

            @Override
            public Node.Status tick(GdynNpc npc) {
                return current.tick(npc);
            }

            @Override
            public void stop(GdynNpc npc) {
                if (current != null) {
                    current.stop(npc);
                }
            }

            @Override
            public String phase() {
                return current != null ? current.phase() : "";
            }
        };
        Nodes.Branch inReach = Nodes.when(npc -> {
            LivingEntity t = target.get(npc);
            return t != null && Weapons.of(npc).inReach(npc, t);
        }, weaponCycle);
        Node behaviour = mayMove
                ? Nodes.select(inReach, Nodes.otherwise(Moves.approach(target::get)))
                : Nodes.select(inReach, Nodes.otherwise(Moves.guard()));
        return Nodes.repeat(behaviour);
    }
}
