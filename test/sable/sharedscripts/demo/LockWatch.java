package demo;

import com.gaodynasty.gdynworld.api.script.DimensionScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** Isolated GameTest observable. No game script writes command storage. */
@Script(defaultOn=true)
public final class LockWatch extends DimensionScript {
    @Update(interval=1)
    public void watch(ServerLevel level) {
        if(level.dimension()!=Level.OVERWORLD) return;
        var storage=level.getServer().getCommandStorage();
        var key=ResourceLocation.parse("demo:lock_watch");
        var tag=storage.get(key);
        if(!tag.getBoolean("watch")) return;
        SceneObjects.in(level).any(o->{
            if(!(o instanceof LockTool.Panel)) return false;
            tag.putUUID("scene",o.id());
            for(int i=1;i<=3;i++) tag.putDouble("y"+i,o.stream.node("slider_"+i).offset().y);
            tag.putDouble("lift",o.stream.node("bolt").offset().y);
            storage.set(key,tag);
            return true;
        });
    }
}
