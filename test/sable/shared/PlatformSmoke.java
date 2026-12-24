package com.gaodynasty.gdynworld.crystaltest;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaterniond;

@GameTestHolder("gdynworld_crystal_test")
@PrefixGameTestTemplate(false)
public final class PlatformSmoke {
    private static final class Owner extends ScriptBase {}

    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=60)
    public static void rotatingShot(GameTestHelper test) {
        var owner=new Owner();
        var level=test.getLevel();
        var origin=Vec3.atCenterOf(test.absolutePos(BlockPos.ZERO).atY(270));
        var wing=Colliders.create(owner,level,Colliders.compound(new Box(new Pose(new Vec3(3,.07,0)),
                new Vec3(2.6,.14,1.1))),new Pose(origin),Motion.KINEMATIC);
        var shot=new net.minecraft.world.entity.projectile.Snowball(level,origin.x+2,origin.y+8,origin.z-2);
        shot.setDeltaMovement(0,-16,0);
        var stop=BlockPos.containing(shot.position()).below(3);
        var saved=level.getBlockState(stop);
        wing.moveTo(new Pose(origin,new Quaterniond().rotateY(Math.PI/2)));
        test.onEachTick(()->{
            if(wing.pose().rotation().w>.9) return;
            try {
                var crossing=net.minecraft.world.entity.projectile.ProjectileUtil.getHitResultOnMoveVector(shot,e->false);
                test.assertTrue(crossing instanceof SurfaceHit h && h.collider==wing.id()
                        && Math.abs(h.local.y-.14)<.001,"Rotating wing miss "+crossing);
                level.setBlockAndUpdate(stop,Blocks.STONE.defaultBlockState());
                var blocked=net.minecraft.world.entity.projectile.ProjectileUtil.getHitResultOnMoveVector(shot,e->false);
                test.assertTrue(blocked instanceof net.minecraft.world.phys.BlockHitResult b && b.getBlockPos().equals(stop),"Earlier wall ignored");
                shot.setPos(origin.add(.1,8,-.1));
                test.assertTrue(net.minecraft.world.entity.projectile.ProjectileUtil.getHitResultOnMoveVector(shot,e->false).getType()
                        ==net.minecraft.world.phys.HitResult.Type.MISS,"Gap blocked");
                System.out.println("PASS native 90 degree sweep, gap and earlier obstruction");
                test.succeed();
            } finally {
                level.setBlockAndUpdate(stop,saved);
                shot.discard();
                owner.engineCloseOwned();
            }
        });
    }

    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=80)
    public static void realProjectiles(GameTestHelper test) {
        var owner=new Owner();
        var level=test.getLevel();
        // A random test origin can put just the snowball outside the ticking chunk.
        var at=test.absolutePos(BlockPos.ZERO).atY(252);
        var origin=Vec3.atCenterOf(at.offset((at.getX()&15)==0?1:(at.getX()&15)==15?-1:0,0,0));
        var pose=new Pose(origin,new Quaterniond().rotationZ(.22));
        var surface=Colliders.create(owner,level,Colliders.box(3,.16,2),pose,Motion.KINEMATIC);
        var snow=new net.minecraft.world.entity.projectile.Snowball(level,origin.x-.7,origin.y+4,origin.z);
        var arrow=new net.minecraft.world.entity.projectile.Arrow(EntityType.ARROW,level);
        var trident=new net.minecraft.world.entity.projectile.ThrownTrident(level,origin.x+.75,origin.y+4,origin.z,
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TRIDENT));
        arrow.setPos(origin.add(0,4,0));
        var shots=java.util.List.of(snow,arrow,trident);
        Runnable close=()->{ shots.forEach(net.minecraft.world.entity.Entity::discard); owner.engineCloseOwned(); };
        for(var shot:shots) {
            shot.setDeltaMovement(0,-2.6,0);
            level.addFreshEntity(shot);
        }
        test.runAfterDelay(6,()->{
            try {
                test.assertTrue(snow.isRemoved(),"Snowball missed at "+snow.position()+" ticks="+snow.tickCount);
                for(var shot:java.util.List.of(arrow,trident)) {
                    var local=pose.local(shot.position());
                    test.assertTrue(!shot.isRemoved() && Math.abs(local.y-.08)<.002,"Missed tilted panel "+shot+" local="+local);
                }
                surface.moveTo(new Pose(origin.add(0,.3,0),new Quaterniond().rotateY(.4).rotateZ(.22)));
            } catch(Throwable e) { close.run(); throw e; }
        });
        test.runAfterDelay(10,()->{
            try {
                test.assertTrue(Math.abs(surface.pose().local(arrow.position()).y-.08)<.002,"Arrow did not follow");
                System.out.println("PASS live arrow, snowball, trident and moving hit");
                test.succeed();
            } finally { close.run(); }
        });
    }

    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=60)
    public static void uphillCrest(GameTestHelper test) {
        var owner=new Owner();
        var o=test.absolutePos(BlockPos.ZERO).atY(225);
        var level=test.getLevel();
        var origin=Vec3.atLowerCornerOf(o).add(0,-.5,.5);
        var player=test.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        var lip=o.east(3);
        var saved=level.getBlockState(lip);
        try {
            Colliders.create(owner,level,Colliders.fromGlb("local:models/deck"),new Pose(origin),Motion.STATIC);
            for(int mode=0;mode<2;mode++) {
                if(mode==1) level.setBlockAndUpdate(lip,Blocks.STONE.defaultBlockState());
                for(double speed:new double[]{.08,.19,.28}) {
                    double x=3-player.getBbWidth()*.5-speed*.4;
                    player.setPos(origin.add(x,.5+(x+player.getBbWidth()*.5)/3,0));
                    player.setOnGround(true);
                    for(int i=0;i<5;i++) {
                        player.move(MoverType.SELF,new Vec3(speed,-.0784,0));
                        x+=speed;
                        double top=origin.y+Math.min(1.5,.5+(x+player.getBbWidth()*.5)/3);
                        test.assertTrue(player.onGround() && Math.abs(player.getY()-top)<.0001 &&
                                Math.abs(player.getX()-origin.x-x)<.0001,"Uphill hitch "+mode+" "+speed+" "+i+" "+player.position().subtract(origin)+" expected "+x+","+ (top-origin.y));
                    }
                }
            }
            System.out.println("PASS uphill crest walk and sprint");
            test.succeed();
        } finally {
            level.setBlockAndUpdate(lip,saved);
            player.discard(); owner.engineCloseOwned();
        }
    }

    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=60)
    public static void tiltedPanel(GameTestHelper test) {
        var owner=new Owner();
        var level=test.getLevel();
        var center=Vec3.atCenterOf(test.absolutePos(BlockPos.ZERO).atY(235));
        var player=test.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        try {
            var rotation=new Quaterniond().rotationY(.43).rotateZ(.22);
            Colliders.create(owner,level,Colliders.box(3,.16,2),new Pose(center,rotation),Motion.STATIC);
            player.setPos(center.add(-.8,1,0));
            player.move(MoverType.SELF,new Vec3(0,-2,0));
            for(int i=0;i<40;i++) {
                double dx=i<20?.08:-.08;
                var old=player.position();
                player.move(MoverType.SELF,new Vec3(dx,-.0784,0));
                var expected=old.add(dx,dx*Math.cos(.43)*Math.tan(.22),0);
                test.assertTrue(player.onGround() && player.position().distanceTo(expected)<.00001,"Panel walk "+i+" "+player.position()+" vs "+expected);
            }
            player.setPos(center.add(0,-player.getBbHeight()-1,0));
            player.move(MoverType.SELF,new Vec3(0,1.4,0));
            var stop=player.position();
            test.assertTrue(stop.horizontalDistanceSqr()==center.horizontalDistanceSqr() && stop.y<center.y-player.getBbHeight(),"Tilted ceiling kicked sideways "+stop.subtract(center));
            for(int i=0;i<20;i++) {
                player.move(MoverType.SELF,new Vec3(0,.12,0));
                test.assertTrue(player.position().distanceTo(stop)<.00001,"Head oscillation "+i+" "+player.position().subtract(stop));
            }
            System.out.println("PASS tilted 3x2 panel walk, reverse and ceiling hold");
            test.succeed();
        } finally { owner.engineCloseOwned(); player.discard(); }
    }

    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=100)
    public static void crestOnStone(GameTestHelper test) {
        var owner=new Owner();
        var o=test.absolutePos(BlockPos.ZERO).atY(220);
        var level=test.getLevel();
        var origin=Vec3.atLowerCornerOf(o).add(0,-.5,.5);
        var lip=o.east(3);
        var previous=level.getBlockState(lip);
        var player=test.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        try {
            level.setBlockAndUpdate(lip,Blocks.STONE.defaultBlockState());
            Colliders.create(owner,level,Colliders.fromGlb("local:models/deck"),new Pose(origin),Motion.STATIC);
            player.setPos(origin.add(2.8,1.5,0));
            player.move(MoverType.SELF,new Vec3(-.28,-.0784,0));
            double height=origin.y+.5+(2.52+player.getBbWidth()*.5)/3;
            test.assertTrue(player.onGround() && Math.abs(player.getY()-height)<.0001,
                    "Crest held player above ramp "+player.getY()+" expected "+height);
            test.succeed();
        } finally {
            owner.engineCloseOwned();
            player.discard();
            level.setBlockAndUpdate(lip,previous);
        }
    }

    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=100)
    public static void platformSneak(GameTestHelper test) {
        var owner=new Owner();
        var o=test.absolutePos(BlockPos.ZERO);
        var origin=new Vec3(o.getX()+.5,215,o.getZ()+.5);
        var player=test.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        try {
            var deck=Colliders.create(owner,test.getLevel(),Colliders.fromGlb("local:models/deck"),
                    new Pose(origin),Motion.STATIC);
            player.setPos(origin.add(0,2,0));
            player.move(MoverType.SELF,new Vec3(0,-3,0));
            player.setShiftKeyDown(true);
            for(int i=0;i<12;i++) player.move(MoverType.SELF,new Vec3(.1,-.08,0));
            test.assertTrue(Math.abs(player.getX()-origin.x-1.2)<1e-5,"Sneak stuck uphill "+player.position());
            for(int i=0;i<60;i++) player.move(MoverType.SELF,new Vec3(-.1,-.08,0));
            double x=player.getX()-origin.x;
            test.assertTrue(x< -3.19 && x> -3.31 && player.onGround(),"Sneak missed edge "+player.position());
            player.setShiftKeyDown(false);
            player.move(MoverType.SELF,new Vec3(-.25,-.08,0));
            test.assertTrue(player.getX()-origin.x< -3.4,"Could not leave edge");
            deck.close();
            System.out.println("PLATFORM_SNEAK uphill, downhill and edge passed");
            test.succeed();
        } finally {
            player.discard();
            owner.engineCloseOwned();
        }
    }

    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=100)
    public static void threshold(GameTestHelper test) {
        var owner=new Owner();
        var level=test.getLevel();
        var origin=Vec3.atBottomCenterOf(test.absolutePos(BlockPos.ZERO).atY(192));
        var mob=EntityType.COW.create(level);
        mob.setNoAi(true);
        mob.setNoGravity(true);
        level.addFreshEntity(mob);
        try {
            for(int variant=0;variant<3;variant++) {
                double h=variant==1?1.5:.24;
                var floor=Colliders.create(owner,level,Colliders.box(2,h,3),
                        new Pose(origin.add(1,h/2,0)),Motion.KINEMATIC);
                var roof=Colliders.create(owner,level,Colliders.box(2,.1,3),
                        new Pose(origin.add(1,mob.getBbHeight()+.05+(variant==2?.16:.44),0)),Motion.KINEMATIC);
                mob.setPos(origin.add(-mob.getBbWidth()/2-.04,0,0));
                mob.setOnGround(true);
                mob.move(MoverType.SELF,new Vec3(.18,0,0));
                var d=mob.position().subtract(origin);
                test.assertTrue(variant==0?Math.abs(d.y-.24)<1e-5 && d.x>-.4:
                        Math.abs(d.y)<1e-5 && d.x<-.4,"Threshold "+variant+" "+d);
                roof.close();
                floor.close();
            }
            // Replay the *net* positive Y from a walking client, not its gravity request.
            var player=new net.neoforged.neoforge.common.util.FakePlayer(level,
                    new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"StepPlayer")) {};
            for(double h:new double[]{.01,.05,.10,.24,.59}) {
                var deck=Colliders.create(owner,level,Colliders.compound(
                        new Box(new Pose(new Vec3(-1,-.5,0)),new Vec3(2,1,3)),
                        new Box(new Pose(new Vec3(1,h-.5,0)),new Vec3(2,1,3))),
                        new Pose(origin),Motion.KINEMATIC);
                for(boolean exact:new boolean[]{true,false}) {
                    player.setPos(origin.add(-.34,0,0));
                    player.setOnGround(true);
                    player.move(MoverType.PLAYER,new Vec3(.18,exact?h:h*.5,0));
                    var d=player.position().subtract(origin);
                    test.assertTrue(exact?Math.abs(d.y-h)<1e-6 && Math.abs(d.x+.16)<1e-6:
                            d.x<=-.29999,"Step replay "+h+" exact="+exact+" "+d);
                }
                deck.close();
            }
            test.succeed();
        } finally { mob.discard(); owner.engineCloseOwned(); }
    }

    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=100)
    public static void rotatingRail(GameTestHelper test) {
        var owner=new Owner();
        var level=test.getLevel();
        var o=test.absolutePos(BlockPos.ZERO);
        var origin=new Vec3(o.getX()+.5,205,o.getZ()+.5);
        var mob=EntityType.COW.create(level);
        mob.setNoAi(true);
        mob.setNoGravity(true);
        mob.setPos(origin.add(4.25,2,.8));
        level.addFreshEntity(mob);
        var deck=Colliders.create(owner,level,Colliders.fromGlb("local:models/deck"),new Pose(origin),Motion.KINEMATIC);
        mob.move(MoverType.SELF,new Vec3(0,-3,0));
        for(int i=1;i<=32;i++) {
            final int step=i;
            test.runAfterDelay(i,()->{
                try {
                    mob.move(MoverType.SELF,deck.pose().rotate(new Vec3(.35,-.08,0)));
                    var local=deck.pose().local(mob.position());
                    double angle=(step-1)*.05;
                    double edge=4.9-mob.getBbWidth()*.5*(Math.abs(Math.sin(angle))+Math.abs(Math.cos(angle)));
                    test.assertTrue(!deck.blocked() && Math.abs(local.x-edge)<.001 && Math.abs(local.z-.8)<.001 &&
                            Math.abs(local.y-1.5)<.001,"Rotating rail "+step+" "+local+" expected "+edge+" blocked="+deck.blocked());
                    if(step==32) {
                        mob.discard();
                        owner.engineCloseOwned();
                        test.succeed();
                    } else deck.moveTo(new Pose(origin,new Quaterniond().rotationY(step*.05)));
                } catch(Throwable error) {
                    mob.discard();
                    owner.engineCloseOwned();
                    throw error;
                }
            });
        }
    }

    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=100)
    public static void rotatingSlope(GameTestHelper test) {
        var owner=new Owner();
        var level=test.getLevel();
        var o=test.absolutePos(BlockPos.ZERO);
        var origin=new Vec3(o.getX()+.5,205,o.getZ()+.5);
        var mob=EntityType.COW.create(level);
        mob.setNoAi(true);
        mob.setNoGravity(true);
        mob.setPos(origin.add(1,2,1));
        level.addFreshEntity(mob);
        var deck=Colliders.create(owner,level,Colliders.fromGlb("local:models/deck"),new Pose(origin),Motion.KINEMATIC);
        mob.move(MoverType.SELF,new Vec3(0,-3,0));
        for(int i=1;i<=32;i++) {
            final int step=i;
            test.runAfterDelay(i,()->{
                try {
                    var local=deck.pose().local(mob.position());
                    double angle=(step-1)*.05;
                    double height=.5+(local.x+mob.getBbWidth()*.5*(Math.abs(Math.sin(angle))+Math.abs(Math.cos(angle))))/3;
                    test.assertTrue(Math.abs(local.x-1)<.0001 && Math.abs(local.z-1)<.0001 &&
                            Math.abs(local.y-height)<.0001,"Rotating slope drift "+step+" "+local+" expected "+height);
                    if(step==32) {
                        mob.discard();
                        owner.engineCloseOwned();
                        test.succeed();
                    } else deck.moveTo(new Pose(origin,new Quaterniond().rotationY(step*.05)));
                } catch(Throwable error) {
                    mob.discard();
                    owner.engineCloseOwned();
                    throw error;
                }
            });
        }
    }

    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=100)
    public static void platformMomentum(GameTestHelper test) {
        var owner=new Owner();
        var level=test.getLevel();
        var o=test.absolutePos(BlockPos.ZERO);
        var origin=new Vec3(o.getX()+.5,195,o.getZ()+.5);
        // NoAI cows do not integrate travel. Use a non-marker armour stand for actual gravity.
        var mob=EntityType.ARMOR_STAND.create(level);
        mob.setPos(origin.add(0,.125,0));
        level.addFreshEntity(mob);
        var platform=Colliders.create(owner,level,Colliders.box(4,.25,4),new Pose(origin),Motion.KINEMATIC);
        for(int i=1;i<10;i++) {
            final int step=i;
            test.runAfterDelay(i,()->platform.moveTo(new Pose(origin.add(.15*step,0,0))));
        }
        test.runAfterDelay(5,()->mob.setDeltaMovement(0,.55,0));
        test.runAfterDelay(10,()->{
            try {
                double dx=mob.getX()-origin.x;
                test.assertTrue(mob.getY()>195.5 && mob.getDeltaMovement().x>.03 && dx>.9 && dx<1.7,
                        "Expected one inertial handoff, got dx="+dx+" pos="+mob.position()+" v="+mob.getDeltaMovement());
                System.out.println("PLATFORM_MESH release velocity "+mob.getDeltaMovement());
                test.succeed();
            } finally { mob.discard(); owner.engineCloseOwned(); }
        });
    }
    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=100)
    public static void platformWalk(GameTestHelper test) {
        test.runAfterDelay(10,()->{
            var level=test.getLevel();
            var owner=new Owner();
            var other=new Owner();
            var origin=test.absolutePos(BlockPos.ZERO);
            var centre=new Vec3(origin.getX()+.5,181,origin.getZ()+.5);
            var mob=EntityType.COW.create(level);
            mob.setNoAi(true);
            mob.setPos(centre.add(1,2,0));
            level.addFreshEntity(mob);
            var wall=BlockPos.containing(centre.add(1,0,-1));
            var state=level.getBlockState(wall);
            var roof=BlockPos.containing(centre.add(0,2,-1));
            var roofState=level.getBlockState(roof);
            Runnable cleanup=()->{
                mob.discard();
                owner.engineCloseOwned();
                other.engineCloseOwned();
                level.setBlockAndUpdate(wall,state);
                level.setBlockAndUpdate(roof,roofState);

            };
            try {
                var shell=Colliders.fromGlb("local:models/deck");
                test.assertTrue(shell.meshes().size()==2 && shell.boxes().size()==1,"Server GLB shape");
                var glb=Colliders.create(owner,level,shell,new Pose(centre),Motion.STATIC);
                mob.setPos(centre.add(0,2,0));
                mob.move(MoverType.SELF,new Vec3(0,-5,0));
                test.assertTrue(Math.abs(mob.getY()-centre.y-.5-mob.getBbWidth()/6)<.001,"GLB transform");
                mob.setPos(centre.add(4,2,0));
                mob.move(MoverType.SELF,new Vec3(0,-2,0));
                for(int i=1;i<=48;i++) {
                    mob.move(MoverType.SELF,new Vec3(-.125,-.08,0));
                    double x=4-i*.125;
                    double y=centre.y+Math.min(1.5,.5+(x+mob.getBbWidth()*.5)/3);
                    test.assertTrue(mob.onGround() && Math.abs(mob.getY()-y)<.0001 &&
                            Math.abs(mob.getX()-centre.x-x)<.0001,
                            "GLB downhill "+i+" expected y "+y+" got "+mob.position());
                }
                glb.close();
                var originMesh=centre.add(0,0,5);
                double[][] heights=new double[5][9];
                for(var row:heights) for(int x=0;x<row.length;x++) row[x]=x*.2;
                var surface=Colliders.heightfield(new Vec3(-4,0,-2),1,heights);
                var two=Colliders.combine(surface,Colliders.heightfield(new Vec3(-4,3,-2),1,heights));
                var decks=Colliders.create(owner,level,two,new Pose(originMesh),Motion.STATIC);
                mob.setPos(originMesh.add(-2.5,1.5,0));
                mob.move(MoverType.SELF,new Vec3(0,-3,0));
                for(int i=1;i<=40;i++) {
                    mob.move(MoverType.SELF,new Vec3(.125,-.08,0));
                    double x=-2.5+i*.125;
                    double y=originMesh.y+(x+4+mob.getBbWidth()*.5)*.2;
                    test.assertTrue(Math.abs(mob.getY()-y)<.0001 && Math.abs(mob.getX()-originMesh.x-x)<.0001,
                            "Triangle seam "+i+" expected y "+y+" got "+mob.position());
                }
                mob.move(MoverType.SELF,new Vec3(0,4,0));
                test.assertTrue(mob.getBoundingBox().maxY<originMesh.y+4.31,"Upper deck penetration");
                decks.close();
                System.out.println("PLATFORM_MESH double deck, seam walk and underside passed");
                var ramp=Colliders.create(other,level,Colliders.box(6,.2,3),
                        new Pose(centre.add(0,0,5),new Quaterniond().rotationZ(.3)),Motion.STATIC);
                mob.setPos(centre.add(-1,2,5));
                mob.move(MoverType.SELF,new Vec3(0,-4,0));
                double h=mob.getY();
                mob.move(MoverType.SELF,new Vec3(.4,-.08,0));
                test.assertTrue(Math.abs(mob.getY()-h-.4*Math.tan(.3))<.001,"Ramp rise: "+(mob.getY()-h));
                mob.move(MoverType.SELF,new Vec3(-.4,-.08,0));
                test.assertTrue(Math.abs(mob.getY()-h)<.001,"Ramp descent");
                var platform=Colliders.create(owner,level,Colliders.compound(
                        new Box(new Pose(Vec3.ZERO),new Vec3(5,.25,5)),
                        new Box(new Pose(new Vec3(-2,1,0)),new Vec3(.1,2,4))),new Pose(centre),Motion.KINEMATIC);
                mob.setPos(centre.add(0,-2,0));
                mob.move(MoverType.SELF,new Vec3(0,5,0));
                test.assertTrue(Math.abs(mob.getBoundingBox().maxY-centre.y+.125)<.001,"Ceiling");
                mob.setPos(centre.add(1,2,0));
                mob.move(MoverType.SELF,new Vec3(0,-6,0));
                test.assertTrue(mob.onGround() && Math.abs(mob.getY()-181.125)<.001,"Deck landing "+mob.position());
                mob.move(MoverType.SELF,new Vec3(-6,0,0));
                test.assertTrue(mob.getX()>centre.x-1.6 && mob.getX()<centre.x-1.4,"Side blocking "+mob.position());
                mob.setPos(centre.add(1,.125,0));
                var q=new Quaterniond().rotationY(Math.PI/2);
                var next=new Pose(centre.add(0,.25,0),q);
                var root=new com.gaodynasty.gdynworld.api.physics.SpatialNode().local(next.position(),q);
                platform.moveTo(root);
                test.runAfterDelay(3,()->{
                    try {
                        test.assertTrue(mob.position().distanceTo(centre.add(0,.375,-1))<.003,
                                "Rotation + lift "+mob.position()+" blocked="+platform.blocked()+" pose="+platform.pose()+" active="+platform.active()+" added="+mob.isAddedToLevel()+" nearby="+level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,mob.getBoundingBox()).size());
                        level.setBlockAndUpdate(wall,Blocks.STONE.defaultBlockState());
                        platform.moveTo(new Pose(next.position().add(1,0,0),q));
                        test.runAfterDelay(3,()->{
                            try {
                                test.assertTrue(level.noCollision(mob,mob.getBoundingBox()),"Crushed into wall");
                                test.assertTrue(mob.getX()<centre.x+.1,"Wall clipping");
                                level.setBlockAndUpdate(roof,Blocks.STONE.defaultBlockState());
                                var committed=platform.pose();
                                platform.moveTo(new Pose(committed.position().add(0,1,0),q));
                                test.runAfterDelay(3,()->{
                                    try {
                                        test.assertTrue(platform.blocked() && platform.pose().equals(committed),
                                                "Lift must stop with insufficient headroom");
                                        test.assertTrue(level.noCollision(mob,mob.getBoundingBox()),"Ceiling penetration");
                                        owner.engineCloseOwned();
                                        test.assertTrue(!platform.active() && ramp.active(),"Owner isolation");
                                        mob.move(MoverType.SELF,new Vec3(0,-2,0));
                                        test.assertTrue(mob.getY()<180,"Ghost deck after detach");
                                        System.out.println("PLATFORM_SMOKE slope, sides, ceiling, carry, crush, detach passed");
                                        test.succeed();
                                    } finally { cleanup.run(); }
                                });
                            } catch(Throwable t) { cleanup.run(); throw t; }
                        });
                    } catch(Throwable t) { cleanup.run(); throw t; }
                });
            } catch(Throwable t) { cleanup.run(); throw t; }
        });
    }
}
