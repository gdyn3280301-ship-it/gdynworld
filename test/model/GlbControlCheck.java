package com.gaodynasty.gdynworld.internal.client.asset;

import java.nio.file.*;
import org.joml.Matrix4f;

public final class GlbControlCheck {
    private static GlbModel mesh(String suffix) throws Exception {
        return new GlbModel(Files.readAllBytes(Path.of(
            "examples/aurora-wings/assets/models/aurora_wings"+suffix+".glb")));
    }

    public static void main(String[] args) throws Exception {
        var c=new GlbControllers.State();
        var a=new GlbModel.Playback();
        var b=new GlbModel.Playback();
        var m=mesh("");
        var medium=mesh("_lod1");
        var low=mesh("_lod2");
        c.begin(300);
        c.loop("Soar",1);
        m.controlled(a,c,"Glide",1,.2);
        assert a.seconds==0 && a.clip.equals("Soar");
        c.begin(300.25);
        c.loop("Soar",2);
        m.controlled(a,c,"Glide",1,.2);
        assert a.seconds==.25 && a.source==null;
        c.begin(300.5);
        c.rate(0);
        medium.controlled(b,c,"Soar",1,.2);
        assert b.seconds==.75;
        c.begin(300.75);
        c.rate(0);
        low.controlled(b,c,"Soar",1,.2);
        assert b.seconds==.75;
        c.once("Dash",1,7);
        m.controlled(a,c,"Soar",1,0);
        assert a.action && a.seconds==0;
        c.begin(300.875);
        c.once("Dash",1,7);
        m.controlled(a,c,"Soar",1,0);
        assert a.seconds==.125;
        c.begin(301);
        c.once("Dash",1,8);
        m.controlled(a,c,"Soar",1,0);
        assert a.seconds==0;
        c.begin(320);
        c.once("Dash",1,8);
        m.controlled(a,c,"Soar",1,0);
        assert !a.action && a.clip.equals("Soar");
        c.begin(321);
        c.hold("Fold",1,9);
        m.controlled(a,c,"Soar",1,0);
        c.begin(350);
        c.hold("Fold",1,9);
        m.controlled(a,c,"Soar",1,0);
        assert a.action && a.seconds>0 && a.seconds<29;
        c.begin(351);
        c.loop("missing",1);
        m.controlled(a,c,"Soar",1,0);
        assert !a.action && a.clip.equals("Soar");
        var other=new GlbControllers.State();
        String joint="wing_tip_r";
        b=new GlbModel.Playback();
        other.begin(1);
        m.controlled(b,other,"Soar",1,0);
        var original=new Matrix4f(m.nodeMatrix(joint));
        other.yaw=.6f;
        other.pitch=.4f;
        other.followHead(joint,.5,1);
        m.controlled(b,other,"Soar",1,0);
        m.finishPose(other);
        assert m.nodeMatrix(joint).equals(new Matrix4f(original).rotateY(-.3f).rotateX(.4f),.0001f);
        m.sample("Soar",0);
        assert m.nodeMatrix(joint).equals(original,.0001f);
        try { other.rate(Double.NaN); throw new AssertionError(); }
        catch(IllegalArgumentException expected) {}
        m.close();
        medium.close();
        low.close();
        System.out.println("PASS phase, LOD, pause, trigger, replay, hold, fallback, joint rotation and isolation");
    }
}
