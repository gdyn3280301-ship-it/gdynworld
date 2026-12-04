package benchmarks;

import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.Orig;
import com.gaodynasty.gdynworld.api.script.Replace;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;

/** Temporary world rule for measuring vanilla NPC collision overhead. */
@Script(defaultOn = false)
public class NpcNoCollisionBenchmark extends RuleScript {
    @Around(value = "move", params = {MoverType.class, Vec3.class})
    public void moveWithoutCollision(GdynNpc npc, Orig<Void> original) {
        boolean previous = npc.noPhysics;
        npc.noPhysics = true;
        try {
            original.call();
        } finally {
            npc.noPhysics = previous;
        }
    }

    @Replace("pushEntities")
    public void skipPushScan(GdynNpc npc, Args args) {}

    @Replace(value = "push", params = Entity.class)
    public void skipEntityPush(GdynNpc npc, Args args) {}

    @Replace("isPushable")
    public boolean isPushable(GdynNpc npc, Args args) {
        return false;
    }

    @Replace("canBeCollidedWith")
    public boolean canBeCollidedWith(GdynNpc npc, Args args) {
        return false;
    }

    @Replace(value = "canCollideWith", params = Entity.class)
    public boolean canCollideWith(GdynNpc npc, Args args) {
        return false;
    }

    @Replace("isInWall")
    public boolean isInWall(GdynNpc npc, Args args) {
        return false;
    }

    @Replace("checkInsideBlocks")
    public void skipBlockContact(GdynNpc npc, Args args) {}

    @Replace("canBeHitByProjectile")
    public boolean canBeHitByProjectile(GdynNpc npc, Args args) {
        return false;
    }
}
