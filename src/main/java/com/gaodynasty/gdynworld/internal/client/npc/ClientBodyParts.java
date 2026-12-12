package com.gaodynasty.gdynworld.internal.client.npc;

import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.entity.PartEntity;

/** 客户端世界的部件表（体节在 NPC 进世界以后才设、或者中途换节数时，自己登记 / 撤掉）。 */
public final class ClientBodyParts {
    private ClientBodyParts() {}

    public static void put(PartEntity<?> part) {
        var level = Minecraft.getInstance().level;
        if (level != null && part.level() == level) {
            level.partEntities.put(part.getId(), part);
        }
    }

    public static void remove(PartEntity<?> part) {
        var level = Minecraft.getInstance().level;
        if (level != null) {
            level.partEntities.remove(part.getId());
        }
    }
}
