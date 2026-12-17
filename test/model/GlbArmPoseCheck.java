package com.gaodynasty.gdynworld.api.script.client;

import net.minecraft.client.model.geom.ModelPart;
import java.util.List;
import java.util.Map;

public final class GlbArmPoseCheck {
    public static void main(String[] args) {
        if (!GlbArmPoseCheck.class.desiredAssertionStatus()) throw new AssertionError("Run with -ea");
        var arm = new ModelPart(List.of(), Map.of());
        var sleeve = new ModelPart(List.of(), Map.of());
        arm.setRotation(.2f,(float)Math.toRadians(170),-.2f);
        sleeve.setRotation(.3f,.4f,.5f);
        sleeve.visible=false;
        var side = new GlbArmPose.Side();
        for (int frame=0;frame<100;frame++) {
            side.reset(30,-20);
            assert side.yaw()==30 && side.pitch()==-20;
            side.commit(arm,sleeve);
            assert arm.xRot==.2f && sleeve.xRot==.3f;
            side.rotation(-90,-170,0,.5);
            side.commit(arm,sleeve);
            assert Math.abs(arm.yRot-Math.PI)<1e-5;
            assert arm.xRot==sleeve.xRot && arm.yRot==sleeve.yRot && !sleeve.visible;
            side.rotation(0,0,0,1);
            side.commit(arm,sleeve);
            assert Math.abs(arm.xRot)<1e-5 && Math.abs(arm.zRot)<1e-5;
            side.restore();
            assert arm.xRot==.2f && arm.zRot==-.2f && sleeve.yRot==.4f && !sleeve.visible;
        }
        try {
            side.rotation(Double.NaN,0,0,1);
            throw new AssertionError();
        } catch (IllegalArgumentException expected) {}
        GlbArmPose.register("demo:body",(player,hand,out)->out.rotation(-90,0,0,1));
        try (var scope=GlbArmPose.begin(null)) { assert scope!=null; }
        GlbArmPose.unregister("demo:body");
        assert GlbArmPose.begin(null)==null;
        System.out.println("PASS shoulder weight, angular wrap, sleeve, restore, repeated frames and lifecycle");
    }
}
