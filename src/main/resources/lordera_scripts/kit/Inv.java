package core.kit;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Server thread. Creative players must have the input but keep it. */
public final class Inv {
    private Inv() {}

    /** Does not mutate the caller's stack. Only drop the remainder of a partial insertion. */
    public static void give(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) return;
        ItemStack rest = stack.copy();
        player.getInventory().add(rest);
        if (!rest.isEmpty()) player.drop(rest, false);
    }

    /** Consume one container and return its empty form to the same hand when possible. */
    public static boolean exchangeHand(ServerPlayer player, InteractionHand hand, ItemStack remainder) {
        if (!takeHand(player, hand, 1)) return false;
        if (!player.isCreative() && !remainder.isEmpty()) {
            if (player.getItemInHand(hand).isEmpty()) player.setItemInHand(hand, remainder.copy());
            else give(player, remainder);
        }
        return true;
    }

    public static boolean takeHand(ServerPlayer player, int count) {
        return takeHand(player, InteractionHand.MAIN_HAND, count);
    }

    public static boolean takeHand(ServerPlayer player, InteractionHand hand, int count) {
        ItemStack held = player.getItemInHand(hand);
        if (count <= 0 || held.isEmpty() || player.isSpectator()) return false;
        if (player.isCreative()) return true;
        if (held.getCount() < count) return false;
        held.shrink(count);
        player.getInventory().setChanged();
        return true;
    }

    /** Main inventory including hotbar, excluding equipment and offhand. Preflight before removal.
     * Item matching ignores components. The stack overload also requires equal components. */
    public static boolean take(ServerPlayer player, Item item, int count) {
        return take(player, item, null, count);
    }
    public static boolean take(ServerPlayer player, ItemStack sample, int count) {
        return !sample.isEmpty() && take(player, sample.getItem(), sample.copyWithCount(1), count);
    }
    private static boolean take(ServerPlayer player, Item item, ItemStack sample, int count) {
        if (count <= 0 || item == Items.AIR || player.isSpectator()) return false;
        var inventory = player.getInventory();
        for (int pass = 0; pass < 2; pass++) {
            int need = count;
            for (int i = 0; i < inventory.items.size() && need > 0; i++) {
                ItemStack stack = inventory.items.get(i);
                if (!stack.is(item) || sample != null && !ItemStack.isSameItemSameComponents(stack, sample)) continue;
                if (player.isCreative()) return true;
                int amount = Math.min(need, stack.getCount());
                if (pass == 1) inventory.removeItem(i, amount);
                need -= amount;
            }
            if (need != 0) return false;
        }
        inventory.setChanged();
        return true;
    }
}
