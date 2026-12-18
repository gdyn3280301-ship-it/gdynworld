package com.gaodynasty.gdynworld.crystaltest;

import com.gaodynasty.gdynworld.api.physics.MovingSpaces;
import com.gaodynasty.gdynworld.internal.script.ClientScriptLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid="gdynworld_crystal_test",value=Dist.CLIENT)
public final class SableClientSmoke {
    @SubscribeEvent
    static void loaded(ClientTickEvent.Post event) {
        if(!Boolean.getBoolean("gdynworld.sableSmoke")) return;
        var client=Minecraft.getInstance();
        if(client.screen instanceof TitleScreen && client.getOverlay()==null) {
            if(!MovingSpaces.available()) throw new AssertionError("Sable projection missing");
            try {
                var sources=new java.util.LinkedHashMap<String,String>();
                try(var files=Files.list(Path.of("scene-test/demo"))) {
                    for(var file:files.filter(f->f.toString().endsWith(".java")).sorted().toList())
                        sources.put("local/demo/"+file.getFileName(),Files.readString(file));
                }
                var loader=new ClientScriptLoader();
                var batch=loader.load(sources,true,true);
                if(batch.errors()!=0 || batch.scripts()==null) throw new AssertionError("Scene compilation failed");
                for(String name:java.util.List.of("demo.RigidSceneView","demo.LockView"))
                    if(batch.scripts().stream().noneMatch(s->s.script().getClass().getName().equals(name)))
                        throw new AssertionError("Missing script "+name);
                for(var loaded:batch.scripts()) loaded.script().init();
                for(var loaded:batch.scripts()) loaded.script().close();
                Files.writeString(Path.of("scene-test/ready.txt"),"ready");
                System.out.println("SABLE_SMOKE scene client script loaded");
            } catch(java.io.IOException e) { throw new AssertionError(e); }
            System.out.println("SABLE_SMOKE client title ready");
            client.stop();
        }
    }
}
