package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.client.GlbAnimation;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import java.util.*;
import java.util.function.Predicate;

/** One clock per attachment across LODs. Values never retain the entity or its model. */
public final class GlbControllers {
    private GlbControllers() {}
    private static final ScriptOwner.Tags<String> OWNERS=ScriptOwner.Tags.byKey();
    private static final Map<String,Entry> entries=new HashMap<>();
    private record Entry(GlbAnimation controller, WeakHashMap<LivingEntity,State> states) {}

    private static void validate(String id) {
        if(id.length()>160 || !id.contains(":") || ResourceLocation.tryParse(id)==null)
            throw new IllegalArgumentException(id);
    }
    public static void observe(String id,GlbAnimation.Observer observer) {
        validate(id);
        GlbSamples.observe(id,Objects.requireNonNull(observer));
    }
    public static void events(String id,GlbAnimation.Events listener) {
        validate(id);
        GlbSamples.observe(id,new GlbEvents(Objects.requireNonNull(listener)));
    }
    public static void tick() { GlbEvents.flush(); }
    public static void register(String id,GlbAnimation controller) {
        validate(id);
        Objects.requireNonNull(controller);
        GlbSamples.reset(id);
        entries.put(OWNERS.tag(id),new Entry(controller,new WeakHashMap<>()));
    }
    public static void clear() { entries.clear(); OWNERS.clear(); GlbSamples.clear(); }
    public static void purge(Predicate<Class<?>> stale) {
        OWNERS.purge(stale,id->{entries.remove(id); GlbSamples.reset(id);});
        GlbSamples.purge(stale);
    }
    public static void detach(UUID uuid, List<ScriptModel> previous, List<ScriptModel> remaining) {
        outer: for(var old:previous) {
            for(var def:remaining) if(def.id().equals(old.id())) continue outer;
            var entry=entries.get(old.id());
            if(entry!=null) entry.states.keySet().removeIf(entity->entity.getUUID().equals(uuid));
            GlbSamples.detach(old.id(),uuid);
        }
    }
    public static void clearPlayers() {
        entries.values().forEach(e->e.states.clear());
        GlbSamples.clearPlayers();
        GlbEvents.clear();
        GlbModel.clearPlayers();
        GlbDebug.reset();
    }

    static State sample(String id,LivingEntity entity,HumanoidModel<?> model,float partial) {
        var entry=entries.get(id);
        if(entry==null || model==null) return null;
        var state=entry.states.computeIfAbsent(entity,k->new State());
        double time=(entity.tickCount+(double)partial)/20;
        state.yaw=model.head.yRot;
        state.pitch=model.head.xRot;
        if(state.sampled!=time) {
            state.begin(time);
            state.speed=20*Math.hypot(entity.getX()-entity.xo,entity.getZ()-entity.zo);
            try {
                entry.controller.sample(entity,state);
            } catch(RuntimeException ex) {
                entries.remove(id,entry);
                com.mojang.logging.LogUtils.getLogger().error("Disabled GLB controller {}",id,ex);
                return null;
            }
        }
        return state;
    }

    public static void wrist(String id,LivingEntity entity,HumanoidModel<?> model,
                             com.mojang.blaze3d.vertex.PoseStack stack) {
        if(!entries.containsKey(id)) return;
        float partial=net.minecraft.client.Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        var state=sample(id,entity,model,partial);
        if(state!=null && state.hasWrist) stack.mulPose(state.wrist);
    }

    static final class State implements GlbAnimation.Control {
        double sampled=Double.NaN, speed, rate, phase, previousRate;
        String loop, previous, action;
        long event;
        double start, actionRate;
        boolean holding, active, requested;
        float yaw,pitch;
        final String[] names=new String[8];
        final float[] weights=new float[16];
        int count;
        int rotations;
        String[] joints;
        GlbAnimation.Target[] targets;
        GlbAnimation.Blend[] blends;
        float[] influence;
        float[] angles;
        final org.joml.Quaternionf wrist=new org.joml.Quaternionf();
        boolean hasWrist;

        boolean modified() { return rotations!=0 || count!=0; }
        @Override public double yaw() { return Math.toDegrees(yaw); }
        @Override public double pitch() { return Math.toDegrees(pitch); }
        private static float radians(double degrees) {
            if(!Double.isFinite(degrees)) throw new IllegalArgumentException("Invalid GLB angle");
            return (float)Math.toRadians(degrees%360);
        }
        @Override public void wrist(double x,double y,double z) {
            wrist.rotationZYX(radians(z),radians(y),radians(x));
            hasWrist=true;
        }
        @Override public void rotateNode(String node,double x,double y,double z) {
            check(node);
            append(node,null,GlbAnimation.Blend.ADD,1,x,y,z);
        }
        @Override public void pose(GlbAnimation.Target target,GlbAnimation.Blend blend,double weight,
                                   double x,double y,double z) {
            Objects.requireNonNull(target);
            Objects.requireNonNull(blend);
            if(!(weight>=0 && weight<=1)) throw new IllegalArgumentException("Invalid GLB pose weight");
            if(weight>0) append(null,target,blend,(float)weight,x,y,z);
        }
        private void append(String node,GlbAnimation.Target target,GlbAnimation.Blend blend,float weight,
                            double x,double y,double z) {
            if(rotations>=256) throw new IllegalArgumentException("Too many GLB rotations");
            if(joints==null || rotations==joints.length) {
                int n=joints==null?8:rotations*2;
                joints=joints==null?new String[n]:Arrays.copyOf(joints,n);
                targets=targets==null?new GlbAnimation.Target[n]:Arrays.copyOf(targets,n);
                blends=blends==null?new GlbAnimation.Blend[n]:Arrays.copyOf(blends,n);
                influence=influence==null?new float[n]:Arrays.copyOf(influence,n);
                angles=angles==null?new float[3*n]:Arrays.copyOf(angles,3*n);
            }
            int offset=3*rotations;
            angles[offset]=radians(x);
            angles[offset+1]=radians(y);
            angles[offset+2]=radians(z);
            targets[rotations]=target;
            blends[rotations]=blend;
            influence[rotations]=weight;
            joints[rotations++]=node;
        }

        void begin(double now) {
            if(now<sampled) { previous=null; cancel(); }
            if(previous!=null) phase+=(now-sampled)*previousRate;
            sampled=now;
            rate=Double.NaN;
            loop=null;
            requested=false;
            count=0;
            rotations=0;
            hasWrist=false;
        }
        double advance(String clip,double fallback) {
            if(!clip.equals(previous)) { previous=clip; phase=0; }
            previousRate=Double.isNaN(rate) || (loop!=null && !loop.equals(clip)) ? fallback : rate;
            return phase;
        }
        @Override public double speed() { return speed; }
        @Override public void rate(double value) {
            if(!(value>=0 && value<=8)) throw new IllegalArgumentException("Invalid GLB rate");
            rate=value;
        }
        private static void check(String value) {
            if(value.isBlank() || value.length()>128) throw new IllegalArgumentException("Invalid GLB name");
        }
        @Override public void loop(String clip,double value) { check(clip); rate(value); loop=clip; }
        @Override public void once(String clip,double value,long key) { trigger(clip,value,key,false); }
        @Override public void hold(String clip,double value,long key) { trigger(clip,value,key,true); }
        private void trigger(String clip,double value,long key,boolean hold) {
            check(clip);
            if(!(value>0 && value<=8)) throw new IllegalArgumentException("Invalid GLB action rate");
            requested=true;
            if(clip.equals(action) && event==key && holding==hold) return;
            action=clip; event=key; holding=hold; start=sampled; actionRate=value; active=true;
        }
        @Override public void cancel() { active=false; holding=false; action=null; }
        double elapsed(double duration) {
            if(holding && !requested) cancel();
            if(!active) return -1;
            double t=(sampled-start)*actionRate;
            if(holding) return Math.min(t,duration);
            if(t<duration) return t;
            active=false;
            return -1;
        }
        @Override public void followHead(String node,double y,double x) {
            check(node);
            if(count>=names.length || !(Math.abs(y)<=4 && Math.abs(x)<=4))
                throw new IllegalArgumentException("Invalid GLB head influence");
            names[count]=node;
            weights[2*count]=(float)y;
            weights[2*count+1]=(float)x;
            count++;
        }
    }
}
