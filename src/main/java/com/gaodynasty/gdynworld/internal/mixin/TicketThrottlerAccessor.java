package com.gaodynasty.gdynworld.internal.mixin;

import net.minecraft.server.level.ChunkTaskPriorityQueueSorter;
import net.minecraft.server.level.DistanceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(DistanceManager.class)
public interface TicketThrottlerAccessor {
    @Accessor("ticketThrottler")
    ChunkTaskPriorityQueueSorter gdynworld$throttler();
}
