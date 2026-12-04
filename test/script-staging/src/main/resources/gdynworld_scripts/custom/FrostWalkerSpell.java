package custom;

import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Needs;
import com.gaodynasty.gdynworld.api.script.NpcData;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.api.script.Urgency;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.shapes.CollisionContext;

/** 在接下来 200 刻内，踩过水边时让附近的水源结成原版霜冰。 */
public class FrostWalkerSpell extends NpcScript {
    private static final int DURATION = 200;
    private static final int RADIUS = 3;
    private static final String ENDS_AT = "gdynworld:frost_walk_ends_at";
    private BlockPos lastSurface;

    @Effect(mana = 20, cooldown = 240, color = 0xFF79D8FF)
    public void frostWalk(GdynNpc npc) {
        if (npc.level() instanceof ServerLevel level) {
            NpcData.of(npc).persistentData().putLong(ENDS_AT, level.getGameTime() + DURATION);
            lastSurface = null;
            freezeSurface(npc);
        }
    }

    @Override
    public void needs(GdynNpc npc, Needs out) {
        if (npc.mana() <= 45) {
            long missing = (long) Math.floor(GdynNpc.MAX_MANA - npc.mana());
            out.need(ScriptResources.MANA, missing).urgency(Urgency.NORMAL).via(Channel.VISIT);
        }
    }

    @Update(interval = 2)
    public void freezeSurface(GdynNpc npc) {
        if (!(npc.level() instanceof ServerLevel level) || !npc.onGround()
                || level.getGameTime() >= NpcData.of(npc).persistentData().getLong(ENDS_AT)) {
            lastSurface = null;
            return;
        }
        BlockPos surface = npc.blockPosition().below();
        if (surface.equals(lastSurface)) {
            return;
        }
        lastSurface = surface;
        var ice = Blocks.FROSTED_ICE.defaultBlockState();
        for (BlockPos pos : BlockPos.betweenClosed(surface.offset(-RADIUS, 0, -RADIUS),
                surface.offset(RADIUS, 0, RADIUS))) {
            if (pos.distToCenterSqr(npc.getX(), pos.getY() + 0.5, npc.getZ()) >= RADIUS * RADIUS
                    || !level.isLoaded(pos) || !level.getWorldBorder().isWithinBounds(pos)) {
                continue;
            }
            var state = level.getBlockState(pos);
            if (state.is(Blocks.WATER) && state.getFluidState().isSource() && level.getBlockState(pos.above()).isAir()
                    && level.isUnobstructed(ice, pos, CollisionContext.empty()) && level.setBlockAndUpdate(pos, ice)) {
                level.gameEvent(npc, GameEvent.BLOCK_PLACE, pos);
            }
        }
    }
}
