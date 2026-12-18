package demo;

import com.gaodynasty.gdynworld.api.physics.PartRay;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import java.util.ArrayList;
import java.util.UUID;

public final class LockView extends ClientScript implements SceneInput.Listener {
    private final ArrayList<AutoCloseable> bindings=new ArrayList<>();
    private final ScriptModel panel=model("lock_panel"),bolt=model("lock_bolt"),
            knob=model("lock_knob"),active=model("lock_active");
    private UUID scene;
    private String selected;

    private static ScriptModel model(String name) {
        return ScriptModel.define("demo:"+name).glb("local:models/"+name);
    }
    @Override public void init() {
        bindings.add(SceneInput.bind("demo:lock_tool",this));
        bindings.add(RigidSceneView.register("lock_panel",(draw,id,key,p,q)->draw.glb(panel,p,q)));
        bindings.add(RigidSceneView.register("lock_bolt",(draw,id,key,p,q)->draw.glb(bolt,p,q)));
        bindings.add(RigidSceneView.register("lock_knob",(draw,id,key,p,q)->
                draw.glb(id.equals(scene) && key.equals(selected)?active:knob,p,q)));
    }
    @Override public void enter(PartRay.Hit hit) {
        if(hit.key().equals("lock")) { scene=hit.scene(); selected=hit.surface(); }
    }
    @Override public void leave(PartRay.Hit hit) { scene=null; selected=null; }
    @Override public void paint(SceneOutline selection,boolean captured) {
        if(selected==null) return;
        if(selected.equals("case")) {
            selection.corners(.12,0xff93adbd);
        } else if(captured) {
            selection.fill(0x32ffba44).outline(0xffffc457);
        } else {
            selection.fill(0x263be0cf).corners(.22,0xff66f7e9).marker(.007,0xffffffff);
        }
    }
    @Override public void close() {
        for(var binding:bindings) {
            try { binding.close(); } catch(Exception ex) { ex.printStackTrace(); }
        }
        bindings.clear();
        scene=null;
        selected=null;
    }
}
