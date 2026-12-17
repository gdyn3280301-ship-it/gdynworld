package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.*;

public final class GlbGripCheck {
    public static void main(String[] args) {
        for(boolean right:new boolean[]{true,false}) {
            var bone=right ? ScriptModel.Bone.RIGHT_HAND : ScriptModel.Bone.LEFT_HAND;
            var config=ScriptModel.define("sample:hand").attach(bone).offset(1,2,3).rotate(10,20,30).scale(.8);
            assert ScriptModel.load(config.save()).equals(config);
            for(int pitch=-70;pitch<=70;pitch+=10) for(int yaw=-60;yaw<=60;yaw+=20) {
                float x=(float)java.lang.Math.toRadians(pitch);
                float y=(float)java.lang.Math.toRadians(yaw);
                var pose=new PoseStack();
                pose.mulPose(new Quaternionf().rotationZYX(0,y,x-(float)java.lang.Math.PI/2));
                var vanilla=new Matrix4f(pose.last().pose()).rotateX(-(float)java.lang.Math.PI/2)
                        .rotateY((float)java.lang.Math.PI).translate(right?.0625f:-.0625f,.125f,-.625f);
                ClientPlayerModels.grip(pose,right);
                var root=new Matrix4f(pose.last().pose()).scale(1,-1,-1);
                assert root.getTranslation(new Vector3f()).distance(vanilla.getTranslation(new Vector3f()))<1e-5f;
                var muzzle=root.transformDirection(new Vector3f(0,0,-1));
                var target=new Vector3f(0,0,-1).rotateX(x).rotateY(y);
                assert muzzle.distance(target)<1e-5f;
            }
        }
        System.out.println("PASS physical grips, NBT, vanilla grip alignment and 210 view angles");
    }
}
