package combat;

import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.Autonomy;
import com.gaodynasty.gdynworld.api.script.Footing;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Tasks;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** 战斗规则。受伤后检查是否需要撤退，成功找到安全退路才提交步行任务。 */
public class LowHealthRetreat extends RuleScript {
    private static final double HEALTH_FRACTION = 0.25;
    private static final double THREAT_RANGE = 8;
    private static final int PRIORITY = 9;
    private final Set<UUID> pending = new HashSet<>();

    @Override
    public void onDetach(MinecraftServer server) {
        pending.clear();
    }

    @After("hurt")
    public boolean checkRetreat(GdynNpc npc, Args args, boolean hurt) {
        if (hurt && shouldRetreat(npc) && npc.level() instanceof ServerLevel level && pending.add(npc.getUUID())) {
            Gdyn.later(level, 1, () -> tryRetreat(level, npc));
        }
        return hurt;
    }

    private static boolean shouldRetreat(GdynNpc npc) {
        return npc.isAlive() && !Autonomy.obeying(npc) && Autonomy.beats(PRIORITY, Autonomy.busy(npc))
                && npc.getHealth() < npc.getMaxHealth() * HEALTH_FRACTION;
    }

    private void tryRetreat(ServerLevel level, GdynNpc npc) {
        if (!pending.remove(npc.getUUID()) || npc.level() != level || !npc.onGround() || !shouldRetreat(npc)) {
            return;
        }
        LivingEntity threat = null;
        double closest = THREAT_RANGE * THREAT_RANGE;
        for (LivingEntity candidate : level.getEntitiesOfClass(LivingEntity.class, npc.getBoundingBox().inflate(THREAT_RANGE),
                other -> Fight.isEnemy(npc, other))) {
            double distance = npc.distanceToSqr(candidate);
            if (distance < closest) {
                closest = distance;
                threat = candidate;
            }
        }
        if (threat == null) {
            return;
        }

        var probe = new GroundPathNavigation(npc, level);
        for (int attempt = 0; attempt < 3; attempt++) {
            Vec3 point = DefaultRandomPos.getPosAway(npc, 10, 3, threat.position());
            if (point == null || point.distanceToSqr(threat.position()) <= closest + 4) {
                continue;
            }
            BlockPos feet = BlockPos.containing(point);
            if (!level.isLoaded(feet) || !level.getWorldBorder().isWithinBounds(feet)) {
                continue;
            }
            Vec3 stand = Footing.snap(level, point);
            if (stand == null || stand.distanceToSqr(threat.position()) <= closest + 4) {
                continue;
            }
            var path = probe.createPath(BlockPos.containing(stand), 0);
            if (path != null && path.canReach()) {
                Autonomy.propose(npc, PRIORITY, Tasks.walkTo(stand));
                return;
            }
        }
    }
}
