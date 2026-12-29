package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.npc.ai.path.NavigationIndex;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import java.util.Iterator;
import java.util.Set;

@Mixin(ServerLevel.class)
abstract class NavigationIndexMixin implements NavigationIndex.Owner {
    @WrapOperation(method = "tickNonPassenger", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/event/EventHooks;fireEntityTickPre(Lnet/minecraft/world/entity/Entity;)Lnet/neoforged/neoforge/event/tick/EntityTickEvent$Pre;"))
    private net.neoforged.neoforge.event.tick.EntityTickEvent.Pre gdynworld$pre(net.minecraft.world.entity.Entity entity,
            Operation<net.neoforged.neoforge.event.tick.EntityTickEvent.Pre> vanilla) {
        if (entity instanceof com.gaodynasty.gdynworld.internal.npc.GdynNpc && GdynServerConfig.reactiveOptimization()
                && !com.gaodynasty.gdynworld.internal.concurrent.FastEvents.PRE.hasListeners())
            return new net.neoforged.neoforge.event.tick.EntityTickEvent.Pre(entity);
        return vanilla.call(entity);
    }

    @Unique private NavigationIndex gdynworld$index;
    @Override public NavigationIndex gdynworld$navigation() { return gdynworld$index; }

    @WrapOperation(method = "sendBlockUpdated", require = 0, at = @At(value = "INVOKE",
            target = "Ljava/util/Set;iterator()Ljava/util/Iterator;"))
    private Iterator<Mob> gdynworld$nearPaths(Set<Mob> mobs, Operation<Iterator<Mob>> original,
            BlockPos pos, BlockState previous, BlockState current, int flags) {
        ServerLevel level = (ServerLevel)(Object)this;
        if (mobs.size() < 128 || !GdynServerConfig.reactiveOptimization() || !level.getServer().isSameThread())
            return original.call(mobs);
        if (gdynworld$index == null) gdynworld$index = new NavigationIndex();
        return gdynworld$index.candidates(mobs, pos, level.getGameTime());
    }
}
