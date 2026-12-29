package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.move.GroundMode;
import com.gaodynasty.gdynworld.internal.npc.ai.path.NpcNavigation;
import com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy;
import com.gaodynasty.gdynworld.internal.physics.movement.FlatGround;
import com.gaodynasty.gdynworld.internal.physics.movement.Movement;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import java.util.Map;
import java.util.function.Function;

/** Advisory destinations only. The weapon still checks the real target, range and sight. */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class CombatApproach implements Function<GdynNpc, Vec3> {
    private static final Map<ServerLevel, Int2ObjectOpenHashMap<Group>> GROUPS = PerLevel.map();
    private static final double[] X = {1,.707,0,-.707,-1,-.707,0,.707};
    private static final double[] Z = {0,.707,1,.707,0,-.707,-1,-.707};
    private final Fight.Target target;
    private boolean melee, grouped;
    private int selected;

    CombatApproach(Fight.Target target) { this.target = target; }

    void selected(Weapons.Weapon weapon, LivingEntity enemy) {
        melee = weapon instanceof Weapons.Melee;
        selected = enemy.getId();
    }

    public boolean grouped() { return grouped; }

    private static final class Group {
        long last, sharedUntil;
        int previous;
        int[] owners;
        long[] expiry;
    }

    @SubscribeEvent
    static void expire(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.getGameTime() % 10 != 0) return;
        var map = GROUPS.get(level);
        if (map != null) {
            long now = level.getGameTime();
            map.values().removeIf(g -> g.last > now || now - g.last > 10);
        }
    }

    @Override public Vec3 apply(GdynNpc npc) {
        grouped = false;
        LivingEntity enemy = target.get(npc);
        if (enemy == null) return null;
        npc.getLookControl().setLookAt(enemy, 30, 30);
        Vec3 center = enemy.position();
        if (!melee || selected != enemy.getId() || !GdynServerConfig.combatGroups()
                || !(npc.level() instanceof ServerLevel level) || npc.getClass() != GdynNpc.class
                || npc.moveMode() != GroundMode.INSTANCE || npc.pathPolicy() != PathPolicy.NONE
                || !(npc.getNavigation() instanceof NpcNavigation nav) || !nav.marchSharing()
                || npc.customMeleeReach() || npc.isPassenger()) return center;

        var groups = GROUPS.computeIfAbsent(level, l -> new Int2ObjectOpenHashMap<>());
        Group g = groups.get(selected);
        long now = level.getGameTime();
        if (g == null || now < g.last || now - g.last > 10) {
            if (groups.size() >= 8192) return center;
            groups.put(selected, g = new Group());
            g.previous = npc.getId();
            g.sharedUntil = Long.MIN_VALUE;
        }
        if (g.previous != npc.getId() && now - g.last <= 3) g.sharedUntil = now + 4;
        g.previous = npc.getId();
        g.last = now;
        grouped = g.sharedUntil >= now;
        double distance = npc.distanceToSqr(center);
        if (!grouped || distance > 64 || distance < 1 || !npc.onGround() || !enemy.onGround()
                || enemy.isPassenger() || center.y != npc.getY() || center.y != Math.floor(center.y)
                || npc.getBbWidth() > .75 || enemy.getBbWidth() > 1 || npc.getBbWidth() < .5 || enemy.getBbWidth() < .5
                || Movement.held(npc) || Movement.held(enemy)) return center;
        if (g.owners == null) {
            g.owners = new int[8];
            g.expiry = new long[8];
        }
        int id = npc.getId(), best = -1;
        double score = -Double.MAX_VALUE;
        double dx = npc.getX()-center.x, dz = npc.getZ()-center.z;
        for (int i=0; i<8; i++) {
            if (g.expiry[i] > now) {
                if (g.owners[i] == id) { best = i; break; }
                continue;
            }
            double dot = dx*X[i] + dz*Z[i];
            if (dot > score) { score = dot; best = i; }
        }
        if (best < 0) return center;
        // Never make an attacker walk through the victim just to fill a free slot.
        if (dx*X[best] + dz*Z[best] < 0) {
            if (g.owners[best] == id) g.expiry[best] = now;
            return center;
        }
        Vec3 slot = center.add(1.16*X[best], 0, 1.16*Z[best]);
        if (!FlatGround.standingSpace(npc, slot)) {
            g.expiry[best] = now;
            return center;
        }
        g.owners[best] = id;
        g.expiry[best] = now + 4;
        return slot;
    }
}
