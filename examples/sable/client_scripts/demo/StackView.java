package demo;

import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import java.util.ArrayList;

/** Debug appearance uses the exact pick patches. Can be replaced with a GLB per key. */
public final class StackView extends ClientScript {
    private final ArrayList<AutoCloseable> bindings=new ArrayList<>();
    @Override public void init() {
        bind("deck",0xff387293,0xff25425d);
        bind("wing",0xffadc0cf,0xff51657c);
        bind("engine",0xffe98253,0xff833d33);
        bind("rack",0xff6be1cf,0xff2b8985);
        bind("insert",0xffeaa456,0xffad552d);
        bind("cap",0xfff6d87a,0xffb78837);
        bindings.add(RigidSceneView.preview("stack_deck",s->{
            var point=s.hit().localPoint();
            if("mount".equals(s.hit().surface()))
                s.cell(Math.clamp(Math.floor(point.x+.5),-1,1),.16,point.z<0?-.5:.5,0xffbfffe9);
            else s.outline(0xffff835d);
        }));
        bindings.add(RigidSceneView.preview("stack_cap",s->{
            if("grid".equals(s.hit().surface())) s.cell(0,.15,0,0xffbfffe9);
            else s.outline(0xffff835d);
        }));
        bindings.add(SceneInput.highlight("demo:stack_tool",s->{
            int color=switch(s.hit().surface()==null?"":s.hit().surface()) {
                case "mount","slot","stack","grid" -> 0xffbfffe9;
                default -> 0xffff835d;
            };
            if(net.minecraft.client.Minecraft.getInstance().player.isShiftKeyDown()) color=0xffff594d;
            s.outline(color);
        }));
    }
    private void bind(String key,int top,int side) {
        bindings.add(RigidSceneView.surfaces("stack_"+key,(draw,node,region)->{
            for(var patch:region.surfaces()) {
                var v=patch.vertices();
                int color=switch(patch.name()) {
                    case "wall","bottom" -> side;
                    case "slot" -> 0xff134951;
                    default -> top;
                };
                draw.quad(node.toWorld(v.get(0)),node.toWorld(v.get(1)),node.toWorld(v.get(2)),node.toWorld(v.get(3)),color);
            }
        }));
    }
    @Override public void close() {
        for(var binding:bindings) {
            try { binding.close(); } catch(Exception ex) { ex.printStackTrace(); }
        }
        bindings.clear();
    }
}
