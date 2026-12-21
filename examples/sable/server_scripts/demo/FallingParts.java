package demo;

import static demo.StackParts.*;
import com.gaodynasty.gdynworld.api.physics.BlockMotion;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import java.util.List;

/** Short-lived debris. Keeps all child transforms relative to the broken joint. No world writes. */
public final class FallingParts extends SceneObject {
    private final List<Fragment> parts;
    private final Pose start;
    private final Quaterniond spin;
    private Vec3 velocity;
    private Collider body;
    private Shape shape;
    public FallingParts(ServerLevel level,List<Fragment> parts,Pose start,Vec3 velocity,Quaterniond spin,Vec3 kick) {
        super(level);
        this.parts=parts;
        this.start=start;
        this.velocity=velocity.add(kick.scale(.055));
        this.spin=spin.rotateZ(kick.x<0?-.065:.065).rotateX(.035).normalize();
    }
    @Override protected void build(SceneObjects owner) {
        var first=parts.getFirst();
        var root=first.piece().template().appearance().mount(stream,first.key(),null).local(start.position(),start.rotation());
        for(int i=1;i<parts.size();i++) {
            var f=parts.get(i);
            f.piece().template().appearance().mount(stream,f.key(),root).local(f.local().position(),f.local().rotation());
        }
        shape=compound(parts);
        body=track(Colliders.create(owner,level,shape,start,Motion.KINEMATIC));
        stream.follow(body.id());
    }
    @Override protected boolean step(int age) {
        var pose=body.pose();
        if(age>180 || pose.position().y<level.getMinBuildHeight() || !level.hasChunkAt(net.minecraft.core.BlockPos.containing(pose.position()))) return false;
        stream.node(parts.getFirst().key()).local(pose.position(),pose.rotation());
        velocity=velocity.add(0,-.045,0).scale(.99);
        if(velocity.length()>16) velocity=velocity.normalize().scale(16);
        var path=body.sweep(velocity,BlockMotion.SOLID);
        var next=new Pose(pose.position().add(velocity),new Quaterniond(spin).mul(pose.rotation()).normalize());
        if(body.blocked() || !path.ok() || !path.contacts().isEmpty()
                || !BlockMotion.sweep(level,shape,next,Vec3.ZERO,BlockMotion.SOLID).ok()) {
            for(var piece:parts) {
                var p=pose.world(piece.local().position());
                level.sendParticles(ParticleTypes.POOF,p.x,p.y,p.z,12,.32,.13,.32,.09);
                level.sendParticles(ParticleTypes.CRIT,p.x,p.y,p.z,18,.25,.16,.25,.16);
            }
            return false;
        }
        body.moveTo(next);
        return true;
    }
}
