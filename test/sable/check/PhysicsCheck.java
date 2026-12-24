package demo;

import com.gaodynasty.gdynworld.api.physics.PartRay;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

public final class PhysicsCheck {
    public static void main(String[] args) {
        faces();
        com.gaodynasty.gdynworld.internal.physics.movement.MeshCheck.check();
    }

    private static void faces() {
        var id=java.util.UUID.randomUUID();
        var region=new PartRay.Region(new AABB(3,-.1,-.4,5,.1,.4));
        var parent=new com.gaodynasty.gdynworld.api.physics.SpatialNode()
                .local(new Vec3(12,23,-45),new Quaterniond().rotateY(.7));
        var node=new com.gaodynasty.gdynworld.api.physics.SpatialNode().reparent(parent,false)
                .local(new Vec3(.3,.5,2),new Quaterniond().rotateZ(-.45));
        var center=new Vec3(4,0,0);
        for(var face:net.minecraft.core.Direction.values()) {
            var n=Vec3.atLowerCornerOf(face.getNormal());
            var ray=new PartRay(node.toWorld(center.add(n.scale(2))),node.toWorld(center));
            ray.test(id,"panel",node,region);
            var hit=ray.hit();
            assert hit!=null && hit.face()==face && !hit.inside();
            var expected=node.toWorld(center.add(n)).subtract(node.toWorld(center));
            assert hit.worldNormal().distanceToSqr(expected)<1e-16;
        }
        var flat=new com.gaodynasty.gdynworld.api.physics.SpatialNode();
        var inside=new PartRay(center,new Vec3(8,0,0));
        inside.test(id,"panel",flat,region);
        assert inside.hit().inside() && inside.hit().distanceSquared()==0 && inside.hit().worldNormal().equals(Vec3.ZERO);
        var boundary=new PartRay(new Vec3(5,0,0),center);
        boundary.test(id,"panel",flat,region);
        assert boundary.hit().face()==net.minecraft.core.Direction.EAST;
        var away=new PartRay(new Vec3(5,0,0),new Vec3(8,0,0));
        away.test(id,"panel",flat,region);
        assert away.hit()==null;
        System.out.println("PASS six local faces, rotated world normals, offset thin box, interior and boundary");
    }
}
