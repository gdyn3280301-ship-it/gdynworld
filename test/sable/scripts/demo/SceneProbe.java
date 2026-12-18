package demo;

import com.gaodynasty.gdynworld.api.script.DimensionScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Only copied into the isolated GameTest pack. */
@Script(defaultOn=true)
public final class SceneProbe extends DimensionScript {
    private static final ResourceLocation KEY=ResourceLocation.parse("demo:scene_probe");
    private java.util.UUID survivor;
    private int ticks;

    @Update(interval=1)
    public void probe(ServerLevel level) {
        if(level.dimension()!=Level.OVERWORLD) return;
        var storage=level.getServer().getCommandStorage();
        var state=storage.get(KEY);
        if(!state.getBoolean("start")) return;
        var objects=SceneObjects.in(level);
        if(objects==null) throw new IllegalStateException("Missing dimension host");
        if(ticks==0) {
            var forward=new Vec3(0,0,1);
            var first=objects.spawn(new RigidPair.Pair(level,new Vec3(84,120,4),forward));
            survivor=objects.spawn(new RigidPair.Pair(level,new Vec3(90,120,4),forward)).id();
            if(objects.find(first.id())!=first) throw new IllegalStateException("Missing first");
            first.close();
            first.close();
            if(objects.find(first.id())!=null || first.active()) throw new IllegalStateException("Stale first");
        }
        if(ticks<99 && (objects.find(survivor)==null || !objects.find(survivor).active()))
            throw new IllegalStateException("Lost survivor at "+ticks);
        if(ticks==101) {
            state.putBoolean("done",objects.find(survivor)==null);
            state.remove("start");
            storage.set(KEY,state);
            survivor=null;
            ticks=0;
        } else ticks++;
    }
}
