package com.gaodynasty.gdynworld.internal.item;

import com.gaodynasty.gdynworld.internal.registry.GdynEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;

/**
 * NPC wand. For now: right-click a block to create an NPC there.
 * Spawning goes through vanilla {@code EntityType.spawn} (same path as spawn eggs), so the
 * spawn events fire and a renamed wand names the NPC. The wand is not consumed.
 */
public class NpcWandItem extends Item {
    public NpcWandItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.SUCCESS;
        }
        BlockPos clicked = context.getClickedPos();
        Direction face = context.getClickedFace();
        boolean replaceable = level.getBlockState(clicked).getCollisionShape(level, clicked).isEmpty();
        BlockPos spawnPos = replaceable ? clicked : clicked.relative(face);

        var npc = GdynEntities.NPC.get().spawn(serverLevel, context.getItemInHand(), context.getPlayer(), spawnPos,
                MobSpawnType.MOB_SUMMONED, true, !replaceable && face == Direction.UP);
        if (npc != null) {
            level.gameEvent(context.getPlayer(), GameEvent.ENTITY_PLACE, spawnPos);
        }
        return InteractionResult.CONSUME;
    }
}
