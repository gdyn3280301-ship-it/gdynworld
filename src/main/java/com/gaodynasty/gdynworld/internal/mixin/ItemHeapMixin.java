package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 掉落物成堆时隔两格也能叠到一起，原版只叠半格内的。能不能叠仍由原版判断。 */
@Mixin(ItemEntity.class)
abstract class ItemHeapMixin extends Entity {
    @Unique private static final int GDYNWORLD$HEAP = 24;

    @Shadow protected abstract boolean isMergable();

    @Shadow protected abstract void tryToMerge(ItemEntity other);

    private ItemHeapMixin(EntityType<?> type, Level level) { super(type, level); }

    @Inject(method = "mergeWithNeighbours", at = @At("TAIL"))
    private void gdynworld$heap(CallbackInfo ci) {
        if (!isMergable() || !GdynServerConfig.mergeHeaps()) return;
        var near = level().getEntitiesOfClass(ItemEntity.class, getBoundingBox().inflate(2, 0.5, 2), Entity::isAlive);
        if (near.size() < GDYNWORLD$HEAP) return;
        for (var other : near) {
            if (other == (Object) this || !((ItemHeapMixin) (Object) other).isMergable()) continue;
            tryToMerge(other);
            if (!isMergable()) return;
        }
    }
}
