package com.gaodynasty.gdynworld.internal.economy;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.building.BuildingStorage;
import com.gaodynasty.gdynworld.internal.building.Housing;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Moves;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.Nodes;
import com.gaodynasty.gdynworld.internal.npc.ai.TreeTask;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * 调度派的搬运活：走到供给方的入口，从它的仓储拿物品进背包；{@code to} 不为 null 时再走到需求方，放进它的仓储
 * （为 null 就是拿给自己用，比如工地上缺料的建造者）。是「自主」的活：玩家一下命令就让开。结束时释放预约。
 */
final class HaulTask extends TreeTask {
    /** 结束时（不管成没成）通知一下（工地取料信箱用）；JoinTask 加入的不需要。 */
    @Nullable
    private Runnable onEnd;
    private final ServerLevel level;

    HaulTask(ServerLevel level, BuildingInstance from, Item item, int amount, @Nullable UUID to, @Nullable GdynNpc handTo,
             @Nullable Runnable onEnd) {
        super(build(level, from, item, amount, to, handTo));
        this.level = level;
        this.onEnd = onEnd;
    }


    private static Vec3 door(ServerLevel level, BuildingInstance b) {
        return Vec3.atBottomCenterOf(Housing.exitSpot(level, b));
    }

    private static Node build(ServerLevel level, BuildingInstance from, Item item, int amount, @Nullable UUID to,
                              @Nullable GdynNpc handTo) {
        Node pick = Nodes.action("hauling_pick", npc -> {
            if (!from.functional() || from.demolishing()) {
                npc.fail("message.gdynworld.housing_not_working");
                return Node.Status.FAILURE;
            }
            ItemStack got = Stock.takeItems(BuildingStorage.of(level, from), item, amount, false);
            if (got.isEmpty()) {
                npc.fail("fail.gdynworld.storage_empty");
                return Node.Status.FAILURE;
            }
            int left = (int) (got.getCount() - Stock.insertItems(npc.backpack(), item, got.getCount(), false));
            if (left > 0) {
                Stock.insertItems(BuildingStorage.of(level, from), item, left, false); // 背包放不下的放回去
            }
            return Node.Status.SUCCESS;
        });
        if (handTo != null) {
            // 送到人手上（工地上等料的建造者）：走到他旁边，放进他的背包。
            Node give = Nodes.action("hauling_drop", npc -> {
                if (!handTo.isAlive()) {
                    return Node.Status.FAILURE;
                }
                int have = (int) Stock.itemCount(npc.backpack(), item);
                // 先按对方现在的背包复核能收多少，只交这么多（按实际送达算）
                long fits = Stock.insertItems(handTo.backpack(), item, Math.min(have, amount), true);
                if (fits <= 0) {
                    npc.fail("fail.gdynworld.receiver_full");
                    return Node.Status.FAILURE;
                }
                ItemStack taken = Stock.takeItems(npc.backpack(), item, (int) fits, false);
                long put = Stock.insertItems(handTo.backpack(), item, taken.getCount(), false);
                if (put < taken.getCount()) {
                    Stock.insertItems(npc.backpack(), item, taken.getCount() - put, false); // 正好被别人塞满了：剩下的自己留着
                }
                return Node.Status.SUCCESS;
            });
            return Nodes.sequence(Moves.goTo(door(level, from)), pick,
                    Nodes.until(npc -> !handTo.isAlive() || npc.distanceToSqr(handTo) < 4.0, Moves.approach(npc -> handTo.isAlive() ? handTo : null)),
                    give);
        }
        if (to == null) {
            return Nodes.sequence(Moves.goTo(door(level, from)), pick);
        }
        BuildingInstance dest = BuildingManager.get(level).get(to);
        if (dest == null) {
            return Nodes.sequence(Moves.goTo(door(level, from)), pick);
        }
        Node drop = Nodes.action("hauling_drop", npc -> {
            int have = (int) Stock.itemCount(npc.backpack(), item);
            ItemStack taken = Stock.takeItems(npc.backpack(), item, Math.min(have, amount), false);
            long put = Stock.insertItems(BuildingStorage.of(level, dest), item, taken.getCount(), false);
            if (put < taken.getCount()) {
                Stock.insertItems(npc.backpack(), item, taken.getCount() - put, false);
                npc.fail("fail.gdynworld.storage_full");
            }
            return Node.Status.SUCCESS;
        });
        return Nodes.sequence(Moves.goTo(door(level, from)), pick, Moves.goTo(door(level, dest)), drop);
    }

    @Override
    public void start(GdynNpc npc) {
        npc.setPathPolicy(com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.BRIDGE);
        super.start(npc);
    }

    @Override
    public void stop(GdynNpc npc) {
        super.stop(npc);
        if (onEnd != null) {
            onEnd.run();
            onEnd = null;
        }
    }

    @Override
    public NpcActivity activity() {
        return NpcActivity.MOVING;
    }

    @Override
    public boolean automatic() {
        return true; // 调度派的活：玩家的命令随时顶替它
    }

    @Override
    @Nullable
    public BlockPos displayTarget() {
        return null;
    }
}
