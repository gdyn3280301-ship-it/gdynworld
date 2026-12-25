package space;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.slot.dimension.DimensionSlots;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;

import java.lang.ref.WeakReference;
import java.util.ArrayList;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 临时世界关掉以后要能回收，不然多开几次竞技场内存就满了。 */
public class WorldLeakTest extends ScriptTest {
    static WeakReference<ServerLevel> visit(TestSite t, TestPlayer who, int i) {
        var here = t.level();
        var key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("gdynworld", "arena/leak" + i));
        var level = DimensionSlots.createLevel(here.getServer(), key, here.dimensionTypeRegistration(), here.getChunkSource().getGenerator());
        who.raw().teleportTo(level, 8, 5, 8, 0, 0);
        EntityType.PIG.spawn(level, new net.minecraft.core.BlockPos(8, 5, 10), net.minecraft.world.entity.MobSpawnType.COMMAND);
        return new WeakReference<>(level);
    }

    static void leave(TestSite t, TestPlayer who, WeakReference<ServerLevel> level) {
        who.raw().teleportTo(t.level(), t.at(1, 2, 1).x, t.at(1, 2, 1).y, t.at(1, 2, 1).z, 0, 0);
        DimensionSlots.unloadLevel(t.level().getServer(), level.get(), true);
    }

    @Test(sizeX = 6, sizeZ = 6)
    @Coroutine
    public void closedWorldsGoAway(TestSite t) {
        var who = t.player(1, 2, 1);
        var made = new ArrayList<WeakReference<ServerLevel>>();
        for (int i = 0; i < 3; i++) {
            made.add(visit(t, who, i));
            sleep(30);
            leave(t, who, made.get(i));
            sleep(5);
        }
        System.gc();
        sleep(5);
        System.gc();
        long left = made.stream().filter(r -> r.get() != null).count();
        t.note("left", left);
        t.expect("left worlds", left).below(1.5);
    }
}
