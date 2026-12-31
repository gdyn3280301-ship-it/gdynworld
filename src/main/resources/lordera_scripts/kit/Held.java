package core.kit;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** Main hand by default. For item hooks pass the actual event hand. */
public final class Held {
    private Held() {}
    public static boolean isEmpty(Player player) { return player.getMainHandItem().isEmpty(); }
    public static boolean is(Player player, String id) { return is(player, InteractionHand.MAIN_HAND, Ids.item(id)); }
    public static boolean is(Player player, InteractionHand hand, Item item) {
        return item != Items.AIR && player.getItemInHand(hand).is(item);
    }
    public static boolean either(Player player, String id) { return either(player, Ids.item(id)); }
    public static boolean either(Player player, ResourceLocation id) { return either(player, Ids.item(id)); }
    public static boolean either(Player player, Item item) {
        return is(player, InteractionHand.MAIN_HAND, item) || is(player, InteractionHand.OFF_HAND, item);
    }
    public static boolean consume(ServerPlayer player, int count) { return Inv.takeHand(player, count); }
}
