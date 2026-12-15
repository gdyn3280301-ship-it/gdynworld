package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;

/** Standalone regression check, run with assertions enabled on the game classpath. */
public class MaterialCheck {
    public static void main(String[] args) throws Exception {
        var sample=JsonParser.parseString("""
            {"pbrMetallicRoughness":{"metallicFactor":0.7,"roughnessFactor":0.25,
              "metallicRoughnessTexture":{"index":1}},
             "normalTexture":{"index":0,"scale":0.65},"occlusionTexture":{"index":1,"strength":0.8}}
            """).getAsJsonObject();
        byte[][] images={{1},{2}};
        var s=GlbMaterial.read(sample,i->images[i]).surface();
        assert s.metal()==.7f && s.rough()==.25f && s.normalScale()==.65f && s.aoStrength()==.8f;
        assert s.normal()==images[0] && s.metallicRoughness()==images[1] && s.occlusion()==images[1];
        assert GlbMaterial.DEFAULT.surface()==null;
        var source=JsonParser.parseString("""
            {"name":"Lamp","emissiveTexture":{"index":2},"emissiveFactor":[1,0,0],
             "extensions":{"KHR_materials_emissive_strength":{"emissiveStrength":2}}}
            """).getAsJsonObject();
        byte[] mask={42};
        var material=GlbMaterial.read(source,id->{ assert id==2; return mask; });
        assert material.mask()==mask && material.strength()==2;
        assert (material.lightColor(null,0)&0xffffff)==0xdc0000;
        assert GlbMaterial.DEFAULT.lightColor(null,0)==0;

        var base=ScriptModel.define("demo:armor").glb("server:models/armor");
        var first=base.material("Lamp",m->m.rainbow(6).emissive(2)).animation("Idle").scale(2);
        var second=base.material("Lamp",m->m.color(0x00ffff).pulse(4,.2).tint(0x112233));
        assert base.materials().isEmpty();
        assert ScriptModel.load(first.save()).equals(first);
        assert ScriptModel.load(second.save()).equals(second);
        var rgb=first.materials().get("Lamp");
        var cyan=second.materials().get("Lamp");
        assert material.intensity(null,0)==2;
        assert material.intensity(rgb,0)==2;
        assert Math.abs(material.intensity(cyan,2)-.4)<1e-6;
        assert material.lightColor(rgb,0)==material.lightColor(rgb,6);
        assert (material.lightColor(rgb,2)&0xffffff)==0x00dc00;
        assert (material.lightColor(cyan,0)&0xffffff)==0x00dcdc;
        assert (material.lightColor(cyan,2)&255)<(material.lightColor(cyan,0)&255);
        assert material.baseColor(cyan)==0xff112233 && material.baseColor(rgb)==-1;
        assert material.lightColor(base.material("Lamp",m->m.emissive(0)).materials().get("Lamp"),0)==0;
        try { base.material("Lamp",m->m.pulse(Double.NaN,0)); throw new AssertionError(); }
        catch(IllegalArgumentException expected) {}

        var model=new GlbModel(Files.readAllBytes(Path.of("examples/aurora-wings/assets/models/aurora_wings.glb")));
        model.sample("Soar",.5);
        var parts=GlbModel.class.getDeclaredField("parts");
        parts.setAccessible(true);
        int lit=0;
        for(var part:(java.util.List<?>)parts.get(model)) {
            var field=part.getClass().getDeclaredMethod("material");
            field.setAccessible(true);
            var mat=(GlbMaterial)field.invoke(part);
            if(mat.lightColor(null,0)!=0) lit++;
        }
        assert lit==3;
        System.out.println("PASS emission mask, strength, isolation, NBT, RGB, pulse, animated GLB");
    }
}
