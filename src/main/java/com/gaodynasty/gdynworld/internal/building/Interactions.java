package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Moves;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.Nodes;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 建筑交互：全部来自建筑脚本的交互技能（{@code @Effect(interact = true)}），包括核心内置脚本 {@code core:BuildingBasics}
 * 里的入住、存放、取出。这里只剩查询（菜单列表、能不能用）和写交互常用的任务积木。
 */
public final class Interactions {
    private static final Set<ResourceLocation> CUSTOM_STORAGE_INTERACTIONS = new HashSet<>();

    private Interactions() {}

    /** 建筑类型自己定义仓储交互时，隐藏通用的存放和取出。 */
    public static void useCustomStorageInteractions(ResourceLocation typeId) {
        CUSTOM_STORAGE_INTERACTIONS.add(typeId);
    }

    public static boolean hasCustomStorage(ResourceLocation typeId) {
        return CUSTOM_STORAGE_INTERACTIONS.contains(typeId);
    }

    /** 交互名的语言键：{@code effect.<脚本>.<方法>}（和技能一样）。 */
    public static String langKey(String id) {
        int hash = id.indexOf('#');   // 按职位分开的：id#职位
        return "effect." + (hash >= 0 ? id.substring(0, hash) : id);
    }

    /** 这座建筑现在的交互（按菜单顺序；不运作时没有）。 */
    public static List<InteractionInfo> available(ServerLevel level, BuildingInstance b) {
        if (b.demolishing() || !b.functional()) {
            return List.of();
        }
        List<InteractionInfo> out = new ArrayList<>();
        List<InteractionInfo> rest = new ArrayList<>();
        com.gaodynasty.gdynworld.internal.script.ScriptRuntime.interactions(level, b, out, rest);
        out.addAll(rest);
        return out;
    }

    /** 这座建筑现在的交互 {@code id}，没有就是 null。 */
    @Nullable
    public static InteractionInfo find(ServerLevel level, BuildingInstance b, String id) {
        for (InteractionInfo info : available(level, b)) {
            if (info.id().equals(id)) {
                return info;
            }
        }
        return null;
    }

    /** 这个 NPC 那一方能不能用这个交互（NPC 和建筑两方的关系在不在交互的掩码里）。 */
    public static boolean allowed(ServerLevel level, BuildingInstance b, InteractionInfo info, GdynNpc npc) {
        var f = com.gaodynasty.gdynworld.internal.faction.Factions.get(level.getServer());
        return (info.relations() & f.relation(npc.ownerKey(), b.ownerKey(f)).bit()) != 0;
    }

    // ---- 交互任务的积木 ----

    @FunctionalInterface
    public interface StorageAction {
        void apply(GdynNpc npc, BuildingInstance building, IItemHandler storage);
    }

    /** 走到建筑的入口，然后对它的仓储做点什么（建筑在运作时才做）。 */
    public static Node visit(BuildingInstance b, String phase, StorageAction action) {
        Vec3 door = b.level != null ? Vec3.atBottomCenterOf(Housing.exitSpot(b.level, b)) : Vec3.atCenterOf(b.bounds().getCenter());
        Node root = Nodes.sequence(
                Moves.goTo(door),
                Nodes.run(phase, npc -> {
                    if (b.functional() && !b.demolishing()) {
                        action.apply(npc, b, b.inventory());
                    } else {
                        npc.fail("message.gdynworld.housing_not_working");
                    }
                }));
        return new com.gaodynasty.gdynworld.internal.npc.ai.Wrap(root) {
            @Override
            public void start(GdynNpc npc) {
                npc.setPathPolicy(com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.BRIDGE);
                super.start(npc);
            }

            @Override
            public NpcActivity activity() {
                return NpcActivity.MOVING;
            }

            @Override
            public BlockPos displayTarget() {
                return BlockPos.containing(door);
            }
        };
    }

    /** 除了食物 (它从自己的背包中吃) 除了食物之外，背包里的一切都会进入存储。 */
    public static void deposit(GdynNpc npc, BuildingInstance b, IItemHandler storage) {
        var backpack = npc.backpack();
        boolean had = false, full = false;
        for (int i = 0; i < backpack.getSlots(); i++) {
            ItemStack stack = backpack.getStackInSlot(i);
            if (stack.isEmpty() || stack.has(DataComponents.FOOD)) {
                continue;
            }
            had = true;
            var t = com.gaodynasty.gdynworld.api.script.Holdings.ask(b.level, com.gaodynasty.gdynworld.api.script.Holdings.of(npc),
                    com.gaodynasty.gdynworld.api.script.Holdings.of(b), com.gaodynasty.gdynworld.api.script.Holdings.res(stack),
                    stack.getCount(), npc, false);
            if (t == null) {
                continue;
            }
            ItemStack taken = backpack.extractItem(i, (int) Math.min(t.amount(), stack.getCount()), false);
            int n = taken.getCount();
            ItemStack rest = ItemHandlerHelper.insertItemStacked(storage, taken, false);
            if (!rest.isEmpty()) {
                full = true;
                backpack.insertItem(i, rest, false); // 仓储已满，剩下的物品继续留在背包。
            }
            com.gaodynasty.gdynworld.api.script.Holdings.done(t, n - rest.getCount());
        }
        if (!had) {
            npc.fail("fail.gdynworld.deposit_nothing");
        } else if (full) {
            npc.fail("fail.gdynworld.storage_full");
        }
    }

    /** 从存储器中取出与 {@code wanted}相匹配的物品，直到 {@code limit}物品，只要背包有空间。 */
    public static int withdraw(GdynNpc npc, BuildingInstance b, IItemHandler storage, java.util.function.Predicate<ItemStack> wanted, int limit) {
        int moved = 0;
        for (int i = 0; i < storage.getSlots() && moved < limit; i++) {
            ItemStack stack = storage.getStackInSlot(i);
            if (stack.isEmpty() || !wanted.test(stack)) {
                continue;
            }
            ItemStack sim = storage.extractItem(i, Math.min(stack.getCount(), limit - moved), true);
            ItemStack rest = ItemHandlerHelper.insertItemStacked(npc.backpack(), sim, true);
            int fits = sim.getCount() - rest.getCount();
            if (fits <= 0) {
                continue;
            }
            var t = com.gaodynasty.gdynworld.api.script.Holdings.ask(b.level, com.gaodynasty.gdynworld.api.script.Holdings.of(b),
                    com.gaodynasty.gdynworld.api.script.Holdings.of(npc), com.gaodynasty.gdynworld.api.script.Holdings.res(stack), fits, npc, false);
            if (t == null) {
                continue;
            }
            ItemStack taken = storage.extractItem(i, (int) Math.min(t.amount(), fits), false);
            ItemHandlerHelper.insertItemStacked(npc.backpack(), taken, false);
            moved += taken.getCount();
            com.gaodynasty.gdynworld.api.script.Holdings.done(t, taken.getCount());
        }
        return moved;
    }
}
