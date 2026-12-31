package core.kit;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

public final class Msg {
    private Msg() {}

    public static void bar(ServerPlayer player, String key, Object... args) {
        player.displayClientMessage(Component.translatable(key, args), true);
    }
    public static void chat(ServerPlayer player, String key, Object... args) {
        player.displayClientMessage(Component.translatable(key, args), false);
    }
    public static void barNear(ServerLevel level, BlockPos pos, double radius, String key, Object... args) {
        Component message = Component.translatable(key, args);
        Area.players(level, pos, radius, player -> player.displayClientMessage(message, true));
    }
}
