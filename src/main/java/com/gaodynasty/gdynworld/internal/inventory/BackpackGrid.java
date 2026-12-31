package com.gaodynasty.gdynworld.internal.inventory;

import com.gaodynasty.gdynworld.api.inventory.GridFootprint;
import com.gaodynasty.gdynworld.api.script.Parts;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** One derived occupancy table per inventory. No fake stacks in saves or packets. */
public final class BackpackGrid {
    public interface Access { BackpackGrid gdynworld$grid(); }

    public record Size(int w, int h) {}
    public static final Size UNIT = new Size(1, 1);
    private static final String PREFIX = "lordera:grid_footprint/";
    private record Shape(Size open, Size folded) {}
    private record Rules(Map<String, Set<String>> source, Map<String, Shape> sizes) {}
    private static volatile Rules rules = new Rules(Map.of(), Map.of());

    public static void describe(Set<String> tags, GridFootprint part) {
        if (part.width == 1 && part.height == 1) return;
        if (tags.size() >= 64 || tags.stream().anyMatch(s -> s.startsWith(PREFIX)))
            throw new IllegalArgumentException("Expected one GridFootprint and at most 64 item tags");
        tags.add(PREFIX + part.width + "x" + part.height + "/" + part.foldedWidth + "x" + part.foldedHeight);
        if (part.width != part.foldedWidth || part.height != part.foldedHeight) tags.add("lordera:foldable");
        if (tags.size() > 64) throw new IllegalArgumentException("Too many item tags");
    }

    private static Rules decode(Map<String, Set<String>> source) {
        Map<String, Shape> sizes = new HashMap<>();
        source.forEach((key, tags) -> {
            if (!tags.contains("lordera:grid_footprint")) return;
            for (String tag : tags) {
                if (!tag.startsWith(PREFIX)) continue;
                String value = tag.substring(PREFIX.length());
                if (value.matches("[1-9]x[1-3]/[1-9]x[1-3]")) {
                    Size open = new Size(value.charAt(0) - '0', value.charAt(2) - '0');
                    Size folded = new Size(value.charAt(4) - '0', value.charAt(6) - '0');
                    sizes.put(key, new Shape(open, folded));
                }
            }
        });
        return new Rules(source, Map.copyOf(sizes));
    }

    public static boolean enabled() {
        var source = Parts.engineItemIds();
        if (rules.source != source) rules = decode(source);
        return !rules.sizes.isEmpty() && GdynServerConfig.gridInventory();
    }

    private static Shape shape(ItemStack stack) {
        if (stack.isEmpty()) return null;
        String id = ScriptItem.idOf(stack);
        if (id == null || id.isEmpty()) id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return rules.sizes.get(id);
    }

    public static Size size(ItemStack stack) {
        Shape shape = shape(stack);
        if (shape == null) return UNIT;
        return GridFootprint.folded(stack) ? shape.folded : shape.open;
    }

    public static boolean tryFold(net.minecraft.server.level.ServerPlayer player, int menuId, int slotId,
                                  int revision, boolean folded) {
        var menu = player.containerMenu;
        if (!enabled() || menu.containerId != menuId || menu.getStateId() != revision
                || !menu.getCarried().isEmpty() || !menu.stillValid(player) || player.isSpectator()
                || slotId < 0 || slotId >= menu.slots.size()) return false;
        var slot = menu.getSlot(slotId);
        Inventory inv = player.getInventory();
        int index = slot.getContainerSlot();
        if (slot.container != inv || !main(index) || !slot.isActive() || !slot.mayPickup(player)) return false;
        ItemStack original = inv.getItem(index);
        Shape shape = shape(original);
        if (shape == null || shape.open.equals(shape.folded) || original.getCount() != 1
                || original != slot.getItem() || GridFootprint.folded(original) == folded) return false;
        ItemStack next = original.copy();
        net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                next, tag -> {
                    if (folded) tag.putBoolean("lordera:grid_folded", true);
                    else tag.remove("lordera:grid_folded");
                });
        if (!of(inv).fits(index, next) || !slot.mayPlace(next)) return false;
        slot.setByPlayer(next);
        menu.broadcastChanges();
        return true;
    }

    public static boolean main(int slot) { return slot >= 9 && slot < 36; }

    private final Item[] items = new Item[27];
    private final int[] masks = new int[27];
    private final int[] owner = new int[27];
    private Rules lastRules;
    private int occupied, foldedCells;

    public static BackpackGrid of(Inventory inventory) {
        BackpackGrid grid = ((Access) inventory).gdynworld$grid();
        grid.refresh(inventory);
        return grid;
    }

    private void refresh(Inventory inv) {
        // Direct writes, split-to-zero and vanilla sync can bypass setChanged.
        boolean changed = lastRules != rules;
        int anchors = 0, folded = 0;
        for (int i = 0; i < 27; i++) {
            ItemStack stack = inv.items.get(i + 9);
            Item item = stack.isEmpty() ? null : stack.getItem();
            if (item != null) {
                anchors |= 1 << i;
                if (GridFootprint.folded(stack)) folded |= 1 << i;
            }
            if (items[i] != item) {
                changed = true;
                items[i] = item;
            }
        }
        if (!changed && foldedCells == folded) return;
        foldedCells = folded;
        lastRules = rules;
        occupied = anchors;
        Arrays.fill(masks, 0);
        Arrays.fill(owner, -1);
        // Reserve real stacks first. Conflicting legacy stacks stay accessible as singletons.
        for (int bits = anchors; bits != 0; bits &= bits - 1) {
            int i = Integer.numberOfTrailingZeros(bits);
            int area = mask(i, size(inv.items.get(i + 9)));
            int cell = 1 << i;
            if (area == 0 || (occupied & area) != cell) area = cell;
            occupied |= area;
            masks[i] = area;
            for (int sub = area; sub != 0; sub &= sub - 1)
                owner[Integer.numberOfTrailingZeros(sub)] = i + 9;
        }
    }

    private static int mask(int i, Size size) {
        if (i % 9 + size.w > 9 || i / 9 + size.h > 3) return 0;
        int row = ((1 << size.w) - 1) << i;
        return row | (size.h >= 2 ? row << 9 : 0) | (size.h == 3 ? row << 18 : 0);
    }

    public int anchor(int slot) { return main(slot) ? owner[slot - 9] : -1; }
    public boolean expanded(int slot) { return main(slot) && Integer.bitCount(masks[slot - 9]) > 1; }

    public boolean fits(int slot, ItemStack stack) {
        if (!main(slot)) return true;
        int i = slot - 9;
        int area = mask(i, size(stack));
        return area != 0 && (area & occupied & ~masks[i]) == 0;
    }

    public int free(Inventory inv, ItemStack stack) {
        Size size = size(stack);
        if (size.equals(UNIT)) {
            for (int i = 0; i < 9; i++) if (inv.items.get(i).isEmpty()) return i;
        }
        for (int i = 0; i < 27; i++) {
            int area = mask(i, size);
            if (area != 0 && (occupied & area) == 0) return i + 9;
        }
        return -1;
    }
}
