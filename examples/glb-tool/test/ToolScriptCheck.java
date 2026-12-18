package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.client.*;
import com.gaodynasty.gdynworld.api.render.RenderHooks;
import java.nio.file.*;
import java.util.*;

public final class ToolScriptCheck {
    public static void main(String[] args) throws Exception {
        net.neoforged.fml.ModList.of(List.of(), List.of());
        var parent=ToolScriptCheck.class.getClassLoader();
        var src=new LinkedHashMap<String,String>();
        for(String relative:List.of("glb-tool/client_scripts/ToolPose.java","glb-tool/server_scripts/SurveyTool.java",
                "glb-arm-rig/client_scripts/AimRig.java","glb-arm-rig/client_scripts/AuxArmPose.java","glb-arm-rig/server_scripts/AuxArm.java")) {
            var file=Path.of("examples",relative);
            src.put("local/"+file.getFileName(),Files.readString(file));
        }
        var lib=new ScriptLibrary(false);
        lib.reload(null,parent,src);
        for(String name:List.of("ToolPose","SurveyTool","AuxArmPose","AuxArm")) {
            var entry=lib.byMainClass(name);
            if(entry==null || !entry.errors.isEmpty()) throw new AssertionError(name+" "+(entry==null?"missing":entry.errors));
        }
        var loader=lib.newGeneration(parent);
        var arm=(ClientScript)loader.loadClass("AuxArmPose").getConstructor().newInstance();
        arm.init();
        arm.close();
        var tool=(ClientScript)loader.loadClass("ToolPose").getConstructor().newInstance();
        tool.init();
        assert RenderHooks.HAND_APPEARANCE.active();
        tool.close();
        ClientPlayerModels.purge(c->c.getClassLoader()==loader);
        assert !RenderHooks.HAND_APPEARANCE.active();
        System.out.println("PASS tool and auxiliary arm script compilation, registration and teardown");
    }
}
