package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.client.GlbEquipment;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import java.nio.file.Files;
import java.nio.file.Path;

/** Optional arguments are Atlas body LOD paths. Default fixture ships with the repository. */
public final class GlbModelLinkCheck {
    public static void main(String[] args) throws Exception {
        boolean atlas=args.length>0;
        if(!atlas) args=new String[]{"examples/glb-arm-rig/assets/models/aux_arm.glb"};
        var sample=GlbModel.class.getDeclaredMethod("pose",String.class,double.class);
        sample.setAccessible(true);
        var hand=new com.gaodynasty.gdynworld.api.script.client.GlbAnimation.Target("missing","hand_r","fore_r");
        GlbEquipment.bindModel("test:tool","test:body",hand,0,0,0,-90,0,0);
        try {
            GlbEquipment.bindModel("test:body","test:tool","hand_r");
            throw new AssertionError("Cycle accepted");
        } catch(IllegalArgumentException expected) {}
        var link=GlbModelLinks.get("test:tool");
        var parent=new Matrix4f().translation(3,2,1).rotateY(2).scale(.75f);
        for(String file:args) {
            var mesh=new GlbModel(Files.readAllBytes(Path.of(file)));
            for(String clip:atlas?new String[]{"Idle","Walk","Sprint","Jump","Land","Fly","Air","Crouch","Swim"}:new String[]{""}) {
                for(int i=0;i<30;i++) {
                    sample.invoke(mesh,clip,i/30.0);
                    long pass=GlbModelLinks.begin();
                    var stack=new PoseStack();
                    assert !link.apply(stack,pass);
                    GlbModelLinks.capture("test:body",parent,mesh);
                    assert link.apply(stack,pass);
                    var actual=stack.last().pose().rotateX((float)Math.PI/2).scale(1,-1,-1);
                    assert actual.equals(new Matrix4f(parent).mul(mesh.nodeMatrix("hand_r")),1e-5f);
                }
            }
            System.out.println("Passed "+file);
        }
        GlbEquipment.bindModel("test:tool","test:body","missing");
        var pass=GlbModelLinks.begin();
        GlbModelLinks.capture("test:body",parent,new GlbModel(Files.readAllBytes(Path.of(args[0]))));
        assert !GlbModelLinks.get("test:tool").apply(new PoseStack(),pass);
        GlbEquipment.unbindModel("test:tool");
        assert GlbModelLinks.begin()==0;
    }
}
