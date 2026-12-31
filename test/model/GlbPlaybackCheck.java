package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.ScriptModel;
import net.minecraft.world.phys.Vec3;
import com.gaodynasty.gdynworld.api.script.client.GlbAnimation;
import com.gaodynasty.gdynworld.api.script.client.GlbPose;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw.GlbInstance;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.nio.file.Files;
import java.nio.file.Path;

public final class GlbPlaybackCheck {
    private static final class Probe implements SecondaryBuffers, com.mojang.blaze3d.vertex.VertexConsumer {
        int count, expected, groups, expectedGroups;
        boolean accept;
        public boolean fits(int n,int m) { expected=n; expectedGroups=m; return accept; }
        public double distanceSquared() { return 4; }
        public Probe vertices() { return this; }
        public boolean shadow() { return true; }
        public void commit(net.minecraft.resources.ResourceLocation texture,boolean transparent,
                           net.minecraft.resources.ResourceLocation mask,int glow) {
            assert !transparent && mask==null && glow==0;
            groups++;
        }
        public Probe addVertex(float x,float y,float z) {
            assert Float.isFinite(x+y+z);
            count++;
            return this;
        }
        public Probe setColor(int r,int g,int b,int a) { return this; }
        public Probe setNormal(float x,float y,float z) { return this; }
        public Probe setUv(float u,float v) { return this; }
        public Probe setUv1(int u,int v) { return this; }
        public Probe setUv2(int u,int v) { return this; }
    }

    @SuppressWarnings("unchecked")
    private static void lights(GlbModel model,ScriptModel def) throws Exception {
        var field=GlbModel.class.getDeclaredField("parts");
        field.setAccessible(true);
        var parts=(java.util.List<GlbModel.Part>)field.get(model);
        var lamp=def.material("Crystal",m->m.emissive(2).rainbow(4))
                .material("LightStrip",m->m.emissive(2).rainbow(4));
        var pose=new Matrix4f().rotateY(.6f).translate(3,1,2);
        var local=new Matrix4f().translate(.3f,1,.2f);
        var mount=new Matrix4f(pose).mul(local);
        model.sample("Soar",.3);
        var expected=GlbLights.sample(1,Vec3.ZERO,local,parts,lamp,0,Vec3.ZERO);
        assert expected!=null && expected.power()>0 && expected.radius()<=3;
        var shifted=GlbLights.sample(1,Vec3.ZERO,local,parts,lamp,2,Vec3.ZERO);
        assert shifted.color()!=expected.color();
        assert GlbLights.sample(1,Vec3.ZERO,local,parts,lamp,0,new Vec3(100,0,0))==null;
        GlbLights.begin(Vec3.ZERO,2);
        for(int id:new int[]{9,3,3,0}) {
            GlbLights.before(id,pose,.5f);
            GlbLights.capture(id,new Vec3(id,0,0),mount,parts,lamp,0);
        }
        assert GlbLights.finish()==2;
        assert GlbLights.get(0).center().distanceTo(expected.center())<.0001;
        assert GlbLights.get(1).center().distanceTo(expected.center().add(3,0,0))<.0001;
        assert GlbLights.finish()==0;
        model.sample("Fold",.3);
        var folded=GlbLights.sample(1,Vec3.ZERO,local,parts,lamp,0,Vec3.ZERO);
        assert folded.center().distanceTo(expected.center())>.001;
        GlbLights.begin(Vec3.ZERO,0);
        GlbLights.offer(folded);
        assert GlbLights.finish()==0;
        System.out.println("PASS attached light, motion, color, range, nearest budget and frame reset");
    }

    private static Vector3f tip(GlbModel model) {
        return model.nodeMatrix("wing_tip_r").getTranslation(new Vector3f());
    }
    private static GlbModel tier(String suffix) throws Exception {
        return new GlbModel(Files.readAllBytes(Path.of("examples/aurora-wings/assets/models/aurora_wings"+suffix+".glb")));
    }

    /** 过渡到一半换档：同一份播放状态交给另一档，翅尖位置要接得上。 */
    private static void tiers() throws Exception {
        var near=tier("");
        for(String suffix:new String[]{"_lod1","_lod2"}) {
            var far=tier(suffix);
            var one=new GlbModel.Playback();
            var both=new GlbModel.Playback();
            for(var s:new GlbModel.Playback[]{one,both}) {
                near.play(s,"Soar",1,0,.32);
                near.play(s,"Fold",1,.1,.32);
            }
            near.play(one,"Fold",1,.2,.32);
            var expected=tip(near);
            far.play(both,"Fold",1,.2,.32);
            assert expected.distance(tip(far))<.0001:suffix+" "+expected.distance(tip(far));
            assert both.source!=null;                       // 还在过渡，不是直接跳到新动作
            far.sample("Fold",.2);
            assert expected.distance(tip(far))>.01;
            near.play(one,"Fold",1,.3,.32);
            near.play(both,"Fold",1,.3,.32);                // 再走近
            near.play(one,"Fold",1,.3,.32);
            var back=tip(near);
            near.play(both,"Fold",1,.3,.32);
            assert back.distance(tip(near))<.0001;
            far.close();
        }
        near.close();
        System.out.println("PASS fades continue across LOD tiers");
    }

    private static void instances(GlbModel mesh,ScriptModel def) {
        var q=new org.joml.Quaterniond();
        var a=GlbPose.at("Soar",0);
        var b=GlbPose.at("Glide",0);
        var clock=new GlbPose.Track("Soar",10,0,2,false);
        assert clock.seconds(10.5)==1;
        var lod=new GlbModel.AnimationLod(16,64);
        var moving=new GlbInstance(Vec3.ZERO,q,GlbPose.play(clock));
        assert lod.step(moving,15)==1 && lod.step(moving,16)==2 && lod.step(moving,64)==3;
        assert lod.step(new GlbInstance(Vec3.ZERO,q,a.lod(false)),64)==1;
        assert mesh.instanceFrame(def,moving,10.01,3).equals(mesh.instanceFrame(def,moving,10.09,3));
        assert !mesh.instanceFrame(def,moving,10.01,1).equals(mesh.instanceFrame(def,moving,10.09,1));
        var aa=mesh.instanceFrame(def,new GlbInstance(Vec3.ZERO,q,a),0,1);
        var bb=mesh.instanceFrame(def,new GlbInstance(Vec3.ZERO,q,b),0,1);
        mesh.batchPose(aa);
        var first=tip(mesh);
        mesh.batchPose(bb);
        var second=tip(mesh);
        assert first.distance(second)>.05;
        var mid=a.mix(b.from(),.5);
        mesh.batchPose(mesh.instanceFrame(def,new GlbInstance(Vec3.ZERO,q,mid),0,1));
        assert tip(mesh).distance(first)>.0001 && tip(mesh).distance(second)>.0001;
        var target=new GlbAnimation.Target("missing","wing_tip_r");
        var aimed=a.aim(target,25,10,1);
        mesh.batchPose(aa);
        var base=new Matrix4f(mesh.nodeMatrix("wing_tip_r"));
        mesh.batchPose(mesh.instanceFrame(def,new GlbInstance(Vec3.ZERO,q,aimed),0,1));
        assert !base.equals(mesh.nodeMatrix("wing_tip_r"),.00001f);
        mesh.batchPose(aa);
        assert base.equals(mesh.nodeMatrix("wing_tip_r"),.00001f);
    }

    public static void main(String[] args) throws Exception {
        tiers();
        var base=ScriptModel.define("demo:aurora_wings").glb("server:models/aurora_wings");
        var mounted=base.when(ScriptModel.Motion.SPRINTING,"Dash",1.1)
                .when(ScriptModel.Motion.CROUCHING,"Fold").transition(.32)
                .material("Crystal",m->m.pulse(2,.3)).animation("Soar").scale(1.2);
        assert mounted.equals(ScriptModel.load(mounted.save()));
        assert base.motions().isEmpty();
        try { base.transition(Double.NaN); throw new AssertionError(); }
        catch(IllegalArgumentException expected) {}
        Vector3f shared=null;
        for(String suffix:new String[]{"","_lod1","_lod2"}) {
            var file=Path.of("examples/aurora-wings/assets/models/aurora_wings"+suffix+".glb");
            var model=new GlbModel(Files.readAllBytes(file));
            instances(model,mounted);
            var a=new GlbModel.Playback();
            var b=new GlbModel.Playback();
            model.play(a,"Soar",1,0,.32);
            var start=tip(model);
            model.play(b,"Glide",1,0,.32);
            var other=tip(model);
            assert start.distance(other)>.05;
            model.play(a,"Fold",1,0,.32);
            assert start.distance(tip(model))<.00001;
            model.play(a,"Fold",1,.16,.32);
            var halfway=tip(model);
            assert halfway.distance(start)>.1;
            model.play(b,"Glide",1,0,.32);
            assert other.distance(tip(model))<.00001;
            model.play(a,"Dash",1,.16,.32);
            assert halfway.distance(tip(model))<.00001;
            model.play(a,"Dash",1,.55,.32);
            var end=tip(model);
            model.sample("Dash",.55);
            assert end.distance(tip(model))<.00001 && a.source==null;
            assert model.nodeMatrix("missing")==null;
            if(shared!=null) assert shared.distance(end)<.00001;
            shared=end;
            var camera=new Matrix4f().translate(12,3,-6).rotateY(.7f);
            var mount=new Matrix4f(camera).translate(.5f,.25f,-.25f).scale(2);
            var feet=new Vec3(31,80,-17);
            var socket=GlbSockets.world(feet,new Matrix4f(camera).invert(),mount,model.nodeMatrix("wing_tip_r"));
            assert socket.position().distanceTo(feet.add(.5+end.x*2,.25+end.y*2,-.25+end.z*2))<.00001;
            assert Math.abs(socket.forward().length()-1)<.00001 && Math.abs(socket.up().length()-1)<.00001;
            model.play(a,"Fold",1,.56,0);
            assert a.source==null && tip(model).distance(end)>.1;
            var probe=new Probe();
            var pose=new com.mojang.blaze3d.vertex.PoseStack();
            var tex=net.minecraft.resources.ResourceLocation.parse("test:wing");
            model.draw(pose,probe,0,tex,mounted,null);
            assert probe.expected>0 && probe.count==0 && probe.groups==0;
            probe.accept=true;
            model.draw(pose,probe,0,tex,mounted,null);
            assert probe.count==probe.expected && probe.groups==probe.expectedGroups;
            System.out.println("PASS secondary GLB "+suffix+" vertices="+probe.count);
            lights(model,mounted);
            model.close();
        }
        System.out.println("PASS interrupted fades, per-player isolation, LOD socket transforms, motion NBT");
    }
}
