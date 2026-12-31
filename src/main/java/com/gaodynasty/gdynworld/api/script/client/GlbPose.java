package com.gaodynasty.gdynworld.api.script.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.Util;

/**
 * Immutable instance animation. Create the clock once on a state change, not every render.
 * Uses the same monotonic real-time seconds as WorldDraw GLBs. For a script clock use at().
 * Empty name selects the first clip. Missing clips use the model default, then rest pose.
 */
public record GlbPose(Track from, Track to, double weight, double fadeStart, double fadeDuration,
                      List<Rotation> rotations, boolean distanceLod) {
    public record Track(String clip,double start,double offset,double speed,boolean once) {
        public Track {
            Objects.requireNonNull(clip);
            if (!Double.isFinite(start) || !Double.isFinite(offset) || offset<0 || !(speed>=0 && speed<=8))
                throw new IllegalArgumentException("Invalid clip clock");
        }
        public double seconds(double now) { return offset+Math.max(0,now-start)*speed; }
    }

    /** Local ZYX Euler composition, in degrees. Target names are tried in order per mesh LOD. */
    public record Rotation(GlbAnimation.Target target,GlbAnimation.Blend mode,float weight,
                           float x,float y,float z) {
        public Rotation {
            Objects.requireNonNull(target);
            Objects.requireNonNull(mode);
            if (!(weight>=0 && weight<=1) || !Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z))
                throw new IllegalArgumentException("Invalid joint rotation");
        }
    }

    public GlbPose {
        Objects.requireNonNull(from);
        if (!(weight>=0 && weight<=1) || !Double.isFinite(fadeStart) || !Double.isFinite(fadeDuration)
                || fadeDuration<0 || rotations.size()>256 || to==null && (weight!=0 || fadeDuration!=0))
            throw new IllegalArgumentException("Invalid GLB pose");
        rotations=List.copyOf(rotations);
    }

    private static double now() { return Util.getMillis()*.001; }
    public static GlbPose play(Track track) { return new GlbPose(track,null,0,0,0,List.of(),true); }
    public static GlbPose loop(String clip,double speed) { return play(new Track(clip,now(),0,speed,false)); }
    /** Clamp to the final pose until the caller changes the track. */
    public static GlbPose once(String clip,double speed) { return play(new Track(clip,now(),0,speed,true)); }
    public static GlbPose at(String clip,double seconds) { return play(new Track(clip,0,seconds,0,false)); }

    /** Mix two independently advancing tracks. Weight 1 selects the second track. */
    public GlbPose mix(Track other,double amount) {
        return new GlbPose(from,Objects.requireNonNull(other),amount,0,0,rotations,distanceLod);
    }
    /** Start a smooth transition. A chained transition starts from the previous destination track. */
    public GlbPose fadeTo(String clip,double speed,boolean once,double seconds) {
        double start=now();
        return new GlbPose(to==null?from:to,new Track(clip,start,0,speed,once),1,start,seconds,rotations,distanceLod);
    }
    public double blendAt(double now) {
        if (fadeDuration==0) return weight;
        double t=Math.clamp((now-fadeStart)/fadeDuration,0,1);
        return weight*t*t*(3-2*t);
    }
    /** Change speed without resetting the active track's local time. */
    public GlbPose speed(double rate) {
        double t=now();
        Track active=to==null?from:to;
        Track next=new Track(active.clip,t,active.seconds(t),rate,active.once);
        return new GlbPose(to==null?next:from,to==null?null:next,weight,fadeStart,fadeDuration,rotations,distanceLod);
    }

    public GlbPose rotate(GlbAnimation.Target joint,GlbAnimation.Blend mode,double influence,
                          double x,double y,double z) {
        var list=new ArrayList<>(rotations);
        list.add(new Rotation(joint,mode,(float)influence,(float)x,(float)y,(float)z));
        return new GlbPose(from,to,weight,fadeStart,fadeDuration,list,distanceLod);
    }
    /** Body-relative Minecraft yaw and pitch in degrees. Use weights to distribute aim across joints. */
    public GlbPose aim(GlbAnimation.Target joint,double yaw,double pitch,double influence) {
        return rotate(joint,GlbAnimation.Blend.ADD,influence,pitch,-yaw,0);
    }
    public GlbPose lod(boolean enabled) {
        return new GlbPose(from,to,weight,fadeStart,fadeDuration,rotations,enabled);
    }
}
