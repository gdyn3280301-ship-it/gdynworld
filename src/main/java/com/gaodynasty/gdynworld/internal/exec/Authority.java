package com.gaodynasty.gdynworld.internal.exec;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 调度授权（每个维度一份）：主调度器之外的上层调度者（攻城、战斗）临时接管一组 NPC。
 * <ul>
 *   <li>一个 NPC 同一时间只授权给一个上层（先到先得）；授权给了别人的，其他上层（包括主调度器的普通生产派单）挑人时跳过它。</li>
 *   <li>授权独立于身体部位和分组：被授权的 NPC 仍可以挂着别的上层派的、部位不冲突的分支；玩家命令照样能下。</li>
 *   <li>上层结束（或主动交还）时收回，NPC 回到主调度器。</li>
 * </ul>
 */
public final class Authority {
    private static final Map<ServerLevel, Authority> BY_LEVEL = PerLevel.map();

    public static Authority get(ServerLevel level) {
        return BY_LEVEL.computeIfAbsent(level, l -> new Authority());
    }

    private final Map<UUID, UUID> holderOf = new HashMap<>();
    private final Map<UUID, Set<UUID>> heldBy = new HashMap<>();

    /** 授权给 {@code holder}（已经授权给它也算成功；授权给了别人就失败）。 */
    public boolean grant(UUID holder, UUID npc) {
        UUID cur = holderOf.get(npc);
        if (cur != null) {
            return cur.equals(holder);
        }
        holderOf.put(npc, holder);
        heldBy.computeIfAbsent(holder, k -> new LinkedHashSet<>()).add(npc);
        return true;
    }

    public void revoke(UUID holder, UUID npc) {
        if (holder.equals(holderOf.get(npc))) {
            holderOf.remove(npc);
            Set<UUID> s = heldBy.get(holder);
            if (s != null && s.remove(npc) && s.isEmpty()) {
                heldBy.remove(holder);
            }
        }
    }

    /** 收回这个上层的全部授权（它结束了）。 */
    public void revokeAll(UUID holder) {
        Set<UUID> s = heldBy.remove(holder);
        if (s != null) {
            s.forEach(holderOf::remove);
        }
    }

    /** 合并：{@code from} 的授权转给 {@code to}（转不过去的——已经是别人的——不会发生，因为一个 NPC 只有一个持有者）。 */
    public void transfer(UUID from, UUID to) {
        Set<UUID> s = heldBy.remove(from);
        if (s != null) {
            for (UUID n : s) {
                holderOf.put(n, to);
                heldBy.computeIfAbsent(to, k -> new LinkedHashSet<>()).add(n);
            }
        }
    }

    /** 这个 NPC 授权给了谁（没有就是 null：归主调度器）。 */
    @Nullable
    public UUID holder(UUID npc) {
        return holderOf.get(npc);
    }

    /** {@code upper} 能不能给这个 NPC 派单：没授权给别人就行。 */
    public boolean allows(UUID upper, UUID npc) {
        UUID cur = holderOf.get(npc);
        return cur == null || cur.equals(upper);
    }

    public Set<UUID> heldBy(UUID holder) {
        return Collections.unmodifiableSet(heldBy.getOrDefault(holder, Set.of()));
    }
}
