package com.gaodynasty.gdynworld.internal.client.asset;

import java.nio.file.Files;
import java.nio.file.Path;
import org.joml.Vector3f;
import com.gaodynasty.gdynworld.api.script.client.GlbAnimation;

public final class ArmRigCheck {
    private static void check(GlbModel mesh, float x, float y, float z, float fy, float fz) {
        var socket = mesh.nodeMatrix("muzzle_r");
        var point = socket.getTranslation(new Vector3f());
        var direction = socket.transformDirection(new Vector3f(0,0,-1)).normalize();
        if (!(point.distance(x,y,z)<1e-5 && direction.distance(0,fy,fz)<1e-5))
            throw new AssertionError(point+" "+direction);
    }

    public static void main(String[] args) throws Exception {
        var file=Path.of("examples/glb-arm-rig/assets/models/aux_arm.glb");
        var mesh=new GlbModel(Files.readAllBytes(file));
        try {
            mesh.sample("",0);
            check(mesh,0,.9f,0,1,0);
            var pivot=new GlbAnimation.Target("unavailable","upper_r","fore_r");
            var layer=new GlbControllers.State();
            layer.begin(0);
            layer.rotateNode("upper_r",-30,0,0);
            layer.pose(pivot,GlbAnimation.Blend.REST,.5,-90,0,0);
            layer.pose(pivot,GlbAnimation.Blend.ADD,.5,-60,0,0);
            layer.pose(new GlbAnimation.Target("absent"),GlbAnimation.Blend.ADD,1,35,0,0);
            for(int i=layer.rotations;i<256;i++) layer.rotateNode("fore_r",0,0,0);
            assert layer.rotations==256;
            try {
                layer.rotateNode("hand_r",0,0,0);
                throw new AssertionError("Budget not enforced");
            } catch(IllegalArgumentException expected) {}
            mesh.controlled(new GlbModel.Playback(),layer,"",1,0);
            mesh.finishPose(layer);
            check(mesh,0,0,-.9f,0,-1);
            mesh.sample("",0);
            check(mesh,0,.9f,0,1,0);
            var state=new GlbControllers.State();
            state.begin(0);
            state.rotateNode("upper_r",-60,0,0);
            state.rotateNode("fore_r",-42,0,0);
            state.rotateNode("hand_r",12,0,0);
            mesh.controlled(new GlbModel.Playback(),state,"",1,0);
            mesh.finishPose(state);
            float dy=(float)(.36*Math.cos(Math.toRadians(60))+.33*Math.cos(Math.toRadians(102)));
            float dz=(float)(-.36*Math.sin(Math.toRadians(60))-.33*Math.sin(Math.toRadians(102))-.21);
            check(mesh,0,dy,dz,0,-1);
            mesh.sample("",0);
            check(mesh,0,.9f,0,1,0);
        } finally {
            mesh.close();
        }
        System.out.println("PASS auxiliary arm hierarchy and muzzle orientation");
    }
}
