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
    @EventBusSubscriber(modid="gdynworld", value=net.neoforged.api.distmarker.Dist.CLIENT)
    public static final class ClientTick {
        @SubscribeEvent static void before(net.neoforged.neoforge.event.tick.EntityTickEvent.Pre event) { beforeTravel(event); }
    }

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
                    p.install(update.pose(),p.geometry(update.pose()));
                    p.revision=update.revision();
                }
            } while(p.incoming.size()>1);
            p.previous=start;
            if(p.incoming.isEmpty()) world.pending.remove(p);
        }
    }
    private final Set<Platform> dirty=new LinkedHashSet<>();
    /** 谁被哪个带着：carried 是脚底跟上的速度（格/刻），went 是这一刻实际被带了多少。跳起来、下了车以后 air，速度留着。 */
    static final class Ride {
        Platform platform;
        long tick;
        final net.minecraft.world.phys.Vec3 carried,went;
        boolean air;
        Ride(Platform platform,long tick,net.minecraft.world.phys.Vec3 carried,net.minecraft.world.phys.Vec3 went) {
            this.platform=platform;
            this.tick=tick;
            this.carried=carried;
            this.went=went;
        }
    }
    final Map<net.minecraft.world.entity.Entity,Ride> rides=new WeakHashMap<>();
    /** 刚体的表面，按发给客户端的编号。 */
    final it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<Platform> bodies=new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>();
    /** 见 {@link Riding}：踩在刚体上的真玩家；刚下来、还没收到位置的；告诉过客户端在哪上面的。 */
    final Map<ServerPlayer,Riding.Aboard> aboard=new WeakHashMap<>();
    final Set<ServerPlayer> landed=Collections.newSetFromMap(new WeakHashMap<>());
    final Map<net.minecraft.world.entity.Entity,Object> told=new WeakHashMap<>();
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
    /** 刚体给生物站的表面。服务端只管生物，玩家由自己的客户端管。 */
    public static final class Surface {
        private final Platform p;
        private Surface(Platform p) { this.p=p; }
        public long id() { return p.id; }
        /** someone：附近有没有要带着走或推开的。没有就只换位置。 */
        public void move(Pose next,boolean someone) { move(next,someone,null); }
        /** flow：真世界里一点这一刻的速度（格/刻），脚底滑不滑看它；null 是不知道，就完全跟着。 */
        public void move(Pose next,boolean someone,java.util.function.UnaryOperator<net.minecraft.world.phys.Vec3> flow) {
            if(p.closed) return;
            var world=p.world;
            long tick=world.physicsTick();
            if(world.sweepTick!=tick) { world.sweepTick=tick; world.sweepRadius=0; }
            var from=p.pose;
            if(!someone || !Movement.advance(p,next,p.revision+1,flow)) {
                p.install(next,null);
            }
            p.projectileTick=tick;
            world.sweepRadius=Math.max(world.sweepRadius,from.position().distanceTo(next.position())
                    +2*Math.acos(Math.min(1,Math.abs(from.x()*next.x()+from.y()*next.y()+from.z()*next.z()+from.w()*next.w())))*p.radius);
            p.revision++;
        }
        /** 从传送门里露出来的那半：推开、带着走路上的生物，挡不住就停一下。 */
        public void follow(Pose next) { if(!p.closed) p.moveTo(next); }
        public void close() { p.close(); }
        public void reshape(List<Box> boxes) { if(!p.closed) p.reshape(boxes); }
        public AABB bounds() { return p.bounds; }
    }
    /** id 是这个刚体发给客户端用的编号。 */
    public static Surface surface(Level level,int id,List<Box> boxes,Pose pose) {
        var world=WORLDS.computeIfAbsent(level,Platforms::new);
        var p=new Platform(world,null,IDS.incrementAndGet(),Shape.NONE,pose,Motion.KINEMATIC,true);
        p.net=id;
        p.reshape(boxes);
        world.bodies.put(id,p);
        world.all.put(p.id,p);
        return new Surface(p);
    }
    /** 从传送门里露出来的那半，给生物站、给生物撞。盒子太多的不做，返回 null。 */
    public static Surface half(ServerLevel level,List<Box> boxes,Pose pose) {
        if(boxes.isEmpty() || boxes.size()>64) return null;
        var world=WORLDS.computeIfAbsent(level,Platforms::new);
        var p=new Platform(world,null,IDS.incrementAndGet(),new Shape(List.copyOf(boxes),List.of()),pose,Motion.KINEMATIC);
        p.half=true;
        world.all.put(p.id,p);
        return new Surface(p);
    }
    /** 附近的，不算藏在传送门后面、这个实体碰不到的那半截。 */
    List<Platform> near(net.minecraft.world.entity.Entity e,AABB area) {
        var list=near(area);
        if(list.isEmpty()) return list;
        for(var p:list) if(hidden(e,p)) return list.stream().filter(q->!hidden(e,q)).toList();
        return list;
    }
    static boolean hidden(net.minecraft.world.entity.Entity e,Platform p) {
        return (p.body || p.half) && com.gaodynasty.gdynworld.internal.portal.Holes.hides(e,p.bounds,p.half?null:p.pose.position());
    }
    /** 服务端由刚体带着走的生物。 */
    public static boolean carried(net.minecraft.world.entity.Entity e) {
        return !Movement.remote(e) && Movement.eligible(e);
    }
    void index(Platform p) {
        each(p.bounds,k->chunks.computeIfAbsent(k,key->new ArrayList<>()).add(p));
        if(!level.isClientSide && !p.body) dirty.add(p);
    }
    void reindex(Platform p,AABB before) {
        if (before!=null && sameChunks(before,p.bounds)) {
            // Keep the previous remove-then-append tie order without rebuilding buckets.
            for (int x=chunk(before.minX);x<=chunk(before.maxX);x++)
                for (int z=chunk(before.minZ);z<=chunk(before.maxZ);z++) {
                    var list=chunks.get(ChunkPos.asLong(x,z));
                    if (list.get(list.size()-1)!=p) { list.remove(p); list.add(p); }
                }
            if (!level.isClientSide && !p.body) dirty.add(p);
            return;
        }
        if (before!=null) unindex(p,before);
        index(p);
    }

    void unindex(Platform p) { unindex(p,p.bounds); }

    private void unindex(Platform p,AABB bounds) {
        each(bounds,k->{
            var list=chunks.get(k);
            list.remove(p);
            if(list.isEmpty()) chunks.remove(k);
        });
    }
    void remove(Platform p) {
        unindex(p);
        all.remove(p.id);
        if(p.body) bodies.remove(p.net,p);
        pending.remove(p);
        dirty.remove(p);
        rides.values().removeIf(r->!r.air && r.platform==p);
        history.values().removeIf(h->h.platform==p);
        if(all.isEmpty() && rides.isEmpty()) WORLDS.remove(level,this);
    }
    /** Main-thread broadphase for a snapshot sight result. No list or sorting on misses. */
    public static boolean mayBlockSight(Level level, net.minecraft.world.phys.Vec3 a, net.minecraft.world.phys.Vec3 b) {
        Platforms world = WORLDS.get(level);
        if (world == null || world.bodies.isEmpty()) return false;
        AABB area = new AABB(a,b).inflate(.05);
        if (area.getXsize() > 256 || area.getZsize() > 256) return true;
        for (int x = chunk(area.minX); x <= chunk(area.maxX); x++) {
            for (int z = chunk(area.minZ); z <= chunk(area.maxZ); z++) {
                var list = world.chunks.get(ChunkPos.asLong(x,z));
                if (list == null) continue;
                for (Platform p : list) {
                    if ((p.body || p.half) && p.bounds.intersects(area)) return true;
                }
            }
        }
        return false;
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
        if(!Movement.advance(p,next,rev,null)) {p.blocked=true;return;}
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
    /** 原版在空中每刻丢掉水平速度的这一份。被带出来的速度不丢，不然在开着的船上跳一下就落到后面去。 */
    private static double drag(net.minecraft.world.entity.Entity e) {
        return e instanceof net.minecraft.world.entity.LivingEntity ? .09 : e instanceof net.minecraft.world.entity.vehicle.Boat ? .1 : .02;
    }

    /** 带着这个速度（格/刻）离开了座位。它自己的速度由调用的人给。 */
    public static void launch(net.minecraft.world.entity.LivingEntity e,net.minecraft.world.phys.Vec3 speed) {
        if(Movement.remote(e) || speed.horizontalDistanceSqr()<1e-6) return;
        var ride=new Ride(null,e.level().getGameTime(),speed,speed);
        ride.air=true;
        WORLDS.computeIfAbsent(e.level(),Platforms::new).rides.put(e,ride);
    }
    @SubscribeEvent
    static void departure(net.neoforged.neoforge.event.tick.EntityTickEvent.Post event) {
        var e=event.getEntity();
        var world=WORLDS.get(e.level());
        if(world==null || world.rides.isEmpty()) return;
        var ride=world.rides.get(e);
        if(ride==null) return;
        long now=world.level.getGameTime();
        if(!Movement.eligible(e) || e.isInWater() || e.isInLava() || e.isNoGravity() || e instanceof net.minecraft.world.entity.LivingEntity l && l.isFallFlying()
                || e instanceof net.minecraft.world.entity.player.Player player && player.getAbilities().flying) {
            world.rides.remove(e);
            return;
        }
        var v=e.getDeltaMovement();
        double x=ride.carried.x, z=ride.carried.z, drag=drag(e);
        if(ride.air) {
            boolean deck=Movement.standing(e);
            if(deck && v.y<=.01) {   // 落到甲板上：带来的速度交给脚底的摩擦，不然和甲板的加在一起
                e.setDeltaMovement(v.x-x*(1-drag),v.y,v.z-z*(1-drag));
                ride.air=false;
                ride.tick=now;
            } else if(e.onGround() || e.horizontalCollision) {
                world.rides.remove(e);
                if(e.horizontalCollision && !world.level.isClientSide && e instanceof net.minecraft.world.entity.LivingEntity l)
                    com.gaodynasty.gdynworld.internal.physics.backend.BodyEvents.slam(l,new net.minecraft.world.phys.Vec3(x-v.x,0,z-v.z).scale(20));
            }
            else e.setDeltaMovement(v.x+x*drag,v.y,v.z+z*drag);
        } else if(now-ride.tick>1) world.rides.remove(e);
        else if(ride.platform!=null && !Movement.supported(ride.platform,e.getBoundingBox())) {
            if(Movement.standing(e)) ride.platform=null;   // 走到另一个上面了，速度带过去
            else if(e.onGround()) {
                world.rides.remove(e);
                e.setDeltaMovement(v.x+x,v.y,v.z+z);
            } else {
                e.setDeltaMovement(v.x+x,v.y+ride.went.y,v.z+z);
                ride.air=true;
            }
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
        if(list!=null) for(var p:list) if(!p.body) { p.trackingDirty=true; world.dirty.add(p); }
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
            for(var p:List.copyOf(world.all.values())) if(p.owner!=null && stale.test(p.owner.getClass())) p.close();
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
