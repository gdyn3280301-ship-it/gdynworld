package com.gaodynasty.gdynworld.internal.client.asset;

import java.nio.file.Files;
import java.nio.file.Path;

public final class ToolAssetsCheck {
    public static void main(String[] args) throws Exception {
        var path = Path.of("examples/glb-tool/assets/models");
        try (var tool = new GlbModel(Files.readAllBytes(path.resolve("tech_tool.glb")));
             var orb = new GlbModel(Files.readAllBytes(path.resolve("survey_orb.glb")))) {
            for (int t = 0; t <= 2; t++) {
                tool.sample("Idle", t);
                orb.sample("Idle", t);
                var grip = tool.nodeMatrix("Grip");
                var nozzle = tool.nodeMatrix("Muzzle");
                if (grip.m30()!=0 || grip.m31()!=0 || grip.m32()!=0 ||
                    Math.abs(nozzle.m31()+.11)>1e-5 || Math.abs(nozzle.m32()-.47)>1e-5 ||
                    Math.abs(tool.nodeMatrix("Scanner").m32()-(t==1?.434:.368))>1e-5 ||
                    Math.abs(orb.nodeMatrix("Orb").m31()-(t==1?-.055:0))>1e-5)
                    throw new AssertionError("tool or orb pose at "+t);
            }
        }
        System.out.println("PASS grip origin, muzzle orientation, scanner and orb Idle");
    }
}
