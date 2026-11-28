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
 * NPCs living in buildings. Inside, an NPC is not an entity at all: it is kept as its saved entity
 * data in the building (no ticking, no rendering, no pathfinding — the cheap "data record" form).
 * Coming out recreates the very same NPC (same UUID, items, stats) next to the building.
 * <p>
 * Only buildings that work ({@link BuildingInstance#functional()}) and have free {@code housing}
 * accept residents; a building that stops working sends everyone out.
 */
public final class Housing {
    private Housing() {}

    public static int capacity(ServerLevel level, BuildingInstance building) {
        BuildingType type = BuildingTypes.get(level.getServer()).get(building.typeId());
        return type != null ? type.housing() : 0;
    }

    public static boolean hasRoom(ServerLevel level, BuildingInstance building) {
        return building.functional() && !building.demolishing() && building.residents().size() < capacity(level, building);
    }

    /** Moves the NPC inside (it stops being an entity). Returns false if there is no room. */
    public static boolean enter(ServerLevel level, BuildingInstance building, GdynNpc npc) {
        if (!hasRoom(level, building) || !npc.isAlive()) {
            return false;
        }
        npc.setTask(null);
        CompoundTag tag = new CompoundTag();
        if (!npc.save(tag)) {
            return false;
        }
        building.residents().add(tag);
        building.onChange.run();
        npc.discard();
        com.gaodynasty.gdynworld.internal.script.ScriptRuntime.residentEntered(level, building, tag);
        return true;
    }

    /** Lets resident {@code index} out next to the building. */
    public static void evict(ServerLevel level, BuildingInstance building, int index) {
        if (index < 0 || index >= building.residents().size()) {
            return;
        }
        CompoundTag tag = building.residents().remove(index);
        building.onChange.run();
        BlockPos spot = exitSpot(level, building);
        EntityType.create(tag, level).ifPresent(entity -> {
            entity.moveTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, entity.getYRot(), entity.getXRot());
            entity.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            if (level.getEntity(entity.getUUID()) == null) {
                level.addFreshEntity(entity);
                com.gaodynasty.gdynworld.internal.script.ScriptRuntime.residentLeft(level, building, entity);
            }
        });
    }

    public static void evictAll(ServerLevel level, BuildingInstance building) {
        while (!building.residents().isEmpty()) {
            evict(level, building, building.residents().size() - 1);
        }
    }

    /**
     * Where residents go in and come out: the spot in front of the building's door (outside), if
     * its blueprint has a door and that spot can be stood on; otherwise the best spot around it.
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
                // A door faces the way its placer looked: the outside is behind that.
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

    /** A spot to stand on just outside the building (ground level first), or its roof as a fallback. */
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
                    // Prefer ground level near the building's front (its origin side), then the middle of a side.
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

    /** Whether an entity is close enough to the building to go in. */
    public static boolean atDoor(Entity entity, BuildingInstance building) {
        BoundingBox box = building.bounds();
        return entity.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(
                box.minX() - 1.5, box.minY() - 1.0, box.minZ() - 1.5, box.maxX() + 2.5, box.maxY() + 1.0, box.maxZ() + 2.5));
    }
}
