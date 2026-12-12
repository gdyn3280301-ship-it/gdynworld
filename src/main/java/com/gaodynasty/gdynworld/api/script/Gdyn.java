package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.faction.Factions;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Predicate;

/**
 * 给写脚本的人用的工具：常用的查询和操作一行搞定。分成几组：{@link Buildings}、{@link Npcs}、{@link Items}、{@link World}，
 * 外加 {@link #later}（延迟执行）、{@link #say}（让 NPC 说话）、{@link #fail}（失败并说原因）、{@link #log}（写日志）。
 * 全部只能在服务端（脚本运行的地方）用。
 */
public final class Gdyn {
    private Gdyn() {}

    // ---- 建筑 ----

    public static final class Buildings {
        private Buildings() {}

        /** 这个维度所有建筑。 */
        public static List<BuildingInstance> all(ServerLevel level) {
            return new ArrayList<>(BuildingManager.get(level).all());
        }

        /** 中心在 {@code radius} 格内的建筑，近的在前。 */
        public static List<BuildingInstance> near(ServerLevel level, Vec3 pos, double radius) {
            List<BuildingInstance> out = new ArrayList<>();
            for (BuildingInstance b : BuildingManager.get(level).all()) {
                if (center(b).distanceTo(pos) <= radius) {
                    out.add(b);
                }
            }
            out.sort(Comparator.comparingDouble(b -> center(b).distanceToSqr(pos)));
            return out;
        }

        /** 某种建筑（比如 {@code "gdynworld:warehouse"}）。 */
        public static List<BuildingInstance> ofType(ServerLevel level, String typeId) {
            ResourceLocation id = ResourceLocation.parse(typeId);
            List<BuildingInstance> out = new ArrayList<>();
            for (BuildingInstance b : BuildingManager.get(level).all()) {
                if (b.typeId().equals(id)) {
                    out.add(b);
                }
            }
            return out;
        }

        /** 和这个 NPC 同一方的建筑（同阵营，或者都属于同一个没阵营的玩家）。 */
        public static List<BuildingInstance> ownedBy(GdynNpc npc) {
            List<BuildingInstance> out = new ArrayList<>();
            if (!(npc.level() instanceof ServerLevel level)) {
                return out;
            }
            String key = npc.ownerKey();
            Factions factions = Factions.get(level.getServer());
            for (BuildingInstance b : BuildingManager.get(level).all()) {
                if (!key.isEmpty() && key.equals(b.ownerKey(factions))) {
                    out.add(b);
                }
            }
            return out;
        }

        /** 离这个 NPC 最近的、在运作、有仓储的自己这一方的建筑（{@code radius} 格内），没有就是 null。 */
        @Nullable
        public static BuildingInstance nearestStorage(GdynNpc npc, double radius) {
            BuildingInstance best = null;
            double bestD = radius * radius;
            for (BuildingInstance b : ownedBy(npc)) {
                double d = center(b).distanceToSqr(npc.position());
                if (d < bestD && b.functional() && !b.demolishing() && b.storage().getSlots() > 0) {
                    best = b;
                    bestD = d;
                }
            }
            return best;
        }

        /** 这个位置所在的建筑，没有就是 null。 */
        @Nullable
        public static BuildingInstance at(ServerLevel level, BlockPos pos) {
            return BuildingManager.get(level).at(pos);
        }

        public static Vec3 center(BuildingInstance b) {
            return Vec3.atCenterOf(b.bounds().getCenter());
        }
    }

    // ---- NPC ----

    public static final class Npcs {
        private Npcs() {}

        /** {@code radius} 格内的 NPC，近的在前。 */
        public static List<GdynNpc> inArea(ServerLevel level, Vec3 center, double radius) {
            List<GdynNpc> out = level.getEntitiesOfClass(GdynNpc.class, new AABB(center, center).inflate(radius),
                    n -> n.isAlive() && n.position().distanceTo(center) <= radius);
            out.sort(Comparator.comparingDouble(n -> n.position().distanceToSqr(center)));
            return out;
        }

        /** 附近和它同一方的 NPC（不含自己）。 */
        public static List<GdynNpc> sameSide(GdynNpc npc, double radius) {
            List<GdynNpc> out = new ArrayList<>();
            if (npc.level() instanceof ServerLevel level) {
                for (GdynNpc other : inArea(level, npc.position(), radius)) {
                    if (other != npc && !npc.ownerKey().isEmpty() && npc.ownerKey().equals(other.ownerKey())) {
                        out.add(other);
                    }
                }
            }
            return out;
        }

        /** 附近的敌人（和战斗用的是同一个判断：敌对生物、别的阵营的 NPC），近的在前。 */
        public static List<net.minecraft.world.entity.LivingEntity> enemies(GdynNpc npc, double radius) {
            List<net.minecraft.world.entity.LivingEntity> out = npc.level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                    npc.getBoundingBox().inflate(radius), e -> com.gaodynasty.gdynworld.internal.npc.ai.Fight.isEnemy(npc, e));
            out.sort(Comparator.comparingDouble(e -> e.distanceToSqr(npc)));
            return out;
        }

        /** 住在这座建筑里的（存档数据状态），可以直接读写。 */
        public static List<NpcData> residentsOf(BuildingInstance b) {
            List<NpcData> out = new ArrayList<>();
            b.residents().forEach(tag -> {
                NpcData d = tag.hasUUID("UUID") ? NpcData.of(tag.getUUID("UUID")) : null;   // 数据表里的那一行
                if (d != null) out.add(d);
            });
            return out;
        }
    }

    // ---- 物品 ----

    public static final class Items {
        private Items() {}

        /** 物品栏（仓储、背包）里有多少个这种物品。 */
        public static int count(IItemHandler inv, Item item) {
            return count(inv, s -> s.is(item));
        }

        public static int count(IItemHandler inv, Predicate<ItemStack> match) {
            int n = 0;
            for (int i = 0; i < inv.getSlots(); i++) {
                ItemStack s = inv.getStackInSlot(i);
                if (!s.isEmpty() && match.test(s)) {
                    n += s.getCount();
                }
            }
            return n;
        }

        /** 往物品栏里放，返回放不下的部分。 */
        public static ItemStack put(IItemHandler inv, ItemStack stack) {
            return ItemHandlerHelper.insertItemStacked(inv, stack, false);
        }

        /** 从物品栏里拿最多 {@code amount} 个这种物品，返回拿到的。 */
        public static ItemStack take(IItemHandler inv, Item item, int amount) {
            ItemStack out = ItemStack.EMPTY;
            for (int i = 0; i < inv.getSlots() && amount > 0; i++) {
                if (inv.getStackInSlot(i).is(item)) {
                    ItemStack got = inv.extractItem(i, amount, false);
                    if (out.isEmpty()) {
                        out = got;
                    } else {
                        out.grow(got.getCount());
                    }
                    amount -= got.getCount();
                }
            }
            return out;
        }

        /** 给 NPC（放进背包），放不下的掉在它脚下。 */
        public static void give(GdynNpc npc, ItemStack stack) {
            ItemStack rest = npc.storeLoot(stack);
            if (!rest.isEmpty()) {
                npc.spawnAtLocation(rest);
            }
        }
    }

    // ---- 库存（物品、液体、电、自定义） ----

    public static final class Stocks {
        private Stocks() {}

        /** 这座建筑的库存里有多少这种资源（物品是个数，液体是毫桶，电是 FE）。 */
        public static long amount(BuildingInstance b, Res res) {
            return b.level() != null ? com.gaodynasty.gdynworld.internal.economy.Stock.amount(b.level(), b, res) : 0;
        }

        /** 放进去，返回放进去了多少。 */
        public static long put(BuildingInstance b, Res res, long amount) {
            return b.level() != null ? com.gaodynasty.gdynworld.internal.economy.Stock.insert(b.level(), b, res, amount, false) : 0;
        }

        /** 取出来（物品取出来就没了，要给谁自己放），返回取出了多少。 */
        public static long take(BuildingInstance b, Res res, long amount) {
            return b.level() != null ? com.gaodynasty.gdynworld.internal.economy.Stock.extract(b.level(), b, res, amount, false) : 0;
        }
    }

    // ---- 世界：阵营和领地 ----

    public static final class World {
        private World() {}

        /** NPC 的阵营，没有就是 null。 */
        @Nullable
        public static DyeColor faction(GdynNpc npc) {
            return npc.faction();
        }

        /** 建筑的阵营，没有就是 null。 */
        @Nullable
        public static DyeColor faction(ServerLevel level, BuildingInstance b) {
            return b.faction(Factions.get(level.getServer()));
        }

        /** 这个区块现在归谁（归属键 "f:颜色" / "p:玩家"），没人占就是空列表；有好几个就是争议地。 */
        public static List<String> owners(ServerLevel level, ChunkPos chunk) {
            return new ArrayList<>(com.gaodynasty.gdynworld.internal.territory.Territory.owners(level, chunk));
        }

        /** 这个区块是不是这个 NPC 这一方的地（只有自己这一方占着）。 */
        public static boolean isMine(GdynNpc npc, ChunkPos chunk) {
            if (!(npc.level() instanceof ServerLevel level) || npc.ownerKey().isEmpty()) {
                return false;
            }
            List<String> owners = owners(level, chunk);
            return owners.size() == 1 && owners.get(0).equals(npc.ownerKey());
        }

        /** 两个 NPC 是不是敌对的（不同阵营）。 */
        public static boolean hostile(GdynNpc a, GdynNpc b) {
            return com.gaodynasty.gdynworld.internal.npc.ai.Fight.hostile(a, b);
        }
    }

    // ---- 其他 ----

    private record Later(long at, Runnable action) {}

    private static final java.util.Map<ServerLevel, PriorityQueue<Later>> LATER = new java.util.HashMap<>();

    /** {@code ticks} 刻之后在服务端执行（20 = 1 秒）。重载脚本、关服时没执行的就不执行了。 */
    public static void later(ServerLevel level, int ticks, Runnable action) {
        LATER.computeIfAbsent(level, l -> new PriorityQueue<>(Comparator.comparingLong(Later::at)))
                .add(new Later(level.getGameTime() + Math.max(1, ticks), action));
    }

    /** 引擎调用：执行到点的。 */
    public static void runLater(ServerLevel level) {
        PriorityQueue<Later> q = LATER.get(level);
        if (q == null) {
            return;
        }
        long now = level.getGameTime();
        while (!q.isEmpty() && q.peek().at() <= now) {
            try {
                q.poll().action().run();
            } catch (Throwable t) {
                log("Gdyn.later task failed: " + t);
            }
        }
    }

    /** 引擎调用：重载或关服时清空。 */
    public static void clearLater() {
        LATER.clear();
    }

    /** 让 NPC 头顶冒一句话（附近的玩家看得到，客户端设置开了的也进聊天栏）。{@code text} 用语言键：{@code Component.translatable(...)}。 */
    public static void say(GdynNpc npc, net.minecraft.network.chat.Component text) {
        ScriptEvents.of(ScriptEvents.SAY).entity("npc", npc).text("text", text).tracking(npc);
    }

    /** 这个 NPC 做某事失败了：记下原因、头顶冒一句、告诉它的主人（光标旁红字）。{@code key} 是语言键。 */
    public static void fail(GdynNpc npc, String key, Object... args) {
        npc.fail(key, args);
    }

    /** 写进游戏日志（info）。 */
    public static void log(String message) {
        com.mojang.logging.LogUtils.getLogger().info("[script] {}", message);
    }
}
