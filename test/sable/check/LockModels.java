package com.gaodynasty.gdynworld.internal.client.asset;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class LockModels {
    public static void check() {
        for(String name:new String[]{"lock_panel","lock_bolt","lock_knob","lock_active"}) {
            try {
                new GlbModel(Files.readAllBytes(Path.of("examples/sable/assets/models/"+name+".glb")));
            } catch(IOException ex) { throw new AssertionError(ex); }
        }
        try {
            var model=new GlbModel(Files.readAllBytes(Path.of("examples/movement/assets/models/deck.glb")));
            var field=GlbModel.class.getDeclaredField("parts");
            field.setAccessible(true);
            assert ((java.util.List<?>)field.get(model)).size()==3 : "Collision meshes rendered";
        } catch(Exception ex) { throw new AssertionError(ex); }
        System.out.println("PASS lock assets and hidden collision meshes");
    }
}
