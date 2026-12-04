package com.gaodynasty.gdynworld.internal.npc;

import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * NPC 背包使用标准 NeoForge {@code IItemHandler}，与建筑共用物品栏接口。漏斗、管道和其他模组可通过实体的物品处理能力访问。物品堆保留耐久度、附魔和组件等数据。
 * <p>
 * 与{@link ItemStackHandler#setSize}不同，{@link #resize}保留物品。
 */
public class NpcBackpack extends ItemStackHandler {
    private final Runnable onChange;

    public NpcBackpack(int size, Runnable onChange) {
        super(size);
        this.onChange = onChange;
    }

    /**
     * 移动到免费的机场，尽可能。
     *
     * @return 不再适合的堆栈(由呼叫者决定如何处理)
     */
    public List<ItemStack> resize(int newSize) {
        NonNullList<ItemStack> old = stacks;
        if (newSize == old.size()) {
            return List.of();
        }
        stacks = NonNullList.withSize(newSize, ItemStack.EMPTY);
        for (int i = 0; i < Math.min(old.size(), newSize); i++) {
            stacks.set(i, old.get(i));
        }
        List<ItemStack> overflow = new ArrayList<>();
        for (int i = newSize; i < old.size(); i++) {
            ItemStack rest = ItemHandlerHelper.insertItemStacked(this, old.get(i), false);
            if (!rest.isEmpty()) {
                overflow.add(rest);
            }
        }
        onChange.run();
        return overflow;
    }

    /** 尽量插入，先堆叠到已有的堆栈上。 返回不符合的。 */
    public ItemStack insert(ItemStack stack) {
        return ItemHandlerHelper.insertItemStacked(this, stack, false);
    }

    public int usedSlots() {
        int used = 0;
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty()) {
                used++;
            }
        }
        return used;
    }

    /** 删除和返回所有内容。 */
    public List<ItemStack> takeAll() {
        List<ItemStack> all = new ArrayList<>();
        for (int i = 0; i < stacks.size(); i++) {
            if (!stacks.get(i).isEmpty()) {
                all.add(stacks.get(i));
                stacks.set(i, ItemStack.EMPTY);
            }
        }
        onChange.run();
        return all;
    }

    @Override
    protected void onContentsChanged(int slot) {
        onChange.run();
    }

    @Override
    protected void onLoad() {
        onChange.run();
    }
}
