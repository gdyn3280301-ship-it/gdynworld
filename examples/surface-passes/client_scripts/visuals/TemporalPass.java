package visuals;

import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.render.RenderMetrics;
import net.minecraft.client.Minecraft;
import static visuals.SceneInputs.Input.TEMPORAL;

/** One history pair per instance. Use a unique namespace:path per simultaneous instance. */
public final class TemporalPass implements AutoCloseable {
    private final PassGroup passes = new PassGroup();
    private RenderHooks.Binding jitter;
    private int index;

    /** Resolve the scene at the selected stage. Weight is for a 60 Hz reference frame. */
    public void open(String id, SceneInputs.Stage stage, int order, float weight, boolean sampleOffsets) {
        if (!(weight>=0 && weight<1) || order < -32768 || order>32765)
            throw new IllegalArgumentException("Invalid weight or order");
        close();
        String color=id+"/color", depth=id+"/depth";
        index=0;
        passes.replace(group -> {
            // Capture both attachments with one blit. Only publish color when this depth write succeeded.
            var copy=SceneInputs.at(stage).uniform("CaptureColor",1).uniform("MaxPressure",2);
            var depthLayout=TargetSpec.scale(1,TargetSpec.Format.R32F);
            group.open(order,"server:scene_depth",depthLayout.output(copy,depth));
            var resolve=SceneInputs.at(stage,TEMPORAL).param(0,weight);
            resolve.uniform("MaxPressure",2);
            SurfacePass.input(resolve,"CurrentDepth",depth);
            SurfacePass.previous(resolve,"PreviousColor",color);
            SurfacePass.previous(resolve,"PreviousDepth",depth);
            var layout=TargetSpec.scale(1,TargetSpec.Format.SCENE);
            group.open(order+1,"server:temporal_resolve",layout.output(resolve,color));
            var present=SurfacePass.input(SceneInputs.at(stage),"Resolved",color);
            group.open(order+2,"server:temporal_present",present.uniform("MaxPressure",2));
        });
        if (!sampleOffsets) return;
        var offsets=new RenderHooks.PixelShift[X.length];
        for(int n=0;n<offsets.length;n++) offsets[n]=new RenderHooks.PixelShift(X[n],Y[n],color);
        jitter=RenderHooks.PROJECTION_OFFSET.on((frame,current) -> {
            if (RenderMetrics.pressureLevel()>=3 || Minecraft.getInstance().isPaused() || current.x()!=0 || current.y()!=0) return current;
            return offsets[index++ & 7];
        });
    }

    // Centered eight-sample sequence, measured in physical pixels.
    private static final float[] X={.0546875f,-.1953125f,.3046875f,-.3203125f,.1796875f,-.0703125f,.4296875f,-.3828125f};
    private static final float[] Y={-1/6f,1/6f,-7/18f,-1/18f,5/18f,-5/18f,1/18f,7/18f};

    /** Optional shared RG velocity, current UV minus previous UV. (2,2) marks invalid samples. */
    public static void motion(PassGroup group, SceneInputs.Stage stage, int order, String name, float scale) {
        var layout=TargetSpec.scale(scale,TargetSpec.Format.RG16F);
        group.open(order,"server:temporal_motion",layout.temporary(SceneInputs.at(stage,TEMPORAL),name));
    }

    public boolean active() { return passes.active(); }
    @Override public void close() {
        if (jitter!=null) jitter.close();
        jitter=null;
        passes.close();
    }
}
