package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.ScriptModel;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.nio.file.Files;
import java.nio.file.Path;

public final class GlbPlaybackCheck {
    private static Vector3f tip(GlbModel model) {
        return model.nodeMatrix("wing_tip_r").getTranslation(new Vector3f());
    }
    public static void main(String[] args) throws Exception {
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
            model.close();
        }
        System.out.println("PASS interrupted fades, per-player isolation, LOD socket transforms, motion NBT");
    }
}
