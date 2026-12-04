package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.api.script.Relation;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.building.InteractionInfo;
import com.gaodynasty.gdynworld.internal.faction.PlayerInfoSync;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

/** 客户端：本地玩家这一方和别的方的关系（规则和服务端一样，关系表由服务端同步）。 */
public final class ClientRelations {
    private ClientRelations() {}

    /** 本地玩家这一方的归属键。 */
    @Nullable
    public static String mySide() {
        var me = Minecraft.getInstance().player;
        return me != null ? PlayerInfoSync.sideOf(me.getUUID()) : null;
    }

    public static Relation to(@Nullable String side) {
        return PlayerInfoSync.relation(mySide(), side);
    }

    public static Relation to(ClientBuildings.View building) {
        return to(building.side());
    }

    /** 这个交互对本地玩家这一方显不显示（自己的 NPC 去用）。 */
    public static boolean shows(ClientBuildings.View building, InteractionInfo info) {
        return (info.relations() & to(building).bit()) != 0;
    }
}
