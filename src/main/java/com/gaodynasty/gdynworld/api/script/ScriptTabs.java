package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackLinkedSet;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ItemLike;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** A creative tab populated after script content slots have been bound. */
public final class ScriptTabs implements AdditionalSlots.Definition {
    private final String id;
    private String title;
    private ItemLike icon = Items.PAPER;
    private final List<Supplier<ItemStack>> entries = new ArrayList<>();

    private ScriptTabs(String id) {
        this.id = AdditionalSlots.requireId(id);
        title = "itemGroup." + id.replace(':', '.');
    }

    public static ScriptTabs define(String id) { return new ScriptTabs(id); }
    public ScriptTabs title(String key) { title = key; return this; }
    public ScriptTabs icon(ItemLike item) { icon = item; return this; }

    public ScriptTabs items(ItemLike... items) {
        for (var item : items) {
            stack(() -> new ItemStack(item));
        }
        return this;
    }

    public ScriptTabs stack(Supplier<ItemStack> entry) {
        entries.add(entry);
        return this;
    }

    @Override public String id() { return id; }
    @Override public AdditionalSlots.Kind kind() { return AdditionalSlots.Kind.TAB; }

    @Override
    public CompoundTag encode(MinecraftServer server) {
        var data = new CompoundTag();
        data.putString("title", title);
        data.putString("icon", BuiltInRegistries.ITEM.getKey(icon.asItem()).toString());
        var items = new ListTag();
        var unique = ItemStackLinkedSet.createTypeAndComponentsSet();
        for (var entry : entries) {
            var stack = entry.get();
            if (stack != null && !stack.isEmpty() && unique.add(stack)) {
                items.add(stack.copyWithCount(1).save(server.registryAccess()));
            }
        }
        data.put("items", items);
        return data;
    }
}
