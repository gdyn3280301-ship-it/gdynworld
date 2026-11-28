package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.building.Housing;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** Walk to a building and move in (the NPC then lives there as data, see {@link Housing}). */
public class EnterBuildingTask implements NpcTask {
    private static final int REPATH_INTERVAL = 20;
    private static final int GIVE_UP_TICKS = 20 * 60;

    private final UUID buildingId;
    @Nullable
    private BlockPos door;
    private int repathIn;
    private int age;

    public EnterBuildingTask(UUID buildingId) {
        this.buildingId = buildingId;
    }

    @Override
    public void start(GdynNpc npc) {
        npc.setPathPolicy(com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.BRIDGE);
    }

    @Override
    public boolean tick(GdynNpc npc) {
        if (!(npc.level() instanceof ServerLevel level) || ++age > GIVE_UP_TICKS) {
            return true;
        }
        BuildingInstance building = BuildingManager.get(level).get(buildingId);
        if (building == null || !Housing.hasRoom(level, building)) {
            return true; // gone, broken or full
        }
        if (door == null) {
            door = Housing.exitSpot(level, building); // in front of the door
        }
        double dx = door.getX() + 0.5 - npc.getX(), dz = door.getZ() + 0.5 - npc.getZ();
        boolean atEntrance = dx * dx + dz * dz < 1.6 * 1.6 && Math.abs(door.getY() - npc.getY()) < 1.5;
        // Through the door; if the way there is blocked for long, any side close to the building will do.
        if (atEntrance || (age > 20 * 20 && Housing.atDoor(npc, building))) {
            npc.getLookControl().setLookAt(building.bounds().getCenter().getCenter());
            Housing.enter(level, building, npc);
            return true;
        }
        if (--repathIn <= 0 || npc.getNavigation().isDone()) {
            repathIn = REPATH_INTERVAL;
            npc.getNavigation().moveTo(door.getX() + 0.5, door.getY(), door.getZ() + 0.5, 1.0);
        }
        return false;
    }

    @Override
    public void stop(GdynNpc npc) {
        if (!npc.isRemoved()) {
            npc.getNavigation().stop();
        }
    }

    @Override
    public String phase() {
        return "phase.gdynworld.walking_to_door";
    }

    @Override
    public NpcActivity activity() {
        return NpcActivity.MOVING;
    }

    @Override
    @Nullable
    public BlockPos displayTarget() {
        return door;
    }
}
