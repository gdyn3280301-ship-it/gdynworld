package com.gaodynasty.gdynworld.internal.mixin;

import net.minecraft.server.level.ChunkTaskPriorityQueue;
import net.minecraft.server.level.ChunkTaskPriorityQueueSorter;
import net.minecraft.util.thread.ProcessorHandle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(ChunkTaskPriorityQueueSorter.class)
public interface ChunkQueuesAccessor {
    @Accessor("queues")
    Map<ProcessorHandle<?>, ChunkTaskPriorityQueue<?>> gdynworld$queues();
}
