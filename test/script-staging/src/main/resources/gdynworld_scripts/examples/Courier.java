package examples;

import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Tasks;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/**
 * NPC 示例脚本「Courier」。主动技能让 NPC 前往最近一家有仓储且正在运作的建筑卸货，拾取回调统计捡到的物品数量。
 */
public class Courier extends NpcScript {
    /** 上次送货后拾取的物品数。每个挂载实例单独统计，重载后清零。 */
    private int picked;

    /**
     * 主动技能「deliver」。前往 64 格内最近的仓储并卸下背包中的货物。
     * 返回任务：真正卸完货才算放完，冷却从那时开始；半路被打断不扣冷却。
     */
    @Effect(cooldown = 100, when = "hasStorageNearby")
    public NpcTask deliver(GdynNpc npc) {
        BuildingInstance target = nearestStorage(npc);
        if (target == null) {
            return null;
        }
        picked = 0;
        return Tasks.visit(target, "depositing", Tasks::deposit);
    }

    /** 第一步判断：附近有能用的仓储才能点。 */
    com.gaodynasty.gdynworld.api.script.Usable hasStorageNearby(GdynNpc npc) {
        return com.gaodynasty.gdynworld.api.script.Usable.when(nearestStorage(npc) != null, "effect.Courier.deliver.reason");
    }

    /** 每次从地上捡到物品时调用。累计达到 64 件且附近有可用仓储时，NPC 自动去送货。 */
    @Override
    public void onPickUp(GdynNpc npc, ItemStack stack) {
        picked += stack.getCount();
        if (picked >= 64 && nearestStorage(npc) != null && npc.freeToReact()) {
            NpcTask task = deliver(npc);
            if (task != null) {
                Tasks.order(npc, task); // 自己去送（这样不算放技能，不扣冷却）
            }
        }
    }

    private static BuildingInstance nearestStorage(GdynNpc npc) {
        if (!(npc.level() instanceof ServerLevel level)) {
            return null;
        }
        BuildingInstance best = null;
        double bestDist = 64 * 64;
        for (BuildingInstance b : BuildingManager.get(level).all()) {
            if (!b.functional() || b.demolishing() || b.storage().getSlots() == 0) {
                continue;
            }
            double d = b.bounds().getCenter().distSqr(npc.blockPosition());
            if (d < bestDist) {
                best = b;
                bestDist = d;
            }
        }
        return best;
    }
}
