package demo;

import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.physics.PartRay;
import net.minecraft.world.phys.AABB;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

public final class SceneStreamCheck {
    private static void lifecycle() {
        var host=new SceneObjects();
        host.onAttach(null);
        var order=new StringBuilder();
        class Resource implements com.gaodynasty.gdynworld.api.physics.Handle {
            final char key;
            boolean active=true;
            Resource(char key) { this.key=key; }
            public boolean active() { return active; }
            public void close() { active=false; order.append(key); }
        }
        class Item extends SceneObject {
            Item() { super(null); }
            protected void build(SceneObjects owner) {
                track(new Resource('a'));
                track(new Resource('b'));
            }
            protected boolean step(int age) { return false; }
        }
        try {
            class Target extends Item {
                final double z;
                Target(double z) { this.z=z; }
                @Override protected void build(SceneObjects owner) {
                    new SceneStream.PartSpec("orb",new PartRay.Region(new AABB(-.2,-.2,-.2,.2,.2,.2)))
                            .mount(stream,"orb",null).local(new Vec3(0,0,z),new Quaterniond());
                }
            }
            var far=host.spawn(new Target(4));
            var near=host.spawn(new Target(2));
            var end=new Vec3(0,0,6);
            assert host.pick(new PartRay(Vec3.ZERO,end)).scene().equals(near.id());
            assert host.pick(new PartRay(Vec3.ZERO,new Vec3(0,0,1)))==null;
            near.close();
            assert host.pick(new PartRay(Vec3.ZERO,end)).scene().equals(far.id());
            far.close();
            assert host.pick(new PartRay(Vec3.ZERO,end))==null;
            var failure=new Item() {
                @Override protected void build(SceneObjects owner) {
                    super.build(owner);
                    throw new IllegalArgumentException("broken layout");
                }
            };
            try {
                host.spawn(failure);
                throw new AssertionError("Expected build failure");
            } catch(IllegalArgumentException expected) {
                assert "broken layout".equals(expected.getMessage());
            }
            failure.close();
            assert !failure.active() && host.find(failure.id())==null;
            assert order.toString().equals("ba");
            var first=host.spawn(new Item());
            host.update(null);
            assert !first.active() && host.find(first.id())==null;
            var second=host.spawn(new Item());
            assert second.active();
        } finally { host.onDetach(null); }
        assert SceneObjects.in(null)==null && order.toString().equals("bababa");
        System.out.println("PASS scene rollback, reverse cleanup, expiration and detach");
    }

    private static ScriptEvents.Data wire(ScriptEvents.Data event) {
        var buffer=new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            buffer.writeUtf(event.channel());
            buffer.writeNbt(event.tag());
            if(buffer.readableBytes()>32768) throw new AssertionError("Event size");
            var copy=ScriptEvents.of(buffer.readUtf());
            copy.tag().merge(java.util.Objects.requireNonNull(buffer.readNbt()));
            assert buffer.readableBytes()==0;
            return copy;
        } finally { buffer.release(); }
    }

    private static void check(RigidSceneView.Scene scene,double now,double x) {
        for(var p:scene.parts) p.sample(now);
        var point=scene.parts[1].node.worldPosition();
        if(point.distanceTo(new Vec3(x,1,0))>1e-6) throw new AssertionError(point+" expected "+x);
    }

    private static void stacking() {
        var stream=new SceneStream(null);
        var tree=new SceneAssembly(stream,null,StackParts.DECK.template(),new Vec3(10,4,5),new Quaterniond().rotateZ(.22));
        var rack=tree.place("base","mount",StackParts.RACK.template(),"rack",new Vec3(.25,.16,0),new Quaterniond(),null);
        var ray=new PartRay(rack.node.toWorld(new Vec3(0,2,0)),rack.node.toWorld(Vec3.ZERO));
        stream.query(ray);
        assert "slot".equals(ray.hit().surface()) && ray.hit().localPoint().distanceTo(new Vec3(0,.12,0))<1e-7;
        java.util.function.Predicate<com.gaodynasty.gdynworld.api.physics.SpatialNode> free=node->
                !StackParts.intersects(StackParts.RACK.shape(),StackParts.pose(rack.node),StackParts.INSERT.shape(),StackParts.pose(node));
        assert tree.place("rack","slot",StackParts.INSERT.template(),"insert",new Vec3(.1,.12,0),new Quaterniond(),free)==null;
        assert tree.place("rack","slot",StackParts.INSERT.template(),"insert",new Vec3(0,.12,0),new Quaterniond(),free)!=null;
        var cap=tree.place("insert","stack",StackParts.CAP.template(),"cap",new Vec3(0,.54,0),new Quaterniond().rotateY(.18),null);
        var shape=StackParts.compound(tree);
        for(int i=0;i<100;i++) {
            tree.root().node.local(new Vec3(i,3,1),new Quaterniond().rotateY(.08*i).rotateZ(.22));
            var pos=tree.root().node.toWorld(shape.boxes().getLast().local().position());
            assert pos.distanceTo(cap.node.toWorld(new Vec3(0,.075,0)))<1e-8;
        }
        stream.follow(45);
        assert stream.snapshot(0,"world").tag().getLong("collider")==45;
        assert tree.removeBranch("rack") && tree.size()==1 && StackParts.compound(tree).boxes().size()==1;
        var left=tree.placeFree("base","mount",StackParts.CAP.template(),"pad1",new Vec3(-.644,.16,.053),
                new Quaterniond(),p->true);
        var right=tree.placeFree("base","mount",StackParts.CAP.template(),"pad2",new Vec3(.65,.16,0),
                new Quaterniond(),p->!StackParts.intersects(StackParts.CAP.shape(),StackParts.pose(left.node),
                        StackParts.CAP.shape(),StackParts.pose(p)));
        assert right!=null && left.node.offset().z==.053;
        assert tree.placeFree("pad1","grid",StackParts.CAP.template(),"nested",new Vec3(.04,.15,.021),
                new Quaterniond().rotateY(.21),p->true)!=null;
        assert tree.removeBranch("pad1") && tree.find("nested")==null && tree.find("pad2")==right;
        System.out.println("PASS stack groove, OBB veto, rotating compound and cascade");
    }

    public static void main(String[] args) {
        stacking();
        com.gaodynasty.gdynworld.internal.client.asset.LockModels.check();
        com.gaodynasty.gdynworld.internal.physics.movement.MeshCheck.check();
        drag();
        namedSurfaces();
        faces();
        assembly();
        lifecycle();
        var parts=new SceneStream(null);
        var region=new PartRay.Region(new AABB(-.5,-.1,-.1,.5,.1,.1));
        var spec=new SceneStream.PartSpec("orb",region);
        var turn=new Quaterniond().rotateY(Math.PI/2);
        var far=spec.mount(parts,"far",null).local(new Vec3(0,0,4),turn);
        var near=spec.mount(parts,"near",null).local(new Vec3(0,0,2),turn);
        var pick=new PartRay(Vec3.ZERO,new Vec3(0,0,6));
        parts.query(pick);
        assert pick.hit().key().equals("near") && Math.abs(pick.hit().localPoint().x-.5)<1e-6;
        assert pick.hit().face()==net.minecraft.core.Direction.EAST;
        assert pick.hit().worldNormal().distanceToSqr(new Vec3(0,0,-1))<1e-12;
        assert Math.abs(pick.hit().point().z-1.5)<1e-6;
        var limited=new PartRay(Vec3.ZERO,new Vec3(0,0,1));
        parts.query(limited);
        assert limited.hit()==null;
        var miss=new PartRay(new Vec3(.3,0,0),new Vec3(.3,0,6));
        parts.query(miss);
        assert miss.hit()==null;
        var pair=new RigidSceneView();
        pair.apply(wire(parts.snapshot(0,"test")),0);
        var visual=pair.find(pick.hit().scene()).parts[1];
        visual.sample(0);
        var preview=new PartRay(Vec3.ZERO,new Vec3(0,0,6));
        preview.test(pick.hit().scene(),visual.key,visual.node,visual.region);
        assert preview.hit().key().equals("near") && preview.hit().point().distanceTo(pick.hit().point())<1e-6;
        try { spec.mount(parts,"near",far); throw new AssertionError("Duplicate part key"); }
        catch(IllegalArgumentException expected) {}
        parts.close();
        pair.close();
        var stream=new SceneStream(null);
        var root=stream.add("orb",null);
        var child=stream.add("orb",root).local(new Vec3(0,1,0),new Quaterniond());
        var view=new RigidSceneView();
        var first=wire(stream.snapshot(0,"test"));
        var id=first.tag().getUUID("id");
        view.apply(first,0);
        check(view.find(id),0,0);
        assert stream.snapshot(1,"test")==null;
        assert stream.snapshot(2,"test")==null;
        root.local(new Vec3(4,0,0),new Quaterniond());
        var delta=wire(stream.snapshot(4,"test"));
        assert !delta.bool("full") && delta.tag().getList("parts",Tag.TAG_COMPOUND).size()==1;
        view.apply(delta,4);
        check(view.find(id),5,2);
        var late=new RigidSceneView();
        late.apply(delta,4);
        assert late.find(id)==null;
        root.local(new Vec3(6,0,0),new Quaterniond());
        child.reparent(null,true);
        var split=wire(stream.snapshot(6,"test"));
        assert split.bool("full");
        view.apply(split,6);
        check(view.find(id),6,4);
        check(view.find(id),7,5);
        check(view.find(id),8,6);
        root.local(Vec3.ZERO,new Quaterniond());
        var move=wire(stream.snapshot(8,"test"));
        view.apply(move,8);
        check(view.find(id),10,6);
        var refresh=wire(stream.snapshot(26,"test"));
        late.apply(refresh,26);
        check(late.find(id),26,6);
        child.reparent(root,true);
        view.apply(wire(stream.snapshot(28,"test")),28);
        check(view.find(id),30,6);
        var remove=ScriptEvents.of("demo:rigid_scene").bool("remove",true);
        remove.tag().putUUID("id",id);
        view.apply(wire(remove),31);
        assert view.find(id)==null;
        stream.close();
        view.close();
        late.close();
        var big=new SceneStream(null);
        for(int i=0;i<64;i++) new SceneStream.PartSpec("a".repeat(128),region).mount(big,"k".repeat(62)+i,null);
        wire(big.snapshot(0,"minecraft:overworld"));
        big.close();
        System.out.println("PASS scene delta, interpolation, detach, reparent, late full snapshot, removal");
    }

    private static void drag() {
        var dial=new ScenePointer.Dial(new Vec3(-1,.01,0),Vec3.ZERO,new Vec3(0,0,1),0);
        assert Math.abs(dial.value(new Vec3(-1,-.01,0))-2*Math.atan(.01))<1e-8;
        double paused=dial.value(Vec3.ZERO);
        assert dial.value(new Vec3(1,0,0))==paused;
        var frame=new com.gaodynasty.gdynworld.api.physics.SpatialNode();
        var point=new Vec3(.03,.08,0);
        var axis=new Vec3(0,0,1);
        var slider=new ScenePointer.Slider(point,Vec3.ZERO,new Vec3(0,.4,0),.25);
        assert slider.value(point)==.25;
        for(double angle:new double[]{0,.8,-.3}) {
            frame.local(new Vec3(17,40,-2),new Quaterniond().rotateY(angle).rotateX(.3));
            var outside=new Vec3(.4,.28,0);
            var eye=frame.toWorld(outside.add(axis));
            var ray=new PartRay(eye,frame.toWorld(outside.subtract(axis)));
            var projected=ray.plane(frame,point,axis);
            assert projected!=null && Math.abs(slider.value(projected)-.75)<1e-8;
            assert new PartRay(eye,frame.toWorld(outside.add(0,0,.1))).plane(frame,point,axis)==null;
            assert new PartRay(eye,frame.toWorld(outside.add(1,0,1))).plane(frame,point,axis)==null;
        }
        assert slider.value(point.add(0,4,0))==1 && slider.value(point.add(0,-4,0))==0;
        System.out.println("PASS captured drag offset, moving frame, off-track, clamp and obstruction");
    }

    private static PartRay.Surface slot(String id,double left) {
        return new PartRay.Surface(id,new Vec3(left,0,0),new Vec3(left+.02,0,0),
                new Vec3(left+.02,.10,0),new Vec3(left,.10,0));
    }

    private static void namedSurfaces() {
        var a=new Vec3(-1,-1,0); var b=new Vec3(1,-1,0);
        var c=new Vec3(1,1,0); var d=new Vec3(-1,1,0);
        var split=PartRay.Region.surfaces(new PartRay.Surface("panel",a,b,c),new PartRay.Surface("panel",a,c,d));
        var panelRay=new PartRay(new Vec3(0,0,1),new Vec3(0,0,-1));
        panelRay.test(java.util.UUID.randomUUID(),"test",new com.gaodynasty.gdynworld.api.physics.SpatialNode(),split);
        assert new SceneOutline.Shape(split,panelRay.hit()).edgeCount()==4;
        var stream=new SceneStream(null);
        var slots=PartRay.Region.surfaces(slot("slider_1",0),slot("slider_2",.04),slot("slider_3",.08));
        var lock=new SceneStream.PartSpec("",slots).mount(stream,"lock",null)
                .local(new Vec3(1,4,6),new Quaterniond().rotateY(.58).rotateX(.4));
        var view=new RigidSceneView();
        view.apply(wire(stream.snapshot(0,"test")),0);
        var part=view.find(stream.id()).parts[0];
        part.sample(0);
        for(int i=0;i<3;i++) for(double v:new double[]{.15,.5,.85}) {
            var p=new Vec3(.04*i+.01,.10*v,0);
            var start=lock.toWorld(p.add(0,0,1));
            var end=lock.toWorld(p.add(0,0,-1));
            var ray=new PartRay(start,end);
            stream.query(ray);
            var hit=ray.hit();
            assert hit!=null && hit.key().equals("lock") && hit.surface().equals("slider_"+(i+1));
            assert hit.face()==null && !hit.inside() && Math.abs(hit.u()-.5)<1e-8 && Math.abs(hit.v()-v)<1e-8;
            assert hit.worldNormal().distanceToSqr(start.subtract(hit.point()))<1e-12;
            var other=new PartRay(start,end);
            other.test(stream.id(),part.key,part.node,part.region);
            assert other.hit()!=null && other.hit().surface().equals(hit.surface()) && Math.abs(other.hit().v()-v)<1e-5;
        }
        var gap=new PartRay(lock.toWorld(new Vec3(.03,.05,1)),lock.toWorld(new Vec3(.03,.05,-1)));
        stream.query(gap);
        assert gap.hit()==null;
        var back=new PartRay.Surface("canopy",new Vec3(0,0,-.2),new Vec3(.1,0,-.2),new Vec3(0,.1,-.2));
        var nearest=new PartRay(lock.toWorld(new Vec3(.01,.04,1)),lock.toWorld(new Vec3(.01,.04,-1)));
        nearest.test(stream.id(),"panel",lock,PartRay.Region.surfaces(back,slot("latch",0)));
        assert nearest.hit().surface().equals("latch");
        var clipped=new PartRay(lock.toWorld(new Vec3(.01,.04,1)),lock.toWorld(new Vec3(.01,.04,.1)));
        stream.query(clipped);
        assert clipped.hit()==null;
        var big=new SceneStream(null);
        var spec=new SceneStream.PartSpec("a".repeat(128),PartRay.Region.surfaces(slot("s".repeat(32),0)));
        for(int i=0;i<64;i++) spec.mount(big,"k".repeat(62)+i,null);
        wire(big.snapshot(0,"minecraft:overworld"));
        System.out.println("PASS named lock slots, rotated UVs, gaps, nearest surface, clipping, client/server and packet budget");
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

    private static void assembly() {
        var decoration=new SceneStream(null);
        new SceneStream.PartSpec("test:beacon",null).mount(decoration,"tip",null);
        var client=new RigidSceneView();
        client.apply(wire(decoration.snapshot(0,"test")),0);
        var beacon=client.find(decoration.id()).parts[0];
        assert "tip".equals(beacon.key) && "test:beacon".equals(beacon.visual) && beacon.region==null;
        var two=new SceneAssembly.Socket("left","stud",2,Vec3.ZERO,new Vec3(1,0,0),new Vec3(0,1,0));
        var five=new SceneAssembly.Socket("right","stud",5,Vec3.ZERO,new Vec3(-1,0,0),new Vec3(0,1,0));
        var hub=new SceneAssembly.Template("hub",new SceneStream.PartSpec("module",null),java.util.List.of(two,five));
        var numbered=new SceneAssembly(new SceneStream(null),null,hub,Vec3.ZERO,new Quaterniond());
        assert numbered.attach("base","left",hub,"right","wrong",0,null)==null;
        assert numbered.attach("base","left",hub,"left","ok2",0,null)!=null;
        assert numbered.attach("base","right",hub,"right","ok5",0,null)!=null;
        var ports=new java.util.ArrayList<SceneAssembly.Socket>();
        for(int axis=0;axis<3;axis++) for(int sign:new int[]{-1,1}) {
            var n=new Vec3(axis==0?sign:0,axis==1?sign:0,axis==2?sign:0);
            ports.add(new SceneAssembly.Socket("s"+axis+"_"+sign,"dock",n.scale(.25),n,
                    axis==1?new Vec3(0,0,1):new Vec3(0,1,0)));
        }
        for(var socket:ports) for(var plug:ports) for(int turns=0;turns<4;turns++) {
            var pose=SceneAssembly.align(socket,plug,turns);
            assert pose.toWorld(plug.offset()).distanceToSqr(socket.offset())<1e-12;
            var axis=pose.toWorld(plug.outward()).subtract(pose.worldPosition());
            assert axis.add(socket.outward()).lengthSqr()<1e-12;
        }
        var def=new SceneAssembly.Template("test",new SceneStream.PartSpec("module",
                new PartRay.Region(new AABB(-.25,-.25,-.25,.25,.25,.25))),ports);
        var stream=new SceneStream(null);
        var frame=stream.add("",null).local(new Vec3(2,4,6),new Quaterniond().rotateY(Math.PI/2));
        var a=new SceneAssembly(stream,frame,def,Vec3.ZERO,new Quaterniond());
        var b=new SceneAssembly(new SceneStream(null),null,def,Vec3.ZERO,new Quaterniond());
        assert a.attach("base","s0_1",def,"s0_-1","bad",0,p->false)==null;
        var child=a.attach("base","s0_1",def,"s0_-1","left",0,null);
        assert child.node.worldPosition().distanceToSqr(new Vec3(2,4,5.5))<1e-12;
        assert b.root().free("s0_1") && !a.root().free("s0_1") && !child.free("s0_-1");
        var portPose=new com.gaodynasty.gdynworld.api.physics.SpatialNode();
        assert a.sample("base","s0_1",portPose) && a.root().child("s0_1")==child && child.parent()==a.root();
        assert portPose.worldPosition().distanceToSqr(new Vec3(2,4,5.75))<1e-12;
        assert portPose.toWorld(new Vec3(0,0,1)).distanceToSqr(new Vec3(2,4,4.75))<1e-12;
        assert !a.sample("left","missing",portPose);
        frame.local(new Vec3(5,4,6),new Quaterniond());
        assert a.sample("left","s0_-1",portPose) && portPose.worldPosition().distanceToSqr(new Vec3(5.25,4,6))<1e-12;
        frame.local(new Vec3(2,4,6),new Quaterniond().rotateY(Math.PI/2));
        assert a.attach("base","s0_1",def,"s0_-1","again",0,null)==null;
        assert a.attach("left","s1_1",def,"s1_-1","tip",0,null)!=null;
        assert !a.removeLeaf("left");
        var view=new RigidSceneView();
        view.apply(wire(stream.snapshot(0,"test")),0);
        assert a.removeLeaf("tip") && a.removeLeaf("left") && a.root().free("s0_1");
        assert a.attach("base","s1_-1",def,"s1_1","down",0,null)!=null;
        assert a.attach("base","s1_1",def,"s1_-1","up",0,null)!=null;
        view.apply(wire(stream.snapshot(2,"test")),2);
        var part=view.find(stream.id()).parts[2];
        part.sample(2);
        assert part.key.equals("down") && part.node.worldPosition().distanceToSqr(new Vec3(2,3.5,6))<1e-12;
        assert a.removeLeaf("down");
        view.apply(wire(stream.snapshot(4,"test")),4);
        assert view.find(stream.id()).parts[2].key.equals("up");
        System.out.println("PASS 144 socket poses, instance isolation, occupied ports, veto, leaf removal, layout replacement");
    }
}
