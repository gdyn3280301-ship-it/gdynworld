package custom;

import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Fx;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Relation;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.api.script.Tasks;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.building.Housing;
import com.gaodynasty.gdynworld.internal.faction.Factions;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Moves;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.Nodes;
import com.gaodynasty.gdynworld.internal.npc.ai.TreeTask;
import com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;

/** 选定提炼厂后，在该厂与最近的己方矿场之间循环往返。 */
public class MiningShuttle extends NpcScript {
    private static final String QUARRY = "gdynworld:builtin/quarry";
    private static final ResourceLocation REFINERY = ResourceLocation.parse("gdynworld:builtin/stone_refinery");
    private static final String NO_QUARRY = "effect.MiningShuttle.Shuttle.no_quarry";
    private static final String STOP_UNAVAILABLE = "effect.MiningShuttle.Shuttle.stop_unavailable";
    private static final double MAX_LEG = 128;
    private static final int PAUSE_TICKS = 20;

    @Effect(target = TargetType.BUILDING, color = 0xFF6DB1D9, reticle = Fx.RETICLE_ARROW)
    public static class Shuttle extends Skill<GdynNpc> {
        @Override
        public Usable checkTarget(GdynNpc npc, SkillTarget target) {
            BuildingInstance refinery = target.building();
            if (refinery == null || !REFINERY.equals(refinery.typeId())) {
                return Usable.disabled("effect.MiningShuttle.Shuttle.pick_refinery");
            }
            return Usable.when(npc.level() instanceof ServerLevel level && available(level, npc, refinery), STOP_UNAVAILABLE);
        }

        @Override
        public NpcTask task(GdynNpc npc, SkillTarget target) {
            if (!(npc.level() instanceof ServerLevel level) || target.building() == null) {
                return rejected(STOP_UNAVAILABLE);
            }
            BuildingInstance refinery = target.building();
            Vec3 center = Gdyn.Buildings.center(refinery);
            BuildingInstance quarry = Gdyn.Buildings.ofType(level, QUARRY).stream()
                    .filter(candidate -> available(level, npc, candidate))
                    .filter(candidate -> center.distanceToSqr(Gdyn.Buildings.center(candidate)) <= MAX_LEG * MAX_LEG)
                    .min(Comparator.comparingDouble(candidate -> center.distanceToSqr(Gdyn.Buildings.center(candidate))))
                    .orElse(null);
            if (quarry == null) {
                return rejected(NO_QUARRY);
            }
            Node route = Nodes.repeat(Nodes.sequence(
                    leg(level, quarry, "shuttle_at_quarry", 0xFFF0AF5D),
                    leg(level, refinery, "shuttle_at_refinery", 0xFF6DB1D9)));
            return new TreeTask(route) {
                @Override
                public void start(GdynNpc walker) {
                    walker.setPathPolicy(PathPolicy.NONE);
                    super.start(walker);
                }

                @Override
                public NpcActivity activity() {
                    return NpcActivity.MOVING;
                }
            };
        }
    }

    private static boolean available(ServerLevel level, GdynNpc npc, BuildingInstance building) {
        Factions factions = Factions.get(level.getServer());
        return BuildingManager.get(level).get(building.id()) == building
                && level.isLoaded(building.bounds().getCenter()) && building.functional() && !building.demolishing()
                && factions.relation(npc.ownerKey(), building.ownerKey(factions)) == Relation.SELF;
    }

    private static Node checkStop(ServerLevel level, BuildingInstance building, String phase) {
        return Nodes.action(phase, npc -> {
            if (available(level, npc, building)) {
                return Node.Status.SUCCESS;
            }
            npc.fail(STOP_UNAVAILABLE);
            return Node.Status.FAILURE;
        });
    }

    private static Node leg(ServerLevel level, BuildingInstance building, String phase, int color) {
        Vec3 door = Vec3.atBottomCenterOf(Housing.exitSpot(level, building));
        return Nodes.sequence(checkStop(level, building, phase), Moves.goTo(door), checkStop(level, building, phase),
                Tasks.run(phase, npc -> Fx.at(level, door, Fx.PING, color)), Tasks.waitTicks(phase, PAUSE_TICKS));
    }

    private static NpcTask rejected(String reason) {
        return Tasks.of(Nodes.action("shuttle_at_refinery", npc -> {
            npc.fail(reason);
            return Node.Status.FAILURE;
        }));
    }
}
