package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.faction.Factions;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * 任何实体属于哪一方、两方是什么关系：NPC、玩家、原版生物、其他模组的生物统一一个入口，脚本不用管对面是什么实体。
 * <ul>
 *   <li>NPC：自己的归属（主人的阵营、临时阵营）；</li>
 *   <li>玩家：加入的阵营，没加入就是自己一方（{@code p:UUID}）；</li>
 *   <li>原版 / 模组生物：脚本设过阵营的用设的（{@link #set}）；被驯服的跟主人；其余无主。怪物也一样无主：
 *       NPC 默认只主动打敌对阵营，原版生物和中立阵营一视同仁不主动打（被打了照样还手）。</li>
 * </ul>
 */
public final class Sides {
    private static final String KEY = "lordera:side";

    private Sides() {}

    /** 这个实体属于哪一方（归属键；空串是无主）。服务端。 */
    public static String key(Entity e) {
        if (e instanceof GdynNpc npc) {
            return npc.ownerKey();
        }
        MinecraftServer server = e.getServer();
        if (server == null) {
            return "";
        }
        if (e instanceof Player p) {
            return Factions.get(server).ownerKey(p.getUUID());
        }
        String set = e.getPersistentData().getString(KEY);
        if (!set.isEmpty()) {
            return set;
        }
        if (e instanceof OwnableEntity o && o.getOwnerUUID() != null) {
            return Factions.get(server).ownerKey(o.getOwnerUUID());
        }
        return "";
    }

    /** 给原版 / 模组生物设归属（归属键，比如 {@code "f:red"}、玩家的 {@link Factions#ownerKey}；null 恢复默认）。跟着存档。 */
    public static void set(Entity e, @Nullable String key) {
        if (e instanceof GdynNpc) {
            return;   // NPC 的归属用它自己的主人 / 阵营
        }
        if (key == null || key.isEmpty()) {
            e.getPersistentData().remove(KEY);
        } else {
            e.getPersistentData().putString(KEY, key);
        }
    }

    /** 两个实体的关系（服务端）。 */
    public static Relation relation(Entity a, Entity b) {
        return relation(key(a), key(b), a.getServer());
    }

    /** 两个归属键的关系：同一方 SELF，有一边无主不敌对，其余按阵营积分。 */
    public static Relation relation(String a, String b, @Nullable MinecraftServer server) {
        return server != null ? Factions.get(server).relation(a, b) : Relation.NONE;
    }

    public static boolean hostile(Entity a, Entity b) {
        return relation(a, b) == Relation.HOSTILE;
    }

    /** {@code self} 眼里 {@code e} 是不是该打的敌人：活着、不是旁观 / 创造模式的玩家、两方敌对。 */
    public static boolean enemy(Entity self, Entity e) {
        if (e == self || !(e instanceof LivingEntity living) || !living.isAlive() || e.isSpectator()) {
            return false;
        }
        if (e instanceof Player p && (p.isCreative() || p.isSpectator())) {
            return false;
        }
        return hostile(self, e);
    }
}
