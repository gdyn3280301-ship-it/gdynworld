package custom;

import com.gaodynasty.gdynworld.api.script.Bar;
import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Spot;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.Housing;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public class WatchtowerMorale extends BuildingScript {
    private static final ResourceLocation WATCHTOWER = ResourceLocation.fromNamespaceAndPath("gdynworld", "builtin/watchtower");
    private static final double RADIUS = 32.0;
    private static final float MORALE_GAIN = 2.0F;
    private static final List<Spot> LOOKOUT = List.of(Spot.stand(3.5, 11, 1.5, 180));

    private ServerLevel level;

    @Override
    public void onAttach(ServerLevel level, BuildingInstance building) {
        this.level = level;
    }

    @Override
    public List<Spot> residentSpots(BuildingInstance building) {
        return WATCHTOWER.equals(building.typeId()) ? LOOKOUT : List.of();
    }

    @Override
    public List<Bar> bars(BuildingInstance building) {
        return List.of(Bar.of("bar.gdynworld.watchtower.guard", building.residents().size(),
                Housing.capacity(level, building), 0xFF65BDE8));
    }

    @Effect(interval = 100, when = "isManned")
    public void rally(BuildingInstance building) {
        Vec3 center = Vec3.atCenterOf(building.bounds().getCenter());
        AABB search = new AABB(center, center).inflate(RADIUS);
        for (GdynNpc npc : level.getEntitiesOfClass(GdynNpc.class, search,
                npc -> npc.isAlive() && npc.morale() < GdynNpc.MAX_MORALE
                        && npc.distanceToSqr(center) <= RADIUS * RADIUS)) {
            npc.setMorale(Math.min(GdynNpc.MAX_MORALE, npc.morale() + MORALE_GAIN));
        }
    }

    com.gaodynasty.gdynworld.api.script.Usable isManned(BuildingInstance building) {
        return com.gaodynasty.gdynworld.api.script.Usable.when(
                building.functional() && !building.demolishing() && !building.residents().isEmpty(), "");
    }
}
