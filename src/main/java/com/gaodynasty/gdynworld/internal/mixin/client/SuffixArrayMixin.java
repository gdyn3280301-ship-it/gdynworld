package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.text.Pinyin;
import com.gaodynasty.gdynworld.internal.text.PinyinIndex;
import com.google.common.collect.Sets;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.searchtree.SuffixArray;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 创造栏、配方书和用原版搜索表的模组都从这里过。原版在后台建表，读音跟着一起查好。 */
@Mixin(SuffixArray.class)
abstract class SuffixArrayMixin<T> {
    @Shadow @Final protected List<T> list;
    @Unique private @Nullable PinyinIndex gdynworld$pinyin;

    @Inject(method = "add", at = @At("HEAD"))
    private void gdynworld$add(T object, String text, CallbackInfo ci) {
        if (!Pinyin.hasHan(text)) return;
        if (gdynworld$pinyin == null) gdynworld$pinyin = new PinyinIndex();
        gdynworld$pinyin.add(list.size(), text);
    }

    @Inject(method = "generate", at = @At("TAIL"))
    private void gdynworld$build(CallbackInfo ci) { if (gdynworld$pinyin != null) gdynworld$pinyin.build(); }

    /** 合并后仍按加入的顺序，外面几层靠这个顺序求交集。 */
    @ModifyReturnValue(method = "search", at = @At("RETURN"))
    private List<T> gdynworld$search(List<T> found, String query) {
        if (gdynworld$pinyin == null) return found;
        var more = gdynworld$pinyin.search(query);
        if (more.isEmpty()) return found;
        Set<T> literal = Sets.newIdentityHashSet();
        literal.addAll(found);
        var out = new LinkedHashSet<T>();
        for (int i = 0; i < list.size(); i++) if (more.get(i) || literal.contains(list.get(i))) out.add(list.get(i));
        return new ArrayList<>(out);
    }
}
