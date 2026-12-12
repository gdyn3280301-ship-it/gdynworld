package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/**
 * 管理入住建筑的 NPC。入住后将实体数据保存在建筑中，暂停实体更新、渲染和寻路。住户离开时会在建筑附近恢复成同一个 NPC，保留 UUID、物品和属性。
 * <p>
 * 仅当前可运作（{@link BuildingInstance#functional()}）且还有 {@code housing} 名额的建筑可接收住户。建筑停止运作时将所有住户送出。
 */
public final class Housing {
    /** 住户进屋前收起来的室外命令（UUID → 任务），出屋时放回。只在内存里（重启服务器就没了）。 */
    private static final java.util.Map<java.util.UUID, java.util.List<com.gaodynasty.gdynworld.internal.exec.Branch<com.gaodynasty.gdynworld.internal.npc.GdynNpc>>> STASHED = new java.util.HashMap<>();

    private Housing() {}

    /** 住户存档里记职位 ID 的键。 */
    public static final String ROLE_TAG = "LorderaRole";

    /** 职位表（建筑脚本声明的并集）。 */
    public static java.util.List<com.gaodynasty.gdynworld.api.script.Role> roles(ServerLevel level, BuildingInstance building) {
        return com.gaodynasty.gdynworld.internal.script.ScriptRuntime.roles(level, building);
    }

    /** 所有职位的容量加起来。 */
    public static int capacity(ServerLevel level, BuildingInstance building) {
        int sum = 0;
        for (var r : roles(level, building)) {
            sum += r.capacity();
        }
        return sum;
    }

    /** 这个职位的容量（没有这个职位是 0）。 */
    public static int capacity(ServerLevel level, BuildingInstance building, String role) {
        for (var r : roles(level, building)) {
            if (r.id().equals(role)) {
                return r.capacity();
            }
        }
        return 0;
    }

    /** 住户的职位（老存档没记的算默认住户）。 */
    public static String roleOf(CompoundTag resident) {
        String r = resident.getString(ROLE_TAG);
        return r.isEmpty() ? com.gaodynasty.gdynworld.api.script.Role.RESIDENT : r;
    }

    /** 这个职位现在有几个人。 */
    public static int occupants(BuildingInstance building, String role) {
        int n = 0;
        for (CompoundTag t : building.residents()) {
            if (roleOf(t).equals(role)) {
                n++;
            }
        }
        return n;
    }

    /** 有没有哪个职位还有空位。 */
    public static boolean hasRoom(ServerLevel level, BuildingInstance building) {
        if (!building.functional() || building.demolishing()) {
            return false;
        }
        for (var r : roles(level, building)) {
            if (occupants(building, r.id()) < r.capacity()) {
                return true;
            }
        }
        return false;
    }

    /** 这个职位还有没有空位（容量缩小时已有的人不动，只是不再收新的）。 */
    public static boolean hasRoom(ServerLevel level, BuildingInstance building, String role) {
        return building.functional() && !building.demolishing() && occupants(building, role) < capacity(level, building, role);
    }

    /** 第一个还有空位的职位，没有就是 null。 */
    @org.jetbrains.annotations.Nullable
    public static String freeRole(ServerLevel level, BuildingInstance building) {
        for (var r : roles(level, building)) {
            if (hasRoom(level, building, r.id())) {
                return r.id();
            }
        }
        return null;
    }

    public static boolean canEnter(ServerLevel level, BuildingInstance building, GdynNpc npc) {
        String role = freeRole(level, building);
        return role != null && canEnter(level, building, npc, role);
    }

    public static boolean canEnter(ServerLevel level, BuildingInstance building, GdynNpc npc, String role) {
        return npc.isAlive() && hasRoom(level, building, role) && mayLive(level, building, npc)
                && com.gaodynasty.gdynworld.internal.script.ScriptRuntime.canResidentEnter(level, building, npc);
    }

    /** 这一方的 NPC 能不能住这里：默认只有建筑自己这一方（无主建筑谁都能住），脚本可以放宽（{@code BuildingScript.residents}）。 */
    public static boolean mayLive(ServerLevel level, BuildingInstance building, GdynNpc npc) {
        var factions = com.gaodynasty.gdynworld.internal.faction.Factions.get(level.getServer());
        var rel = factions.relation(npc.ownerKey(), building.ownerKey(factions));
        return com.gaodynasty.gdynworld.internal.script.ScriptRuntime.residentUse(level, building).allows(rel)
                && com.gaodynasty.gdynworld.api.script.Properties.allows(building, npc,
                        com.gaodynasty.gdynworld.api.script.Properties.Access.Kind.ENTER);   // 私宅默认只有房主
    }

    /** 让 NPC 入住第一个有空位的职位。 */
    public static boolean enter(ServerLevel level, BuildingInstance building, GdynNpc npc) {
        String role = freeRole(level, building);
        return role != null && enter(level, building, npc, role);
    }

    /** 让 NPC 以这个职位入住，将其从实体转为建筑内的存档数据（记下职位）。没有空位时返回 false。 */
    public static boolean enter(ServerLevel level, BuildingInstance building, GdynNpc npc, String role) {
        if (!canEnter(level, building, npc, role)) {
            return false;
        }
        // 室外的命令和队列先收起来（按 UUID 记在内存里），出屋后接着做
        STASHED.put(npc.getUUID(), npc.stashOrders());
        CompoundTag tag = new CompoundTag();
        if (!npc.save(tag)) {
            return false;
        }
        tag.putString(ROLE_TAG, role);
        building.residents().add(tag);
        building.onChange.run();
        npc.discard();
        com.gaodynasty.gdynworld.internal.npc.data.NpcTable.setHome(npc.getUUID(), building.id());   // 行留着，记下住哪
        com.gaodynasty.gdynworld.internal.script.ScriptRuntime.residentEntered(level, building, tag);
        return true;
    }

    /** 直接放进一份住户数据（没有实体，{@code NpcSpawn.into} 用）：登记职位、数据表建行、调入住回调。 */
    public static void addResident(ServerLevel level, BuildingInstance building, CompoundTag tag, String role) {
        tag.putString(ROLE_TAG, role);
        building.residents().add(tag);
        building.onChange.run();
        var c = building.bounds().getCenter();
        com.gaodynasty.gdynworld.internal.npc.data.NpcTable.ensureResident(tag, building.id(), level.dimension(), c.getX() + 0.5, c.getY(), c.getZ() + 0.5);
        com.gaodynasty.gdynworld.internal.script.ScriptRuntime.residentEntered(level, building, tag);
    }

    /** 让索引为 {@code index} 的住户离开，并在建筑附近恢复其实例。 */
    /** 返回出来的实体（没出来就是 null）。 */
    @org.jetbrains.annotations.Nullable
    public static net.minecraft.world.entity.Entity evict(ServerLevel level, BuildingInstance building, int index) {
        if (index < 0 || index >= building.residents().size()) {
            return null;
        }
        CompoundTag tag = building.residents().remove(index);
        building.onChange.run();
        BlockPos spot = exitSpot(level, building);
        var made = EntityType.create(tag, level).orElse(null);
        if (made == null) {
            return null;
        }
        made.moveTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, made.getYRot(), made.getXRot());
        made.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        if (level.getEntity(made.getUUID()) != null) {
            return null;
        }
        level.addFreshEntity(made);
        if (made instanceof GdynNpc out) {
            var orders = STASHED.remove(out.getUUID());
            if (orders != null && !orders.isEmpty()) {
                out.resumeOrders(orders);   // 进屋前的事接着做
            }
        }
        com.gaodynasty.gdynworld.internal.script.ScriptRuntime.residentLeft(level, building, made);
        return made;
    }

    /** 全部请出来，返回出来的实体。 */
    public static java.util.List<net.minecraft.world.entity.Entity> evictAll(ServerLevel level, BuildingInstance building) {
        java.util.List<net.minecraft.world.entity.Entity> out = new java.util.ArrayList<>();
        while (!building.residents().isEmpty()) {
            var e = evict(level, building, building.residents().size() - 1);
            if (e != null) {
                out.add(e);
            }
        }
        return out;
    }

    /**
     * 居民进出的地方：建筑门前的位置 (外部),如果其蓝图有门，那个位置可以站起来。否则它周围的最佳位置。
     */
    public static BlockPos exitSpot(ServerLevel level, BuildingInstance building) {
        BlockPos door = doorFront(level, building);
        return door != null ? door : aroundSpot(level, building);
    }

    @org.jetbrains.annotations.Nullable
    private static BlockPos doorFront(ServerLevel level, BuildingInstance building) {
        BuildingType type = BuildingTypes.get(level.getServer()).get(building.typeId());
        var template = type != null ? Blueprints.get(level, type.structure()) : null;
        if (template == null) {
            return null;
        }
        for (var e : BlueprintCells.placed(BlueprintCells.of(template), building.origin(), building.rotation()).entrySet()) {
            BlockState state = e.getValue();
            if (state.getBlock() instanceof DoorBlock && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) {
                // 一扇门面向它的位置看起来像：外面在后面。
                BlockPos front = e.getKey().relative(state.getValue(DoorBlock.FACING).getOpposite());
                for (int dy = 0; dy >= -1; dy--) {
                    if (standable(level, front.above(dy))) {
                        return front.above(dy);
                    }
                }
            }
        }
        return null;
    }

    /** 一个站立于建筑物外面的位置 (首先是地面层),或其屋顶作为倒塌。 */
    private static BlockPos aroundSpot(ServerLevel level, BuildingInstance building) {
        BoundingBox box = building.bounds();
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        BlockPos.MutableBlockPos feet = new BlockPos.MutableBlockPos();
        double cx = (box.minX() + box.maxX() + 1) / 2.0, cz = (box.minZ() + box.maxZ() + 1) / 2.0;
        for (int y = box.minY() - 2; y <= box.minY() + 3; y++) {
            for (int x = box.minX() - 1; x <= box.maxX() + 1; x++) {
                for (int z = box.minZ() - 1; z <= box.maxZ() + 1; z++) {
                    boolean ring = x == box.minX() - 1 || x == box.maxX() + 1 || z == box.minZ() - 1 || z == box.maxZ() + 1;
                    if (!ring) {
                        continue;
                    }
                    feet.set(x, y, z);
                    if (!standable(level, feet)) {
                        continue;
                    }
                    // 最好在建筑的前面 (其原始侧面) 附近的地面水平，然后在一侧的中间。
                    double score = Math.abs(y - box.minY()) * 100.0 + feet.distToCenterSqr(cx, feet.getY(), cz)
                            + feet.distSqr(building.origin()) * 0.25;
                    if (score < bestScore) {
                        bestScore = score;
                        best = feet.immutable();
                    }
                }
            }
        }
        return best != null ? best : new BlockPos((int) Math.floor(cx), box.maxY() + 1, (int) Math.floor(cz));
    }

    private static boolean standable(ServerLevel level, BlockPos feet) {
        if (!level.isLoaded(feet)) {
            return false;
        }
        BlockPos below = feet.below();
        return !level.getBlockState(below).getCollisionShape(level, below).isEmpty()
                && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()
                && level.getFluidState(feet).isEmpty();
    }

    /** 一个实体是否足够接近建筑物进入。 */
    public static boolean atDoor(Entity entity, BuildingInstance building) {
        BoundingBox box = building.bounds();
        return entity.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(
                box.minX() - 1.5, box.minY() - 1.0, box.minZ() - 1.5, box.maxX() + 2.5, box.maxY() + 1.0, box.maxZ() + 2.5));
    }
}
