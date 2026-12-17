package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.ScriptModel;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

public class MaterialExampleCheck {
    public static void main(String[] args) throws Exception {
        var root = Path.of("examples/glb-materials/assets");
        var field = Class.forName("MaterialMaps").getDeclaredField("WINGS");
        field.setAccessible(true);
        var model = (ScriptModel) field.get(null);
        if (!model.equals(ScriptModel.load(model.save()))) throw new AssertionError("NBT");
        for (var style : model.materials().values()) {
            if (style.maps().size()!=5) throw new AssertionError("channels");
            for (var id : style.maps().values()) {
                var file = root.resolve(id.substring("local:".length())+".png");
                var img = ImageIO.read(file.toFile());
                if (img.getWidth()!=64 || img.getHeight()!=64) throw new AssertionError(file);
            }
        }
        for (String suffix : new String[]{"","_lod1","_lod2"}) {
            var file = root.resolve("models/aurora_painted"+suffix+".glb");
            var mesh = new GlbModel(Files.readAllBytes(file));
            mesh.sample("Soar", .25);
            if (!mesh.nodeMatrix("wing_tip_r").isFinite()) throw new AssertionError(file);
            mesh.close();
        }
        System.out.println("PASS GLB painted wings, all LODs, image references and NBT");
    }
}
