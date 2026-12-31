package com.gaodynasty.gdynworld.internal.client.asset;

import com.google.gson.*;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.api.script.client.GlbAnimation;
import com.gaodynasty.gdynworld.api.script.client.GlbPose;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw.GlbInstance;
import com.gaodynasty.gdynworld.internal.client.fx.RenderProfile;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.api.script.ScriptMaterial;
import net.minecraft.world.entity.LivingEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

// Animated glTF 2.0 scene. Never resolve URIs or load external buffers.
final class GlbModel implements AutoCloseable {
    private final List<Node> springs=new ArrayList<>();
    private final Map<Integer,Node> nodes=new LinkedHashMap<>();
    private final Map<Integer,Skin> skins=new HashMap<>();
    private final List<Clip> clipTable=new ArrayList<>();
    private final Map<String,Clip> clips=new LinkedHashMap<>();
    private static final Matrix4f ROOT=new Matrix4f().scaling(1,-1,-1);
    private int frame=-1;
    private Clip last;
    private int keysLeft=250_000;

    static final class Node {
        final Node parent;
        final Matrix4f local=new Matrix4f(),world=new Matrix4f();
        /** 静止姿势下 节点坐标 → 文件坐标（不含根翻转）。 */
        final Matrix4f rest=new Matrix4f();
        final Vector3f translation=new Vector3f(),scale=new Vector3f(1);
        final Quaternionf rotation=new Quaternionf();
        final Vector3f t=new Vector3f(),s=new Vector3f();
        final Quaternionf r=new Quaternionf();
        /** Per-node scratch so sampling allocates nothing (each model is posed by one thread at a time). */
        final Quaternionf scratch=new Quaternionf();
        float spring;
        int slot;
        final boolean fixed;
        Node(Node parent,JsonObject json) {
            this.parent=parent;
            fixed=json.has("matrix");
            if (fixed) {
                float[] m=new float[16];
                for(int i=0;i<16;i++) m[i]=f(json.getAsJsonArray("matrix"),i);
                local.set(m);
            } else {
                var a=json.getAsJsonArray("translation");
                if(a!=null) translation.set(f(a,0),f(a,1),f(a,2));
                a=json.getAsJsonArray("scale");
                if(a!=null) scale.set(f(a,0),f(a,1),f(a,2));
                a=json.getAsJsonArray("rotation");
                if(a!=null) rotation.set(f(a,0),f(a,1),f(a,2),f(a,3)).normalize();
            }
            if(fixed) rest.set(local); else rest.translationRotateScale(translation,rotation,scale);
            if(parent!=null) parent.rest.mul(rest,rest);
        }
        void reset(){ t.set(translation); s.set(scale); r.set(rotation); }
        void update(){
            if(!fixed) local.translationRotateScale(t,r,s);
            world.set(parent==null?ROOT:parent.world).mul(local);
        }
    }

    private static final int ROTATION=0,TRANSLATION=1,SCALE=2;

    private record Track(Node target,int path,float[] times,float[] values,boolean step) {
        void sample(float seconds) {
            int a=Arrays.binarySearch(times,seconds);
            if(a<0) a=Math.max(0,-a-2);
            int b=Math.min(a+1,times.length-1);
            float u=step || a==b ? 0 : Math.clamp((seconds-times[a])/(times[b]-times[a]),0f,1f);
            if(path==ROTATION) {
                int i=a*4,j=b*4;
                target.r.set(values[i],values[i+1],values[i+2],values[i+3]).normalize()
                    .slerp(target.scratch.set(values[j],values[j+1],values[j+2],values[j+3]).normalize(),u);
            } else {
                int i=a*3,j=b*3;
                var v=path==TRANSLATION?target.t:target.s;
                v.set(values[i]*(1-u)+values[j]*u,values[i+1]*(1-u)+values[j+1]*u,values[i+2]*(1-u)+values[j+2]*u);
            }
        }
    }
    private record Clip(int index,List<Track> tracks,float duration,List<GlbAnimation.Marker> markers) {}

    /** animations[].extras.lorderaEvents：[{"name":"step","time":0.24}, …]，time 是片段里的秒数。写错的一条跳过。 */
    private static List<GlbAnimation.Marker> markers(JsonObject animation,float duration) {
        if(!(duration>0) || !animation.has("extras") || !animation.get("extras").isJsonObject()) return List.of();
        var list=animation.getAsJsonObject("extras").get("lorderaEvents");
        if(list==null || !list.isJsonArray()) return List.of();
        var out=new ArrayList<GlbAnimation.Marker>();
        for(var item:list.getAsJsonArray()) {
            if(out.size()>=256) break;
            try {
                var o=item.getAsJsonObject();
                double at=o.get("time").getAsDouble()/duration;
                String name=o.get("name").getAsString();
                if(at>=0 && at<=1.0001 && !name.isBlank() && name.length()<=128)
                    out.add(new GlbAnimation.Marker(name,Math.min(at,1)));
            } catch(RuntimeException ignored) {}
        }
        out.sort(Comparator.comparingDouble(GlbAnimation.Marker::at));
        return List.copyOf(out);
    }
    private void animations() {
        if(!doc.has("animations")) return;
        var all=doc.getAsJsonArray("animations");
        check(all.size()<=128);
        for(var item:all) {
            var animation=item.getAsJsonObject();
            String name=animation.has("name")?animation.get("name").getAsString():"clip_"+clips.size();
            var tracks=new ArrayList<Track>();
            float duration=0;
            for(var ch:animation.getAsJsonArray("channels")) {
                var channel=ch.getAsJsonObject();
                var target=channel.getAsJsonObject("target");
                var node=nodes.get(num(target,"node",-1));
                String path=target.get("path").getAsString();
                if(node==null || node.fixed || path.equals("weights")) continue;
                check(tracks.size()<3072 && Set.of("rotation","translation","scale").contains(path));
                var sampler=animation.getAsJsonArray("samplers").get(num(channel,"sampler",-1)).getAsJsonObject();
                String mode=sampler.has("interpolation")?sampler.get("interpolation").getAsString():"LINEAR";
                int width=path.equals("rotation")?4:3;
                int stride=mode.equals("CUBICSPLINE")?3:1;
                Access in=access(num(sampler,"input",-1),1),out=access(num(sampler,"output",-1),width);
                check(in.type==5126 && out.type==5126 && in.count<=keysLeft && out.count==in.count*stride);
                keysLeft-=in.count;
                float[] times=new float[in.count],values=new float[in.count*width];
                for(int i=0;i<in.count;i++) {
                    times[i]=in.value(i,0);
                    check(Float.isFinite(times[i]) && times[i]>=0 && (i==0 || times[i]>times[i-1]));
                    for(int c=0;c<width;c++) {
                        float v=out.value(i*stride+stride/2,c);
                        check(Float.isFinite(v));
                        values[i*width+c]=v;
                    }
                }
                duration=Math.max(duration,times[times.length-1]);
                int kind=path.equals("rotation")?ROTATION:path.equals("translation")?TRANSLATION:SCALE;
                tracks.add(new Track(node,kind,times,values,mode.equals("STEP")));
            }
            if(!tracks.isEmpty()) {
                var clip=new Clip(clipTable.size(),tracks,duration,markers(animation,duration));
                clipTable.add(clip);
                clips.put(name,clip);
            }
        }
    }

    record Skin(int[] joints,Matrix4f[] inverse,Matrix4f[] palette) {}
    private Skin skin(int index) {
        if(index<0 || !doc.has("skins") || index>=doc.getAsJsonArray("skins").size())
            throw new IllegalArgumentException("GLB skin index "+index+" not found");
        var json=get("skins",index);
        if(!json.has("joints") || !json.get("joints").isJsonArray())
            throw new IllegalArgumentException("GLB skin "+index+" missing joints array");
        var list=json.getAsJsonArray("joints");
        int n=list.size();
        if(n<1 || n>256) throw new IllegalArgumentException("GLB skin "+index+" has "+n+" joints (expected 1..256)");
        if(skins.size()>=32) throw new IllegalArgumentException("GLB exceeds 32 referenced skins");
        var result=new Skin(new int[n],new Matrix4f[n],new Matrix4f[n]);
        Access acc=json.has("inverseBindMatrices")?access(num(json,"inverseBindMatrices",-1),16):null;
        if(acc!=null && acc.count<n) throw new IllegalArgumentException("GLB skin "+index
                +" inverseBindMatrices count "+acc.count+" expected at least "+n);
        for(int i=0;i<n;i++){
            result.joints[i]=list.get(i).getAsInt();
            result.palette[i]=new Matrix4f();
            var inverse=result.inverse[i]=new Matrix4f();
            if(acc!=null) {
                float[] m=new float[16];
                for(int j=0;j<16;j++) m[j]=acc.value(i,j);
                inverse.set(m);
            }
        }
        return result;
    }

    record Binding(Skin skin,short[] joints,float[] weights) {}
    /**
     * One primitive. {@code vertices} holds the CPU-skinned copy of {@code source}; it is only allocated when a CPU path
     * (buffer fallback, object-pass recording, secondary views, tests) asks for it. The GPU path never touches it.
     */
    static final class Part {
        private final float[] source;
        private final int[] indices;
        private final GlbMaterial material;
        private final Node node;
        private final Binding binding;
        private float[] vertices;
        long version=-1;
        // CPU skinning only runs on the render thread (or a single test thread).
        private static final Matrix4f MATRIX=new Matrix4f();
        private static final Matrix4f IDENTITY=new Matrix4f();
        private static final Matrix3f NORMAL=new Matrix3f();
        private static final Vector3f VECTOR=new Vector3f();

        Part(float[] source,int[] indices,GlbMaterial material,Node node,Binding binding) {
            this.source=source;
            this.indices=indices;
            this.material=material;
            this.node=node;
            this.binding=binding;
        }
        float[] source() { return source; }
        int[] indices() { return indices; }
        GlbMaterial material() { return material; }
        Node node() { return node; }
        Binding binding() { return binding; }
        int vertexCount() { return source.length/8; }

        /** CPU-skinned vertices for the current pose; allocated on first use. */
        float[] vertices() {
            if(vertices==null) {
                vertices=source.clone();
                update();
            }
            if(GlbDents.count()==0) return vertices;
            float[] out=source.clone();
            posed(GlbDents.carve(source,dentSpace()),out);
            return out;
        }

        /** 坑用的坐标：带骨骼的顶点本来就按绑定姿势写，其余按节点的静止位置。 */
        Matrix4f dentSpace() { return binding==null?node.rest:IDENTITY; }

        Matrix4f transform(int k,Matrix4f matrix) {
            if(binding==null) return node.world;
            matrix.zero();
            for(int j=k/2;j<k/2+4;j++) {
                float w=binding.weights[j];
                if(w!=0) matrix.fma4x3(binding.skin.palette[binding.joints[j]],w);
            }
            return matrix.m33(1);
        }

        void update() {
            if(vertices==null) vertices=source.clone();
            posed(source,vertices);
        }

        private void posed(float[] source,float[] vertices) {
            var matrix=MATRIX;
            var normal=NORMAL;
            var v=VECTOR;
            if(binding==null) {
                matrix.set(node.world);
                matrix.normal(normal);
            }
            for(int k=0;k<source.length;k+=8) {
                if(binding!=null) {
                    transform(k,matrix);
                    matrix.normal(normal);
                }
                matrix.transformPosition(v.set(source[k],source[k+1],source[k+2]));
                if(!v.isFinite()) v.zero();
                put(vertices,k,v);
                normal.transform(v.set(source[k+5],source[k+6],source[k+7])).normalize();
                if(!v.isFinite()) v.set(0,1,0);
                put(vertices,k+5,v);
            }
        }
    }

    private long poseVersion;
    private GlbGpu gpu;
    private boolean gpuFailed;
    boolean canInstance() {
        if (gpuFailed || com.gaodynasty.gdynworld.internal.client.RenderMode.shaderPack()) return false;
        for(var part:parts) if(part.material().translucent()) return false;
        return true;
    }
    boolean drawInstances(PoseStack.Pose pose,int light,ScriptModel def,
            List<GlbInstance> copies,net.minecraft.world.phys.Vec3 camera,
            double seconds,ResourceLocation override) {
        boolean bat=!skins.isEmpty();
        try {
            if(gpu==null) gpu=new GlbGpu();
            var lod=AnimationLod.of(def);
            if (batchFrames==null) batchFrames=new InstanceFrame[256];
            GlbInstance previous=null;
            int previousStep=0;
            for (int i=0;i<copies.size();i++) {
                var copy=copies.get(i);
                int step=lod.step(copy,copy.position().distanceToSqr(camera));
                if (previous!=null && step==previousStep && previous.animation()==copy.animation()
                        && Double.compare(copy.sampleSeconds(),previous.sampleSeconds())==0)
                    batchFrames[i]=batchFrames[i-1];
                else batchFrames[i]=instanceFrame(def,copy,seconds,step);
                if (i>0 && !batchFrames[0].equals(batchFrames[i])) bat=true;
                previous=copy;
                previousStep=step;
            }
            if (!bat && GlbCompute.enabled() && (batchFrames[0].mix>0 || !batchFrames[0].rotations.isEmpty())
                    && ordered.length<=256) bat=true;
            if (!bat) batchPose(batchFrames[0]);
            return gpu.draw(parts,pose,poseVersion,light,override,def,seconds,this::texture,copies,camera,bat?this:null,bat?batchFrames:null,null);
        } catch(RuntimeException | LinkageError ex) {
            com.mojang.logging.LogUtils.getLogger().warn("GLB instance fallback for {}",def.id(),ex);
            close();
            gpuFailed=true;
            return false;
        } finally {
            if (batchFrames!=null) Arrays.fill(batchFrames,0,copies.size(),null);
        }
    }

    void sample(String name,double seconds) {
        pose(name,seconds);
        updateCpu();
    }

    private void updateCpu() {
        for(var part:parts) if(part.version!=poseVersion) {
            part.update();
            part.version=poseVersion;
        }
    }

    private static final ScriptModel.Motion[] PRIORITY=ScriptModel.Motion.values();
    /** 远近几档共用一份播放进度，换档时动作和过渡接着走。只在渲染线程用。 */
    private static final Map<LivingEntity,Map<String,Playback>> players=new WeakHashMap<>();
    static void clearPlayers() { players.clear(); }
    /** 和 nodes 同一个顺序，没名字的是空串。 */
    private String[] nodeNames;

    private String[] nodeNames() {
        if(nodeNames==null) {
            nodeNames=new String[nodes.size()];
            Arrays.fill(nodeNames,"");
            int i=0;
            var byNode=new IdentityHashMap<Node,String>();
            names.forEach((name,node)->byNode.put(node,name));
            for(Node n:nodes.values()) nodeNames[i++]=byNode.getOrDefault(n,"");
        }
        return nodeNames;
    }

    /** 过渡的起点是另一档存下的：按节点名字对上，对不上的填 NaN（那个节点不过渡）。 */
    private float[] source(Playback state) {
        String[] mine=nodeNames();
        if(state.source==null || state.sourceNames==mine) return state.source;
        if(state.mappedNames!=mine) {
            var index=new HashMap<String,Integer>();
            for(int i=0;i<state.sourceNames.length;i++) index.putIfAbsent(state.sourceNames[i],i);
            index.remove("");
            float[] out=new float[mine.length*10];
            for(int i=0;i<mine.length;i++) {
                Integer from=index.get(mine[i]);
                if(from==null) out[i*10]=Float.NaN;
                else System.arraycopy(state.source,from*10,out,i*10,10);
            }
            state.mapped=out;
            state.mappedNames=mine;
        }
        return state.mapped;
    }
    private final Map<String,Node> names=new HashMap<>();

    Matrix4f nodeMatrix(String name) {
        Node node=names.get(name);
        return node==null?null:node.world;
    }

    private static boolean matches(LivingEntity entity,ScriptModel.Motion motion) {
        return switch(motion) {
            case FALL_FLYING -> entity.isFallFlying();
            case SWIMMING -> entity.isSwimming();
            case CROUCHING -> entity.isCrouching();
            case AIRBORNE -> !entity.onGround() && !entity.isInWater() && !entity.isPassenger();
            case SPRINTING -> entity.isSprinting();
            case WALKING -> entity.walkAnimation.speed()>0.04f;
        };
    }

    private InstanceFrame animate(LivingEntity entity,ScriptModel def,double now,net.minecraft.client.model.HumanoidModel<?> model,
                         boolean main,GlbDebug.Row debug,boolean queue) {
        String clip=def.animation();
        double rate=def.speed();
        if(entity==null) {
            pose(clip,rate==0?-1:now*rate);
            return null;
        }
        for(var motion:PRIORITY) {
            var action=def.motions().get(motion);
            if(action!=null && matches(entity,motion) && clips.containsKey(action.clip())) {
                clip=action.clip();
                rate=action.rate();
                break;
            }
        }
        var states=players.computeIfAbsent(entity,k->new LinkedHashMap<>());
        if(states.size()>=32 && !states.containsKey(def.id())) states.remove(states.keySet().iterator().next());
        Playback state=states.computeIfAbsent(def.id(),k->new Playback());
        float partial=model==null && springs.isEmpty()?0:
                net.minecraft.client.Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        var control=GlbControllers.sample(def.id(),entity,model,partial);
        if(control==null) play(state,clip,rate,now,def.transition(),rate==0?-1:now*rate,false,0,null,queue);
        else controlled(state,control,clip,rate,def.transition(),queue);
        float bend=0;
        if(!springs.isEmpty()) {
            bend=state.swing((entity.tickCount+(double)partial)/20,entity.getPosition(partial).y);
            if (!queue) for(Node joint:springs) joint.r.rotateX(joint.spring*bend);
        }
        if (!queue) finishPose(control);
        if(main && (debug!=null || GlbSamples.wanted(def.id()))) {
            String name=state.clip;
            if(name.isEmpty() && !clips.isEmpty()) name=clips.keySet().iterator().next();
            var playing=state.seconds<0?null:clips.get(name);
            double duration=playing==null?0:playing.duration;
            if(debug!=null) {
                debug.skin=!skins.isEmpty();
                debug.clip=playing==null?null:name;
                debug.phase=duration<=0?0:state.action?state.seconds:state.seconds%duration;
                debug.rate=playing==null?0:state.rate;
            }
            GlbSamples.publish(def.id(),entity,name,duration,playing==null?List.of():playing.markers,state,(entity.tickCount+(double)partial)/20);
        }
        if (!queue) return null;
        double clock=control==null?now:control.sampled;
        if (clock-state.started>=state.duration) state.source=null;
        float[] source=state.source==null?null:source(state);
        float t=source==null?1:(float)Math.clamp((clock-state.started)/state.duration,0,1);
        Clip target=state.seconds<0 || clips.isEmpty()?null:
                state.clip.isEmpty()?clips.values().iterator().next():clips.get(state.clip);
        long key=target==null?-1:frameKey(target,state.seconds,state.action,1);
        return new InstanceFrame(key,-1,1-t*t*(3-2*t),edits(control,bend),source);
    }

    private List<Joint> edits(GlbControllers.State c,float bend) {
        if ((c==null || !c.modified()) && springs.isEmpty()) return List.of();
        List<Joint> result=new ArrayList<>();
        if (c!=null) {
            for (int i=0;i<c.count;i++) {
                Node n=names.get(c.names[i]);
                if (n!=null && !n.fixed) result.add(new Joint(n.slot,false,1,
                        c.pitch*c.weights[i*2+1],-c.yaw*c.weights[i*2],0));
            }
            for (int i=0;i<c.rotations;i++) {
                Node n=c.targets[i]==null?names.get(c.joints[i]):target(c.targets[i]);
                if (n!=null && !n.fixed) result.add(new Joint(n.slot,c.blends[i]==GlbAnimation.Blend.REST,
                        c.influence[i],c.angles[i*3],c.angles[i*3+1],c.angles[i*3+2]));
            }
        }
        for (Node n:springs) if (!n.fixed) result.add(new Joint(n.slot,false,1,n.spring*bend,0,0));
        return List.copyOf(result);
    }

    void finishPose(GlbControllers.State control) {
        if(!springs.isEmpty() || control!=null && control.modified()) {
            updateMatrices();
            frame=-1; // Never reuse this entity's secondary motion as the next base pose.
        }
    }

    void controlled(Playback state,GlbControllers.State c,String clip,double rate,double fade) {
        controlled(state,c,clip,rate,fade,false);
    }

    private void controlled(Playback state,GlbControllers.State c,String clip,double rate,double fade,boolean queue) {
        if(c.loop!=null && clips.containsKey(c.loop)) clip=c.loop;
        double seconds=c.advance(clip,rate);
        if(rate==0 && (Double.isNaN(c.rate) || c.loop!=null && !c.loop.equals(clip))) seconds=-1;
        var action=c.active?clips.get(c.action):null;
        double elapsed=action==null?-1:c.elapsed(action.duration);
        if(elapsed>=0) {
            double entryFade=Math.min(fade,action.duration/(2*c.actionRate));
            play(state,c.action,c.actionRate,c.sampled,entryFade,elapsed,true,c.event,c,queue);
        } else {
            play(state,clip,c.previousRate,c.sampled,fade,seconds,false,0,c,queue);
        }
        if (queue) return;
        for(int i=0;i<c.count;i++) {
            Node node=names.get(c.names[i]);
            // ROOT flips Y and Z. Minecraft head rotations are already relative to the body.
            if(node!=null && !node.fixed) node.r.rotateY(-c.yaw*c.weights[i*2]).rotateX(c.pitch*c.weights[i*2+1]);
        }
        for(int i=0;i<c.rotations;i++) {
            var target=c.targets[i];
            Node node=null;
            if(target==null) node=names.get(c.joints[i]);
            else for(int k=0;k<target.names().size();k++) {
                node=names.get(target.names().get(k));
                if(node!=null && !node.fixed) break;
            }
            if(node==null || node.fixed) continue;
            int j=3*i;
            boolean rest=c.blends[i]==com.gaodynasty.gdynworld.api.script.client.GlbAnimation.Blend.REST;
            float weight=c.influence[i];
            Quaternionf result=weight==1?node.r:blendRotation;
            result.set(rest?node.rotation:node.r).rotateZYX(c.angles[j+2],c.angles[j+1],c.angles[j]);
            if(weight!=1) node.r.slerp(result,weight);
        }
    }

    // Store a snapshot only while fading. Never retain the mesh's shared mutable node objects.
    static final class Playback {
        String clip;
        double rate,started,duration,lastSeen,seconds;
        boolean action;
        long event;
        float[] source;
        /** source 是哪一档的节点顺序；mapped 是换算到另一档的。 */
        String[] sourceNames,mappedNames;
        float[] mapped;
        private double previousTime=Double.NaN,previousY;
        private float bend,velocity;

        float swing(double seconds,double y) {
            double dt=seconds-previousTime;
            if(dt==0) return bend;
            if(!(dt>0 && dt<=0.25) || Math.abs(y-previousY)>3) {
                bend=velocity=0;
            } else {
                float target=(float)Math.clamp((previousY-y)/(dt*7),-1,1);
                int steps=(int)Math.ceil(dt*120);
                float h=(float)(dt/steps);
                for(int i=0;i<steps;i++) {
                    velocity+=((target-bend)*180-16*velocity)*h;
                    bend=Math.clamp(bend+velocity*h,-1f,1f);
                }
            }
            previousY=y;
            previousTime=seconds;
            return bend;
        }
    }

    void play(Playback state,String clip,double rate,double now,double fade) {
        play(state,clip,rate,now,fade,rate==0?-1:now*rate,false,0,null,false);
    }

    private void play(Playback state,String clip,double rate,double now,double fade,double seconds,boolean action,long event,
                      GlbControllers.State control,boolean queue) {
        if(state.clip==null || now-state.lastSeen>1 || now<state.lastSeen) {
            state.source=null;
        } else if(!clip.equals(state.clip) || action!=state.action || event!=state.event
                || control==null && rate!=state.rate || (seconds<0)!=(state.seconds<0)) {
            if(fade>0) {
                // Reconstruct this entity's visible pose even if another player rendered last.
                if(state.seconds>=0) state.seconds+=(now-state.lastSeen)*state.rate;
                evaluate(state,now,true);
                float[] source=new float[nodes.size()*10];
                int i=0;
                for(Node n:nodes.values()) {
                    put(source,i,n.t);
                    put(source,i+3,n.s);
                    source[i+6]=n.r.x; source[i+7]=n.r.y; source[i+8]=n.r.z; source[i+9]=n.r.w;
                    i+=10;
                }
                state.source=source;
                state.sourceNames=nodeNames();
                state.mapped=null;
                state.mappedNames=null;
                state.started=now;
                state.duration=fade;
            } else state.source=null;
        }
        state.lastSeen=now;
        state.clip=clip;
        state.rate=rate;
        state.seconds=seconds;
        state.action=action;
        state.event=event;
        if (!queue) evaluate(state,now,control!=null && control.modified());
    }

    private void evaluate(Playback state,double now,boolean deferMatrices) {
        if(now-state.started>=state.duration) state.source=null;
        double time=state.seconds;
        if(state.source==null) { pose(state.clip,time,null,0,state.action,deferMatrices); return; }
        float progress=(float)Math.clamp((now-state.started)/state.duration,0,1);
        float u=progress*progress*(3-2*progress);
        pose(state.clip,time,source(state),1-u,state.action,deferMatrices);
    }

    /** Sampling follows the requested distance tier even if only LOD0 is resident. */
    record AnimationLod(double middle2,double far2) {
        static AnimationLod of(ScriptModel def) {
            double m=RenderProfile.lodDistance(GdynClientConfig.lodMedium())*def.scale();
            double f=RenderProfile.lodDistance(GdynClientConfig.lodFar())*def.scale();
            return new AnimationLod(m*m,f*f);
        }
        int step(GlbInstance instance,double distance2) {
            if (instance.animation()!=null && !instance.animation().distanceLod()) return 1;
            return distance2>=far2 ? 3 : distance2>=middle2 ? 2 : 1;
        }
    }

    // Keys contain resolved local poses, never entity ids, clocks or mutable script objects.
    record Joint(int slot,boolean rest,float weight,float x,float y,float z) {}
    record InstanceFrame(long from,long to,float mix,List<Joint> rotations,float[] source) {
        InstanceFrame(long from,long to,float mix,List<Joint> rotations) { this(from,to,mix,rotations,null); }
    }

    private Node target(GlbAnimation.Target target) {
        for (String name:target.names()) {
            var n=names.get(name);
            if (n!=null && !n.fixed) return n;
        }
        return null;
    }

    private List<Joint> edits(GlbPose pose) {
        if (pose.rotations().isEmpty()) return List.of();
        List<Joint> out=new ArrayList<>();
        for (var edit:pose.rotations()) {
            var n=target(edit.target());
            if (n!=null && edit.weight()>0) out.add(new Joint(n.slot,edit.mode()==GlbAnimation.Blend.REST,
                    edit.weight(),(float)Math.toRadians(edit.x()),(float)Math.toRadians(edit.y()),(float)Math.toRadians(edit.z())));
        }
        return List.copyOf(out);
    }
    private static final InstanceFrame REST=new InstanceFrame(-1,-1,0,List.of());
    private InstanceFrame[] batchFrames;
    private float[] batchSource;

    private long key(String name,double seconds,boolean once,ScriptModel def,int step) {
        if (seconds<0 || clips.isEmpty()) return -1;
        Clip clip=name.isEmpty()?clips.values().iterator().next():clips.get(name);
        if (clip==null && !name.equals(def.animation())) {
            clip=def.animation().isEmpty()?clips.values().iterator().next():clips.get(def.animation());
        }
        if (clip==null) return -1;
        return frameKey(clip,seconds,once,step);
    }
    private static long frameKey(Clip clip,double seconds,boolean once,int step) {
        int tick=clip.duration==0 ? 0 : (int)((seconds%clip.duration)*30);
        tick-=tick%step;
        if (once && seconds>=clip.duration) tick=-2;
        return ((long)clip.index<<32) | (tick & 0xffffffffL);
    }

    InstanceFrame instanceFrame(ScriptModel def,GlbInstance copy,double now,int step) {
        var anim=copy.animation();
        if (anim==null && clips.isEmpty()) return REST;
        // Quantise the render clock, not the accumulated phase. No drift when switching LOD.
        double clock=step==1 ? now : Math.floor(now*30/step)*step/30;
        if (anim==null) {
            double t=copy.sampleSeconds();
            boolean explicit=!Double.isNaN(t);
            if (!explicit) t=def.speed()==0 ? -1 : clock*def.speed();
            long frame=key(def.animation(),t,false,def,explicit ? step : 1);
            return frame<0 ? REST : new InstanceFrame(frame,-1,0,List.of());
        }
        var a=anim.from();
        var b=anim.to();
        float mix=(float)anim.blendAt(clock);
        long first=mix==1 ? -1 : key(a.clip(),a.seconds(clock),a.once(),def,1);
        long second=mix==0 ? -1 : key(b.clip(),b.seconds(clock),b.once(),def,1);
        if (mix==1 || first==second) return new InstanceFrame(second,-1,0,edits(anim));
        return new InstanceFrame(first,second,mix,edits(anim));
    }

    void localTrack(long key,float[] data) {
        sampleKey(key,null,0,true);
        int i=0;
        for (var node:ordered) {
            put(data,i,node.t);
            put(data,i+4,node.s);
            data[i+8]=node.r.x; data[i+9]=node.r.y; data[i+10]=node.r.z; data[i+11]=node.r.w;
            i+=12;
        }
    }

    private void sampleKey(long key,float[] source,float mix,boolean defer) {
        Clip clip=key<0?null:clipTable.get((int)(key>>>32));
        poseFrame(clip,key<0?0:(int)key,source,mix,defer);
    }

    /** Blend local TRS before walking the hierarchy, then apply ordered joint overrides. */
    void batchPose(InstanceFrame sample) {
        boolean modified=!sample.rotations.isEmpty();
        if (sample.source!=null) sampleKey(sample.from,sample.source,sample.mix,modified);
        else if (sample.mix>0) {
            sampleKey(sample.from,null,0,true);
            if (batchSource==null) batchSource=new float[nodes.size()*10];
            int offset=0;
            for (Node node:nodes.values()) {
                put(batchSource,offset,node.t);
                put(batchSource,offset+3,node.s);
                batchSource[offset+6]=node.r.x; batchSource[offset+7]=node.r.y;
                batchSource[offset+8]=node.r.z; batchSource[offset+9]=node.r.w;
                offset+=10;
            }
            sampleKey(sample.to,batchSource,1-sample.mix,modified);
        } else sampleKey(sample.from,null,0,modified);
        if (!modified) return;
        frame=-1;
        for (var edit:sample.rotations) {
            Node node=ordered[edit.slot];
            blendRotation.set(edit.rest?node.rotation:node.r).rotateZYX(edit.z,edit.y,edit.x);
            node.r.slerp(blendRotation,edit.weight);
        }
        updateMatrices();
    }

    private void pose(String name,double seconds) { pose(name,seconds,null,0,false,false); }

    private void pose(String name,double seconds,float[] source,float mix,boolean clamp,boolean deferMatrices) {
        Clip clip=seconds<0 || clips.isEmpty()?null:name.isEmpty()?clips.values().iterator().next():clips.get(name);
        boolean end=clamp && clip!=null && seconds>=clip.duration;
        int tick=end?-2:clip==null || clip.duration==0?0:(int)((seconds%clip.duration)*30);
        poseFrame(clip,tick,source,mix,deferMatrices);
    }

    private void poseFrame(Clip clip,int tick,float[] source,float mix,boolean deferMatrices) {
        boolean end=tick==-2;
        if(source==null && last==clip && frame==tick) return;
        last=clip;
        frame=source==null?tick:-1;
        for(var node:nodes.values()) node.reset();
        if(clip!=null) for(var track:clip.tracks) track.sample(end?clip.duration:tick/30f);
        if(source!=null) {
            var v=blendVector;
            var q=blendRotation;
            int i=0;
            for(Node n:nodes.values()) {
                if(Float.isNaN(source[i])) { i+=10; continue; }
                n.t.lerp(v.set(source[i],source[i+1],source[i+2]),mix);
                n.s.lerp(v.set(source[i+3],source[i+4],source[i+5]),mix);
                n.r.slerp(q.set(source[i+6],source[i+7],source[i+8],source[i+9]),mix);
                i+=10;
            }
        }
        if(deferMatrices) frame=-1;
        else updateMatrices();
    }

    private void updateMatrices() {
        for(var node:nodes.values()) node.update();
        for(var skin:skins.values()) for(int i=0;i<skin.joints.length;i++)
            skin.palette[i].set(nodes.get(skin.joints[i]).world).mul(skin.inverse[i]);
        poseVersion++;
    }

    private Node[] ordered;
    Node[] ordered() { return ordered; }
    Node joint(int index) { return nodes.get(index); }
    private final List<Part> parts=new ArrayList<>();
    private final Vector3f blendVector=new Vector3f();
    private final Quaternionf blendRotation=new Quaternionf();
    private final Set<Integer> visited=new HashSet<>();
    private final Map<Integer,byte[]> images=new HashMap<>();
    private JsonObject doc;
    private ByteBuffer bin;
    private int remaining=240_000;

    private static void check(boolean ok) {
        if (!ok) throw new IllegalArgumentException("Unsupported or invalid static GLB");
    }

    GlbModel(byte[] data) {
        var b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        check(b.getInt()==0x46546c67 && b.getInt()==2 && b.getInt()==data.length);
        int n=b.getInt();
        check(b.getInt()==0x4e4f534a && n>0 && n<=b.remaining()-8);
        doc=JsonParser.parseString(new String(data,b.position(),n,StandardCharsets.UTF_8)).getAsJsonObject();
        b.position(b.position()+n);
        int size=b.getInt();
        check(b.getInt()==0x004e4942 && size==b.remaining());
        if (doc.has("extensionsRequired")) for (var ext:doc.getAsJsonArray("extensionsRequired"))
            check("KHR_materials_emissive_strength".equals(ext.getAsString()));
        bin=b.slice().order(ByteOrder.LITTLE_ENDIAN);
        var scene=get("scenes",num(doc,"scene",0));
        for (var node:scene.getAsJsonArray("nodes")) visit(node.getAsInt(),null,0);
        skins.forEach((id,skin)->{
            for(int i=0;i<skin.joints.length;i++) if(!nodes.containsKey(skin.joints[i]))
                throw new IllegalArgumentException("GLB skin "+id+" joints["+i+"] node "
                        +skin.joints[i]+" missing from active scene");
        });
        check(!parts.isEmpty());
        parts.sort(Comparator.comparing(part->part.material.translucent()));
        ordered=nodes.values().toArray(Node[]::new);
        for (int slot=0;slot<ordered.length;slot++) ordered[slot].slot=slot;
        animations();
        pose("",-1);   // Bind pose only: CPU vertices are allocated lazily by the paths that need them.
        images.clear();
        bin=null;
        doc=null;
    }

    private static int num(JsonObject obj,String key,int fallback) {
        return obj.has(key)?obj.get(key).getAsInt():fallback;
    }
    private JsonObject get(String array,int i) { return doc.getAsJsonArray(array).get(i).getAsJsonObject(); }
    private static float f(JsonArray a,int i) { return a.get(i).getAsFloat(); }

    private void visit(int index,Node parent,int depth) {
        check(depth<64 && visited.size()<1024 && visited.add(index));
        var node=get("nodes",index);
        var current=new Node(parent,node);
        nodes.put(index,current);
        if(!current.fixed && node.has("extras") && node.get("extras").isJsonObject()) {
            var value=node.getAsJsonObject("extras").get("lorderaSwing");
            if(value!=null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
                float angle=value.getAsFloat();
                if(Float.isFinite(angle) && angle!=0 && springs.size()<64) {
                    current.spring=(float)Math.toRadians(Math.clamp(angle,-45f,45f));
                    springs.add(current);
                }
            }
        }
        if(node.has("name")) {
            String name=node.get("name").getAsString();
            names.put(name,names.containsKey(name)?null:current);
        }
        if (node.has("mesh") && !com.gaodynasty.gdynworld.internal.physics.movement.CollisionGlb
                .collisionNode(node.has("name")?node.get("name").getAsString():"")) {
            Skin skin=node.has("skin")?skins.computeIfAbsent(num(node,"skin",-1),this::skin):null;
            int meshId=num(node,"mesh",-1), primitive=0;
            var mesh=get("meshes",meshId);
            for (var p:mesh.getAsJsonArray("primitives")) {
                try {
                    add(p.getAsJsonObject(),current,skin);
                } catch(RuntimeException ex) {
                    throw new IllegalArgumentException("GLB node "+index+", mesh "+meshId+", primitive "
                            +primitive+": "+ex.getMessage(),ex);
                }
                primitive++;
            }
        }
        if (node.has("children")) for(var child:node.getAsJsonArray("children"))
            visit(child.getAsInt(),current,depth+1);
    }

    private ByteBuffer view(int index) {
        var v=get("bufferViews",index);
        check(num(v,"buffer",-1)==0);
        return bin.slice(num(v,"byteOffset",0),num(v,"byteLength",-1)).order(ByteOrder.LITTLE_ENDIAN);
    }

    private record Access(ByteBuffer bytes,int start,int stride,int count,int type) {
        float value(int i,int component) { int p=start+i*stride;
            return switch(type) {
                case 5121 -> bytes.get(p+component)&255;
                case 5123 -> bytes.getShort(p+2*component)&65535;
                default -> bytes.getFloat(p+4*component);
            }; }
        int index(int i) {
            int p=start+i*stride;
            return switch(type) {
                case 5121 -> bytes.get(p)&255;
                case 5123 -> bytes.getShort(p)&65535;
                default -> bytes.getInt(p);
            };
        }
    }

    private Access access(int id,int width) {
        var a=get("accessors",id);
        int type=num(a,"componentType",0), view=num(a,"bufferView",-1);
        check(!a.has("sparse") && a.get("type").getAsString().equals(width==1?"SCALAR":width==16?"MAT4":"VEC"+width));
        int bytes=width*switch(type) {
            case 5121 -> 1; case 5123 -> 2; case 5125,5126 -> 4;
            default -> throw new IllegalArgumentException();
        };
        check(type==5126 || width==1 || width==4 && type!=5125);
        int stride=num(get("bufferViews",view),"byteStride",bytes);
        int start=num(a,"byteOffset",0), count=num(a,"count",0);
        var data=view(view);
        check(start>=0 && count>0 && stride>=bytes && start+(count-1L)*stride+bytes<=data.limit());
        return new Access(data,start,stride,count,type);
    }

    private byte[] image(int id) {
        check(images.size()<8);
        var img=get("images",id);
        String mime=img.get("mimeType").getAsString();
        var v=view(num(img,"bufferView",-1)).order(ByteOrder.BIG_ENDIAN);
        if(mime.equals("image/jpeg")) return jpeg(v);
        check(mime.equals("image/png"));
        check(v.getLong(0)==0x89504e470d0a1a0aL && v.getInt(12)==0x49484452);
        int w=v.getInt(16),h=v.getInt(20);
        check(w>0 && h>0 && w<=2048 && h<=2048);
        byte[] bytes=new byte[v.remaining()];
        v.get(bytes);
        return bytes;
    }

    // Decode embedded JPEG on the loader thread after checking dimensions.
    private static byte[] jpeg(ByteBuffer source) {
        byte[] data=new byte[source.remaining()];
        source.get(data);
        var reader=javax.imageio.ImageIO.getImageReadersByFormatName("JPEG").next();
        try(var stream=new javax.imageio.stream.MemoryCacheImageInputStream(new java.io.ByteArrayInputStream(data))) {
            reader.setInput(stream,true,true);
            check(reader.getWidth(0)<=2048 && reader.getHeight(0)<=2048);
            var encoded=new java.io.ByteArrayOutputStream();
            try(var out=new javax.imageio.stream.MemoryCacheImageOutputStream(encoded)) {
                check(javax.imageio.ImageIO.write(reader.read(0),"png",out));
            }
            return encoded.toByteArray();
        } catch(java.io.IOException e) { throw new IllegalArgumentException("Invalid GLB JPEG",e); }
        finally { reader.dispose(); }
    }

    private static void put(float[] dest,int offset,Vector3f v) {
        dest[offset]=v.x;
        dest[offset+1]=v.y;
        dest[offset+2]=v.z;
    }

    private Access skinAttribute(JsonObject attributes,String name,int vertexCount) {
        if(!attributes.has(name)) throw new IllegalArgumentException("missing "+name+" on skinned mesh");
        int id=num(attributes,name,-1);
        String label=name+" accessor "+id;
        if(id<0 || id>=doc.getAsJsonArray("accessors").size())
            throw new IllegalArgumentException(label+" not found");
        var a=get("accessors",id);
        int type=num(a,"componentType",0);
        if("JOINTS_0".equals(name) && type==5126)
            throw new IllegalArgumentException("JOINTS_0 is FLOAT (5126). Export as UNSIGNED_BYTE (5121) or UNSIGNED_SHORT (5123).");
        if(type!=5121 && type!=5123 && type!=5126)
            throw new IllegalArgumentException(label+" componentType "+type+" expected "
                    +("JOINTS_0".equals(name)?"5121 or 5123":"5121, 5123 or 5126"));
        if(!a.has("type") || !"VEC4".equals(a.get("type").getAsString()))
            throw new IllegalArgumentException(label+" type "+a.get("type")+" expected VEC4");
        if(a.has("sparse")) throw new IllegalArgumentException(label+" sparse accessors unsupported");
        int count=num(a,"count",0);
        if(count!=vertexCount)
            throw new IllegalArgumentException(label+" count "+count+" expected POSITION count "+vertexCount);
        try {
            return access(id,4);
        } catch(RuntimeException ex) {
            throw new IllegalArgumentException(label+" invalid bufferView, byteOffset or byteStride",ex);
        }
    }

    private void add(JsonObject p,Node node,Skin skin) {
        check(parts.size()<128 && num(p,"mode",4)==4);
        var a=p.getAsJsonObject("attributes");
        var pos=access(num(a,"POSITION",-1),3);
        var uv=a.has("TEXCOORD_0")?access(num(a,"TEXCOORD_0",-1),2):null;
        var normal=a.has("NORMAL")?access(num(a,"NORMAL",-1),3):null;
        var indices=p.has("indices")?access(num(p,"indices",-1),1):null;
        check(indices==null || indices.type!=5126);
        int count=indices==null?pos.count:indices.count;
        check(count%3==0 && count<=remaining && (uv==null || uv.count==pos.count)
                && (normal==null || normal.count==pos.count));
        remaining-=count;
        var material=p.has("material")?GlbMaterial.read(get("materials",num(p,"material",-1)),index->{
            int source=num(get("textures",index),"source",-1);
            return images.computeIfAbsent(source,this::image);
        }):GlbMaterial.DEFAULT;
        // Preserve indexed geometry. Generated flat normals need separate vertices per face.
        int[] elements=null;
        int[] referenced=null;
        if(indices!=null && normal!=null) {
            int[] remap=new int[pos.count];
            elements=new int[count];
            referenced=new int[Math.min(count,pos.count)];
            int unique=0;
            for(int i=0;i<count;i++) {
                int vertex=indices.index(i);
                check(vertex>=0 && vertex<pos.count);
                if(remap[vertex]==0) {
                    referenced[unique]=vertex;
                    remap[vertex]=++unique;
                }
                elements[i]=remap[vertex]-1;
            }
            count=unique;
        }
        Binding binding=skin==null?null:new Binding(skin,new short[count*4],new float[count*4]);
        var joints=skin==null?null:skinAttribute(a,"JOINTS_0",pos.count);
        var weights=skin==null?null:skinAttribute(a,"WEIGHTS_0",pos.count);
        var v=new Vector3f();
        float[] values=new float[count*8];
        for (int i=0;i<count;i++) {
            int j=referenced!=null?referenced[i]:indices==null?i:indices.index(i), k=i*8;
            check(j>=0 && j<pos.count);
            if (binding!=null) {
                float total=0;
                for(int m=0;m<4;m++){
                    int joint=(int)joints.value(j,m);
                    float w=weights.value(j,m);
                    if(joint>=skin.joints.length) throw new IllegalArgumentException("JOINTS_0 vertex "+j
                            +" lane "+m+" index "+joint+" outside skin palette 0.."+(skin.joints.length-1));
                    if(!(w>=0 && Float.isFinite(w))) throw new IllegalArgumentException("WEIGHTS_0 vertex "+j
                            +" lane "+m+" invalid weight "+w);
                    binding.joints[i*4+m]=(short)joint;
                    binding.weights[i*4+m]=w;
                    total+=w;
                }
                if(!(total>0 && Float.isFinite(total))) throw new IllegalArgumentException("WEIGHTS_0 vertex "
                        +j+" total "+total+" expected positive finite sum");
                for(int m=0;m<4;m++) binding.weights[i*4+m]/=total;
            }
            v.set(pos.value(j,0),pos.value(j,1),pos.value(j,2));
            put(values,k,v);
            if(uv!=null) { values[k+3]=uv.value(j,0); values[k+4]=uv.value(j,1); }
            if (normal!=null) {
                v.set(normal.value(j,0),normal.value(j,1),normal.value(j,2));
                put(values,k+5,v);
            } else if (i%3==2) {
                int t=k-16;
                v.set(values[t+8]-values[t],values[t+9]-values[t+1],values[t+10]-values[t+2])
                    .cross(values[k]-values[t],values[k+1]-values[t+1],values[k+2]-values[t+2]).normalize();
                if(!v.isFinite()) v.set(0,1,0);
                for(int m=t;m<=k;m+=8) put(values,m+5,v);
            }
        }
        for(float x:values) check(Float.isFinite(x));
        parts.add(new Part(values,elements,material,node,binding));
    }

    private final Map<byte[],ResourceLocation> textures=new IdentityHashMap<>();
    private final Map<ResourceLocation,RenderType> emissionLayers=new HashMap<>();

    void draw(PoseStack stack,MultiBufferSource buffers,int light,ResourceLocation override,
              ScriptModel def,LivingEntity entity) {
        draw(stack,buffers,light,override,def,entity,null,null,null,0,false);
    }

    void draw(PoseStack stack,MultiBufferSource buffers,int light,ResourceLocation override,
              ScriptModel def,LivingEntity entity,net.minecraft.client.model.HumanoidModel<?> model,GlbDebug.Row debug,GlbInstance instance,double distanceSquared,boolean allowBatch) {
        double seconds=net.minecraft.Util.getMillis()*0.001;
        if(buffers instanceof SecondaryBuffers view) {
            int vertices=0, materials=0;
            for(var part:parts) if(!view.shadow() || !part.material.translucent()) {
                vertices+=(part.indices==null?part.vertexCount():part.indices.length)/3*4;
                materials++;
            }
            if(materials==0 || !view.fits(vertices,materials)) return;
            if (entity==null && instance!=null) batchPose(instanceFrame(def,instance,seconds,AnimationLod.of(def).step(instance,distanceSquared)));
            else animate(entity,def,seconds,model,false,null,false);
            if(entity!=null) GlbModelLinks.capture(def.id(),stack.last().pose(),this);
            updateCpu();
            for(var part:parts) {
                var mat=part.material;
                if(view.shadow() && mat.translucent()) continue;
                var style=def.materials().get(mat.name());
                var tex=albedo(style,override,mat);
                int glow=view.shadow()?0:mat.lightColor(style,seconds);
                var mask=glow==0?null:emissionMask(style,mat);
                emit(part,stack.last(),view.vertices(),mat.baseColor(style),light);
                view.commit(tex,mat.translucent(),mask,glow);
            }
            return; // Do not publish secondary coordinates to GlbSockets or submit glow layers.
        }
        var pose=stack.last();
        var direct=com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses.unwrap(buffers);
        boolean queue=allowBatch && entity!=null && model!=null && GlbDents.count()==0
                && com.gaodynasty.gdynworld.internal.client.fx.EntityBatch.attachments(direct)
                && canInstance() && !net.minecraft.client.Minecraft.useShaderTransparency() && Math.abs(pose.pose().determinant3x3())>1e-12f;
        InstanceFrame pending=null;
        if (entity==null && instance!=null) batchPose(instanceFrame(def,instance,seconds,AnimationLod.of(def).step(instance,distanceSquared)));
        else pending=animate(entity,def,seconds,model,true,debug,queue);
        if (pending!=null) {
            if (direct!=buffers || GlbModelLinks.needs(entity,def.id()) || GlbSockets.needs(entity,def.id())
                    || GlbNodes.needs(entity,def.id()) || GlbLights.wanted(entity.getId())) {
                batchPose(pending);
                if (direct!=buffers) recordOnly(buffers,pose,override,def,light);
            }
        }
        if(entity!=null) {
            GlbModelLinks.capture(def.id(),stack.last().pose(),this);
            GlbSockets.capture(entity,def.id(),stack.last().pose(),this);
            GlbNodes.capture(entity,def.id(),stack.last().pose(),this);
            if(GlbLights.wanted(entity.getId()) && !entity.isInvisible() && !entity.isSpectator())
                GlbLights.capture(entity.getId(),entity.getPosition(GlbLights.partial),stack.last().pose(),parts,def,seconds);
        }
        if (pending!=null) {
            GlbAttachments.add(this,def,override,light,pose,pending,seconds,debug);
            return;
        }
        immediate(pose,buffers,direct,light,override,def,seconds,debug);
    }

    boolean computed(int instance) { return gpu!=null && gpu.computed(instance); }

    boolean drawAttachments(PoseStack.Pose identity,ScriptModel def,ResourceLocation override,int light,
                            double seconds,Matrix4f[] roots,InstanceFrame[] samples,int start,int count) {
        if (gpuFailed) return false;
        try {
            if (gpu==null) gpu=new GlbGpu();
            return gpu.draw(parts,identity,poseVersion,light,override,def,seconds,this::texture,null,null,
                    this,samples,new GlbGpu.Attachments(roots,start,count));
        } catch (RuntimeException | LinkageError ex) {
            com.mojang.logging.LogUtils.getLogger().warn("GLB attachment fallback for {}",def.id(),ex);
            close();
            gpuFailed=true;
            return false;
        }
    }

    void drawAttachment(PoseStack.Pose pose,ScriptModel def,ResourceLocation override,int light,double seconds,InstanceFrame sample,GlbDebug.Row debug) {
        batchPose(sample);
        var main=net.minecraft.client.Minecraft.getInstance().renderBuffers().bufferSource();
        immediate(pose,main,main,light,override,def,seconds,debug);
    }

    private void immediate(PoseStack.Pose pose,MultiBufferSource buffers,MultiBufferSource direct,int light,
                           ResourceLocation override,ScriptModel def,double seconds,GlbDebug.Row debug) {
        if (!gpuFailed && GlbGpu.enabled(direct)) {
            try {
                if(gpu==null) gpu=new GlbGpu();
                if(gpu.draw(parts,pose,poseVersion,light,override,def,seconds,this::texture)) {
                    if(debug!=null) debug.path="gpu";
                    if(direct!=buffers) recordOnly(buffers,pose,override,def,light);
                    return;
                }
                if(debug!=null) debug.path=gpu.fallback;
            } catch (RuntimeException | LinkageError ex) {
                com.mojang.logging.LogUtils.getLogger().warn("GLB GPU rendering unavailable for {}",def.id(),ex);
                close();
                gpuFailed=true;
            }
        } else if(debug!=null) {
            debug.path=com.gaodynasty.gdynworld.internal.client.RenderMode.custom()?"buffers":"disabled";
        }
        if(debug!=null && gpuFailed) debug.path="failure";
        updateCpu();
        for(var part:parts) {
            var mat=part.material;
            var style=def.materials().get(mat.name());
            var tex=albedo(style,override,mat);
            var layer=mat.translucent()?RenderType.entityTranslucent(tex):RenderType.entityCutoutNoCull(tex);
            emit(part,pose,buffers.getBuffer(layer),mat.baseColor(style),light);
            int emission=mat.lightColor(style,seconds);
            if(emission!=0) {
                var mask=emissionMask(style,mat);
                var glow=emissionLayers.computeIfAbsent(mask,GlbEmission::layer);
                emit(part,pose,buffers.getBuffer(glow),emission,net.minecraft.client.renderer.LightTexture.FULL_BRIGHT);
            }
        }
    }

    /** 显卡蒙皮画完以后：对象通道要记录这个模型时，按 CPU 蒙皮的顶点只交给记录（不再往主缓冲画）。 */
    private void recordOnly(MultiBufferSource buffers,PoseStack.Pose pose,ResourceLocation override,ScriptModel def,int light) {
        updateCpu();
        for(var part:parts) {
            var mat=part.material;
            var tex=albedo(def.materials().get(mat.name()),override,mat);
            var layer=mat.translucent()?RenderType.entityTranslucent(tex):RenderType.entityCutoutNoCull(tex);
            var sink=com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses.recordOnly(buffers,layer);
            if(sink!=null) emit(part,pose,sink,mat.baseColor(def.materials().get(mat.name())),light);
        }
    }

    private ResourceLocation albedo(ScriptMaterial style,ResourceLocation override,GlbMaterial mat) {
        var map=ClientAssets.materialMap(style,ScriptMaterial.Channel.ALBEDO);
        return map!=null?map:override!=null?override:texture(mat.diffuse());
    }

    private ResourceLocation emissionMask(ScriptMaterial style,GlbMaterial mat) {
        var map=ClientAssets.materialMap(style,ScriptMaterial.Channel.EMISSION);
        return map!=null?map:texture(mat.mask());
    }

    void clearEmissionLayers() { emissionLayers.clear(); }

    private ResourceLocation texture(byte[] png) {
        return textures.computeIfAbsent(png,ClientAssets::glbTexture);
    }

    void collectTextures(Set<ResourceLocation> used) { used.addAll(textures.values()); }

    /** 换了资源：显存里的网格还能用（着色器重编了 {@link GlbGpu} 自己会重传），只让上次没画成的再试一次。 */
    void retry() { gpuFailed=false; }

    @Override public void close() {
        if(gpu!=null) gpu.close();
        gpu=null;
        gpuFailed=false;
        emissionLayers.clear();
    }

    // Project vanilla breaking decals on the already posed mesh, independent of atlas UVs.
    void damage(PoseStack.Pose pose,com.mojang.blaze3d.vertex.VertexConsumer layer,int light) {
        updateCpu();
        var decal=new com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator(layer,pose,1f);
        for(var part:parts) emit(part,pose,decal,-1,light);
    }

    private static void emit(Part part,PoseStack.Pose pose,com.mojang.blaze3d.vertex.VertexConsumer out,int color,int light) {
        // Vanilla entity render types consume quads; duplicate the last vertex.
        float[] a=part.vertices();
        int[] indices=part.indices;
        int count=indices==null?a.length/8:indices.length;
        for(int i=0;i<count;i+=3) for(int j=0;j<4;j++) {
            int index=i+Math.min(2,j);
            int k=(indices==null?index:indices[index])*8;
            out.addVertex(pose,a[k],a[k+1],a[k+2]).setColor(color).setUv(a[k+3],a[k+4])
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose,a[k+5],a[k+6],a[k+7]);
        }
    }
}
