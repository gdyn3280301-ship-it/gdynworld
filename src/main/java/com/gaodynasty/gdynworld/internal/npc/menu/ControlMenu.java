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
 * Control mode's container while unit views are open: the player's inventory plus any number of
 * NPCs (each: 7 equipment slots (incl. body armor) + backpack), all in one vanilla menu. The server owns the items
 * and validates every click; vanilla syncs the slots.
 * <p>
 * Each part is a {@link Section}; the client shows every section in its own tool window. Slot
 * coordinates here are relative to that section (the screen moves them with their window).
 * <p>
 * Range: ops (permission level 2) can view NPCs at any distance in the same dimension; others
 * within {@link #REACH} blocks. Validity is re-checked every tick by {@code NpcViewTracker},
 * which drops sections that became invalid by reopening the menu without them.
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
     * Slots [start, end) of one window. {@code npcId} is -1 for the player's own inventory.
     */
    public record Section(int npcId, int start, int end, int backpackSize, int height) {
        public boolean isPlayer() {
            return npcId < 0;
        }
    }

    private final List<Section> sections = new ArrayList<>();
    /** Server side: the NPCs, in section order. Client side: whatever is loaded (may contain nulls). */
    private final List<GdynNpc> npcs = new ArrayList<>();

    /** Server side. */
    public ControlMenu(int containerId, Inventory playerInventory, List<GdynNpc> npcs) {
        super(GdynMenus.CONTROL.get(), containerId);
        addPlayerSection(playerInventory);
        for (GdynNpc npc : npcs) {
            addNpcSection(npc.getId(), npc.backpack().getSlots(), new NpcEquipmentContainer(npc), npc.backpack(), npc);
        }
    }

    /** Client side, from the open-menu packet. */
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
    }

    /** Writes what the client constructor reads. */
    public static void writeOpenData(RegistryFriendlyByteBuf buf, List<GdynNpc> npcs) {
        buf.writeVarInt(npcs.size());
        for (GdynNpc npc : npcs) {
            buf.writeVarInt(npc.getId());
            buf.writeVarInt(npc.backpack().getSlots());
        }
    }

    /** Same layout as the vanilla inventory, without the 2x2 crafting grid. */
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
        sections.add(new Section(-1, start, slots.size(), 0, PLAYER_SECTION_HEIGHT));
    }

    private void addNpcSection(int npcId, int backpackSize, Container equipment, IItemHandler backpack, @Nullable GdynNpc npc) {
        int start = slots.size();
        for (int k = 0; k < 4; k++) {
            addSlot(new GearSlot(equipment, k, 8, 8 + k * 18, NPC_EQUIPMENT[k], npc));
        }
        addSlot(new GearSlot(equipment, 4, 77, 44, EquipmentSlot.MAINHAND, npc));
        addSlot(new GearSlot(equipment, 5, 77, 62, EquipmentSlot.OFFHAND, npc));
        addSlot(new GearSlot(equipment, 6, 77, 26, EquipmentSlot.BODY, npc)); // body armor (wolf armor etc.)
        for (int i = 0; i < backpackSize; i++) {
            addSlot(new SlotItemHandler(backpack, i, 8 + (i % 9) * 18, BACKPACK_Y + (i / 9) * 18));
        }
        int rows = (backpackSize + 8) / 9;
        int height = rows > 0 ? BACKPACK_Y + rows * 18 + 4 : BACKPACK_Y;
        sections.add(new Section(npcId, start, slots.size(), backpackSize, height));
        npcs.add(npc);
    }

    public List<Section> sections() {
        return sections;
    }

    public List<Integer> npcIds() {
        List<Integer> ids = new ArrayList<>();
        for (Section s : sections) {
            if (!s.isPlayer()) {
                ids.add(s.npcId());
            }
        }
        return ids;
    }

    /** The NPC of a section on this side, or null if not loaded. */
    @Nullable
    public GdynNpc npcOf(Section section) {
        int index = sections.indexOf(section) - 1;
        return index >= 0 && index < npcs.size() ? npcs.get(index) : null;
    }

    /** Server side: NPCs that can still be viewed by this player, in order. */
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
        return true; // per-NPC validity is handled by NpcViewTracker (it reopens without stale sections)
    }

    /**
     * Shift-click: from an NPC → the player's inventory; from the player's inventory → the
     * backpack of the first open NPC.
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        Section playerSection = sections.get(0);
        boolean moved;
        if (index >= playerSection.end()) {
            // From an NPC: main inventory + hotbar of the player (skip armor/offhand).
            moved = moveItemStackTo(stack, playerSection.start() + 4, playerSection.end() - 1, true);
        } else if (sections.size() > 1) {
            Section first = sections.get(1);
            moved = first.backpackSize() > 0
                    && moveItemStackTo(stack, first.start() + NPC_EQUIPMENT.length, first.end(), false);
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
