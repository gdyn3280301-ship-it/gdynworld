import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;
import com.gaodynasty.gdynworld.api.script.client.EffectTimeline;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Press sneak with glowstone dust to play a short scene. Repeat to stop early. */
public class SceneSequence extends ClientScript {
    private final long[] handles=new long[4];
    private EffectTimeline sequence;
    private long start;
    private boolean held;

    @Override public void tick() {
        var mc=Minecraft.getInstance();
        if(mc.level==null || mc.player==null || mc.isPaused()) return;
        boolean down=mc.options.keyShift.isDown();
        boolean pressed=down && !held;
        held=down;
        long now=mc.level.getGameTime();
        if(sequence!=null && now<start) close();
        if(pressed && mc.screen==null && mc.player.getMainHandItem().is(Items.GLOWSTONE_DUST)) {
            if(sequence!=null) { close(); return; }
            start=now;
            Vec3 center=mc.player.getEyePosition().add(mc.player.getLookAngle().scale(5));
            sequence=new EffectTimeline()
                .at(0,()->handles[0]=ClientShaders.at(center,"gdynworld:swarm",
                    Shaders.billboard(1.6).color(0x80E8FF).param(0,480).param(1,.035).param(3,5).seconds(5)))
                .at(.3,()->handles[1]=ClientShaders.at(center,"gdynworld:point_light",
                    Shaders.billboard(4).color(0x68D6FF).param(0,.65).seconds(4.7)))
                .at(.6,()->handles[2]=ClientShaders.screen("gdynworld:color_grade",
                    Shaders.screen().param(0,.1).param(1,-.2).param(2,.12).seconds(4.4)))
                .at(1,()->handles[3]=ClientShaders.screen("gdynworld:depth_focus",
                    Shaders.screen().param(0,5).param(1,1.8).param(2,3).seconds(4)))
                .at(5,this::close);
        }
        if(sequence!=null) sequence.advance((now-start)/20.0);
    }

    @Override public void close() {
        if(sequence!=null) sequence.stop();
        sequence=null;
        for(int i=0;i<handles.length;i++) {
            if(handles[i]!=0) ClientShaders.stop(handles[i]);
            handles[i]=0;
        }
    }
}
