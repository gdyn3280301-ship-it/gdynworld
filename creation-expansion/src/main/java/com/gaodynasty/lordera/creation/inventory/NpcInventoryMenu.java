package com.gaodynasty.lordera.creation.inventory;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.lordera.creation.CreationExpansion;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * CNPC 风格一体化 NPC 装备 / 背包 / 自定义死亡掉落容器菜单。
 *
 * <p>槽位编号布局：
 * <ul>
 *   <li>0..5：6 个装备槽（头盔、胸甲、护腿、靴子、主手、副手），实时双向绑定 NPC 装备。</li>
 *   <li>6..23：3×6 = 18 格 NPC 背包区，前 {@code activeBackpackSlots} 格双向绑定 {@code npc.backpack()}。</li>
 *   <li>24..35：2×6 = 12 格自定义死亡掉落区，持久化到 {@code npc.getPersistentData()} 下的 {@code "lordera_creation_drops"}。</li>
 *   <li>36..62：玩家 3×9 背包。</li>
 *   <li>63..71：玩家 1×9 快捷栏。</li>
 * </ul>
 */
public final class NpcInventoryMenu extends AbstractContainerMenu {
    public static final String DROPS_NBT_KEY = "lordera_creation_drops";

    public static final int PANEL_WIDTH = 248;
    public static final int PANEL_HEIGHT = 240;

    public static final int EQUIP_SLOTS = 6;
    public static final int BACKPACK_COLS = 6;
    public static final int BACKPACK_ROWS = 3;
    public static final int BACKPACK_CAPACITY = BACKPACK_COLS * BACKPACK_ROWS; // 18
    public static final int DROPS_COLS = 6;
    public static final int DROPS_ROWS = 2;
    public static final int DROPS_SLOTS = DROPS_COLS * DROPS_ROWS; // 12

    public static final int EQUIP_START = 0;
    public static final int EQUIP_END = EQUIP_START + EQUIP_SLOTS; // 6
    public static final int BACKPACK_START = EQUIP_END; // 6
    public static final int BACKPACK_END = BACKPACK_START + BACKPACK_CAPACITY; // 24
    public static final int DROPS_START = BACKPACK_END; // 24
    public static final int DROPS_END = DROPS_START + DROPS_SLOTS; // 36
    public static final int PLAYER_INV_START = DROPS_END; // 36
    public static final int PLAYER_INV_END = PLAYER_INV_START + 27; // 63
    public static final int PLAYER_HOTBAR_START = PLAYER_INV_END; // 63
    public static final int PLAYER_END = PLAYER_HOTBAR_START + 9; // 72

    // 16x16 物品渲染左上角坐标（18x18 槽位外框位于 x-1, y-1）
    public static final int ARMOR_X = 11;
    public static final int ARMOR_Y = 36;
    public static final int HANDS_X = 105;
    public static final int HANDS_Y = 54;
    public static final int PREVIEW_X = 32;
    public static final int PREVIEW_Y = 35;
    public static final int PREVIEW_W = 68;
    public static final int PREVIEW_H = 72;

    public static final int BACKPACK_X = 133;
    public static final int BACKPACK_Y = 36;
    public static final int DROPS_X = 133;
    public static final int DROPS_Y = 105;
    public static final int PLAYER_X = 44;
    public static final int PLAYER_INV_Y = 158;
    public static final int PLAYER_HOTBAR_Y = 216;

    public static final EquipmentSlot[] EQUIP_ORDER = {
            EquipmentSlot.HEAD,
            EquipmentSlot.CHEST,
            EquipmentSlot.LEGS,
            EquipmentSlot.FEET,
            EquipmentSlot.MAINHAND,
            EquipmentSlot.OFFHAND
    };

    @Nullable
    private final GdynNpc npc;
    private final int activeBackpackSlots;
    private final boolean clientSide;
    private final Container dropsContainer;

    public NpcInventoryMenu(int syncId, Inventory playerInv, GdynNpc npc) {
        this(syncId, playerInv, npc, Math.clamp(npc.backpack().getSlots(), 0, BACKPACK_CAPACITY), false);
    }

    private NpcInventoryMenu(int syncId, Inventory playerInv, @Nullable GdynNpc npc, int activeBackpackSlots, boolean clientSide) {
        super(CreationExpansion.NPC_INVENTORY_MENU.get(), syncId);
        this.npc = npc;
        this.activeBackpackSlots = Math.clamp(activeBackpackSlots, 0, BACKPACK_CAPACITY);
        this.clientSide = clientSide;

        Container equipContainer = npc != null ? new NpcEquipContainer(npc) : new SimpleContainer(EQUIP_SLOTS);
        Container backpackContainer = (!clientSide && npc != null)
                ? new NpcBackpackContainer(npc, this.activeBackpackSlots)
                : new SimpleContainer(BACKPACK_CAPACITY);
        this.dropsContainer = createDropsContainer(npc, clientSide);

        // 0..3: 护甲 4 槽（左侧竖列）
        for (int i = 0; i < 4; i++) {
            addSlot(new EquipmentSlotAdapter(equipContainer, i, ARMOR_X, ARMOR_Y + i * 18, EQUIP_ORDER[i]));
        }
        // 4..5: 主手、副手（3D 预览右侧）
        addSlot(new EquipmentSlotAdapter(equipContainer, 4, HANDS_X, HANDS_Y, EquipmentSlot.MAINHAND));
        addSlot(new EquipmentSlotAdapter(equipContainer, 5, HANDS_X, HANDS_Y + 18, EquipmentSlot.OFFHAND));

        // 6..23: NPC 背包 3×6
        for (int row = 0; row < BACKPACK_ROWS; row++) {
            for (int col = 0; col < BACKPACK_COLS; col++) {
                int idx = row * BACKPACK_COLS + col;
                boolean unlocked = idx < this.activeBackpackSlots;
                addSlot(new BackpackSlot(backpackContainer, idx, BACKPACK_X + col * 18, BACKPACK_Y + row * 18, unlocked));
            }
        }

        // 24..35: 自定义死亡掉落 2×6
        for (int row = 0; row < DROPS_ROWS; row++) {
            for (int col = 0; col < DROPS_COLS; col++) {
                int idx = row * DROPS_COLS + col;
                addSlot(new Slot(dropsContainer, idx, DROPS_X + col * 18, DROPS_Y + row * 18));
            }
        }

        // 36..62: 玩家背包 3×9
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(playerInv, col + row * 9 + 9, PLAYER_X + col * 18, PLAYER_INV_Y + row * 18));
            }
        }

        // 63..71: 玩家快捷栏 1×9
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(playerInv, col, PLAYER_X + col * 18, PLAYER_HOTBAR_Y));
        }
    }

    public static void open(ServerPlayer player, GdynNpc npc) {
        Component title = Component.translatable("gui.lordera_creation.inv.screen_title", npc.getDisplayName());
        player.openMenu(
                new SimpleMenuProvider((syncId, inv, p) -> new NpcInventoryMenu(syncId, inv, npc), title),
                buf -> writeOpenData(buf, npc)
        );
    }

    public static void writeOpenData(FriendlyByteBuf buf, GdynNpc npc) {
        buf.writeVarInt(npc.getId());
        buf.writeVarInt(Math.clamp(npc.backpack().getSlots(), 0, BACKPACK_CAPACITY));
    }

    public static NpcInventoryMenu fromNetwork(int syncId, Inventory playerInv, FriendlyByteBuf buf) {
        int entityId = buf.readVarInt();
        int activeSlots = Math.clamp(buf.readVarInt(), 0, BACKPACK_CAPACITY);
        Entity entity = playerInv.player.level().getEntity(entityId);
        GdynNpc npc = entity instanceof GdynNpc g ? g : null;
        return new NpcInventoryMenu(syncId, playerInv, npc, activeSlots, true);
    }

    @Nullable
    public GdynNpc getNpc() {
        return npc;
    }

    public int getActiveBackpackSlots() {
        return activeBackpackSlots;
    }

    public boolean isBackpackSlotUnlocked(int menuSlotIndex) {
        return menuSlotIndex >= BACKPACK_START && menuSlotIndex < BACKPACK_START + activeBackpackSlots;
    }

    @Override
    public boolean stillValid(Player player) {
        if (npc == null) return clientSide;
        return npc.isAlive() && player.distanceToSqr(npc) <= 64.0 * 64.0;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (!clientSide && npc != null) {
            saveDrops(npc, dropsContainer);
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();

        if (index < PLAYER_INV_START) {
            // 从 NPC 区域（装备 / 背包 / 掉落）移到玩家物品栏
            if (!moveItemStackTo(stack, PLAYER_INV_START, PLAYER_END, true)) {
                return ItemStack.EMPTY;
            }
        } else {
            // 从玩家物品栏移到 NPC：优先对应护甲槽 -> NPC 背包 -> 死亡掉落区 -> 玩家内互换
            boolean moved = false;
            EquipmentSlot preferred = player.getEquipmentSlotForItem(stack);
            int armorIdx = armorSlotIndex(preferred);
            if (armorIdx >= 0 && !slots.get(armorIdx).hasItem() && slots.get(armorIdx).mayPlace(stack)) {
                moved = moveItemStackTo(stack, armorIdx, armorIdx + 1, false);
            }
            if (!moved && activeBackpackSlots > 0) {
                moved = moveItemStackTo(stack, BACKPACK_START, BACKPACK_START + activeBackpackSlots, false);
            }
            if (!moved) {
                moved = moveItemStackTo(stack, DROPS_START, DROPS_END, false);
            }
            if (!moved) {
                if (index < PLAYER_HOTBAR_START) {
                    if (!moveItemStackTo(stack, PLAYER_HOTBAR_START, PLAYER_END, false)) return ItemStack.EMPTY;
                } else {
                    if (!moveItemStackTo(stack, PLAYER_INV_START, PLAYER_HOTBAR_START, false)) return ItemStack.EMPTY;
                }
            }
        }

        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        if (stack.getCount() == copy.getCount()) {
            return ItemStack.EMPTY;
        }
        slot.onTake(player, stack);
        return copy;
    }

    private static int armorSlotIndex(EquipmentSlot slot) {
        return switch (slot) {
            case HEAD -> 0;
            case CHEST -> 1;
            case LEGS -> 2;
            case FEET -> 3;
            default -> -1;
        };
    }

    private static Container createDropsContainer(@Nullable GdynNpc npc, boolean clientSide) {
        if (clientSide || npc == null) {
            return new SimpleContainer(DROPS_SLOTS);
        }
        SimpleContainer container = new SimpleContainer(DROPS_SLOTS) {
            @Override
            public void setChanged() {
                super.setChanged();
                saveDrops(npc, this);
            }

            @Override
            public void stopOpen(Player player) {
                super.stopOpen(player);
                saveDrops(npc, this);
            }

            @Override
            public boolean stillValid(Player player) {
                return npc.isAlive() && player.distanceToSqr(npc) <= 64.0 * 64.0;
            }
        };
        List<ItemStack> saved = readDrops(npc, DROPS_SLOTS);
        for (int i = 0; i < Math.min(DROPS_SLOTS, saved.size()); i++) {
            container.setItem(i, saved.get(i));
        }
        return container;
    }

    public static List<ItemStack> readDrops(GdynNpc npc, int size) {
        List<ItemStack> result = new ArrayList<>(size);
        for (int i = 0; i < size; i++) result.add(ItemStack.EMPTY);
        CompoundTag root = npc.getPersistentData();
        if (!root.contains(DROPS_NBT_KEY, Tag.TAG_LIST)) return result;
        ListTag list = root.getList(DROPS_NBT_KEY, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            int slot = entry.getByte("Slot") & 0xFF;
            if (slot < size) {
                ItemStack stack = ItemStack.parseOptional(npc.registryAccess(), entry.getCompound("Item"));
                if (!stack.isEmpty()) result.set(slot, stack);
            }
        }
        return result;
    }

    public static void saveDrops(GdynNpc npc, Container container) {
        ListTag list = new ListTag();
        int managedSize = container.getContainerSize();
        for (int i = 0; i < managedSize; i++) {
            ItemStack stack = container.getItem(i);
            if (!stack.isEmpty()) {
                CompoundTag entry = new CompoundTag();
                entry.putByte("Slot", (byte) i);
                entry.put("Item", stack.saveOptional(npc.registryAccess()));
                list.add(entry);
            }
        }
        // 保留旧版 27 格掉落箱中超出当前 12 格范围的历史条目
        CompoundTag root = npc.getPersistentData();
        if (root.contains(DROPS_NBT_KEY, Tag.TAG_LIST)) {
            ListTag old = root.getList(DROPS_NBT_KEY, Tag.TAG_COMPOUND);
            for (int i = 0; i < old.size(); i++) {
                CompoundTag entry = old.getCompound(i);
                int slot = entry.getByte("Slot") & 0xFF;
                if (slot >= managedSize) {
                    list.add(entry.copy());
                }
            }
        }
        root.put(DROPS_NBT_KEY, list);
    }

    private static final class EquipmentSlotAdapter extends Slot {
        private final EquipmentSlot equipSlot;

        EquipmentSlotAdapter(Container container, int slot, int x, int y, EquipmentSlot equipSlot) {
            super(container, slot, x, y);
            this.equipSlot = equipSlot;
        }

        @Override
        public int getMaxStackSize() {
            return equipSlot.isArmor() ? 1 : super.getMaxStackSize();
        }
    }

    private static final class BackpackSlot extends Slot {
        private final boolean unlocked;

        BackpackSlot(Container container, int slot, int x, int y, boolean unlocked) {
            super(container, slot, x, y);
            this.unlocked = unlocked;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return unlocked && super.mayPlace(stack);
        }

        @Override
        public boolean mayPickup(Player player) {
            return unlocked && super.mayPickup(player);
        }
    }

    /** 实时双向绑定 NPC 6 槽装备的容器适配器。 */
    private static final class NpcEquipContainer implements Container {
        private final GdynNpc npc;

        NpcEquipContainer(GdynNpc npc) {
            this.npc = npc;
        }

        @Override
        public int getContainerSize() {
            return EQUIP_SLOTS;
        }

        @Override
        public boolean isEmpty() {
            for (EquipmentSlot s : EQUIP_ORDER) {
                if (!npc.getItemBySlot(s).isEmpty()) return false;
            }
            return true;
        }

        @Override
        public ItemStack getItem(int slot) {
            if (slot < 0 || slot >= EQUIP_ORDER.length) return ItemStack.EMPTY;
            return npc.getItemBySlot(EQUIP_ORDER[slot]);
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            if (amount <= 0) return ItemStack.EMPTY;
            ItemStack cur = getItem(slot);
            if (cur.isEmpty()) return ItemStack.EMPTY;
            ItemStack split = cur.split(amount);
            setItem(slot, cur.isEmpty() ? ItemStack.EMPTY : cur);
            return split;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            ItemStack cur = getItem(slot);
            if (cur.isEmpty()) return ItemStack.EMPTY;
            setItem(slot, ItemStack.EMPTY);
            return cur;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            if (slot < 0 || slot >= EQUIP_ORDER.length) return;
            npc.setItemSlot(EQUIP_ORDER[slot], stack);
        }

        @Override
        public void setChanged() {
        }

        @Override
        public boolean stillValid(Player player) {
            return npc.isAlive() && player.distanceToSqr(npc) <= 64.0 * 64.0;
        }

        @Override
        public void clearContent() {
            for (EquipmentSlot s : EQUIP_ORDER) {
                npc.setItemSlot(s, ItemStack.EMPTY);
            }
        }
    }

    /** 实时双向绑定 {@code npc.backpack()} 的容器适配器。 */
    private static final class NpcBackpackContainer implements Container {
        private final GdynNpc npc;
        private final int activeSlots;

        NpcBackpackContainer(GdynNpc npc, int activeSlots) {
            this.npc = npc;
            this.activeSlots = activeSlots;
        }

        @Override
        public int getContainerSize() {
            return BACKPACK_CAPACITY;
        }

        @Override
        public boolean isEmpty() {
            var bp = npc.backpack();
            int limit = Math.min(activeSlots, bp.getSlots());
            for (int i = 0; i < limit; i++) {
                if (!bp.getStackInSlot(i).isEmpty()) return false;
            }
            return true;
        }

        @Override
        public ItemStack getItem(int slot) {
            var bp = npc.backpack();
            if (slot < 0 || slot >= activeSlots || slot >= bp.getSlots()) return ItemStack.EMPTY;
            return bp.getStackInSlot(slot);
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            if (amount <= 0) return ItemStack.EMPTY;
            ItemStack cur = getItem(slot);
            if (cur.isEmpty()) return ItemStack.EMPTY;
            ItemStack split = cur.split(amount);
            setItem(slot, cur.isEmpty() ? ItemStack.EMPTY : cur);
            return split;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            ItemStack cur = getItem(slot);
            if (cur.isEmpty()) return ItemStack.EMPTY;
            setItem(slot, ItemStack.EMPTY);
            return cur;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            var bp = npc.backpack();
            if (slot < 0 || slot >= activeSlots || slot >= bp.getSlots()) return;
            bp.setStackInSlot(slot, stack);
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            return slot >= 0 && slot < activeSlots && slot < npc.backpack().getSlots();
        }

        @Override
        public void setChanged() {
        }

        @Override
        public boolean stillValid(Player player) {
            return npc.isAlive() && player.distanceToSqr(npc) <= 64.0 * 64.0;
        }

        @Override
        public void clearContent() {
            var bp = npc.backpack();
            int limit = Math.min(activeSlots, bp.getSlots());
            for (int i = 0; i < limit; i++) {
                bp.setStackInSlot(i, ItemStack.EMPTY);
            }
        }
    }
}
