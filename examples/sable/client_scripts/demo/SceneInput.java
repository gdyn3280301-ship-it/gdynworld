package demo;

import com.gaodynasty.gdynworld.api.physics.PartRay;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import com.gaodynasty.gdynworld.api.script.client.ClientEvents;
import net.minecraft.client.Minecraft;

import java.util.HashMap;
import java.util.Objects;
import java.util.UUID;

/** Client hover feedback is local. Press messages carry no position, state or slider value. */
public final class SceneInput {
    public interface Listener {
        default boolean interactive() { return true; }
        default void enter(PartRay.Hit hit) {}
        default void leave(PartRay.Hit hit) {}
        default void hover(PartRay.Hit hit) {}
        default void paint(SceneOutline selection,boolean captured) {
            selection.outline(captured?0xffffc457:0xff65e4dc);
        }
    }
    private static final HashMap<String,Listener> listeners=new HashMap<>();
    /** Visual-only binding. It does not send pointer events or change vanilla input. */
    public static AutoCloseable highlight(String tool,java.util.function.Consumer<SceneOutline> painter) {
        Objects.requireNonNull(painter);
        return bind(tool,new Listener() {
            @Override public boolean interactive() { return false; }
            @Override public void paint(SceneOutline selection,boolean captured) { painter.accept(selection); }
        });
    }
    public static AutoCloseable bind(String tool,Listener listener) {
        if(listeners.putIfAbsent(tool,Objects.requireNonNull(listener))!=null)
            throw new IllegalArgumentException("Duplicate pointer binding: "+tool);
        return ()->listeners.remove(tool,listener);
    }

    private Listener listener;
    private PartRay.Hit hover,captured;
    private boolean down;
    private int token,slot;
    private long heartbeat;

    private Listener current(Minecraft mc) {
        if(mc.player==null || mc.level==null || mc.screen!=null || mc.player!=mc.getCameraEntity()
                || !mc.player.isAlive() || mc.player.isSpectator() || !mc.isWindowActive()) return null;
        var current=listeners.get(ScriptItem.idOf(mc.player.getMainHandItem()));
        return current!=null && current.interactive() && mc.player.isShiftKeyDown()?null:current;
    }

    boolean enabled(Minecraft mc) { return current(mc)!=null; }

    private void send(String type) {
        var event=ScriptEvents.of("demo:scene_pointer").integer("token",token).str("type",type);
        if(type.equals("down")) {
            event.tag().putUUID("scene",captured.scene());
            event.str("key",captured.key()).str("surface",captured.surface());
        }
        ClientEvents.toServer(event);
    }

    private static boolean same(PartRay.Hit a,PartRay.Hit b) {
        return a==b || a!=null && b!=null && a.scene().equals(b.scene())
                && a.key().equals(b.key()) && Objects.equals(a.surface(),b.surface());
    }
    private void focus(PartRay.Hit next) {
        if(!same(hover,next)) {
            if(hover!=null) listener.leave(hover);
            if(next!=null) listener.enter(next);
        }
        hover=next;
        if(next!=null) listener.hover(next);
    }

    void frame(Minecraft mc,PartRay.Hit hit) {
        var binding=current(mc);
        if(binding!=listener) { reset(); listener=binding; }
        if(listener==null) return;
        boolean pressed=mc.options.keyUse.isDown();
        if(captured!=null && !pressed) { send("up"); captured=null; }
        if(captured==null) {
            focus(hit);
            if(pressed && !down && listener.interactive() && hover!=null && hover.surface()!=null) {
                captured=hover;
                if(++token==0) token++;
                slot=mc.player.getInventory().selected;
                heartbeat=mc.level.getGameTime()+5;
                send("down");
            }
        }
        down=pressed;
    }

    PartRay.Hit selection() { return hover; }
    void denied(ScriptEvents.Data data) {
        if(captured!=null && token==data.integer("token")) captured=null;
    }
    void paint(SceneOutline outline) {
        if(listener!=null && hover!=null) listener.paint(outline,captured!=null);
    }

    void poll(Minecraft mc,java.util.Set<UUID> visible) {
        if(listener==null) return;
        if(current(mc)!=listener || (hover!=null && !visible.contains(hover.scene()))
                || (captured!=null && slot!=mc.player.getInventory().selected)) { reset(); return; }
        if(captured!=null) {
            if(!mc.options.keyUse.isDown()) { send("up"); captured=null; down=false; }
            else if(mc.level.getGameTime()>=heartbeat) {
                send("hold");
                heartbeat=mc.level.getGameTime()+5;
            }
        }
    }

    void reset() {
        if(captured!=null) send("cancel");
        captured=null;
        focus(null);
        listener=null;
        down=false;
    }
}
