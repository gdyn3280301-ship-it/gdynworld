package com.gaodynasty.gdynworld.internal.api;

import net.neoforged.neoforge.items.IItemHandlerModifiable;

/**
 * 为建筑和 NPC 提供统一的物品栏接口。NPC 背包和建筑仓储都实现该接口，搬运、建造和后续工作可通过同一个接口转移物品。底层使用标准的 NeoForge 物品处理器。
 */
public interface InventoryHolder {
    IItemHandlerModifiable inventory();
}
