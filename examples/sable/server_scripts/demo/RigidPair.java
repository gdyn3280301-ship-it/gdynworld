package demo;

import java.util.UUID;
import com.gaodynasty.gdynworld.api.physics.Handle;
import com.gaodynasty.gdynworld.api.physics.RigidBodies;
import com.gaodynasty.gdynworld.api.physics.SpatialNode;
import com.gaodynasty.gdynworld.api.physics.PartRay;
import net.minecraft.world.phys.AABB;
import com.gaodynasty.gdynworld.api.script.PlayerScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Opt-in demo. Hold a stick and start crouching to launch two linked boxes. */
@Script(defaultOn=true)
public final class RigidPair extends PlayerScript {
    private static final SceneStream.PartSpec ORB=new SceneStream.PartSpec("orb",
            new PartRay.Region(new AABB(-.22,-.22,-.22,.22,.22,.22)));
    private UUID launched,practice;
    private boolean held;

    @Update(interval=1)
    public void update(ServerPlayer player) {
        var level=player.serverLevel();
        boolean stick=player.getMainHandItem().is(Items.STICK);
        boolean down=player.isCrouching() && stick;
        boolean pressed=down && !held;
        held=down;
        if(!stick || player.isSpectator() || !player.isAlive()) return;
        var objects=SceneObjects.in(level);
        if(objects==null) return;
        if(pressed) {
            if(objects.interact(player)!=SceneObjects.Result.MISS || !RigidBodies.available(level)) return;
            var forward=Vec3.directionFromRotation(0,player.getYRot());
            if(player.getOffhandItem().is(Items.STICK)) {
                var center=player.getEyePosition().add(forward.scale(1.6));
                if(!level.noCollision(player,new AABB(player.getEyePosition(),center).inflate(.22))) return;
                var previous=objects.find(practice);
                var next=objects.spawn(new PracticeOrb(level,center));
                practice=next.id();
                if(previous!=null) previous.close();
            } else if(objects.find(launched)==null) {
                launched=objects.spawn(new Pair(level,player.getEyePosition().add(forward.scale(2)),forward)).id();
            }
            return;
        }
        if(level.getGameTime()%4==0 && (objects.find(launched)!=null || objects.find(practice)!=null)) {
            var hit=objects.aim(player);
            if(hit!=null) {
                var contact=hit.point();
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER,contact.x,contact.y,contact.z,1,0,0,0,0);
            }
        }
    }

    /** Convert direction into the body's local frame. The pick box and body share an origin. */
    private static boolean strike(ServerPlayer player,PartRay.Hit hit,SpatialNode node,RigidBodies.Box body) {
        if(!body.active() || !player.getMainHandItem().is(Items.STICK)) return false;
        var direction=Vec3.directionFromRotation(0,player.getYRot()).scale(3).add(0,3.5,0);
        var impulse=node.toLocal(node.worldPosition().add(direction));
        body.impulseAt(hit.localPoint(),impulse);
        var p=hit.point();
        player.serverLevel().sendParticles(ParticleTypes.CRIT,p.x,p.y,p.z,8,.06,.06,.06,.1);
        return true;
    }

    static final class PracticeOrb extends SceneObject {
        private final Vec3 center;
        private RigidBodies.Box body;
        private SpatialNode node;

        PracticeOrb(ServerLevel level,Vec3 center) {
            super(level);
            this.center=center;
        }

        @Override protected void build(SceneObjects owner) {
            body=track(RigidBodies.box(owner,level,center,new Vec3(.2,.2,.2),1));
            node=ORB.mount(stream,"orb",null).follow(body);
        }

        @Override protected boolean step(int age) {
            if(age>=600 || !body.active()) return false;
            node.follow(body);
            return true;
        }

        @Override protected boolean interact(ServerPlayer player,PartRay.Hit hit) {
            return strike(player,hit,node,body);
        }
    }

    static final class Pair extends SceneObject {
        private final Vec3 point,forward;
        private RigidBodies.Box first,second;
        private Handle joint;
        private SpatialNode root,child;

        Pair(ServerLevel level,Vec3 point,Vec3 forward) {
            super(level);
            this.point=point;
            this.forward=forward;
        }

        @Override protected void build(SceneObjects owner) {
            var side=new Vec3(forward.z,0,-forward.x).scale(.45);
            var half=new Vec3(.2,.2,.2);
            first=track(RigidBodies.box(owner,level,point.add(side),half,1));
            second=track(RigidBodies.box(owner,level,point.subtract(side),half,1));
            joint=track(RigidBodies.fix(owner,first,second));
            root=ORB.mount(stream,"primary",null).follow(first);
            child=ORB.mount(stream,"secondary",root).follow(second);
            first.impulse(forward.scale(6).add(0,8,0));
        }

        @Override protected boolean interact(ServerPlayer player,PartRay.Hit hit) {
            return switch(hit.key()) {
                case "primary" -> strike(player,hit,root,first);
                case "secondary" -> strike(player,hit,child,second);
                default -> false;
            };
        }

        @Override protected boolean step(int age) {
            if(age>=100 || !first.active() || !second.active()) return false;
            root.follow(first);
            if(age==12) {
                child.reparent(null,true);
                joint.close();
                second.impulse(new Vec3(0,3,0));
            }
            if(age>=12) child.follow(second);
            var a=first.position();
            var b=second.position();
            level.sendParticles(ParticleTypes.END_ROD,a.x,a.y,a.z,1,0,0,0,0);
            level.sendParticles(ParticleTypes.FLAME,b.x,b.y,b.z,1,0,0,0,0);
            return true;
        }
    }
}
