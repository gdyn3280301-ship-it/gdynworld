package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.building.Housing;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** 走到建筑物，搬进 (NPC然后作为数据居住在那里，见 {@link Housing}). */
public class EnterBuildingTask implements com.gaodynasty.gdynworld.internal.npc.ai.Node {
    private static final int GIVE_UP_TICKS = 20 * 60;

    private final UUID buildingId;
    @Nullable
    private BlockPos door;
    private final com.gaodynasty.gdynworld.internal.npc.ai.Moves.Walker walker = new com.gaodynasty.gdynworld.internal.npc.ai.Moves.Walker(0);
    private int age;

    /** 要入住的职位（null：到时候哪个有空位住哪个）。 */
    @Nullable
    private final String role;

    public EnterBuildingTask(UUID buildingId) {
        this(buildingId, null);
    }

    public EnterBuildingTask(UUID buildingId, @Nullable String role) {
        this.buildingId = buildingId;
        this.role = role;
    }

    private String roleNow(ServerLevel level, BuildingInstance building) {
        if (role != null) {
            return role;
        }
        String free = Housing.freeRole(level, building);
        return free != null ? free : com.gaodynasty.gdynworld.api.script.Role.RESIDENT;
    }

    @Override
    public void start(GdynNpc npc) {
        npc.setPathPolicy(com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.BRIDGE);
    }

    @Override
    public Status tick(GdynNpc npc) {
        return step(npc) ? Status.SUCCESS : Status.RUNNING;
    }

    private boolean step(GdynNpc npc) {
        if (!(npc.level() instanceof ServerLevel level) || ++age > GIVE_UP_TICKS) {
            npc.fail("fail.gdynworld.enter_no_path");
            return true;
        }
        BuildingInstance building = BuildingManager.get(level).get(buildingId);
        if (building == null) {
            npc.fail("fail.gdynworld.enter_gone");
            return true;
        }
        if (!building.functional() || building.demolishing()) {
            npc.fail("message.gdynworld.housing_not_working");
            return true;
        }
        String r = roleNow(level, building);
        if (!Housing.hasRoom(level, building, r)) {
            npc.fail("message.gdynworld.housing_full");
            return true;
        }
        if (age == 1 && !Housing.canEnter(level, building, npc, r)) {
            npc.fail("fail.gdynworld.enter_refused"); // 建筑脚本不让进
            return true;
        }
        if (door == null) {
            door = Housing.exitSpot(level, building); // 在门前
        }
        double dx = door.getX() + 0.5 - npc.getX(), dz = door.getZ() + 0.5 - npc.getZ();
        boolean atEntrance = dx * dx + dz * dz < 1.6 * 1.6 && Math.abs(door.getY() - npc.getY()) < 1.5;
        // 通过门，如果路被封锁了很长一段时间，
        if (atEntrance || (age > 20 * 20 && Housing.atDoor(npc, building))) {
            npc.getLookControl().setLookAt(building.bounds().getCenter().getCenter());
            walker.stop(npc);
            Housing.enter(level, building, npc, r);
            return true;
        }
        walker.toward(npc, net.minecraft.world.phys.Vec3.atBottomCenterOf(door));
        return false;
    }

    @Override
    public void stop(GdynNpc npc) {
        walker.stop(npc);
    }

    @Override
    public void resumed(GdynNpc npc) {
        walker.resumed(npc);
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
