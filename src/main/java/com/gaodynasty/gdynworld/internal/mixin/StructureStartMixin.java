package com.gaodynasty.gdynworld.internal.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** 一座建筑跨好几个区块，零件上有边放边改的状态，有的（要塞、神殿）还是整个类型共用的，所以同一种一次只放一个。 */
@Mixin(StructureStart.class)
public abstract class StructureStartMixin {
    @Shadow @Final private Structure structure;

    @WrapMethod(method = "placeInChunk")
    private void gdynworld$alone(WorldGenLevel level, StructureManager manager, ChunkGenerator generator, RandomSource random, BoundingBox box, ChunkPos pos, Operation<Void> vanilla) {
        synchronized (structure) {
            vanilla.call(level, manager, generator, random, box, pos);
        }
    }
}
