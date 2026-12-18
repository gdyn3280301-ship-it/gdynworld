package demo;

import com.gaodynasty.gdynworld.api.physics.PartRay;
import com.gaodynasty.gdynworld.api.physics.SpatialNode;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.UUID;

/** One capture per player and per named control, scoped to the dimension script. */
public final class ScenePointer {
    public static final String CHANNEL="demo:scene_pointer";
    public interface Drag {
        void move(Vec3 local);
        void release();
        void cancel();
    }

    /** Relative drag along a segment. Starting anywhere on the control preserves its initial value. */
    public static final class Slider {
        private final Vec3 start,axis;
        private final double initial;
        public Slider(Vec3 pressed,Vec3 from,Vec3 to,double initial) {
            var delta=to.subtract(from);
            if(!Double.isFinite(delta.lengthSqr()) || delta.lengthSqr()<1e-12 || !Double.isFinite(initial))
                throw new IllegalArgumentException("Invalid track");
            this.start=pressed;
            this.axis=delta.scale(1/delta.lengthSqr());
            this.initial=initial;
        }
        public double value(Vec3 point) {
            return Math.clamp(initial+point.subtract(start).dot(axis),0,1);
        }
    }

    /** Rotation about a local axis. Ignore the dead zone and unwrap across the angle seam. */
    public static final class Dial {
        private final Vec3 center,normal;
        private Vec3 previous;
        private double angle;
        public Dial(Vec3 pressed,Vec3 center,Vec3 axis,double radians) {
            if(!Double.isFinite(axis.lengthSqr()) || axis.lengthSqr()<1e-8 || !Double.isFinite(radians))
                throw new IllegalArgumentException("Invalid dial");
            this.center=center;
            this.normal=axis.normalize();
            angle=radians;
            value(pressed);
        }
        public double value(Vec3 point) {
            var v=point.subtract(center);
            var radial=v.subtract(normal.scale(normal.dot(v)));
            if(radial.lengthSqr()<1e-8) { previous=null; return angle; }
            if(previous!=null) angle+=Math.atan2(normal.dot(previous.cross(radial)),previous.dot(radial));
            previous=radial;
            return angle;
        }
    }

    private record Control(UUID scene,String key,String surface) {}
    private static final class Capture {
        final ServerPlayer player;
        final ItemStack stack;
        final int slot,token;
        final Control control;
        final SpatialNode node;
        final Vec3 point,normal;
        final Drag drag;
        long deadline;
        Capture(ServerPlayer player,int token,Control control,SpatialNode node,PartRay.Hit hit,Drag drag) {
            this.player=player;
            this.slot=player.getInventory().selected;
            this.stack=player.getMainHandItem();
            this.token=token;
            this.control=control;
            this.node=node;
            this.point=hit.localPoint();
            this.normal=node.toLocal(node.worldPosition().add(hit.worldNormal())).normalize();
            this.drag=drag;
            deadline=player.serverLevel().getGameTime()+30;
        }
    }
    private final HashMap<UUID,Capture> active=new HashMap<>();
    private final HashMap<Control,UUID> locks=new HashMap<>();

    void input(SceneObjects objects,ServerPlayer player,ScriptEvents.Data data) {
        handle(objects,player,data);
        if("down".equals(data.str("type"))) {
            var c=active.get(player.getUUID());
            if(c==null || c.token!=data.integer("token")) denied(player,data.integer("token"));
        }
    }

    private static void denied(ServerPlayer p,int token) {
        if(!p.isFakePlayer() && !p.hasDisconnected())
            ScriptEvents.of("demo:scene_cancel").integer("token",token).to(p);
    }

    private void handle(SceneObjects objects,ServerPlayer player,ScriptEvents.Data data) {
        var id=player.getUUID();
        var c=active.get(id);
        int token=data.integer("token");
        String type=data.str("type");
        if(token==0) return;
        if(c!=null) {
            if(c.player!=player || c.token!=token) return;
            switch(type) {
                case "cancel" -> finish(c,false);
                case "up" -> finish(c,update(objects,c,player.serverLevel()));
                case "hold" -> {
                    long now=player.serverLevel().getGameTime();
                    if(now<c.deadline) c.deadline=now+30;
                    else finish(c,false);
                }
            }
            return;
        }
        if(!type.equals("down") || !data.tag().hasUUID("scene")) return;
        // The client identifies its intended control only. All geometry is recomputed here.
        var hit=objects.aim(player);
        if(hit==null || hit.surface()==null || !hit.scene().equals(data.tag().getUUID("scene"))
                || !hit.key().equals(data.str("key")) || !hit.surface().equals(data.str("surface"))) return;
        var target=objects.find(hit.scene());
        if(target==null || !target.active()) return;
        var node=target.stream.node(hit.key());
        var control=new Control(hit.scene(),hit.key(),hit.surface());
        if(node==null || locks.containsKey(control)) return;
        try {
            var drag=target.press(player,hit);
            if(drag==null) return;
            if(!target.active() || node!=target.stream.node(hit.key())) { drag.cancel(); return; }
            active.put(id,new Capture(player,token,control,node,hit,drag));
            locks.put(control,id);
        } catch(RuntimeException ex) { ex.printStackTrace(); }
    }

    void advance(SceneObjects objects,ServerLevel level) {
        if(active.isEmpty()) return;
        // Scripts may close a scene from inside a callback.
        for(var c:active.values().toArray(Capture[]::new))
            if(!update(objects,c,level)) finish(c,false);
    }

    private boolean update(SceneObjects objects,Capture c,ServerLevel level) {
        var p=c.player;
        if(active.get(p.getUUID())!=c || level.getGameTime()>=c.deadline || p.serverLevel()!=level
                || p.isRemoved() || !p.isAlive() || p.isSpectator() || p.hasDisconnected()
                || p.getInventory().selected!=c.slot || p.getMainHandItem()!=c.stack || c.stack.isEmpty()) return false;
        var target=objects.find(c.control.scene);
        if(target==null || !target.active() || target.stream.node(c.control.key)!=c.node) return false;
        try {
            var ray=PartRay.look(p,1);
            var point=ray.plane(c.node,c.point,c.normal);
            if(point==null) return false;
            var blocker=objects.pick(ray);
            if(blocker!=null && (!blocker.scene().equals(c.control.scene) || !blocker.key().equals(c.control.key))
                    && blocker.distanceSquared()+1e-7<p.getEyePosition().distanceToSqr(c.node.toWorld(point))) return false;
            c.drag.move(point);
            return true;
        } catch(RuntimeException ex) {
            ex.printStackTrace();
            return false;
        }
    }

    void cancelObject(SceneObject object) {
        if(!active.isEmpty()) for(var c:active.values().toArray(Capture[]::new))
            if(c.control.scene.equals(object.id())) finish(c,false);
    }

    private void finish(Capture c,boolean commit) {
        if(!active.remove(c.player.getUUID(),c)) return;
        locks.remove(c.control);
        try { if(commit) c.drag.release(); else c.drag.cancel(); }
        catch(RuntimeException ex) { ex.printStackTrace(); }
        if(!commit) denied(c.player,c.token);
    }
}
