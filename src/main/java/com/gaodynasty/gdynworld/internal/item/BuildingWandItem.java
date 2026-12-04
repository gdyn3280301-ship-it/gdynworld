package com.gaodynasty.gdynworld.internal.item;

import com.gaodynasty.gdynworld.internal.building.BuildingWand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 供管理员使用的建筑法杖。左键、右键、中键、侧键以及加 Shift 或 Ctrl 的滚轮输入由客户端的 {@code BuildingWandInput} 处理，
 * 再把操作发给服务端的 {@link BuildingWand}。物品本身不直接执行使用逻辑。
 */
public class BuildingWandItem extends Item {
    public BuildingWandItem(Properties properties) {
        super(properties);
    }

    /** 选择放置建筑物时使用胶片。 */
    @Override
    public boolean isFoil(ItemStack stack) {
        return BuildingWand.state(stack).building().isPresent();
    }
}
