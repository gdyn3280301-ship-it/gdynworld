package com.gaodynasty.gdynworld.api.script;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/** 脚本方块实体的原版基类。所属方块通过已注册的类型创建具体实例。 */
public abstract class CustomBlockEntity extends BlockEntity {
    protected CustomBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }
}
