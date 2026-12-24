package com.gaodynasty.gdynworld.crystaltest;

import com.gaodynasty.gdynworld.internal.physics.SablePoints;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.SpatialNode;
import com.gaodynasty.gdynworld.api.physics.PartRay;
import com.gaodynasty.gdynworld.internal.physics.PhysicsEngine;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.physics.object.box.BoxPhysicsObject;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

@GameTestHolder("gdynworld_crystal_test")
@PrefixGameTestTemplate(false)
public final class SableSmoke {
    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=40)
    public static void sight(GameTestHelper test) {
        test.runAfterDelay(12,()->checkSight(test));
    }

    private static void checkSight(GameTestHelper test) {
        var level=test.getLevel();
        // Stay inside the entity-ticking GameTest area. Loading a distant chunk alone
        // doesn't ensure that a newly added cow is visible to projectile queries.
        var origin=test.absolutePos(new BlockPos(0,24,0));
        var wall=origin.offset(0,1,1);
        try {
            var player=test.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
            player.moveTo(origin.getX()+.5,origin.getY(),origin.getZ()+.5,0,0);
            // Mock players can start with a randomized head yaw independent of body rotation.
            player.setYHeadRot(0);
            player.yHeadRotO=0;
            var id=java.util.UUID.randomUUID();
            var part=new SpatialNode().local(player.getEyePosition().add(player.getViewVector(1).scale(2.5)),new org.joml.Quaterniond());
            var region=new PartRay.Region(new net.minecraft.world.phys.AABB(-.2,-.2,-.2,.2,.2,.2));
            var ray=PartRay.look(player,1);
            ray.test(id,"button",part,region);
            test.assertTrue(ray.hit()!=null,"Missed visible part: eye="+player.getEyePosition(1)
                    +" target="+part.worldPosition()+" dir="+player.getViewVector(1)
                    +" reach="+player.entityInteractionRange()+" block="+player.pick(3,1,false)
                    +" nearby="+level.getEntities(player,new net.minecraft.world.phys.AABB(origin).inflate(4)));
            test.assertTrue(ray.hit().face()==net.minecraft.core.Direction.NORTH,"Wrong face on player ray");
            level.setBlockAndUpdate(wall,Blocks.STONE.defaultBlockState());
            ray=PartRay.look(player,1);
            ray.test(id,"button",part,region);
            test.assertTrue(ray.hit()==null,"Selected through wall");
            level.removeBlock(wall,false);
            var cow=net.minecraft.world.entity.EntityType.COW.create(level);
            cow.moveTo(origin.getX()+.5,origin.getY()+.5,origin.getZ()+1.8,0,0);
            test.assertTrue(level.addFreshEntity(cow),"Could not add blocker");
            try {
                test.assertTrue(level.getEntities(player,cow.getBoundingBox()).contains(cow),"Blocker not tracked");
                ray=PartRay.look(player,1);
                ray.test(id,"button",part,region);
                test.assertTrue(ray.hit()==null,"Selected through entity");
            } finally { cow.discard(); }
        } finally {
            level.removeBlock(wall,false);
        }
        test.succeed();
    }
    @GameTest(templateNamespace="minecraft", template="bastion/blocks/air", timeoutTicks=40)
    public static void tree(GameTestHelper test) {
        var q=new org.joml.Quaterniond().rotateY(Math.PI/2);
        var root=new SpatialNode().local(new Vec3(10,2,3),q);
        var arm=new SpatialNode().local(new Vec3(2,0,0),q).reparent(root,false);
        var tip=new SpatialNode().local(new Vec3(1,0,0),q).reparent(arm,false);
        var point=new Vec3(9,2,1);
        test.assertTrue(tip.worldPosition().distanceTo(point)<1e-8,"Nested rotation");
        var axis=tip.toWorld(new Vec3(1,0,0));
        test.assertTrue(tip.toLocal(axis).distanceTo(new Vec3(1,0,0))<1e-8,"Inverse");
        try {
            root.reparent(tip,true);
            test.fail("Cycle accepted");
        } catch(IllegalArgumentException expected) {}
        long version=tip.localRevision();
        root.local(new Vec3(12,2,3),q);
        test.assertTrue(tip.localRevision()==version && tip.worldPosition().distanceTo(point.add(2,0,0))<1e-8,
                "Fixed child dirtied or stale");
        tip.reparent(null,true);
        root.local(Vec3.ZERO,q);
        tip.reparent(root,true);
        test.assertTrue(tip.toWorld(new Vec3(1,0,0)).distanceTo(axis.add(2,0,0))<1e-8,"World pose changed");
        test.succeed();
    }
    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=150)
    public static void movingSurface(GameTestHelper test) {
        var level=test.getLevel();
        var owner=new BoxOwner();
        var anchor=new BlockPos(104,137,8);
        boolean forced=level.setChunkForced(6,0,true);
        level.getChunk(6,0);
        var start=Vec3.atCenterOf(anchor).add(0,-3,0);
        var body=Colliders.create(owner,level,Colliders.box(4,.25,4),new Pose(start),Colliders.Motion.KINEMATIC);
        var grid=new java.util.HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
        for(int x=-2;x<2;x++) for(int z=-2;z<2;z++)
            grid.put(new BlockPos(x,0,z),Blocks.SNOW.defaultBlockState().setValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS,3));
        test.assertTrue(body.addRigidSurface(new Pose(new Vec3(0,-.125,0)),grid),"No Sable surface");
        test.assertTrue(level.isEmptyBlock(anchor),"Expected empty isolated test space");
        level.setBlockAndUpdate(anchor,Blocks.STONE.defaultBlockState());
        var space=SubLevelAssemblyHelper.assembleBlocks(level,anchor,java.util.List.of(anchor),new BoundingBox3i(anchor,anchor));
        var stored=Vec3.atCenterOf(space.getPlot().getCenterBlock());
        Runnable clean=()->{
            owner.engineCloseOwned();
            level.setBlockAndUpdate(space.getPlot().getCenterBlock(),Blocks.AIR.defaultBlockState());
            if(forced) level.setChunkForced(6,0,false);
        };
        test.runAfterDelay(38,()->{
            var at=SablePoints.world(level,stored);
            System.out.println("SABLE_SURFACE landing "+at+" expected "+start.add(0,.625,0));
            try {
                test.assertTrue(Math.abs(at.y-start.y-.625)<.08,"Sable block missed surface "+at);
                for(int i=1;i<=15;i++) {
                    int step=i;
                    test.runAfterDelay(i,()->body.moveTo(new Pose(start.add(0,.05*step,0))));
                }
                test.runAfterDelay(26,()->{
                    var lifted=SablePoints.world(level,stored);
                    System.out.println("SABLE_SURFACE lift "+lifted);
                    try {
                        test.assertTrue(Math.abs(lifted.y-start.y-1.375)<.08,"Sable block missed lift "+lifted);
                        body.close();
                        test.runAfterDelay(15,()->{
                            try {
                                var end=SablePoints.world(level,stored);
                                test.assertTrue(end.y<lifted.y-.25,"Ghost surface "+end);
                                System.out.println("SABLE_SURFACE released "+end);
                                test.succeed();
                            } finally { clean.run(); }
                        });
                    } catch(Throwable e) { clean.run(); throw e; }
                });
            } catch(Throwable e) { clean.run(); throw e; }
        });
    }

    static final class LinkOwner extends com.gaodynasty.gdynworld.api.script.RuleScript {}
    static final class BoxOwner extends com.gaodynasty.gdynworld.api.script.RuleScript {}
    @GameTest(templateNamespace="minecraft", template="bastion/blocks/air", timeoutTicks=100)
    public static void hingeServo(GameTestHelper test) {
        test.runAfterDelay(6,()->checkHinge(test));
    }
    private static void checkHinge(GameTestHelper test) {
        var level=test.getLevel();
        boolean forced=level.setChunkForced(3,0,true);
        level.getChunk(3,0);
        var owner=new BoxOwner();
        var a=Bodies.create(owner,level,Colliders.box(.4,.4,.4)).at(new Vec3(55,120,8)).mass(1).spawn();
        var b=Bodies.create(owner,level,Colliders.box(.4,.4,.4)).at(new Vec3(57,120,8)).mass(1).spawn();
        var hinge=Joints.hinge(owner,a,b,new Vec3(56,120,8),new Vec3(0,1,0));
        hinge.limits(-30,30);
        hinge.servo(65,120,16,25);
        test.runAfterDelay(24,()->{
            try {
                var qa=a.orientation(new org.joml.Quaterniond());
                var qb=b.orientation(new org.joml.Quaterniond());
                var relative=new org.joml.Quaterniond(qa).invert().mul(qb);
                var deg=Math.toDegrees(2*Math.atan2(relative.y,relative.w));
                var pa=qa.transform(new Vector3d(1,0,0));
                var pb=qb.transform(new Vector3d(-1,0,0));
                var gap=a.position().add(pa.x,pa.y,pa.z).distanceTo(b.position().add(pb.x,pb.y,pb.z));
                System.out.println("SABLE_SMOKE hinge degrees="+deg+" gap="+gap);
                test.assertTrue(deg>23 && deg<33 && gap<.03,"Hinge limits or pivot mismatch");
            } finally {
                owner.engineCloseOwned();
                if(forced) level.setChunkForced(3,0,false);
            }
            test.assertTrue(!hinge.active(),"Leaked hinge");
            test.succeed();
        });
    }
    @GameTest(templateNamespace="minecraft", template="bastion/blocks/air", timeoutTicks=80)
    public static void inactiveChunk(GameTestHelper test) {
        var level=test.getLevel();
        var owner=new BoxOwner();
        var at=new BlockPos(8008,90,8008);
        test.assertTrue(!level.hasChunkAt(at),"Expected an unloaded chunk");
        var box=Bodies.create(owner,level,Colliders.box(.4,.4,.4)).at(Vec3.atCenterOf(at)).mass(1).spawn();
        test.runAfterDelay(10,()->{
            try {
                test.assertTrue(!box.active(),"Unloaded box still active");
                test.assertTrue(!level.hasChunkAt(at),"Temporary box forced a chunk");
            } finally {
                box.close();
                owner.engineCloseOwned();
            }
            test.succeed();
        });
    }
    @GameTest(templateNamespace="minecraft", template="bastion/blocks/air", timeoutTicks=80)
    public static void scriptBoxes(GameTestHelper test) {
        // Initial script attachment may run after GameTest starts on a warm world.
        test.runAfterDelay(6,()->checkBoxes(test));
    }
    private static void checkBoxes(GameTestHelper test) {
        var level=test.getLevel();
        test.assertTrue(Bodies.available(level),"Sable rigid bodies unavailable");
        boolean forced=level.setChunkForced(1,0,true);
        level.getChunk(1,0);
        var owner=new BoxOwner();
        var a=Bodies.create(owner,level,Colliders.box(.5,.5,.5)).at(new Vec3(22,80,8)).mass(2).spawn();
        var b=Bodies.create(owner,level,Colliders.box(.5,.5,.5)).at(new Vec3(24,80,8)).mass(2).spawn();
        var joint=Joints.fix(new LinkOwner(),a,b);
        var root=new SpatialNode().follow(a);
        var child=new SpatialNode().reparent(root,false).follow(b);
        a.push(new Vec3(8,0,0));
        test.runAfterDelay(8,()->{
            try {
                System.out.println("SABLE_SMOKE joined "+a.position()+" "+b.position()+" "+b.velocity());
                test.assertTrue(joint.active() && b.position().x>24.1,"Joint did not transmit impulse");
                root.follow(a);
                test.assertTrue(child.worldPosition().distanceTo(b.position())<.01,"Rigid child drift");
                test.assertTrue(Math.abs(a.position().distanceTo(b.position())-2)<.05,"Joint separation");
                test.assertTrue(b.orientation(new org.joml.Quaterniond()).isFinite(),"Invalid orientation");
                PhysicsEngine.purge(c->c==LinkOwner.class);
                test.assertTrue(!joint.active() && a.active() && b.active(),"Joint cleanup");
                var second=Joints.fix(owner,a,b);
                a.close();
                test.assertTrue(!second.active() && b.active(),"Body cleanup");
                b.pushAt(b.position().add(0,.1,0),new Vec3(1,0,0));
                owner.engineCloseOwned();
                test.assertTrue(!b.active(),"Owner cleanup");
            } finally {
                joint.close();
                a.close();
                b.close();
                if(forced) level.setChunkForced(1,0,false);
            }
            test.succeed();
        });
    }

    @GameTest(templateNamespace="minecraft", template="bastion/blocks/air", timeoutTicks=80)
    public static void projection(GameTestHelper test) {
        var level=test.getLevel();
        var anchor=new BlockPos(40,80,8);
        boolean forced=level.setChunkForced(2,0,true);
        try {
            level.getChunk(2,0);
            var world=Vec3.atCenterOf(anchor);
            test.assertTrue(SablePoints.world(level,world).equals(world),"World point changed");
            level.setBlockAndUpdate(anchor,Blocks.STONE.defaultBlockState());
            var space=SubLevelAssemblyHelper.assembleBlocks(level,anchor,java.util.List.of(anchor),
                    new BoundingBox3i(anchor,anchor));
            var stored=Vec3.atCenterOf(space.getPlot().getCenterBlock());
            test.assertTrue(stored.distanceToSqr(world)>1,"Expected distinct storage coordinates");
            test.assertTrue(SablePoints.world(level,stored).distanceToSqr(world)<1e-8,"Projection mismatch");
            System.out.println("SABLE_SMOKE projected "+stored+" to "+SablePoints.world(level,stored));
            level.setBlockAndUpdate(space.getPlot().getCenterBlock(),Blocks.AIR.defaultBlockState());
        } finally {
            if(forced) level.setChunkForced(2,0,false);
        }
        test.succeed();
    }

    @GameTest(templateNamespace="minecraft", template="bastion/blocks/air", timeoutTicks=80)
    public static void boxImpulse(GameTestHelper test) {
        var level=test.getLevel();
        var system=SubLevelPhysicsSystem.require(level);
        var start=new BlockPos(8,80,8);
        boolean forced=level.setChunkForced(0,0,true);
        level.getChunk(0,0);
        var pose=new Pose3d();
        pose.position().set(start.getX()+.5,start.getY(),start.getZ()+.5);
        var box=new BoxPhysicsObject(pose,new Vector3d(.25),2);
        system.addObject(box);
        var handle=RigidBodyHandle.of(level,box);
        handle.applyLinearImpulse(new Vector3d(4,0,0));
        test.runAfterDelay(8,()->{
            try {
                test.assertTrue(box.isActive(),"Box unloaded");
                box.updatePose();
                var end=box.getPose().position();
                System.out.println("SABLE_SMOKE position="+end+" velocity="+handle.getLinearVelocity());
                test.assertTrue(end.isFinite() && end.x()>start.getX()+.55,"No forward motion: "+end);
            } finally {
                if(box.isActive()) system.removeObject(box);
                if(forced) level.setChunkForced(0,0,false);
            }
            test.assertTrue(box.isRemoved(),"Body not removed");
            test.succeed();
        });
    }
}
