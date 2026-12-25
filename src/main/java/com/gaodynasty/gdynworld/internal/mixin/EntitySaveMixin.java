package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.save.SaveSpread;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.Visibility;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

/** 自动存档时实体的那一半。原版不管变没变，每次把所有区块的实体全存一遍，生物多时主要卡在这。见 {@link SaveSpread}。 */
@Mixin(PersistentEntitySectionManager.class)
public abstract class EntitySaveMixin<T extends EntityAccess> {
    @Shadow @Final private Long2ObjectMap<Visibility> chunkVisibility;
    @Unique private final SaveSpread gdynworld$saves = new SaveSpread();

    @Shadow
    private LongSet getAllChunksToSave() { throw new AssertionError(); }

    @Shadow
    private boolean processChunkUnload(long chunk) { throw new AssertionError(); }

    @Shadow
    private boolean storeChunkSections(long chunk, Consumer<T> action) { throw new AssertionError(); }

    @Inject(method = "autoSave", at = @At("HEAD"), cancellable = true)
    private void gdynworld$later(CallbackInfo ci) {
        if (SaveSpread.periodic()) {
            gdynworld$saves.add(getAllChunksToSave());
            ci.cancel();
        } else {
            gdynworld$saves.clear();
        }
    }

    @Inject(method = "saveAll", at = @At("HEAD"))
    private void gdynworld$now(CallbackInfo ci) {
        gdynworld$saves.clear();
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void gdynworld$some(CallbackInfo ci) {
        gdynworld$saves.run(c -> {
            Visibility v = chunkVisibility.get(c);
            // 等着的时候已经卸载的，卸载时存过了
            if (v == null) return;
            if (v == Visibility.HIDDEN) processChunkUnload(c);
            else storeChunkSections(c, e -> {});
        });
    }
}
