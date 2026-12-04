package com.gaodynasty.gdynworld.internal.npc.menu;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.registry.GdynMenus;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 打开单位视图时，控制模式在一个原版菜单中显示玩家物品栏和若干 NPC 的物品栏。每个 NPC 有 7 个装备槽（含身体护甲）和一个背包。服务端管理物品并校验每次点击，原版机制负责同步槽位。
 * <p>
 * 每个部分都是{@link Section};客户端在自己的工具窗口中显示每个部分。这里的槽位坐标与该部分相对 (屏幕将它们移动与他们的窗口).
 * <p>
 * 权限等级 2 的管理员可查看同一维度任意距离的 NPC，其他玩家限于 {@link #REACH} 个方块之内。{@code NpcViewTracker} 每个游戏刻重新检查范围和有效性，
 * 重新打开菜单时移除失效的区段。
 */
public class ControlMenu extends AbstractContainerMenu {
    public static final EquipmentSlot[] NPC_EQUIPMENT = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
            EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.BODY};
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    public static final double REACH = 8.0;
    public static final int MAX_NPCS = 16;

    public static final int PLAYER_SECTION_HEIGHT = 166;
    public static final int BACKPACK_Y = 84;

    /**
     * 一个窗口的槽位。{@code npcId}为玩家自己的物品栏。
     */
    public record Section(int npcId, int start, int end, int backpackSize, int height, @Nullable java.util.UUID building) {
        public boolean isPlayer() {
            return npcId < 0 && building == null;
        }

        public boolean isBuilding() {
            return building != null;
        }
    }

    /** 建筑视图的存储槽开始的地方 (信息区在上面). */
    public static final int STORAGE_Y = 76;
    /** 一起显示建筑物存储场的行列。更多的卷轴 (鼠标轮). */
    public static final int STORAGE_VISIBLE_ROWS = 6;
    public static final int MAX_BUILDINGS = 8;

    /** 服务端：开放式建筑物，按节目顺序 (经过NPC). */
    private final List<com.gaodynasty.gdynworld.internal.building.BuildingInstance> buildings = new ArrayList<>();
    private final List<Boolean> storageAccess = new ArrayList<>();

    private final List<Section> sections = new ArrayList<>();
    /** 服务端：NPC,分类顺序。客户端：任何装载 (可能包含零件). */
    private final List<GdynNpc> npcs = new ArrayList<>();

    /** 服务器侧。 */
    public ControlMenu(int containerId, Inventory playerInventory, List<GdynNpc> npcs,
                       List<com.gaodynasty.gdynworld.internal.building.BuildingInstance> buildingList) {
        super(GdynMenus.CONTROL.get(), containerId);
        addPlayerSection(playerInventory);
        for (GdynNpc npc : npcs) {
            addNpcSection(npc.getId(), npc.backpack().getSlots(), new NpcEquipmentContainer(npc), npc.backpack(), npc);
        }
        for (var b : buildingList) {
            boolean access = canUseStorage(playerInventory.player, b);
            addBuildingSection(b.id(), access ? b.storage().getSlots() : 0, b.storage());
            buildings.add(b);
            storageAccess.add(access);
        }
    }

    /** 客户端，从开放菜单包中。 */
    public ControlMenu(int containerId, Inventory playerInventory, RegistryFriendlyByteBuf buf) {
        super(GdynMenus.CONTROL.get(), containerId);
        addPlayerSection(playerInventory);
        int count = Math.min(buf.readVarInt(), MAX_NPCS);
        for (int i = 0; i < count; i++) {
            int npcId = buf.readVarInt();
            int backpackSize = buf.readVarInt();
            GdynNpc npc = playerInventory.player.level().getEntity(npcId) instanceof GdynNpc found ? found : null;
            addNpcSection(npcId, backpackSize, new SimpleContainer(NPC_EQUIPMENT.length), new ItemStackHandler(backpackSize), npc);
        }
        int buildingCount = Math.min(buf.readVarInt(), MAX_BUILDINGS);
        for (int i = 0; i < buildingCount; i++) {
            java.util.UUID id = buf.readUUID();
            int size = buf.readVarInt();
            addBuildingSection(id, size, new ItemStackHandler(size));
        }
    }

    /** 写出客户端构造器所读的内容。 */
    public static void writeOpenData(RegistryFriendlyByteBuf buf, List<GdynNpc> npcs,
                                     List<com.gaodynasty.gdynworld.internal.building.BuildingInstance> buildingList, Player player) {
        buf.writeVarInt(npcs.size());
        for (GdynNpc npc : npcs) {
            buf.writeVarInt(npc.getId());
            buf.writeVarInt(npc.backpack().getSlots());
        }
        buf.writeVarInt(buildingList.size());
        for (var b : buildingList) {
            buf.writeUUID(b.id());
            buf.writeVarInt(canUseStorage(player, b) ? b.storage().getSlots() : 0);
        }
    }

    /** 建筑物存储可以被任何地方的运营人员使用， */
    public static boolean canUseStorage(Player player, com.gaodynasty.gdynworld.internal.building.BuildingInstance b) {
        if (!b.functional() || b.demolishing()) {
            return false; // 建筑未完工、已损坏或正在拆除时，仓储不可用。
        }
        if (player.hasPermissions(2)) {
            return true;
        }
        var box = b.bounds();
        net.minecraft.world.phys.AABB area = new net.minecraft.world.phys.AABB(box.minX(), box.minY(), box.minZ(),
                box.maxX() + 1, box.maxY() + 1, box.maxZ() + 1).inflate(REACH);
        return area.contains(player.position());
    }

    private void addBuildingSection(java.util.UUID id, int storageSize, IItemHandler storage) {
        int start = slots.size();
        for (int i = 0; i < storageSize; i++) {
            addSlot(new SlotItemHandler(storage, i, 8 + (i % 9) * 18, STORAGE_Y + (i / 9) * 18));
        }
        int rows = Math.min((storageSize + 8) / 9, STORAGE_VISIBLE_ROWS);
        sections.add(new Section(-2, start, slots.size(), storageSize, STORAGE_Y + Math.max(rows, 1) * 18 + 4, id));
    }

    public List<java.util.UUID> buildingIds() {
        List<java.util.UUID> ids = new ArrayList<>();
        for (Section s : sections) {
            if (s.isBuilding()) {
                ids.add(s.building());
            }
        }
        return ids;
    }

    /** 服务端：仍然存在的开放建筑。 */
    public List<com.gaodynasty.gdynworld.internal.building.BuildingInstance> liveBuildings(Player player) {
        List<com.gaodynasty.gdynworld.internal.building.BuildingInstance> live = new ArrayList<>();
        if (player.level() instanceof net.minecraft.server.level.ServerLevel level) {
            var manager = com.gaodynasty.gdynworld.internal.building.BuildingManager.get(level);
            for (var b : buildings) {
                if (manager.get(b.id()) == b) {
                    live.add(b);
                }
            }
        }
        return live;
    }

    /** 服务端检查建筑视图是否需要重建。例如建筑消失、仓储大小变化，或进入、离开交互范围。 */
    public boolean buildingsStale(Player player) {
        if (liveBuildings(player).size() != buildings.size()) {
            return true;
        }
        for (int i = 0; i < buildings.size(); i++) {
            var b = buildings.get(i);
            boolean access = canUseStorage(player, b);
            if (access != storageAccess.get(i)
                    || (access && b.storage().getSlots() != sections.get(1 + npcs.size() + i).backpackSize())) {
                return true;
            }
        }
        return false;
    }

    /** 与原版盘点相同的布局，没有2x2工艺网格。 */
    private void addPlayerSection(Inventory inventory) {
        int start = slots.size();
        for (int k = 0; k < 4; k++) {
            addSlot(new GearSlot(inventory, 39 - k, 8, 8 + k * 18, ARMOR[k], inventory.player));
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inventory, col + (row + 1) * 9, 8 + col * 18, 84 + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inventory, col, 8 + col * 18, 142));
        }
        addSlot(new GearSlot(inventory, 40, 77, 62, EquipmentSlot.OFFHAND, inventory.player));
        sections.add(new Section(-1, start, slots.size(), 0, PLAYER_SECTION_HEIGHT, null));
    }

    private void addNpcSection(int npcId, int backpackSize, Container equipment, IItemHandler backpack, @Nullable GdynNpc npc) {
        int start = slots.size();
        for (int k = 0; k < 4; k++) {
            addSlot(new GearSlot(equipment, k, 8, 8 + k * 18, NPC_EQUIPMENT[k], npc));
        }
        addSlot(new GearSlot(equipment, 4, 77, 44, EquipmentSlot.MAINHAND, npc));
        addSlot(new GearSlot(equipment, 5, 77, 62, EquipmentSlot.OFFHAND, npc));
        addSlot(new GearSlot(equipment, 6, 77, 26, EquipmentSlot.BODY, npc)); // 身体装甲 (狼装甲等)
        for (int i = 0; i < backpackSize; i++) {
            addSlot(new SlotItemHandler(backpack, i, 8 + (i % 9) * 18, BACKPACK_Y + (i / 9) * 18));
        }
        int rows = (backpackSize + 8) / 9;
        int height = rows > 0 ? BACKPACK_Y + rows * 18 + 4 : BACKPACK_Y;
        sections.add(new Section(npcId, start, slots.size(), backpackSize, height, null));
        npcs.add(npc);
    }

    public List<Section> sections() {
        return sections;
    }

    public List<Integer> npcIds() {
        List<Integer> ids = new ArrayList<>();
        for (Section s : sections) {
            if (!s.isPlayer() && !s.isBuilding()) {
                ids.add(s.npcId());
            }
        }
        return ids;
    }

    /** 在此侧的部分的 NPC,或如果没有加载的 null. */
    @Nullable
    public GdynNpc npcOf(Section section) {
        int index = sections.indexOf(section) - 1;
        return index >= 0 && index < npcs.size() ? npcs.get(index) : null;
    }

    /** 服务器侧：仍然可以被这个玩家查看的NPC,按顺序排列。 */
    public List<GdynNpc> validNpcs(Player player) {
        List<GdynNpc> valid = new ArrayList<>();
        for (int i = 0; i < npcs.size(); i++) {
            GdynNpc npc = npcs.get(i);
            Section section = sections.get(i + 1);
            if (npc != null && canView(player, npc) && npc.backpack().getSlots() == section.backpackSize()) {
                valid.add(npc);
            }
        }
        return valid;
    }

    public int npcCount() {
        return npcs.size();
    }

    public static boolean canView(Player player, GdynNpc npc) {
        return npc.isAlive() && !npc.isRemoved() && npc.level() == player.level()
                && (player.hasPermissions(2) || npc.distanceToSqr(player) <= REACH * REACH);
    }

    @Override
    public boolean stillValid(Player player) {
        return true; // 按 NPC的有效性由 NpcViewTracker处理 (它在没有陈旧的部分的情况下重新开放)
    }

    /**
     * 转键：从一个 NPC →玩家的物品栏。从玩家的物品栏 →第一张开放的背包 NPC.
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return quickMove(player, index);
    }

    /**
     * 在 NPC 或建筑的槽上，滴出键( Q, 或 Ctrl ) 将物品从 NPC / 建筑中，而不是从玩家中。其他的都是原版。
     */
    @Override
    public void clicked(int slotId, int button, net.minecraft.world.inventory.ClickType clickType, Player player) {
        if (clickType == net.minecraft.world.inventory.ClickType.THROW && getCarried().isEmpty()
                && slotId >= sections.get(0).end() && slotId < slots.size()) {
            Slot slot = slots.get(slotId);
            if (slot.hasItem() && slot.mayPickup(player)) {
                ItemStack taken = slot.safeTake(button == 0 ? 1 : slot.getItem().getCount(), Integer.MAX_VALUE, player);
                if (!player.level().isClientSide && !taken.isEmpty()) {
                    dropFromOwner(sectionOf(slotId), taken, player);
                }
            }
            return;
        }
        super.clicked(slotId, button, clickType, player);
    }

    @Nullable
    private Section sectionOf(int slotId) {
        for (Section s : sections) {
            if (slotId >= s.start() && slotId < s.end()) {
                return s;
            }
        }
        return null;
    }

    private void dropFromOwner(@Nullable Section section, ItemStack stack, Player player) {
        if (section != null && !section.isBuilding()) {
            GdynNpc npc = npcOf(section);
            if (npc != null && npc.isAlive()) {
                net.minecraft.world.entity.item.ItemEntity item = npc.spawnAtLocation(stack, npc.getEyeHeight() - 0.3F);
                if (item != null) {
                    // 像一个玩家的投篮一样。
                    float yaw = npc.getYRot() * ((float) Math.PI / 180.0F);
                    item.setDeltaMovement(-Math.sin(yaw) * 0.3, 0.1, Math.cos(yaw) * 0.3);
                    item.setPickUpDelay(40);
                }
                return;
            }
        }
        if (section != null && section.isBuilding() && player.level() instanceof net.minecraft.server.level.ServerLevel level) {
            var building = com.gaodynasty.gdynworld.internal.building.BuildingManager.get(level).get(section.building());
            if (building != null) {
                net.minecraft.core.BlockPos at = com.gaodynasty.gdynworld.internal.building.Housing.exitSpot(level, building);
                net.minecraft.world.Containers.dropItemStack(level, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, stack);
                return;
            }
        }
        player.drop(stack, true); // 所有者去世：回归 原版
    }

    private ItemStack quickMove(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        Section playerSection = sections.get(0);
        boolean moved;
        if (index >= playerSection.end()) {
            // 从NPC:玩家的主盘+热杠(skip armor/offhand)。
            moved = moveItemStackTo(stack, playerSection.start() + 4, playerSection.end() - 1, true);
        } else if (sections.size() > 1) {
            Section first = sections.get(1);
            int from = first.isBuilding() ? first.start() : first.start() + NPC_EQUIPMENT.length;
            moved = first.backpackSize() > 0 && moveItemStackTo(stack, from, first.end(), false);
        } else {
            moved = false;
        }
        if (!moved) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        if (stack.getCount() == original.getCount()) {
            return ItemStack.EMPTY;
        }
        slot.onTake(player, stack);
        return original;
    }
}
