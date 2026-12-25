package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.entity.Hard;
import com.gaodynasty.gdynworld.internal.entity.Sift;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;

/** 找挡路的实体时跳过全是软的段，见 {@link Hard}。怎么找、怎么问还是原版。 */
@Mixin(Level.class)
public abstract class LevelHardMixin implements LevelAccessor {
    @Override
    public List<VoxelShape> getEntityCollisions(@Nullable Entity mover, AABB box) {
        if (!Hard.quick(mover)) return LevelAccessor.super.getEntityCollisions(mover, box);
        int was = Sift.begin(Sift.BLOCKING);
        try {
            return LevelAccessor.super.getEntityCollisions(mover, box);
        } finally {
            Sift.end(was);
        }
    }
}
