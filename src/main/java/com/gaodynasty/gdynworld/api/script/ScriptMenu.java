package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.content.SlotBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.Level;

/** Native player inventory transactions, drag and quick-move. Caller owns access policy. */
public final class ScriptMenu {
    private ScriptMenu() {}

    public static boolean open(ServerPlayer player,Level level,BlockPos pos,Component title) {
        if (!player.serverLevel().getServer().isSameThread() || !level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof SlotBlockEntity be)) return false;
        var ports=be.ports();
        return ports!=null && ports.inventory!=null && open(player,ports.inventory,title);
    }

    public static boolean open(ServerPlayer player,Container inventory,Component title) {
        if (!player.serverLevel().getServer().isSameThread() || !inventory.stillValid(player)) return false;
        int slots=inventory.getContainerSize();
        var type=switch(slots) {
            case 9 -> MenuType.GENERIC_9x1;
            case 18 -> MenuType.GENERIC_9x2;
            case 27 -> MenuType.GENERIC_9x3;
            case 36 -> MenuType.GENERIC_9x4;
            case 45 -> MenuType.GENERIC_9x5;
            case 54 -> MenuType.GENERIC_9x6;
            default -> throw new IllegalArgumentException("Expected 1..6 rows of 9 slots");
        };
        return player.openMenu(new SimpleMenuProvider((id,inv,p)->new ChestMenu(type,id,inv,inventory,slots/9),title)).isPresent();
    }
}
