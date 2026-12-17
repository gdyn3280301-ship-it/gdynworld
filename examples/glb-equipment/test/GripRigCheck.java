package com.gaodynasty.gdynworld.internal.client.asset;

import java.nio.file.Files;
import java.nio.file.Path;

public final class GripRigCheck {
    public static void main(String[] args) throws Exception {
        try (var m = new GlbModel(Files.readAllBytes(Path.of("examples/glb-equipment/assets/models/grip_rig.glb")))) {
            for(int t=0;t<=4;t++) {
                m.sample("Locate",t);
                var r=m.nodeMatrix("Grip_R");
                var l=m.nodeMatrix("Grip_L");
                var c=m.nodeMatrix("CapeRoot");
                if(!(r.m30()<0 && l.m30()>0 && Math.abs(r.m31()-(t==1?.36:.68))<1e-5 &&
                        Math.abs(l.m31()-(t==2?.36:.68))<1e-5 && Math.abs(c.m32()-(t==3?.34:.2))<1e-5))
                    throw new AssertionError("Wrong pose at "+t);
            }
        }
        System.out.println("PASS right grip, left grip, cape and loop");
    }
}
