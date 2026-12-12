package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.slot.SlotPool;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.registries.RegistryManager;
import net.neoforged.neoforge.registries.RegistrySnapshot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.Set;

/**
 * 客户端收到服务器的注册表快照时：服务器上我们的空位比本机多（服务器扩过容），就把数量记到本机配置，
 * 这次照样会因为条目对不上断开，重启客户端就对上了。
 */
@Mixin(value = RegistryManager.class, remap = false)
public abstract class RegistryManagerMixin {
    @Inject(method = "applySnapshot(Ljava/util/Map;Z)Ljava/util/Set;", at = @At("HEAD"))
    private static void lordera$noteSlots(Map<ResourceLocation, RegistrySnapshot> snapshots, boolean localWorld,
                                           CallbackInfoReturnable<Set<ResourceKey<?>>> cir) {
        if (!localWorld) {
            for (RegistrySnapshot snapshot : snapshots.values()) {
                SlotPool.noteRemote(snapshot.getIds().values());
            }
        }
    }
}
