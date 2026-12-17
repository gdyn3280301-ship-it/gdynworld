package com.gaodynasty.gdynworld.internal.mixin.sodium;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * 只在装了 Sodium 0.6.x 时才应用这一组挂点（没装或版本不对，Sodium 的类一个都不碰）。
 * {@code -Dlordera.sodiumTerrain=false} 关掉地形后端，但区段脏标通知照挂：装了 Sodium 时原版那处挂点总是被跳过。
 */
public final class SodiumMixinPlugin implements IMixinConfigPlugin {
    private boolean sodium06;
    private boolean apply;

    @Override
    public void onLoad(String mixinPackage) {
        var mods = LoadingModList.get();
        var file = mods == null ? null : mods.getModFileById("sodium");
        sodium06 = file != null
                && file.getMods().stream().anyMatch(m -> m.getModId().equals("sodium") && m.getVersion().toString().startsWith("0.6."));
        apply = sodium06 && !"false".equalsIgnoreCase(System.getProperty("lordera.sodiumTerrain"));
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return mixinClassName.endsWith(".SodiumSectionDirtyMixin") ? sodium06 : apply;
    }

    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
