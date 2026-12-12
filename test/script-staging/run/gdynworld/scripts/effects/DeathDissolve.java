package effects;

import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.ModelFx;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** 挂载到需要溶解退场的 NPC 上，保留原版死亡和掉落。 */
public class DeathDissolve extends NpcScript {
    @After("die")
    public void dissolve(GdynNpc npc, Args args) {
        if (npc.isDeadOrDying() && npc.level() instanceof ServerLevel level) {
            // 覆盖原版尸体停留的 20 刻，避免特效提前结束时闪回尸体。
            ModelFx.dissolve(npc, 1.1, 0xFFAA65);
            Vec3 at = npc.getBoundingBox().getCenter();
            level.sendParticles(ParticleTypes.ASH, at.x, at.y, at.z, 24, 0.32, 0.63, 0.32, 0.055);
            level.sendParticles(ParticleTypes.END_ROD, at.x, at.y, at.z, 10, 0.25, 0.48, 0.25, 0.04);
        }
    }
}
