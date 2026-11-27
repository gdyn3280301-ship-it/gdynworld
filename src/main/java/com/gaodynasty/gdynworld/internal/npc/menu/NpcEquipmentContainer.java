package com.gaodynasty.gdynworld.internal.npc.menu;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Vanilla {@link Container} view of an NPC's equipment slots (server side). Reads and writes go
 * straight through {@code getItemBySlot}/{@code setItemSlot}, so vanilla equip sounds, attribute
 * modifiers and other mods' equipment-change events all happen normally.
 */
public class NpcEquipmentContainer implements Container {
    private final GdynNpc npc;

    public NpcEquipmentContainer(GdynNpc npc) {
        this.npc = npc;
    }

    @Override
    public int getContainerSize() {
        return ControlMenu.NPC_EQUIPMENT.length;
    }

    @Override
    public boolean isEmpty() {
        for (int i = 0; i < getContainerSize(); i++) {
            if (!getItem(i).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return npc.getItemBySlot(ControlMenu.NPC_EQUIPMENT[slot]);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack current = getItem(slot);
        if (current.isEmpty() || amount <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack taken = current.split(amount);
        npc.setItemSlot(ControlMenu.NPC_EQUIPMENT[slot], current);
        return taken;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        ItemStack current = getItem(slot);
        npc.setItemSlot(ControlMenu.NPC_EQUIPMENT[slot], ItemStack.EMPTY);
        return current;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        npc.setItemSlot(ControlMenu.NPC_EQUIPMENT[slot], stack);
    }

    @Override
    public void setChanged() {
    }

    @Override
    public boolean stillValid(Player player) {
        return npc.isAlive();
    }

    @Override
    public void clearContent() {
        for (int i = 0; i < getContainerSize(); i++) {
            setItem(i, ItemStack.EMPTY);
        }
    }
}
