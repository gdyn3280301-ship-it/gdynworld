package demo;

import com.gaodynasty.gdynworld.api.physics.SpatialNode;
import com.gaodynasty.gdynworld.api.physics.PartRay;
import com.gaodynasty.gdynworld.api.physics.MovingSpaces;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.world.phys.AABB;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.api.script.client.ClientEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Only asset keys registered here are drawable. All visual choices stay client-side. */
public final class RigidSceneView extends ClientScript {
    @FunctionalInterface public interface Visual {
        /** Pose is borrowed for this call. Do not mutate or retain it. */
        void draw(WorldDraw draw,UUID scene,String part,Vec3 point,org.joml.Quaterniondc pose);
    }
    private static final Map<String,Visual> CUSTOM=new HashMap<>();
    /** Register from client script init(). Close the handle from that script's close(). */
    public static AutoCloseable register(String id,Visual visual) {
        if(id.equals("module") || id.equals("orb") || id.length()>128 || !id.matches("[a-zA-Z0-9_./:-]+")
                || CUSTOM.putIfAbsent(id,java.util.Objects.requireNonNull(visual))!=null)
            throw new IllegalArgumentException("Invalid or duplicate visual: "+id);
        return ()->CUSTOM.remove(id,visual);
    }
    private final Map<String,ScriptModel> models=Map.of(
            "orb",ScriptModel.define("demo:sable_orb").glb("local:models/survey_orb").animation("Idle"));
    private final Map<UUID,Scene> scenes=new HashMap<>();
    private final Quaterniond orientation=new Quaterniond();
    private ClientLevel world;
    private final SceneInput input=new SceneInput();
    private SceneOutline.Shape selected;

    static final class Part {
        String visual;
        boolean module;
        final SpatialNode node=new SpatialNode();
        final Quaterniond from=new Quaterniond(), to=new Quaterniond(), blend=new Quaterniond();
        Vec3 start,end;
        long time;
        boolean settled;
        ScriptModel model;
        String key;
        PartRay.Region region;

        void sample(double now) {
            if(end==null || settled) return;
            double t=Math.clamp((now-time)*.5,0,1);
            node.local(t==1?end:start.lerp(end,t),t==1?to:from.slerp(to,t,blend));
            settled=t==1;
        }

        void accept(CompoundTag tag,long now,boolean snap) {
            var point=new Vec3(tag.getDouble("x"),tag.getDouble("y"),tag.getDouble("z"));
            if(end==null || snap || point.distanceToSqr(end)>256) {
                start=point;
                time=now-2;
            } else {
                sample(now);
                start=node.offset();
                node.rotation(from);
                time=now;
            }
            end=point;
            settled=false;
            to.set(tag.getFloat("a"),tag.getFloat("b"),tag.getFloat("c"),tag.getFloat("d")).normalize();
            if(time!=now) from.set(to);
        }
    }

    static final class Scene {
        MovingSpaces.Anchor anchor;
        boolean visible;
        final Part[] parts;
        final UUID id;
        int version;
        long expires;
        Scene(UUID id,int n) {
            this.id=id;
            parts=new Part[n];
            for(int i=0;i<n;i++) parts[i]=new Part();
        }
    }

    private void checkWorld() {
        var level=Minecraft.getInstance().level;
        if(level!=world) { input.reset(); scenes.clear(); world=level; }
    }

    @Override public void init() {
        ClientEvents.on("demo:rigid_scene",this::receive);
        ClientEvents.on("demo:scene_cancel",input::denied);
    }

    private void receive(ScriptEvents.Data event) {
        checkWorld();
        if(world==null || !world.dimension().location().toString().equals(event.str("level"))) return;
        apply(event,world.getGameTime());
    }

    Scene find(UUID id) { return scenes.get(id); }

    void apply(ScriptEvents.Data event,long now) {
        var data=event.tag();
        if(!data.hasUUID("id")) return;
        UUID id=data.getUUID("id");
        if(event.bool("remove")) { scenes.remove(id); return; }
        var updates=data.getList("parts",Tag.TAG_COMPOUND);
        if(updates.isEmpty() || updates.size()>64) return;
        boolean full=event.bool("full");
        int version=event.integer("version");
        Scene scene=find(id);
        if(!full && (scene==null || scene.version!=version)) return;
        if(full) {
            boolean rebuild=scene==null || updates.size()!=scene.parts.length;
            for(int i=0;i<updates.size();i++) {
                var tag=updates.getCompound(i);
                int parent=tag.getInt("p");
                if(tag.getInt("i")!=i || parent< -1 || parent>=updates.size()) return;
                if(!rebuild && scene.parts[i].node.parent()!=(parent<0?null:scene.parts[parent].node)) rebuild=true;
            }
            if(rebuild) {
                if(scene==null && scenes.size()>=256) return;
                var old=scene;
                scene=new Scene(id,updates.size());
                for(int i=0;i<updates.size();i++) {
                    int parent=updates.getCompound(i).getInt("p");
                    if(parent>=0) {
                        try { scene.parts[i].node.reparent(scene.parts[parent].node,false); }
                        catch(IllegalArgumentException cycle) { return; }
                    }
                }
                // Rebase the last visible pose into the new hierarchy before blending the next sample.
                if(old!=null && old.expires>=now) {
                    for(var part:old.parts) part.sample(now);
                    for(int i=0;i<Math.min(old.parts.length,scene.parts.length);i++) {
                        var p=scene.parts[i];
                        if(!updates.getCompound(i).getString("key").equals(old.parts[i].key)) continue;
                        p.key=old.parts[i].key;
                        var prior=old.parts[i].node;
                        int index=updates.getCompound(i).getInt("p");
                        if(index>=old.parts.length) continue;
                        if(index<0) {
                            p.end=prior.worldPosition();
                            prior.worldRotation(p.to);
                        } else {
                            var parent=old.parts[index].node;
                            p.end=parent.toLocal(prior.worldPosition());
                            parent.worldRotation(p.to).invert().mul(prior.worldRotation(p.blend));
                        }
                        p.node.local(p.end,p.to);
                        p.settled=true;
                    }
                    scene.expires=old.expires;
                }
                scenes.put(id,scene);
            }
            scene.version=version;
            scene.anchor=data.contains("anchor") && world!=null?MovingSpaces.Anchor.decode(world,data.getCompound("anchor")):null;
        }
        for(int i=0;i<updates.size();i++) {
            var tag=updates.getCompound(i);
            int index=tag.getInt("i");
            if(index<0 || index>=scene.parts.length) return;
            var part=scene.parts[index];
            boolean changed=full && !tag.getString("key").equals(part.key);
            if(full) {
                part.visual=tag.getString("v");
                part.module="module".equals(part.visual);
                part.model=models.get(part.module?"orb":part.visual);
                part.key=tag.getString("key");
                part.region=part.key.isEmpty()?null:region(tag);
            }
            part.accept(tag,now,scene.expires<now || changed);
        }
        scene.expires=now+45;
    }

    private static PartRay.Region region(CompoundTag tag) {
        if(tag.contains("surfaces")) {
            var patches=tag.getList("surfaces",Tag.TAG_COMPOUND);
            if(patches.isEmpty() || patches.size()>64) return null;
            var all=new java.util.ArrayList<PartRay.Surface>(patches.size());
            try {
                for(int i=0;i<patches.size();i++) {
                    var entry=patches.getCompound(i);
                    var xyz=entry.getLongArray("xyz");
                    if(xyz.length!=9 && xyz.length!=12) return null;
                    var vertices=new Vec3[xyz.length/3];
                    for(int j=0;j<xyz.length;j+=3) vertices[j/3]=new Vec3(
                            Double.longBitsToDouble(xyz[j]),Double.longBitsToDouble(xyz[j+1]),Double.longBitsToDouble(xyz[j+2]));
                    all.add(new PartRay.Surface(entry.getString("id"),vertices));
                }
                return new PartRay.Region(all);
            } catch(IllegalArgumentException invalid) { return null; }
        }
        return !tag.contains("x0")?null:new PartRay.Region(new AABB(
                tag.getDouble("x0"),tag.getDouble("y0"),tag.getDouble("z0"),
                tag.getDouble("x1"),tag.getDouble("y1"),tag.getDouble("z1")));
    }

    @Override public void tick() {
        checkWorld();
        if(world!=null && !scenes.isEmpty()) scenes.values().removeIf(scene->scene.expires<world.getGameTime());
        input.poll(Minecraft.getInstance(),scenes.keySet());
    }

    @Override public void renderStage(WorldDraw.Stage stage,WorldDraw draw) {
        if(stage!=WorldDraw.Stage.ENTITIES || scenes.isEmpty()) return;
        checkWorld();
        if(world==null) return;
        double now=world.getGameTime()+(double)draw.partialTick();
        var mc=Minecraft.getInstance();
        boolean aiming=mc.player!=null && mc.player==mc.getCameraEntity() && mc.screen==null;
        boolean tool=aiming && "demo:assembly_tool".equals(ScriptItem.idOf(mc.player.getMainHandItem()));
        var ray=aiming && (tool || input.enabled(mc) || mc.player.getMainHandItem().is(net.minecraft.world.item.Items.STICK))
                ? PartRay.look(mc.player,draw.partialTick()) : null;
        for(var scene:scenes.values()) {
            scene.visible=scene.anchor==null || scene.anchor.sample(world,scene.parts[0].node,draw.partialTick());
            if(!scene.visible) continue;
            for(int i=scene.anchor==null?0:1;i<scene.parts.length;i++) scene.parts[i].sample(now);
            for(var part:scene.parts) {
                var visual=part.model==null?CUSTOM.get(part.visual):null;
                if(ray!=null && part.region!=null) ray.test(scene.id,part.key,part.node,part.region);
                if(part.model==null && visual==null) continue;
                var pos=part.node.worldPosition();
                if(draw.camera().distanceToSqr(pos)<=96*96) {
                    if(visual!=null) visual.draw(draw,scene.id,part.key,pos,part.node.worldRotation(orientation));
                    else draw.glb(part.model,pos,part.node.worldRotation(orientation));
                }
            }
        }
        input.frame(mc,ray==null?null:ray.hit());
        var focus=input.selection();
        if(focus!=null) {
            var selection=outline(draw,focus);
            if(selection!=null) input.paint(selection);
            return;
        }
        if(ray!=null && ray.hit()!=null && ray.hit().surface()==null) {
            var p=ray.hit().point();
            draw.lineBox(new AABB(p,p).inflate(.035),0xff66ffcc);
            if(tool) {
                var hit=ray.hit();
                var selection=outline(draw,hit);
                if(selection!=null) selection.fill(mc.player.isShiftKeyDown()?0x36ff6947:0x3039e9ee)
                        .corners(.24,mc.player.isShiftKeyDown()?0xffff6947:0xff39e9ee);
                for(var part:scenes.get(hit.scene()).parts) {
                    if(!part.module || !hit.key().equals(part.key)) continue;
                    var face=hit.face();
                    if(face==null) break;
                    var n=Vec3.atLowerCornerOf(face.getNormal());
                    boolean remove=mc.player.isShiftKeyDown();
                    var center=part.node.toWorld(n.scale(remove?0:.5));
                    if(!remove) draw.lineBox(new AABB(center,center).inflate(.12),0xff39e9ee);
                    var marker=part.node.toWorld(n.scale(.25));
                    draw.fillBox(new AABB(marker,marker).inflate(.045),remove?0xffff6947:0xff39e9ee);
                    break;
                }
            }
        }
    }

    private SceneOutline outline(WorldDraw draw,PartRay.Hit hit) {
        var scene=scenes.get(hit.scene());
        if(scene==null || !scene.visible) return null;
        for(var part:scene.parts) if(part.region!=null && hit.key().equals(part.key)) {
            if(selected==null || !selected.matches(part.region,hit)) selected=new SceneOutline.Shape(part.region,hit);
            return selected.draw(draw,part.node,hit);
        }
        return null;
    }

    @Override public void close() { input.reset(); selected=null; scenes.clear(); world=null; }
}
