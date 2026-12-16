package visuals;

import com.gaodynasty.gdynworld.api.render.SceneFrame;
import com.gaodynasty.gdynworld.api.script.Shaders;
import net.minecraft.world.phys.Vec3;

/** One per moving origin, independent of game tick rate. Sample from a world render callback. */
public final class MotionTrack {
    private SceneFrame last;
    private Vec3 point;
    private Sample sample;

    public record Sample(Vec3 previousRelative, Vec3 deltaUvDepth) {
        /** Bind a look used with WorldDraw.shaderMesh. Supply the previous local vertex in GLSL. */
        public Shaders.Look bind(Shaders.Look look) {
            return look.uniform("TemporalInput",1).uniform("PreviousOrigin",
                    (float)previousRelative.x,(float)previousRelative.y,(float)previousRelative.z,1);
        }
    }

    public Sample sample(Vec3 current,double maxDistance) {
        return update(SceneFrame.current(),SceneFrame.previous(),current,maxDistance);
    }

    /** Passing explicit frames allows several tracks to share one pair of camera reads. */
    public Sample update(SceneFrame frame,SceneFrame previous,Vec3 current,double maxDistance) {
        if (frame==null || current==null || !Double.isFinite(current.lengthSqr())) { reset(); return null; }
        if (frame==last) return sample;
        sample=null;
        if (previous!=null && previous==last && maxDistance>0 && point.distanceToSqr(current)<=maxDistance*maxDistance) {
            Vec3 now=frame.project(current), before=previous.project(point);
            if (now!=null && before!=null)
                sample=new Sample(point.subtract(previous.camera()),now.subtract(before));
        }
        last=frame;
        point=current;
        return sample;
    }

    /** Ensure a reused look does not retain another origin's data. */
    public Shaders.Look bind(Shaders.Look look) {
        return sample==null ? look.uniform("TemporalInput",1).uniform("PreviousOrigin",0,0,0,0) : sample.bind(look);
    }

    public void reset() { last=null; point=null; sample=null; }
}
