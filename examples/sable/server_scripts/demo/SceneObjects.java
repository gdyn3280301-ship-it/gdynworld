package demo;

import com.gaodynasty.gdynworld.api.script.DimensionScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.core.BlockPos;
import com.gaodynasty.gdynworld.api.physics.MovingSpaces;
import com.gaodynasty.gdynworld.api.physics.PartRay;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.UUID;

/** One registry per loaded dimension. Only the server thread accesses it. */
@Script(defaultOn=true)
public final class SceneObjects extends DimensionScript {
    private static final IdentityHashMap<ServerLevel,SceneObjects> HOSTS=new IdentityHashMap<>();
    private final LinkedHashMap<UUID,SceneObject> live=new LinkedHashMap<>();
    private final ArrayList<SceneObject> ticking=new ArrayList<>();
    private final ScenePointer pointer=new ScenePointer();

    public static SceneObjects in(ServerLevel level) { return HOSTS.get(level); }
    public SceneObject find(UUID id) { return live.get(id); }
    public boolean any(java.util.function.Predicate<SceneObject> test) {
        for(var object:live.values()) if(test.test(object)) return true;
        return false;
    }

    public enum Result { MISS, BLOCKED, USED }

    /** Submit every live group to the same clipped ray. No per-query list allocation. */
    public PartRay.Hit pick(PartRay ray) {
        for(var object:live.values()) object.query(ray);
        return ray.hit();
    }

    /** Read the nearest visible part and face without triggering its interaction. */
    public PartRay.Hit aim(ServerPlayer player) {
        if(live.isEmpty() || in(player.serverLevel())!=this || !player.isAlive() || player.isSpectator()) return null;
        return pick(PartRay.look(player,1));
    }

    /** A rejected foreground part still blocks actions on everything behind it. */
    public Result interact(ServerPlayer player) {
        if(in(player.serverLevel())!=this || !player.isAlive() || player.isSpectator())
            return Result.BLOCKED;
        if(live.isEmpty()) return Result.MISS;
        var hit=aim(player);
        if(hit==null) return Result.MISS;
        var target=find(hit.scene());
        if(target==null || !target.active()) return Result.BLOCKED;
        try {
            return target.interact(player,hit) ? Result.USED : Result.BLOCKED;
        } catch(RuntimeException ex) {
            ex.printStackTrace();
            return Result.BLOCKED;
        }
    }

    /** Server thread. Use the actual hand and eye position. No synthetic client click or item grants. */
    public Result use(ServerPlayer player,InteractionHand hand) {
        if(!usable(player)) return Result.BLOCKED;
        return cast(player,hand,player.getEyePosition().add(player.getLookAngle().scale(player.blockInteractionRange())),null,null,null);
    }
    /** Address a point on a nested part without changing the actor's camera. Recheck visibility at execution. */
    public Result useAt(ServerPlayer player,InteractionHand hand,UUID scene,String key,Vec3 local) {
        if(!usable(player) || !Double.isFinite(local.lengthSqr())) return Result.BLOCKED;
        var object=find(scene);
        var node=object==null?null:object.partNode(key);
        if(node==null) return Result.MISS;
        return cast(player,hand,node.toWorld(local),scene,key,null);
    }
    /** Click a visible point relative to the centre of a vanilla block, including a moving plot. */
    public Result useOn(ServerPlayer player,InteractionHand hand,MovingSpaces.Anchor block,Vec3 local) {
        if(!usable(player) || !Double.isFinite(local.lengthSqr()) ||
                Math.max(Math.abs(local.x),Math.max(Math.abs(local.y),Math.abs(local.z)))>.500001) return Result.BLOCKED;
        var level=player.serverLevel();
        var node=new com.gaodynasty.gdynworld.api.physics.SpatialNode();
        if(!block.supported(level) || !block.sample(level,node,-1)) return Result.MISS;
        return cast(player,hand,node.toWorld(local),null,null,block);
    }
    private boolean usable(ServerPlayer p) {
        return in(p.serverLevel())==this && p.isAlive() && !p.isSpectator() && !p.isUsingItem();
    }
    private Result cast(ServerPlayer p,InteractionHand hand,Vec3 point,UUID scene,String key,MovingSpaces.Anchor expected) {
        var level=p.serverLevel();
        var eye=p.getEyePosition();
        var delta=point.subtract(eye);
        double distance=delta.length();
        if(!Double.isFinite(distance) || distance<1e-7 || distance>p.blockInteractionRange()+1e-6) return Result.BLOCKED;
        var end=eye.add(delta.scale(Math.min(distance+.002,p.blockInteractionRange())/distance));
        var block=level.clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,p));
        boolean nativeHit=block.getType()==HitResult.Type.BLOCK;
        if(nativeHit) end=MovingSpaces.worldPosition(level,block.getLocation());
        var entity=net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(p,eye,end,
                new AABB(eye,end).inflate(1),e->!e.isSpectator() && e.isPickable(),eye.distanceToSqr(end));
        if(entity!=null) end=MovingSpaces.worldPosition(level,entity.getLocation());
        var hit=pick(new PartRay(eye,end));
        if(scene!=null && (hit==null || !scene.equals(hit.scene()) || !key.equals(hit.key())
                || point.distanceToSqr(hit.point())>1e-6)) return Result.BLOCKED;
        if(expected!=null && (hit!=null || !nativeHit || entity!=null ||
                !expected.equals(MovingSpaces.anchor(level,block.getBlockPos())) || end.distanceToSqr(point)>1e-6))
            return Result.BLOCKED;
        if(hit!=null) return perform(p,hand,hit,0);
        if(entity!=null) return Result.BLOCKED;
        if(!nativeHit) return Result.MISS;
        if(!level.mayInteract(p,BlockPos.containing(end)) || !level.mayInteract(p,block.getBlockPos()) || p.getCooldowns().isOnCooldown(p.getItemInHand(hand).getItem())) return Result.BLOCKED;
        return p.gameMode.useItemOn(p,level,p.getItemInHand(hand),hand,block).consumesAction()?Result.USED:Result.BLOCKED;
    }
    Result perform(ServerPlayer p,InteractionHand hand,PartRay.Hit hit,int token) {
        var target=find(hit.scene());
        var held=p.getItemInHand(hand);
        if(!usable(p) || target==null || !target.active() || p.getCooldowns().isOnCooldown(held.getItem())
                || !p.serverLevel().mayInteract(p,BlockPos.containing(hit.point()))) return Result.BLOCKED;
        if(held.getItem() instanceof net.minecraft.world.item.BlockItem)
            return target.canBuild() && p.mayBuild() && target.placeBlock(p,hit,hand,token)?Result.USED:Result.BLOCKED;
        return target.usePart(p,hit,hand)?Result.USED:Result.BLOCKED;
    }

    boolean populated() { return !live.isEmpty(); }
    boolean clearGeometry(com.gaodynasty.gdynworld.api.physics.Colliders.Shape shape,
                          com.gaodynasty.gdynworld.api.physics.Colliders.Pose pose,BuildSurface source) {
        if(any(object->object.intersectsPart(shape,pose))) return false;
        for(var surface:surfaces.values()) if(surface!=source && surface.overlaps(shape,pose)) return false;
        return true;
    }
    final java.util.Map<UUID,BuildSurface> surfaces=new java.util.HashMap<>();
    private final java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent> placement=event->{
        if(surfaces.isEmpty() || !(event.getLevel() instanceof ServerLevel level) || in(level)!=this) return;
        if(event instanceof net.neoforged.neoforge.event.level.BlockEvent.EntityMultiPlaceEvent multi) {
            for(var snapshot:multi.getReplacedBlockSnapshots())
                if(blocked(level,snapshot.getPos())) { event.setCanceled(true); return; }
        } else if(blocked(level,event.getPos())) event.setCanceled(true);
    };
    private boolean blocked(ServerLevel level,net.minecraft.core.BlockPos pos) {
        var surface=surfaces.get(com.gaodynasty.gdynworld.api.physics.MovingSpaces.anchor(level,pos).space());
        return surface!=null && surface.blocked(pos);
    }
    private final java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockEvent.BreakEvent> protect=event->{
        if(event.getLevel() instanceof ServerLevel level && in(level)==this && !surfaces.isEmpty()
                && event.getState().is(com.gaodynasty.gdynworld.api.script.BlockScript.blockOf("demo:deck_support"))
                && surfaces.containsKey(com.gaodynasty.gdynworld.api.physics.MovingSpaces.anchor(level,event.getPos()).space()))
            event.setCanceled(true);
    };
    private SceneImpacts impacts;
    void targets(java.util.function.Consumer<SceneImpacts.Target> sink) {
        for(var object:live.values()) object.targets(sink);
    }
    @Override public void onAttach(ServerLevel level) {
        if(level!=null) {
            impacts=new SceneImpacts(this,level);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                    net.neoforged.neoforge.event.level.BlockEvent.BreakEvent.class,protect);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                    net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent.class,placement);
            own(ScriptEvents.client("demo:scene_strike").on(event->{
                if(event.player().serverLevel()==level) impacts.action(event.player(),event.data());
            }));
        }
        HOSTS.put(level,this);
        if(level!=null) own(com.gaodynasty.gdynworld.api.script.ScriptEvents.client(ScenePointer.CHANNEL).on(event->{
            if(event.player().serverLevel()==level) pointer.input(this,event.player(),event.data());
        }));
    }

    public <T extends SceneObject> T spawn(T object) {
        if(in(object.level)!=this) throw new IllegalArgumentException("Wrong or detached dimension");
        object.start(this);
        if(object.active()) live.put(object.id(),object);
        return object;
    }

    void forget(SceneObject object) {
        live.remove(object.id(),object);
        pointer.cancelObject(object);
    }

    @Update(interval=1)
    public void update(ServerLevel level) {
        pointer.advance(this,level);
        if(impacts!=null) impacts.advanceMining();
        if(live.isEmpty()) return;
        // A step may close another object or spawn a new one for the next tick.
        for(var object:live.values()) ticking.add(object);
        try {
            for(var object:ticking) {
                try { object.advance(); }
                catch(RuntimeException ex) {
                    retire(object);
                    ex.printStackTrace();
                }
            }
        } finally { ticking.clear(); }
    }

    private void retire(SceneObject object) {
        try { object.close(); }
        catch(RuntimeException ex) { ex.printStackTrace(); }
    }

    @Override public void onDetach(ServerLevel level) {
        if(impacts!=null) impacts.detach();
        if(level!=null) net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(placement);
        if(level!=null) net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(protect);
        HOSTS.remove(level,this);
        while(!live.isEmpty()) retire(live.firstEntry().getValue());
    }
}
