package com.gaodynasty.gdynworld.internal.npc.ai.path;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.physics.movement.Movement;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Conservative ground jumps only. Positions are blocks, simulation velocities blocks/tick.
 * Platforms.departure supplies the inherited component after the launch tick. */
public record DeckJump(Vec3 relative, int launchTick, int duration) {
    /** Approach the leading edge on longer jumps, keeping the foot centre on the floor. */
    public static Vec3 takeoff(DeckLink link) {
        Vec3 p = link.approach();
        Vec3 span = link.landing().subtract(p).multiply(1,0,1);
        return span.horizontalDistanceSqr() > 5 ? p.add(span.normalize().scale(.29)) : p;
    }

    private static Vec3 predict(Piece piece, Vec3 point, int ticks) {
        if (piece == null) return point;
        var body = piece.body();
        double seconds = ticks / 20.0;
        Vec3 straight = point.add(body.velocity().scale(seconds));
        Vec3 spin = body.spin();
        double speed = spin.length();
        if (speed < 1e-6) return straight;
        Vec3 axis = spin.scale(1/speed), r = point.subtract(body.center());
        double angle = seconds*speed;
        return straight.add(axis.cross(r).scale(Math.sin(angle)))
                .add(axis.scale(axis.dot(r)).subtract(r).scale(1-Math.cos(angle)));
    }

    public static DeckJump plan(GdynNpc npc, DeckLink link, Vec3 start, boolean sweep) {
        if (npc.isInWater() || npc.isInLava() || npc.isPassenger() || npc.isNoGravity()) return null;
        Vec3 carry = link.from() == null ? Vec3.ZERO : link.from().velocityAt(start).scale(.05);
        Vec3 end = link.landing();
        double g = npc.getGravity(), jump = npc.plannedJumpPower(), vy = jump, y = start.y;
        if (link.to() != null && link.to().velocityAt(end).scale(.05).distanceToSqr(carry) > .16) return null;
        double speed = Math.min(.28,npc.getAttributeValue(Attributes.MOVEMENT_SPEED)*1.12);
        if (!(g > 0 && vy > .1 && speed > .02)) return null;
        // First step uses ground friction, subsequent steps use air drag.
        double range = 0, stride = speed;
        for (int i=1;i<=22;i++) {
            Vec3 target = predict(link.to(),end,i-1);
            y += vy;
            range += stride;
            stride = Math.min(speed,stride*(i==1 ? .546 : .91)+.024);
            if (vy < 0 && y <= target.y+.001) {
                Vec3 delta = target.subtract(start).subtract(carry.scale(i-1)).multiply(1,0,1);
                if (i < 5 || target.y-start.y < -2.05 || target.y-start.y > 1.05) return null;
                // Allow a short landing only inside the destination's centre region.
                double shortfall = delta.length()-range;
                if (shortfall > .22) return null;
                if (shortfall > 0) {
                    Vec3 trim = delta.normalize().scale(shortfall);
                    delta = delta.subtract(trim);
                    target = target.subtract(trim);
                }
                Vec3 v = delta.scale(speed/range);
                if (sweep && !corridor(npc,start,carry,v,g,jump,i,target)) return null;
                return new DeckJump(v,npc.tickCount,i);
            }
            vy = (vy-g)*.98 + (i==1 ? carry.y : 0);
        }
        return null;
    }

    private static boolean corridor(GdynNpc npc, Vec3 start, Vec3 carry, Vec3 initial,
                                    double g, double vy, int ticks, Vec3 target) {
        double half = npc.getBbWidth()*.5-.005;
        Vec3 previous = start;
        Vec3 direction = initial.normalize();
        double stride = initial.length();
        for (int i=1;i<=ticks;i++) {
            Vec3 next = previous.add(direction.scale(stride)).add(0,vy,0);
            if (i>1) next = next.add(carry.x,0,carry.z);
            if (i==ticks) next = target;
            AABB box = new AABB(previous,next).inflate(half,0,half)
                    .expandTowards(0,npc.getBbHeight()-.02,0).move(0,.015,0);
            // World obstacles stay fixed. Check the deck geometry in the launch frame.
            if (carry.lengthSqr()>1e-8 && !npc.level().noCollision(npc,box)) return false;
            AABB local = box.move(carry.scale(-Math.max(0,i-1)));
            if (!Movement.clear(npc,local)) return false;
            previous = next;
            vy = (vy-g)*.98 + (i==1 ? carry.y : 0);
            stride = Math.min(initial.length(),stride*(i==1 ? .546 : .91)+.024);
        }
        return true;
    }

    public boolean launch(GdynNpc npc) {
        npc.jumpFromGround();
        double up = npc.getDeltaMovement().y;
        if (!(up > .01)) return false; // script veto
        npc.setDeltaMovement(relative.x,up,relative.z);
        return true;
    }

    /** Never force a landing or replace vertical motion. Return false on touchdown or interruption. */
    public boolean advance(GdynNpc npc, DeckLink link) {
        int elapsed = npc.tickCount-launchTick;
        if (elapsed <= 0) return true;
        if (npc.onGround() || npc.isPassenger() || npc.isInWater() || npc.isInLava()
                || npc.horizontalCollision || elapsed > duration+4 || !link.landingSafe(npc)) return false;
        int left = Math.max(1,duration-elapsed);
        Vec3 aim = predict(link.to(),link.landing(),left);
        Vec3 velocity = npc.getDeltaMovement();
        Vec3 change = aim.subtract(npc.position()).scale(1.0/left).subtract(velocity).multiply(1,0,1);
        if (change.lengthSqr() > .024*.024) change = change.normalize().scale(.024);
        npc.setDeltaMovement(velocity.add(change));
        return true;
    }
}
