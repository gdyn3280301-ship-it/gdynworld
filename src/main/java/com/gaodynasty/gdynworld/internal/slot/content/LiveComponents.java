package com.gaodynasty.gdynworld.internal.slot.content;

import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.PatchedDataComponentMap;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * 空位物品的默认组件：一直是同一个对象，内容跟着绑定换。物品堆的原型就是它（{@code PatchedDataComponentMap} 只记差量），
 * 所以改了脚本的耐久、堆叠、食物……已经在世界里的物品也马上按新的算。
 */
final class LiveComponents implements DataComponentMap {
    private volatile DataComponentMap current = DataComponents.COMMON_ITEM_COMPONENTS;

    void set(DataComponentPatch patch) {
        set(DataComponents.COMMON_ITEM_COMPONENTS, patch);
    }

    void set(DataComponentMap base, DataComponentPatch patch) {
        current = patch.isEmpty() ? base : PatchedDataComponentMap.fromPatch(base, patch);
    }

    @Override
    @Nullable
    public <T> T get(DataComponentType<? extends T> type) {
        return current.get(type);
    }

    @Override
    public Set<DataComponentType<?>> keySet() {
        return current.keySet();
    }
}
