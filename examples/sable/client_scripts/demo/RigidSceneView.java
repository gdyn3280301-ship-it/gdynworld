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
    @FunctionalInterface public interface SurfaceVisual {
        void draw(WorldDraw draw,SpatialNode node,PartRay.Region region);
    }
    private static final Map<String,java.util.function.Consumer<SceneOutline>> PREVIEWS=new HashMap<>();
    public static AutoCloseable preview(String visual,java.util.function.Consumer<SceneOutline> painter) {
        if(PREVIEWS.putIfAbsent(visual,java.util.Objects.requireNonNull(painter))!=null) throw new IllegalArgumentException(visual);
        return ()->PREVIEWS.remove(visual,painter);
    }
    private static final Map<String,SurfaceVisual> SURFACES=new HashMap<>();
    public static AutoCloseable surfaces(String id,SurfaceVisual visual) {
        if(CUSTOM.containsKey(id) || id.equals("module") || id.equals("orb") || !id.matches("[a-zA-Z0-9_./:-]{1,128}")
                || SURFACES.putIfAbsent(id,java.util.Objects.requireNonNull(visual))!=null)
            throw new IllegalArgumentException("Invalid or duplicate visual: "+id);
        return ()->SURFACES.remove(id,visual);
    }
    private static final Map<String,Visual> CUSTOM=new HashMap<>();
    /** Register from client script init(). Close the handle from that script's close(). */
    public static AutoCloseable register(String id,Visual visual) {
        if(SURFACES.containsKey(id) || id.equals("module") || id.equals("orb") || id.length()>128 || !id.matches("[a-zA-Z0-9_./:-]+")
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
        int cracks,actions;
        MovingSpaces.Anchor renderAnchor;
        Vec3 renderOffset;
        final SpatialNode rendered=new SpatialNode();
        SpatialNode visualPose(ClientLevel level,float partial) {
            if(renderAnchor==null || !renderAnchor.sample(level,rendered,partial)) return node;
            return rendered.local(rendered.toWorld(renderOffset),rendered.worldRotation(new Quaterniond()));
        }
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
        long collider;
        boolean selectable;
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
        if(level!=world) { clicks.clear(); pressed=scenePress=false; held=null; input.reset(); scenes.clear(); world=level; }
    }

    private int nextToken;
    private final java.util.Map<Integer,Pending> clicks=new HashMap<>();
    private static final class Pending {
        final net.minecraft.world.InteractionHand hand;
        final net.minecraft.world.item.ItemStack stack;
        final long expires;
        final UUID scene;
        MovingSpaces.Anchor cell;
        Vec3 point;
        Pending(Minecraft mc,net.minecraft.world.InteractionHand hand,UUID scene) {
            this.hand=hand;
            this.scene=scene;
            stack=mc.player.getItemInHand(hand).copy();
            expires=mc.level.getGameTime()+20;
        }
    }
    private void ready(ScriptEvents.Data data) {
        checkWorld();
        var click=clicks.get(data.integer("token"));
        if(click==null || world==null) return;
        click.cell=MovingSpaces.Anchor.decode(world,data.tag().getCompound("cell"));
        click.point=data.vec("point");
    }
    // Wait for the native plot chunk before predicting a use. Never replay against terrain.
    private boolean process(Minecraft mc,Pending click) {
        if(world==null || world.getGameTime()>click.expires || !scenes.containsKey(click.scene)
                || mc.player==null || mc.gameMode==null || mc.screen!=null || mc.player.isSpectator()) return true;
        var stack=mc.player.getItemInHand(click.hand);
        if(!net.minecraft.world.item.ItemStack.isSameItemSameComponents(click.stack,stack)) return true;
        if(click.cell==null || !click.cell.supported(world)) return false;
        var pos=click.cell.block();
        if(click.cell.space()==null || !click.cell.equals(MovingSpaces.anchor(world,pos))) return false;
        if(click.point.distanceToSqr(Vec3.atCenterOf(pos))>.751 || !world.getBlockState(pos.above()).canBeReplaced()) return true;
        var point=MovingSpaces.worldPosition(world,click.point);
        double range=mc.player.blockInteractionRange()+.25;
        if(mc.player.getEyePosition().distanceToSqr(point)>range*range) return true;
        var hit=new net.minecraft.world.phys.BlockHitResult(click.point,net.minecraft.core.Direction.UP,pos,false);
        int count=stack.getCount();
        var result=mc.gameMode.useItemOn(mc.player,click.hand,hit);
        if(result.consumesAction() && result.shouldSwing()) {
            mc.player.swing(click.hand);
            if(!stack.isEmpty() && (count!=stack.getCount() || mc.gameMode.hasInfiniteItems()))
                mc.gameRenderer.itemInHandRenderer.itemUsed(click.hand);
        }
        return true;
    }

    private PartRay.Hit held;
    private long repeat;
    // One press belongs to vanilla or to exactly one scene part, even after that target disappears.
    private boolean pressed,scenePress;
    private final java.util.function.Consumer<net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered> attack=e->{
        if(scenes.isEmpty()) return;
        checkWorld();
        var mc=Minecraft.getInstance();
        if(mc.player==null || mc.player!=mc.getCameraEntity() || mc.screen!=null || mc.player.isSpectator()) return;
        boolean build=e.isUseItem() && mc.player.getItemInHand(e.getHand()).getItem() instanceof net.minecraft.world.item.BlockItem;
        if(!build && !e.isAttack() && !e.isPickBlock()) return;
        if(e.isAttack()) {
            if(pressed) {
                if(scenePress || mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult target
                        && mc.level.getBlockState(target.getBlockPos()).is(
                            com.gaodynasty.gdynworld.api.script.BlockScript.blockOf("demo:deck_support"))) {
                    e.setCanceled(true);
                    e.setSwingHand(false);
                }
                return;
            }
            pressed=true;
            if(mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult block
                    && block.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK) {
                var pos=block.getBlockPos();
                var space=MovingSpaces.anchor(mc.level,pos).space();
                if(space!=null && !mc.level.getBlockState(pos).isAir())
                    for(var scene:scenes.values()) for(var part:scene.parts)
                        if(part.renderAnchor!=null && space.equals(part.renderAnchor.space())
                                && pos.getY()!=part.renderAnchor.block().getY()) return;
            }
        }
        var ray=build?PartRay.lookBlock(mc.player,1):PartRay.look(mc.player,1);
        for(var scene:scenes.values()) if(scene.visible)
            for(var part:scene.parts) if(part.region!=null) ray.test(scene.id,part.key,part.node,part.region);
        var hit=ray.hit();
        if(hit==null) return;
        int flag=build?8:e.isPickBlock()?4:2;
        for(var part:scenes.get(hit.scene()).parts) if((part.actions&flag)!=0 && hit.key().equals(part.key)) {
            e.setCanceled(true);
            e.setSwingHand(false);
            if(build) {
                if(clicks.size()>=8) return;
                int token=++nextToken;
                clicks.put(token,new Pending(mc,e.getHand(),hit.scene()));
                var data=ScriptEvents.of("demo:scene_strike").integer("token",token).str("key",hit.key()).bool("build",true)
                        .bool("offhand",e.getHand()==net.minecraft.world.InteractionHand.OFF_HAND)
                        .str("surface",hit.surface()==null?"":hit.surface());
                data.tag().putUUID("scene",hit.scene());
                ClientEvents.toServer(data);
            } else if(e.isAttack()) {
                if(mc.gameMode!=null && mc.gameMode.isDestroying()) mc.gameMode.stopDestroyBlock();
                scenePress=true;
                held=hit;
                repeat=mc.level.getGameTime()+5;
                e.setSwingHand(true);
                request(hit,false);
            } else request(hit,true);
            return;
        }
    };

    private void request(PartRay.Hit hit,boolean pick) {
        var data=ScriptEvents.of("demo:scene_strike").str("key",hit.key()).bool("pick",pick);
        data.tag().putUUID("scene",hit.scene());
        ClientEvents.toServer(data);
    }

    @Override public void init() {
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered.class,attack);
        ClientEvents.on("demo:use_surface",this::ready);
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
            scene.selectable=false;
            scene.collider=data.getLong("collider");
            scene.anchor=data.contains("anchor") && world!=null?MovingSpaces.Anchor.decode(world,data.getCompound("anchor")):null;
        }
        for(int i=0;i<updates.size();i++) {
            var tag=updates.getCompound(i);
            int index=tag.getInt("i");
            if(index<0 || index>=scene.parts.length) return;
            var part=scene.parts[index];
            boolean changed=full && !tag.getString("key").equals(part.key);
            if(full) {
                part.cracks=tag.getInt("cracks");
                part.actions=tag.getInt("actions");
                scene.selectable|=(part.actions&1)!=0;
                part.visual=tag.getString("v");
                var frame=tag.getCompound("frame");
                part.renderAnchor=world!=null && frame.contains("anchor")?MovingSpaces.Anchor.decode(world,frame.getCompound("anchor")):null;
                if(part.renderAnchor!=null) part.renderOffset=new Vec3(frame.getDouble("x"),frame.getDouble("y"),frame.getDouble("z"));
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

    private void endMining() {
        if(held!=null && world!=null && Minecraft.getInstance().player!=null)
            ClientEvents.toServer(ScriptEvents.of("demo:scene_strike").bool("stop",true));
        held=null;
    }
    @Override public void tick() {
        checkWorld();
        if(world!=null && !scenes.isEmpty()) scenes.values().removeIf(scene->scene.expires<world.getGameTime());
        var mc=Minecraft.getInstance();
        if(!clicks.isEmpty()) clicks.values().removeIf(click->process(mc,click));
        input.poll(mc,scenes.keySet());
        if(!mc.options.keyAttack.isDown()) { pressed=scenePress=false; endMining(); }
        if(held==null) return;
        if(world==null || mc.player==null || mc.screen!=null || mc.player!=mc.getCameraEntity()
                || !mc.options.keyAttack.isDown() || !mc.isWindowActive()) { endMining(); return; }
        if(world.getGameTime()<repeat || mc.player.isCreative()) return;
        var ray=PartRay.look(mc.player,1);
        for(var scene:scenes.values()) if(scene.visible)
            for(var part:scene.parts) if(part.region!=null) ray.test(scene.id,part.key,part.node,part.region);
        var hit=ray.hit();
        if(hit==null || !hit.scene().equals(held.scene()) || !hit.key().equals(held.key())) { endMining(); return; }
        repeat=world.getGameTime()+5;
        request(hit,false);
        mc.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
    }

    @Override public void renderStage(WorldDraw.Stage stage,WorldDraw draw) {
        if(stage!=WorldDraw.Stage.ENTITIES || scenes.isEmpty()) return;
        checkWorld();
        if(world==null) return;
        double now=world.getGameTime()+(double)draw.partialTick();
        var mc=Minecraft.getInstance();
        boolean aiming=mc.player!=null && mc.player==mc.getCameraEntity() && mc.screen==null;
        boolean tool=aiming && "demo:assembly_tool".equals(ScriptItem.idOf(mc.player.getMainHandItem()));
        boolean placing=aiming && !tool && (mc.player.getMainHandItem().getItem() instanceof net.minecraft.world.item.BlockItem
                || mc.player.getOffhandItem().getItem() instanceof net.minecraft.world.item.BlockItem);
        boolean ordinary=false;
        if(aiming) for(var scene:scenes.values()) if(scene.selectable) { ordinary=true; break; }
        var ray=aiming && (ordinary || tool || input.enabled(mc) || mc.player.getMainHandItem().is(net.minecraft.world.item.Items.STICK))
                ? (placing?PartRay.lookBlock(mc.player,draw.partialTick()):PartRay.look(mc.player,draw.partialTick())) : null;
        for(var scene:scenes.values()) {
            scene.visible=scene.anchor==null || scene.anchor.sample(world,scene.parts[0].node,draw.partialTick());
            if(scene.collider!=0) {
                var pose=com.gaodynasty.gdynworld.api.physics.Colliders.sample(world,scene.collider,draw.partialTick());
                scene.visible=pose!=null;
                if(scene.visible) scene.parts[0].node.local(pose.position(),pose.rotation());
            }
            if(!scene.visible) continue;
            for(int i=scene.anchor==null && scene.collider==0?0:1;i<scene.parts.length;i++) scene.parts[i].sample(now);
            for(var part:scene.parts) {
                var visual=part.model==null?CUSTOM.get(part.visual):null;
                if(ray!=null && part.region!=null) ray.test(scene.id,part.key,part.node,part.region);
                var surface=part.region==null?null:SURFACES.get(part.visual);
                if(part.model==null && visual==null && surface==null) continue;
                var pos=part.node.worldPosition();
                if(draw.camera().distanceToSqr(pos)<=96*96) {
                    if(surface!=null) surface.draw(draw,part.visualPose(world,draw.partialTick()),part.region);
                    else if(visual!=null) visual.draw(draw,scene.id,part.key,pos,part.node.worldRotation(orientation));
                    else draw.glb(part.model,pos,part.node.worldRotation(orientation));
                    if(part.cracks>0 && part.region!=null) cracks(draw,part);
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
        if(ordinary && !tool && ray!=null && ray.hit()!=null) {
            var hit=ray.hit();
            for(var part:scenes.get(hit.scene()).parts) if(hit.key().equals(part.key) && (part.actions&1)!=0) {
                var selected=outline(draw,hit);
                if(selected!=null) {
                    var preview=PREVIEWS.get(part.visual);
                    if(preview!=null && (part.actions&8)!=0 && placing)
                        preview.accept(selected);
                    else selected.outline(0xb518202b);
                }
                return;
            }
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

    private static void cracks(WorldDraw draw,Part part) {
        for(var patch:part.region.surfaces()) {
            var v=patch.vertices();
            var a=v.getFirst();
            var u=v.get(1).subtract(a);
            var w=v.getLast().subtract(a);
            a=a.add(u.cross(w).normalize().scale(.004));
            var prev=part.node.toWorld(a.add(u.scale(.28)).add(w.scale(.1)));
            for(int i=1;i<=part.cracks*2;i++) {
                var next=part.node.toWorld(a.add(u.scale(.28+i*.07+(i%2)*.14)).add(w.scale(.1+i*.13)));
                draw.line(prev,next,0xff301c24);
                prev=next;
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

    @Override public void close() {
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(attack);
        clicks.clear(); pressed=scenePress=false; held=null; input.reset(); selected=null; scenes.clear(); world=null; }
}
