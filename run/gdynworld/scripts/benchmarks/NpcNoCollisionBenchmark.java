package benchmarks;

import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Replace;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.entity.Entity;

/** Opt-in benchmark for vanilla entity collisions involving this NPC. */
@Script(defaultOn = false)
public class NpcNoCollisionBenchmark extends NpcScript {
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
}
