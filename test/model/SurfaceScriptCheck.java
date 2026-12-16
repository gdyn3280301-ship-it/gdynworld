package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;

/** Run with the engine classpath, without precompiled examples on the parent loader. */
public final class SurfaceScriptCheck {
    public static void main(String[] args) throws Exception {
        net.neoforged.fml.ModList.of(java.util.List.of(),java.util.List.of());
        var parent = SurfaceScriptCheck.class.getClassLoader();
        var sources = new HashMap<String,String>();
        for (String example : new String[]{"surface-passes","adaptive-glow","scene-inputs","temporal"}) {
            Path root = Path.of("examples",example,"client_scripts");
            try (var walk = Files.walk(root)) {
                for (Path file : walk.filter(p -> p.toString().endsWith(".java")).toList())
                    sources.put(root.relativize(file).toString().replace((char)92,'/'), Files.readString(file));
            }
        }
        var lib = new ScriptLibrary(false);
        lib.reload(null,parent,sources);
        for (var file : sources.keySet()) {
            var entry = lib.byMainClass(file.replace('/','.').replace(".java",""));
            if (!entry.errors.isEmpty()) throw new AssertionError(entry.errors);
        }
        var loader = lib.newGeneration(parent);
        var spec = loader.loadClass("visuals.TargetSpec");
        var format = loader.loadClass("visuals.TargetSpec$Format");
        var layout = spec.getMethod("scale",float.class,format).invoke(null,.5f,format.getField("RGBA16F").get(null));
        var bytes = spec.getMethod("bytes",int.class,int.class,boolean.class,boolean.class);
        assert bytes.invoke(layout,31,25,false,true).equals(16L*13*8*2);
        var inputs=loader.loadClass("visuals.SceneInputs");
        var stage=loader.loadClass("visuals.SceneInputs$Stage");
        var channel=loader.loadClass("visuals.SceneInputs$Input");
        var request=java.lang.reflect.Array.newInstance(channel,1);
        java.lang.reflect.Array.set(request,0,channel.getField("SUN_SHADOW").get(null));
        var at=inputs.getMethod("at",stage,request.getClass());
        try {
            at.invoke(null,stage.getField("SOLID").get(null),request);
            throw new AssertionError("Early shadow must be rejected");
        } catch (java.lang.reflect.InvocationTargetException ex) {
            assert ex.getCause() instanceof IllegalArgumentException;
        }
        var look=(com.gaodynasty.gdynworld.api.script.Shaders.Look)
                at.invoke(null,stage.getField("BEFORE_TONE").get(null),request);
        var markers=com.gaodynasty.gdynworld.api.script.Shaders.uniformsOf(look);
        assert markers.get("PostStage")[0]==8 && markers.containsKey("ShadowInput");
        var custom=inputs.getMethod("directional",stage,net.minecraft.world.phys.Vec3.class,float.class);
        var customLook=(com.gaodynasty.gdynworld.api.script.Shaders.Look)custom.invoke(null,
                stage.getField("BEFORE_TONE").get(null),new net.minecraft.world.phys.Vec3(0,-5,0),24f);
        var values=com.gaodynasty.gdynworld.api.script.Shaders.uniformsOf(customLook).get("ShadowVector");
        assert java.util.Arrays.equals(values,new float[]{0,-1,0,24});
        var temporal=(ClientScript)loader.loadClass("TemporalStudy").getConstructor().newInstance();
        temporal.engineBindParts();
        temporal.engineClose();
        var pyramid=loader.loadClass("visuals.DepthPyramid");
        var chain=pyramid.getConstructor(String.class,int.class).newInstance("test:hiz",5);
        assert pyramid.getMethod("level",int.class).invoke(chain,5).equals("test:hiz/5");
        var trackClass=loader.loadClass("visuals.MotionTrack");
        var track=trackClass.getConstructor().newInstance();
        var frameType=com.gaodynasty.gdynworld.api.render.SceneFrame.class;
        var vector=net.minecraft.world.phys.Vec3.class;
        var update=trackClass.getMethod("update",frameType,frameType,vector,double.class);
        var first=camera(0);
        var second=camera(.125);
        var point=new net.minecraft.world.phys.Vec3(.2,0,0);
        assert update.invoke(track,first,null,point,1)==null;
        var otherTrack=trackClass.getConstructor().newInstance();
        assert update.invoke(otherTrack,second,first,point,1)==null;
        var motion=update.invoke(track,second,first,point.add(.25,0,0),1);
        assert motion!=null && motion==update.invoke(track,second,first,point,1);
        var delta=(net.minecraft.world.phys.Vec3)motion.getClass().getMethod("deltaUvDepth").invoke(motion);
        assert Math.abs(delta.x-.0625)<1e-6;
        assert update.invoke(track,camera(0),second,point.add(20,0,0),1)==null;
        assert update.invoke(track,camera(0),first,point.add(20,0,0),1)==null;
        System.out.println("PASS tracked object translation, camera compensation, duplicate samples, cuts and gaps");
        var study = (ClientScript)loader.loadClass("SceneStudy").getConstructor().newInstance();
        study.engineBindParts();
        study.engineClose();
        var demo = loader.loadClass("AdaptiveGlow");
        var instance = (ClientScript)demo.getConstructor().newInstance();
        instance.engineBindParts();
        instance.engineClose();
        var group = loader.loadClass("visuals.PassGroup");
        var other = group.getConstructor().newInstance();
        sources.compute("visuals/TargetSpec.java",(k,v) -> v.replace("Invalid target size","Invalid output size"));
        var dirty = lib.reload(null,parent,sources);
        assert dirty.contains("server:AdaptiveGlow") && !dirty.contains("server:visuals/PassGroup") : dirty;
        assert lib.entries().values().stream().allMatch(e -> e.errors.isEmpty());
        var updated = lib.newGeneration(parent);
        assert updated.loadClass("visuals.TargetSpec") != spec;
        assert updated.loadClass("AdaptiveGlow") != demo;
        // Client generations replace only affected classes (batch 71); unrelated ones stay the same class.
        assert updated.loadClass("visuals.PassGroup") == group;
        ((AutoCloseable)other).close();
        sources.compute("visuals/SceneInputs.java",(k,v)->v.replace(" unavailable at "," not ready at "));
        var changed=lib.reload(null,parent,sources);
        assert changed.contains("server:SceneStudy") && !changed.contains("server:AdaptiveGlow") : changed;
        assert lib.entries().values().stream().allMatch(e -> e.errors.isEmpty());
        lib.newGeneration(parent);
        sources.compute("visuals/TemporalPass.java",(k,v)->v.replace("Invalid weight","Bad weight"));
        var change=lib.reload(null,parent,sources);
        assert change.contains("server:TemporalStudy") && !change.contains("server:SceneStudy") : change;
        assert lib.entries().values().stream().allMatch(e -> e.errors.isEmpty());
        System.out.println("PASS temporal component binding, pyramid levels and incremental reload");
        System.out.println("PASS stage markers, early shadow rejection and SceneStudy reload");
        System.out.println("PASS ECJ surface API, estimate, binding, dependent refresh and unrelated source cache");
    }

    private static com.gaodynasty.gdynworld.api.render.SceneFrame camera(double x) {
        var id=new org.joml.Matrix4f();
        return new com.gaodynasty.gdynworld.api.render.SceneFrame(new net.minecraft.world.phys.Vec3(x,0,0),
                net.minecraft.world.phys.Vec3.ZERO,100,100,0,0,0,0,false,id,id,id,id);
    }
}
