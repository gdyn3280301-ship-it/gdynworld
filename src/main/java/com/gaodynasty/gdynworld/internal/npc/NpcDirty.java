package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.slot.content.SlotItem;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/** Server-thread state only. Stacks can outlive an NPC, so this token must never reference the owner. */
public final class NpcDirty {
    private static final int GEAR = 1, SCRIPT_ITEM = 2, EFFECTS = 4, MAP_EXPOSED = 8, UNKNOWN_ENCHANTMENTS = 16;
    private static final EquipmentSlot[] SLOTS = EquipmentSlot.values();
    private final com.gaodynasty.gdynworld.api.script.DirtyFlags flags =
            new com.gaodynasty.gdynworld.api.script.DirtyFlags(GEAR | EFFECTS);
    public interface AttributesVersion { long gdynworld$attributesVersion(); }
    private long seen;
    private int present;
    private double follow, speed, health;

    public double attribute(net.minecraft.world.entity.ai.attributes.AttributeMap attributes,
                            net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute, int bit) {
        long version = ((AttributesVersion)attributes).gdynworld$attributesVersion();
        if (seen != version) { seen = version; present = 0; }
        if ((present & bit) == 0) {
            double v = attributes.getValue(attribute);
            if (bit == 1) follow = v;
            else if (bit == 2) speed = v;
            else health = v;
            present |= bit;
            return v;
        }
        return bit == 1 ? follow : bit == 2 ? speed : health;
    }
    private boolean watchedLists;
    public interface Slots { void gdynworld$observe(NpcDirty owner); }
    public interface Equipment { boolean gdynworld$observeGear(NpcDirty owner); }

    public interface Watched {
        void gdynworld$watch(NpcDirty signal);
        void gdynworld$changed();
    }

    public void dirty() { flags.mark(GEAR); }
    public void effectsChanged() { flags.mark(EFFECTS); }
    public void exposed() { flags.mark(MAP_EXPOSED); }
    public boolean needsEffects() { return flags.has(EFFECTS | MAP_EXPOSED); }
    public void effectsDone(boolean empty) {
        if (empty) flags.take(EFFECTS);
        else flags.mark(EFFECTS);
    }

    public boolean skipScriptItems() {
        return watchedLists && !flags.has(GEAR | SCRIPT_ITEM) && GdynServerConfig.reactiveOptimization();
    }

    public boolean plainEquipment() {
        return watchedLists && !flags.has(GEAR | UNKNOWN_ENCHANTMENTS);
    }

    public boolean skipEquipment(GdynNpc npc) {
        if (!GdynServerConfig.reactiveOptimization() || npc.customEquipmentCheck()
                || !watchedLists && !(watchedLists = ((Equipment)npc).gdynworld$observeGear(this))) {
            dirty();
            return false;
        }
        if (!flags.has(GEAR) && ((npc.tickCount + npc.getId()) & 63) != 0) return true;
        // Consume before vanilla callbacks: a listener can replace or damage an item during dispatch.
        flags.take(GEAR | SCRIPT_ITEM);
        flags.mark(UNKNOWN_ENCHANTMENTS);
        boolean plain = true;
        for (EquipmentSlot slot : SLOTS) {
            ItemStack stack = npc.getItemBySlot(slot);
            if (stack == ItemStack.EMPTY) continue;
            ((Watched)(Object)stack).gdynworld$watch(this);
            if (plain && !com.gaodynasty.gdynworld.internal.concurrent.EmptyEquipment.plain(stack)) plain = false;
            if (stack.getItem() instanceof SlotItem) flags.mark(SCRIPT_ITEM);
        }
        if (plain) flags.take(UNKNOWN_ENCHANTMENTS);
        return false;
    }

}
