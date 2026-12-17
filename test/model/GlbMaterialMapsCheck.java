package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.ScriptMaterial;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.internal.asset.AssetSync;
import net.minecraft.resources.ResourceLocation;
import java.nio.ByteBuffer;
import java.util.*;
import static com.gaodynasty.gdynworld.api.script.ScriptMaterial.Channel.*;

/** Run standalone with -ea. No active Minecraft world needed. */
public final class GlbMaterialMapsCheck {
    @SuppressWarnings("unchecked")
    private static <T> T cache(String name) throws Exception {
        var field=ClientAssets.class.getDeclaredField(name);
        field.setAccessible(true);
        return (T)field.get(null);
    }

    public static void main(String[] args) throws Exception {
        var mods=net.neoforged.fml.ModList.of(java.util.List.of(),java.util.List.of());
        var init=mods.getClass().getDeclaredMethod("setLoadedMods",java.util.List.class);
        init.setAccessible(true);
        init.invoke(mods,java.util.List.of());
        var def=ScriptModel.define("demo:surface")
            .material("Crystal",m->m.albedo("server:paint.png").emissive(2)
                .normal("minecraft:block/stone").emissionMap("server:glow")
                .metallicRoughness("server:orm").occlusion("server:orm"))
            .material("Second",m->m.tint(0x555555));
        assert ScriptModel.load(def.save()).equals(def);
        var style=def.materials().get("Crystal");
        assert style.maps().size()==5 && style.maps().get(OCCLUSION).equals(style.maps().get(METALLIC_ROUGHNESS));
        assert ClientAssets.materialMap(def.materials().get("Second"),ALBEDO)==null;
        assert ClientAssets.materialMap(style,NORMAL).toString().equals("minecraft:textures/block/stone.png");
        assert ClientAssets.materialMap(style,ALBEDO)==null;
        for(String bad:List.of("server:../bad","https://bad","server:/absolute","bad","file:///tmp/a")) {
            try { new ScriptMaterial.Builder().albedo(bad).build(); throw new AssertionError(bad); }
            catch(IllegalArgumentException expected) {}
        }
        assert AssetSync.limit("x.glb")==16*1024*1024;
        assert AssetSync.limit("x.png")==4*1024*1024;
        assert AssetSync.limit("x.ogg")==960*1024;
        var header=ByteBuffer.allocate(33).putLong(0x89504e470d0a1a0aL).putInt(13).putInt(0x49484452);
        assert AssetSync.validPng(header.putInt(2048).putInt(2048).array());
        assert !AssetSync.validPng(header.putInt(16,2049).array());
        assert !AssetSync.validPng(new byte[4]);

        String path="server/paint.png", hash="a".repeat(40);
        Map<String,ResourceLocation> textures=cache("TEXTURES");
        Set<String> pending=cache("PENDING");
        Map<String,ByteBuffer> incoming=cache("INCOMING");
        Map<String,byte[]> data=cache("DATA");
        ClientAssets.onIndex(List.of(new AssetSync.Entry(path,hash)),true);
        var red=ResourceLocation.parse("test:red");
        textures.put(hash,red);
        assert ClientAssets.materialMap(style,ALBEDO).equals(red);
        textures.remove(hash); // Never release a synthetic texture through Minecraft.
        hash="b".repeat(40);
        // Full index exercises replacement without scheduling live Minecraft atlas work.
        ClientAssets.onIndex(List.of(new AssetSync.Entry(path,hash)),true);
        var blue=ResourceLocation.parse("test:blue");
        textures.put(hash,blue);
        assert ClientAssets.materialMap(style,ALBEDO).equals(blue);
        textures.remove(hash);
        pending.add(hash);
        ClientAssets.onData(path,hash,0,AssetSync.MAX_PNG+1,new byte[AssetSync.MAX_BYTES]);
        assert !pending.contains(hash) && incoming.isEmpty() && data.isEmpty();
        pending.add(hash);
        ClientAssets.onData(path,hash,AssetSync.MAX_BYTES,AssetSync.MAX_BYTES+1,new byte[1]);
        assert !pending.contains(hash) && incoming.isEmpty() && data.isEmpty();
        ClientAssets.onIndex(List.of(),true);
        assert ClientAssets.materialMap(style,ALBEDO)==null;
        System.out.println("PASS material NBT, channels, resource IDs, hash replacement, PNG size and chunk rejection");
    }
}
