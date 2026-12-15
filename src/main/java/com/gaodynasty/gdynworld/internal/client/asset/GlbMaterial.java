package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.ScriptMaterial;
import com.google.gson.JsonObject;
import java.util.function.IntFunction;

/** Shared glTF material. The per-player override is resolved only while drawing. */
record GlbMaterial(String name, int base, byte[] diffuse, boolean translucent,
                   int emission, double strength, byte[] mask, Surface surface) {
    record Surface(float metal, float rough, float normalScale, float aoStrength,
                   byte[] metallicRoughness, byte[] normal, byte[] occlusion) {}
    static final GlbMaterial DEFAULT=new GlbMaterial("",-1,null,false,0,1,null,null);

    private static float factor(JsonObject obj,String key) {
        if (obj==null || !obj.has(key)) return 1;
        float x=obj.get(key).getAsFloat();
        if (!Float.isFinite(x)) throw new IllegalArgumentException("Invalid material factor");
        return key.equals("scale")?x:Math.clamp(x,0f,1f);
    }

    private static Surface surface(JsonObject source, JsonObject pbr, IntFunction<byte[]> image) {
        var normal=source.getAsJsonObject("normalTexture");
        var ao=source.getAsJsonObject("occlusionTexture");
        if (normal==null && ao==null && (pbr==null || !(pbr.has("metallicFactor")
                || pbr.has("roughnessFactor") || pbr.has("metallicRoughnessTexture")))) return null;
        return new Surface(factor(pbr,"metallicFactor"),factor(pbr,"roughnessFactor"),
                factor(normal,"scale"),factor(ao,"strength"),
                pbr==null?null:texture(pbr,"metallicRoughnessTexture",image),
                texture(source,"normalTexture",image),texture(source,"occlusionTexture",image));
    }

    static GlbMaterial read(JsonObject source, IntFunction<byte[]> image) {
        String name=source.has("name")?source.get("name").getAsString():"";
        boolean blend=source.has("alphaMode") && "BLEND".equals(source.get("alphaMode").getAsString());
        var pbr=source.getAsJsonObject("pbrMetallicRoughness");
        int base=0xffffffff;
        byte[] diffuse=null;
        if (pbr!=null) {
            diffuse=texture(pbr,"baseColorTexture",image);
            if (pbr.has("baseColorFactor")) {
                int alpha=blend?channel(pbr.getAsJsonArray("baseColorFactor").get(3).getAsDouble()):255;
                base=alpha<<24 | rgb(pbr,"baseColorFactor");
            }
        }
        int emission=source.has("emissiveFactor")?rgb(source,"emissiveFactor"):0;
        double strength=1;
        var extensions=source.getAsJsonObject("extensions");
        if (extensions!=null && extensions.has("KHR_materials_emissive_strength")) {
            var ext=extensions.getAsJsonObject("KHR_materials_emissive_strength");
            if (ext.has("emissiveStrength")) strength=ext.get("emissiveStrength").getAsDouble();
            if (!Double.isFinite(strength) || strength<0) throw new IllegalArgumentException("Invalid emissive strength");
        }
        return new GlbMaterial(name,base,diffuse,blend,emission,strength,texture(source,"emissiveTexture",image),
                surface(source,pbr,image));
    }

    private static byte[] texture(JsonObject mat,String key,IntFunction<byte[]> image) {
        var ref=mat.getAsJsonObject(key);
        if (ref==null) return null;
        if (ref.has("texCoord") && ref.get("texCoord").getAsInt()!=0)
            throw new IllegalArgumentException("GLB material requires another UV set");
        return image.apply(ref.get("index").getAsInt());
    }

    private static int channel(double value) { return (int)Math.round(255*Math.clamp(value,0,1)); }

    private static int rgb(JsonObject obj,String key) {
        var factor=obj.getAsJsonArray(key);
        int color=0;
        for (int i=0;i<3;i++) color=color<<8 | channel(Math.pow(factor.get(i).getAsDouble(),1/2.2));
        return color;
    }

    int baseColor(ScriptMaterial style) {
        if (style==null || style.tint()==0xffffff) return base;
        int result=base&0xff000000;
        for(int shift=0;shift<=16;shift+=8)
            result|=(((base>>shift)&255)*((style.tint()>>shift)&255)/255)<<shift;
        return result;
    }

    double intensity(ScriptMaterial style,double seconds) {
        double amount=style!=null && style.strength()>=0?style.strength():strength;
        if(style!=null && style.pulseSeconds()>0) {
            double wave=0.5+0.5*Math.cos(2*Math.PI*seconds/style.pulseSeconds());
            amount*=style.minimum()+(1-style.minimum())*wave;
        }
        return Math.min(amount,32.0);
    }

    int lightColor(ScriptMaterial style,double seconds) {
        return lightColor(style,seconds,intensity(style,seconds));
    }

    int lightColor(ScriptMaterial style,double seconds,double amount) {
        int rgb=emission;
        if (style!=null) {
            if (style.strength()>=0 && rgb==0) rgb=0xffffff;
            if (style.color()>=0) rgb=style.color();
            if (style.rainbowSeconds()>0) {
                double hue=(seconds%style.rainbowSeconds())/style.rainbowSeconds();
                rgb=java.awt.Color.HSBtoRGB((float)hue,1,1)&0xffffff;
            }
        }
        if (rgb==0 || amount==0) return 0;
        // The additive pass writes LDR. Keep some headroom for strengths above one.
        double gain=(1-Math.exp(-amount))*(base>>>24)/255.0;
        int color=0;
        for(int shift=0;shift<=16;shift+=8) color|=((int)Math.round(((rgb>>shift)&255)*gain))<<shift;
        return color==0?0:0xff000000|color;
    }
}
