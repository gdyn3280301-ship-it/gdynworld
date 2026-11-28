package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.ai.Nodes;
import com.gaodynasty.gdynworld.internal.npc.ai.TreeTask;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/**
 * Attack one target until it dies or gets away: {@code until(target gone, fight(target))}.
 * {@code automatic} marks fights the NPC picked itself (a reflex); orders replace those at once.
 */
public class AttackTask extends TreeTask {
    private static final double GIVE_UP_DISTANCE = 48.0;

    private final Fight.Target target;
    private final boolean automatic;
    private BlockPos shown;

    public AttackTask(LivingEntity target, boolean automatic) {
        this(slot(target), automatic, target.blockPosition());
    }

    private AttackTask(Fight.Target target, boolean automatic, BlockPos at) {
        super(Nodes.until(npc -> {
            LivingEntity t = target.get(npc);
            return t == null || t.distanceTo(npc) > GIVE_UP_DISTANCE;
        }, Fight.engage(target, true)));
        this.target = target;
        this.automatic = automatic;
        this.shown = at;
    }

    private static Fight.Target slot(LivingEntity entity) {
        Fight.Target t = new Fight.Target();
        t.set(entity);
        return t;
    }

    @Override
    public boolean automatic() {
        return automatic;
    }

    @Override
    public boolean tick(GdynNpc npc) {
        LivingEntity t = target.get(npc);
        if (t != null) {
            shown = t.blockPosition();
        }
        return super.tick(npc);
    }

    @Override
    public NpcActivity activity() {
        return NpcActivity.ATTACKING;
    }

    @Override
    @Nullable
    public BlockPos displayTarget() {
        return shown;
    }
}
