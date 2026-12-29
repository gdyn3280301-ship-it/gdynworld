package com.gaodynasty.gdynworld.internal.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.List;
import java.util.function.Predicate;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 别的模组拿船上方块的坐标直接改玩家所在的世界：转给隐藏世界去改，邻居、同步、碰撞才都对。 */
@Mixin(Level.class)
public abstract class LevelAboardMixin implements net.minecraft.world.level.LevelAccessor {
    @Inject(method = "getChunk(II)Lnet/minecraft/world/level/chunk/LevelChunk;", at = @At("HEAD"), cancellable = true, require = 0)
    private void gdynworld$recentChunk(int x, int z, CallbackInfoReturnable<net.minecraft.world.level.chunk.LevelChunk> cir) {
        if ((Object)this instanceof net.minecraft.server.level.ServerLevel server
                && server.getClass() == net.minecraft.server.level.ServerLevel.class
                && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.reactiveOptimization()) {
            var chunk = ((com.gaodynasty.gdynworld.internal.concurrent.NpcChunks)server.getChunkSource()).gdynworld$recent(x,z);
            if (chunk != null) cir.setReturnValue(chunk);
        }
    }

    /** 放方块时有没有东西挡着：物体和实体一样算。 */
    @Override
    public boolean isUnobstructed(Entity except, net.minecraft.world.phys.shapes.VoxelShape shape) {
        Boolean known = com.gaodynasty.gdynworld.internal.physics.backend.Room.unobstructed((Level) (Object) this, except, shape);
        return known != null ? known : net.minecraft.world.level.LevelAccessor.super.isUnobstructed(except, shape);
    }

    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z", at = @At("HEAD"), cancellable = true)
    private void gdynworld$aboard(BlockPos pos, BlockState state, int flags, int depth, CallbackInfoReturnable<Boolean> cir) {
        Level here = (Level) (Object) this;
        BlockPos to = com.gaodynasty.gdynworld.internal.physics.space.Landing.redirect(here, pos, state.isAir());
        if (to != null) pos = to;
        if (!FarZone.far(pos.getX() >> 4, pos.getZ() >> 4)) return;
        Level space = FarZone.space(here, pos);
        if (space != null && space != here) cir.setReturnValue(space.setBlock(pos, state, flags, depth));
    }

    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void gdynworld$destroy(BlockPos pos, boolean drop, Entity by, int depth, CallbackInfoReturnable<Boolean> cir) {
        Level here = (Level) (Object) this;
        BlockPos to = com.gaodynasty.gdynworld.internal.physics.space.Landing.redirect(here, pos, true);
        if (to != null) cir.setReturnValue(here.destroyBlock(to, drop, by, depth));
    }

    /** 拿着船上的范围在真世界里找实体的（放方块查挡没挡着人、模组的包）。 */
    @Inject(method = "getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;", at = @At("HEAD"), cancellable = true)
    private void gdynworld$entities(Entity except, AABB box, Predicate<? super Entity> filter, CallbackInfoReturnable<List<Entity>> cir) {
        Level space = gdynworld$space(box);
        if (space != null) cir.setReturnValue(space.getEntities(except, box, filter));
    }

    @Inject(method = "getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;Ljava/util/List;I)V", at = @At("HEAD"), cancellable = true)
    private <T extends Entity> void gdynworld$entities(EntityTypeTest<Entity, T> type, AABB box, Predicate<? super T> filter, List<? super T> out, int max, CallbackInfo ci) {
        Level space = gdynworld$space(box);
        if (space == null) return;
        space.getEntities(type, box, filter, out, max);
        ci.cancel();
    }

    @Unique
    private Level gdynworld$space(AABB box) {
        if (!FarZone.far(box.minX, box.minZ)) return null;
        Level space = FarZone.space((Level) (Object) this, BlockPos.containing(box.getCenter()));
        return space == (Object) this ? null : space;
    }
}
