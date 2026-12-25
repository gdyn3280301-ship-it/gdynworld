package npc;

import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.building.BuildingCategory;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.BuildingTypes;
import com.gaodynasty.gdynworld.internal.building.Blueprints;
import com.gaodynasty.gdynworld.internal.script.ScriptAssignments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;

import java.util.List;
import java.util.UUID;

/** 测试用的小建筑：3×3 石头地面，中间一个木桶。 */
final class Plots {
    private Plots() {}

    static BuildingInstance barrel(TestSite t, String name, UUID owner, String... scripts) {
        BlockPos min = t.block(-1, 1, -1);
        t.fill(-1, 1, -1, 1, 1, 1, Blocks.STONE.defaultBlockState());
        t.set(0, 2, 0, Blocks.BARREL.defaultBlockState());
        var id = ResourceLocation.fromNamespaceAndPath("gdynworld", "test/" + name);
        var template = t.level().getServer().getStructureManager().getOrCreate(id);
        Vec3i size = new Vec3i(3, 2, 3);
        template.fillFromWorld(t.level(), min, size, false, Blocks.STRUCTURE_VOID);
        BuildingTypes.get(t.level().getServer()).put(new BuildingType(id, name, id, BuildingCategory.values()[0], size));
        ScriptAssignments.get(t.level().getServer()).set(id, List.of(scripts));
        var b = new BuildingInstance(UUID.randomUUID(), id, min, Rotation.NONE, owner, Blueprints.bounds(template, min, Rotation.NONE), 1);
        BuildingManager.get(t.level()).add(b);
        return b;
    }

    static BlockPos barrelPos(TestSite t) {
        return t.block(0, 2, 0);
    }

    static void remove(TestSite t, BuildingInstance b) {
        BuildingManager.get(t.level()).remove(b.id());
        ScriptAssignments.get(t.level().getServer()).set(b.typeId(), List.of());
        BuildingTypes.get(t.level().getServer()).remove(b.typeId());
        t.level().getServer().getStructureManager().remove(b.typeId());
    }
}
