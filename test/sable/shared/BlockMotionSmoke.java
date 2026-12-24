package com.gaodynasty.gdynworld.crystaltest;

import com.gaodynasty.gdynworld.api.physics.BlockMotion;
import com.gaodynasty.gdynworld.api.physics.BlockMotion.*;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaterniond;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.BiConsumer;

@GameTestHolder("gdynworld_crystal_test")
@PrefixGameTestTemplate(false)
public final class BlockMotionSmoke {
    private static final class Owner extends ScriptBase {}
    private static final Options SOLID=BlockMotion.SOLID;

    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=100)
    public static void driveWithRider(GameTestHelper test) {
        var owner=new Owner();
        var level=test.getLevel();
        var o=test.absolutePos(BlockPos.ZERO).atY(236);
        var origin=Vec3.atCenterOf(o);
        var saved=new LinkedHashMap<BlockPos,BlockState>();
        BiConsumer<BlockPos,BlockState> put=(p,state)->{
            saved.putIfAbsent(p,level.getBlockState(p));
            level.setBlock(p,state,2);
        };
        var stone=Blocks.STONE.defaultBlockState();
        for(int i=0;i<4;i++) put.accept(o.east(i).below(),stone);
        put.accept(o.east(2),Blocks.STONE_SLAB.defaultBlockState());
        put.accept(o.east(3),stone);
        put.accept(o.east(3).above(),stone);
        var body=Colliders.create(owner,level,Colliders.box(.8,1,.8),new Pose(origin),Motion.KINEMATIC);
        var rider=net.minecraft.world.entity.EntityType.ARMOR_STAND.create(level);
        rider.setNoGravity(true);
        rider.setPos(origin.add(0,.5,0));
        level.addFreshEntity(rider);
        var drive=new demo.BlockDrive();
        Runnable cleanup=()->{
            owner.engineCloseOwned();
            rider.discard();
            saved.forEach((pos,state)->level.setBlock(pos,state,2));
        };
        for(int i=1;i<=30;i++) {
            final int tick=i;
            test.runAfterDelay(i,()->{
                try {
                    var pos=body.pose().position();
                    test.assertTrue(body.sweep(Vec3.ZERO,SOLID).ok(),"Drive overlap "+tick+" "+pos);
                    test.assertTrue(rider.position().distanceTo(pos.add(0,.5,0))<.001,"Rider drift "+tick);
                    if(tick==30) {
                        test.assertTrue(pos.distanceTo(origin.add(2.1,.5,0))<.001,"Drive stopped at "+pos.subtract(origin));
                        System.out.println("BLOCK_DRIVE rider cleared slab and stopped at wall");
                        cleanup.run();
                        test.succeed();
                    } else drive.steer(body,new Vec3(1,0,0));
                } catch(Throwable error) { cleanup.run(); throw error; }
            });
        }
    }

    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=100)
    public static void worldSweeps(GameTestHelper test) {
        var origin=test.absolutePos(BlockPos.ZERO).atY(224);
        var level=test.getLevel();
        var saved=new LinkedHashMap<BlockPos,BlockState>();
        BiConsumer<BlockPos,BlockState> put=(p,state)->{
            saved.putIfAbsent(p,level.getBlockState(p));
            level.setBlock(p,state,2);
        };
        var start=new Pose(Vec3.atCenterOf(origin));
        var shape=Colliders.box(.8,1,.8);
        var owner=new Owner();
        try {
            var body=Colliders.create(owner,level,shape,start,Motion.KINEMATIC);
            var wall=origin.east(2);
            var east=new Vec3(3,0,0);
            var stone=Blocks.STONE.defaultBlockState();
            put.accept(wall.above(3),Blocks.OAK_LEAVES.defaultBlockState());
            expect(test,body.sweep(east,SOLID),east,"under canopy");
            put.accept(wall,Blocks.OAK_LEAVES.defaultBlockState());
            expect(test,body.slide(east,new Options(0,(pos,state)->state.is(BlockTags.LEAVES)?1:0)),east,"ignore tag");
            expect(test,body.slide(east,new Options(0,(pos,state)->.5)),new Vec3(2.05,0,0),"slow");
            put.accept(wall,stone);
            var hit=body.sweep(east,SOLID);
            expect(test,hit,new Vec3(1.1,0,0),"wall");
            var contact=hit.contacts().getFirst();
            test.assertTrue(contact.normal().x<-.999 && contact.block().equals(wall) &&
                    Math.abs(contact.fraction()-1.1/3)<1e-6,"Contact "+contact);
            expect(test,body.slide(new Vec3(3,0,1.2),SOLID),new Vec3(1.1,0,1.2),"slide");
            put.accept(origin.south(2),stone);
            put.accept(origin.south(2).east(),stone);
            put.accept(wall.south(),stone);
            expect(test,body.slide(new Vec3(3,0,3),SOLID),new Vec3(1.1,0,1.1),"corner");
            var q=new Quaterniond().rotationY(Math.PI/4);
            var obb=BlockMotion.sweep(level,shape,new Pose(start.position(),q),east,SOLID);
            expect(test,obb,new Vec3(1.5-.4*Math.sqrt(2),0,0),"rotated box");
            var compound=Colliders.combine(shape,Colliders.compound(new Box(new Pose(new Vec3(.75,0,0)),new Vec3(.5,.5,.5))));
            var composite=BlockMotion.sweep(level,compound,start,east,SOLID);
            expect(test,composite,new Vec3(.5,0,0),"compound");
            var front=composite.contacts().getFirst();
            var center=Vec3.atCenterOf(wall).add(-.5,0,0);
            test.assertTrue(front.part()==1 && front.offset().equals(composite.delta()) &&
                    front.closingSpeed(east)==3 && front.closingSpeed(east.reverse())==0 &&
                    front.boxPoint(compound,start).orElseThrow().distanceTo(center)<1e-5,"Compound contact "+front);
            var edge=obb.contacts().getFirst().boxPoint(shape,new Pose(start.position(),q)).orElseThrow();
            test.assertTrue(edge.distanceTo(center)<1e-5,"Rotated contact "+edge);
            var pts=List.of(new Vec3(.25,0,.3),new Vec3(.25,0,-.3),new Vec3(.25,.25,0),Vec3.ZERO);
            var mesh=Colliders.mesh(pts,List.of(new Face(0,1,2)));
            for(var part:List.of(mesh,Colliders.convex(pts)))
                expect(test,BlockMotion.sweep(level,part,start,east,SOLID),new Vec3(1.25,0,0),"mesh/hull");
            var overlap=BlockMotion.sweep(level,shape,new Pose(start.position().add(2,0,0)),Vec3.ZERO,SOLID);
            test.assertTrue(overlap.status()==Status.OVERLAP && overlap.path().isEmpty(),"overlap "+overlap);
            var far=BlockMotion.slide(level,shape,new Pose(start.position().add(100000,0,0)),east,SOLID);
            test.assertTrue(far.status()==Status.UNLOADED && far.path().isEmpty(),"unloaded "+far);
            var step=new Options(.6);
            put.accept(wall,Blocks.STONE_SLAB.defaultBlockState());
            var walk=new Vec3(2,0,0);
            expect(test,body.slide(walk,step),new Vec3(1.1,0,0),"no mid-air step");
            for(int i=0;i<4;i++) put.accept(origin.east(i).below(),stone);
            var climbed=body.slide(walk,step);
            expect(test,climbed,new Vec3(2,.5,0),"step");
            test.assertTrue(climbed.stepped() && climbed.path().size()==3,"Missing legs "+climbed);
            expect(test,body.slide(walk,new Options(.4)),new Vec3(1.1,0,0),"too tall");
            put.accept(origin.above(),stone);
            expect(test,body.slide(walk,step),new Vec3(1.1,0,0),"headroom");
            test.assertTrue(body.pose().equals(start),"Query moved owner");
            System.out.println("BLOCK_MOTION canopy, filters, slide, corner, OBB, mesh, step and ceiling passed");
            test.succeed();
        } finally {
            owner.engineCloseOwned();
            saved.forEach((pos,state)->level.setBlock(pos,state,2));
        }
    }

    private static void expect(GameTestHelper test, Result result, Vec3 expected, String name) {
        test.assertTrue(result.ok() && result.delta().distanceTo(expected)<1e-5,
                name+" expected="+expected+" actual="+result);
    }
}
