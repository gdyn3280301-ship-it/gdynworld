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
 * NPC 法杖。现在：右键单击一个方块来创建 NPC。 喷洒通过原版 {@code EntityType.spawn} (与产卵相同的路径),因此产卵事件起火，并重新命名 NPC。 法杖没有消耗。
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
            if (context.getPlayer() != null) {
                npc.setOwner(context.getPlayer().getUUID()); // 归生成它的玩家，跟随其阵营
            }
            level.gameEvent(context.getPlayer(), GameEvent.ENTITY_PLACE, spawnPos);
        }
        return InteractionResult.CONSUME;
    }
}
