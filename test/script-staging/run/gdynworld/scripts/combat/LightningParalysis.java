package combat;

import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.EffectScript;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.api.script.Urgency;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import com.gaodynasty.gdynworld.internal.script.AttachmentList;
import com.gaodynasty.gdynworld.api.script.Mounts;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

public class LightningParalysis extends EffectScript<GdynNpc> {
    private static final String ID = "server:combat/LightningParalysis";
    private static final int DURATION = 15;
    private static final int RING_POINTS = 12;
    private static final DustParticleOptions RING = new DustParticleOptions(new Vector3f(1.0F, 0.86F, 0.15F), 1.1F);

    private AttachmentList.Rec attachment;
    private NpcTask handsLock;

    /** 重复击中只刷新截止时间（按挂载实例启用，不重建这个 NPC 的脚本宿主）。 */
    public static void apply(GdynNpc npc, ServerLevel level) {
        var effect = EffectScript.of(npc.level(), ID, DURATION);
        if (effect != null) npc.addEffect(effect);
        npc.setDeltaMovement(Vec3.ZERO);
        drawRing(npc, level);
    }

    @Update(interval = 5)
    public void showRing(GdynNpc npc) {
        if (active(npc) && npc.level() instanceof ServerLevel level) {
            drawRing(npc, level);
        }
    }

    private static void drawRing(GdynNpc npc, ServerLevel level) {
        double radius = npc.getBbWidth() * 0.5 + 0.25;
        double height = npc.getY() + npc.getBbHeight() * 0.55;
        double rotation = level.getGameTime() * 0.12;
        for (int i = 0; i < RING_POINTS; i++) {
            double angle = rotation + i * Math.PI * 2 / RING_POINTS;
            level.sendParticles(RING, npc.getX() + Math.cos(angle) * radius, height,
                    npc.getZ() + Math.sin(angle) * radius, 1, 0, 0, 0, 0);
        }
    }

    @Override
    public void onAttach(GdynNpc npc) {
        attachment = npc.attachments().find(ID);
        if (attachment != null) {
            if (active(npc)) {
                handsLock = new NpcTask() {
                    @Override public boolean tick(GdynNpc actor) { return !active(actor); }
                    @Override public long body() { return BodyParts.HANDS.bit(); }
                    @Override public NpcActivity activity() { return NpcActivity.IDLE; }
                };
                npc.runConcurrent(handsLock, Urgency.CRITICAL.priority + 1);
            }
        }
    }

    @Override
    public void onDetach(GdynNpc npc) {
        if (handsLock != null) {
            npc.cancelConcurrent(handsLock);
            handsLock = null;
        }
    }

    @Before(value = "doHurtTarget", params = Entity.class)
    public void blockMelee(GdynNpc npc, Args args) {
        if (active(npc)) {
            args.cancel(false);
        }
    }

    @Before(value = "travel", params = Vec3.class)
    public void freezeInput(GdynNpc npc, Args args) {
        if (active(npc)) {
            args.set(0, Vec3.ZERO);
            npc.setDeltaMovement(Vec3.ZERO);
        }
    }

    @Before(value = "move", params = {MoverType.class, Vec3.class})
    public void freezeMovement(GdynNpc npc, Args args) {
        if (active(npc)) {
            args.set(1, Vec3.ZERO);
            npc.setDeltaMovement(Vec3.ZERO);
        }
    }

    private boolean active(GdynNpc npc) {
        return attachment != null && npc.level().getGameTime() < Mounts.until(attachment);
    }

}
