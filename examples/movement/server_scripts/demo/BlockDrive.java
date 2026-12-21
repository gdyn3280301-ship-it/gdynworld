package demo;

import com.gaodynasty.gdynworld.api.physics.BlockMotion;
import com.gaodynasty.gdynworld.api.physics.Colliders.Collider;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;

/** One instance per moving body. Only this example decides the controls and terrain policy. */
public final class BlockDrive {
    private static final BlockMotion.Options DRIVE=new BlockMotion.Options(.6,
            (pos,state)->state.is(BlockTags.LEAVES)?1:0);
    private final ArrayDeque<Vec3> waypoints=new ArrayDeque<>();

    // This helper is created on demand. Avoid lifecycle method names used by script discovery.
    public void steer(Collider body, Vec3 input) {
        var pose=body.pose();
        var at=pose.position();
        if(body.blocked()) waypoints.clear();
        while(!waypoints.isEmpty() && at.distanceToSqr(waypoints.getFirst())<1e-12)
            waypoints.removeFirst();
        if(waypoints.isEmpty()) {
            if(input.horizontalDistanceSqr()<1e-8) return;
            var request=new Vec3(input.x,0,input.z).normalize().scale(.16);
            var route=body.slide(request,DRIVE);
            if(!route.ok()) return;
            for(var offset:route.path()) waypoints.addLast(at.add(offset));
        }
        if(waypoints.isEmpty()) return;

        // Keep the vertical and horizontal legs separate, and recheck the next leg
        // against freshly placed blocks. A rejected move never advances the cursor.
        var d=waypoints.getFirst().subtract(at);
        if(d.lengthSqr()>.16*.16) d=d.normalize().scale(.16);
        var safe=body.sweep(d,DRIVE);
        if(!safe.ok() || safe.delta().distanceToSqr(d)>1e-12) {
            waypoints.clear();
            return;
        }
        body.moveTo(new Pose(at.add(d),pose.rotation()));
    }
}
