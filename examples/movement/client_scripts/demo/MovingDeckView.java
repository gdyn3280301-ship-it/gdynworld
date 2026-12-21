package demo;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.api.script.client.ClientEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import java.util.HashMap;

public final class MovingDeckView extends ClientScript {
    private static final ScriptModel RAMP=ScriptModel.define("local:deck_demo").glb("local:models/deck");
    private final HashMap<Long,Visual> visuals=new HashMap<>();
    private static final class Visual {
        boolean ramp;
        long expires;
    }

    @Override public void init() {
        ClientEvents.on("local:deck_demo",data->{
            var v=new Visual();
            v.ramp=data.bool("ramp");
            v.expires=Minecraft.getInstance().level.getGameTime()+40;
            visuals.put(data.tag().getLong("id"),v);
        });
    }

    @Override public void renderStage(WorldDraw.Stage stage, WorldDraw draw) {
        if(stage!=WorldDraw.Stage.ENTITIES || visuals.isEmpty()) return;
        var level=Minecraft.getInstance().level;
        if(level==null) return;
        var it=visuals.entrySet().iterator();
        while(it.hasNext()) {
            var entry=it.next();
            var v=entry.getValue();
            var pose=Colliders.sample(level,entry.getKey(),draw.partialTick());
            if(pose==null) {
                if(level.getGameTime()>v.expires) it.remove();
                continue;
            }
            if(v.ramp) {
                draw.glb(RAMP,pose.position(),pose.rotation());
                continue;
            }
            box(draw,pose,-2,-.125,-2,2,.125,2,0xff227b96);
            box(draw,pose,1.8,0,-2,2,1,2,0xffef922e);
            for(int i=-2;i<=2;i++) {
                draw.line(pose.world(new Vec3(i,.13,-2)),pose.world(new Vec3(i,.13,2)),0xffa2faff);
                draw.line(pose.world(new Vec3(-2,.13,i)),pose.world(new Vec3(2,.13,i)),0xffa2faff);
            }
        }
    }

    private static void box(WorldDraw d,Pose p,double x,double y,double z,double X,double Y,double Z,int color) {
        var a=p.world(new Vec3(x,y,z)); var b=p.world(new Vec3(X,y,z));
        var c=p.world(new Vec3(X,y,Z)); var e=p.world(new Vec3(x,y,Z));
        var f=p.world(new Vec3(x,Y,z)); var g=p.world(new Vec3(X,Y,z));
        var h=p.world(new Vec3(X,Y,Z)); var j=p.world(new Vec3(x,Y,Z));
        d.quad(a,b,c,e,color); d.quad(f,j,h,g,color);
        d.quad(a,f,g,b,color); d.quad(e,c,h,j,color);
        d.quad(a,e,j,f,color); d.quad(b,g,h,c,color);
    }

    @Override public void close() { visuals.clear(); }
}
