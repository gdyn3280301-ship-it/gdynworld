package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

@EventBusSubscriber(modid="gdynworld")
public final class Platforms {
    static final Map<Level,Platforms> WORLDS=new ConcurrentHashMap<>();
    private static final AtomicLong IDS=new AtomicLong();
    final Level level;
    final Map<Long,Platform> all=new LinkedHashMap<>();
    private final Long2ObjectOpenHashMap<List<Platform>> chunks=new Long2ObjectOpenHashMap<>();
    final Set<Platform> pending=new LinkedHashSet<>();
    private long clientTick;
    private long sweepTick=Long.MIN_VALUE;
    private double sweepRadius;
    long physicsTick() { return level instanceof ServerLevel s?s.getServer().getTickCount():clientTick; }
    double sweepRadius() { return sweepTick==physicsTick()?sweepRadius:0; }
    long clock() { return level.isClientSide ? clientTick : level.getGameTime(); }

    // ClientLevel has saved xo/yo/zo here. Carry and player travel now share one camera interval.
    @SubscribeEvent
    static void beforeTravel(net.neoforged.neoforge.event.tick.EntityTickEvent.Pre event) {
        if(!(event.getEntity() instanceof net.minecraft.world.entity.player.Player player)
                || !player.level().isClientSide || !player.isLocalPlayer()) return;
        var world=WORLDS.get(player.level());
        if(world==null) return;
        world.clientTick++;
        if(world.pending.isEmpty()) return;
        for(var p:world.pending.toArray(Platform[]::new)) {
            if(p.closed) continue;
            var start=p.pose;
            // Leave at most one snapshot for the next tick when packets arrive in a burst.
            do {
                var update=p.incoming.removeFirst();
                world.change(p,update.pose(),update.revision());
                if(p.closed) break;
                if(p.revision!=update.revision()) {
                    // A client-only obstruction cannot freeze the authoritative collider.
                    world.unindex(p);
                    p.install(update.pose(),p.geometry(update.pose()));
                    p.revision=update.revision();
                }
            } while(p.incoming.size()>1);
            p.previous=start;
            if(p.incoming.isEmpty()) world.pending.remove(p);
        }
    }
    private final Set<Platform> dirty=new LinkedHashSet<>();
    record Contact(Platform platform,long tick,net.minecraft.world.phys.Vec3 velocity) {}
    final Map<net.minecraft.world.entity.Entity,Contact> contacts=new WeakHashMap<>();
    final Map<ServerPlayer,CarryHistory> history=new WeakHashMap<>();
    Platforms(Level level){ this.level=level; }

    void checkThread(){
        if(level instanceof ServerLevel s && !s.getServer().isSameThread())
            throw new IllegalStateException("Collider mutation outside server thread");
    }
    public static Collider create(ScriptBase owner, ServerLevel level, Shape shape, Pose pose, Motion motion) {
        if(!level.getServer().isSameThread()) throw new IllegalStateException("Use server thread");
        Platforms world=WORLDS.computeIfAbsent(level,Platforms::new);
        var p=new Platform(world,owner,IDS.incrementAndGet(),shape,pose,motion);
        world.all.put(p.id,p);
        return owner.own(p);
    }
    public static Pose sample(Level level,long id,float partial) {
        Platforms world=WORLDS.get(level);
        Platform p=world==null?null:world.all.get(id);
        if(p==null) return null;
        return world.clock()==p.changedAt ? p.previous.interpolate(p.pose,Math.clamp(partial,0,1)) : p.pose;
    }
    private static int chunk(double v){ return (int)Math.floor(v/16); }
    private static void each(AABB area,java.util.function.LongConsumer consumer) {
        for(int x=chunk(area.minX);x<=chunk(area.maxX);x++)
            for(int z=chunk(area.minZ);z<=chunk(area.maxZ);z++) consumer.accept(ChunkPos.asLong(x,z));
    }
    void index(Platform p) {
        each(p.bounds,k->chunks.computeIfAbsent(k,key->new ArrayList<>()).add(p));
        if(!level.isClientSide) dirty.add(p);
    }
    void unindex(Platform p) {
        each(p.bounds,k->{
            var list=chunks.get(k);
            list.remove(p);
            if(list.isEmpty()) chunks.remove(k);
        });
    }
    void remove(Platform p) {
        unindex(p);
        all.remove(p.id);
        pending.remove(p);
        dirty.remove(p);
        contacts.values().removeIf(c->c.platform()==p);
        history.values().removeIf(h->h.platform==p);
        if(all.isEmpty()) WORLDS.remove(level,this);
    }
    List<Platform> near(AABB area) {
        if(area.getXsize()>512 || area.getZsize()>512)
            return all.values().stream().filter(p->p.bounds.intersects(area)).toList();
        List<Platform> result=null;
        for(int x=chunk(area.minX);x<=chunk(area.maxX);x++)
            for(int z=chunk(area.minZ);z<=chunk(area.maxZ);z++) {
                var list=chunks.get(ChunkPos.asLong(x,z));
                if(list==null) continue;
                for(var p:list) {
                    if(x!=Math.max(chunk(area.minX),chunk(p.bounds.minX)) ||
                       z!=Math.max(chunk(area.minZ),chunk(p.bounds.minZ)) || !p.bounds.intersects(area)) continue;
                    if(result==null) result=new ArrayList<>();
                    result.add(p);
                }
            }
        if(result==null) return List.of();
        result.sort(Comparator.comparingLong(p->p.id));
        return result;
    }
    private static boolean sameChunks(AABB a,AABB b) {
        return chunk(a.minX)==chunk(b.minX) && chunk(a.maxX)==chunk(b.maxX)
                && chunk(a.minZ)==chunk(b.minZ) && chunk(a.maxZ)==chunk(b.maxZ);
    }
    void change(Platform p,Pose next,long rev) {
        var old=p.bounds;
        if(!Movement.advance(p,next,rev)) {p.blocked=true;return;}
        long tick=physicsTick();
        if(sweepTick!=tick) { sweepTick=tick; sweepRadius=0; }
        p.projectileTick=tick;
        double angle=2*Math.acos(Math.min(1,Math.abs(p.previous.rotation().dot(next.rotation()))));
        sweepRadius=Math.max(sweepRadius,p.previous.position().distanceTo(next.position())+angle*p.radius);
        p.revision=rev;
        p.trackingDirty |= !sameChunks(old,p.bounds);
    }
    private void sync(Platform p) {
        if(p.trackingDirty) {
            var watching=new HashSet<ServerPlayer>();
            var map=((ServerLevel)level).getChunkSource().chunkMap;
            each(p.bounds,k->watching.addAll(map.getPlayers(new ChunkPos(k),false)));
            for(var player:p.viewers) if(!watching.contains(player)) {
                if(player.level()==level && !player.isRemoved()) PlatformPayload.remove(player,p);
                var h=history.get(player);
                if(h!=null && h.platform==p) history.remove(player);
            }
            for(var player:watching) {
                if(!p.viewers.contains(player)) PlatformPayload.send(player,p,true);
                else if(p.changedAt==level.getGameTime() && p.revision>0) PlatformPayload.send(player,p,false);
            }
            p.viewers.clear();
            p.viewers.addAll(watching);
            p.trackingDirty=false;
        } else for(var player:p.viewers)
            if(player.level()==level && !player.isRemoved()) PlatformPayload.send(player,p,false);
    }
    @SubscribeEvent
    static void departure(net.neoforged.neoforge.event.tick.EntityTickEvent.Post event) {
        var e=event.getEntity();
        var world=WORLDS.get(e.level());
        if(world==null || world.contacts.isEmpty()) return;
        var last=world.contacts.get(e);
        if(last==null) return;
        if(world.level.getGameTime()-last.tick()>1 || !Movement.eligible(e) ||
                e instanceof net.minecraft.world.entity.player.Player player && player.getAbilities().flying) {
            world.contacts.remove(e);
        } else if(!Movement.supported(last.platform(),e.getBoundingBox())) {
            world.contacts.remove(e);
            if(!e.onGround() && !Movement.standing(e)) e.setDeltaMovement(e.getDeltaMovement().add(last.velocity()));
        }
    }
    @SubscribeEvent
    static void leave(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer player)) return;
        var world=WORLDS.get(event.getLevel());
        if(world==null) return;
        world.history.remove(player);
        for(var p:world.all.values()) p.viewers.remove(player);
    }
    @SubscribeEvent
    static void sent(ChunkWatchEvent.Sent event) { watch(event); }
    @SubscribeEvent
    static void unwatch(ChunkWatchEvent.UnWatch event) { watch(event); }
    private static void watch(ChunkWatchEvent event) {
        var world=WORLDS.get(event.getLevel());
        if(world==null) return;
        var list=world.chunks.get(event.getPos().toLong());
        if(list!=null) for(var p:list) { p.trackingDirty=true; world.dirty.add(p); }
    }
    @SubscribeEvent
    static void tick(LevelTickEvent.Pre event) {
        if(!(event.getLevel() instanceof ServerLevel level)) return;
        var world=WORLDS.get(level);
        if(world==null) return;
        if(world.pending.isEmpty() && world.dirty.isEmpty()) return;
        var moving=world.pending.toArray(Platform[]::new);
        world.pending.clear();
        for(var p:moving) {
            if(p.closed || p.target==null) continue;
            var target=p.target;
            p.target=null;
            p.blocked=false;
            if(!target.equals(p.pose)) world.change(p,target,p.revision+1);
        }
        for(var p:world.dirty) world.sync(p);
        world.dirty.clear();
    }
    public static void purge(Predicate<Class<?>> stale) {
        for(var world:WORLDS.values()) if(!world.level.isClientSide)
            for(var p:List.copyOf(world.all.values())) if(stale.test(p.owner.getClass())) p.close();
    }
    @SubscribeEvent
    static void unload(LevelEvent.Unload event) {
        var world=WORLDS.get(event.getLevel());
        if(world!=null) for(var p:List.copyOf(world.all.values())) p.close();
    }
    @SubscribeEvent
    static void stop(ServerStoppingEvent event) {
        for(var world:WORLDS.values()) if(world.level.getServer()==event.getServer())
            for(var p:List.copyOf(world.all.values())) p.close();
    }
}
