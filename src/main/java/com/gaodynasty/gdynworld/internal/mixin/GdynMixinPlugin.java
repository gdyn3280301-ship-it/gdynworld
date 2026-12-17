package com.gaodynasty.gdynworld.internal.mixin;

import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * 跳过与 Sodium {@code @Overwrite} 冲突的原版地形挂点（装了 Sodium 时改由 {@code gdynworld.sodium.mixins.json} 接管）。
 */
public final class GdynMixinPlugin implements IMixinConfigPlugin {
    private boolean sodiumLoaded;

    @Override
    public void onLoad(String mixinPackage) {
        var mods = LoadingModList.get();
        sodiumLoaded = mods != null && mods.getModFileById("sodium") != null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (sodiumLoaded && mixinClassName.endsWith(".LevelRendererVanillaTerrainMixin")) {
            return false;
        }
        return true;
    }

    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
