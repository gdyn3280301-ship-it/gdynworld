package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/** Server owner thread. Deferred, read-only queries, evaluated before delivering any callbacks.
 * Use own(QueryBatch.ray(...)) or own(QueryBatch.section(...)) for automatic release on completion or detach.
 * Call close to cancel. During delivery new requests wait for the next level tick.
 * For immediate gameplay decisions use direct queries instead. */
@EventBusSubscriber(modid=GdynWorld.MOD_ID)
public final class QueryBatch {
    private QueryBatch() {}
    private static final Map<ServerLevel,Pending> QUEUES=PerLevel.map();
    private static long generation;
    static void reset() {
        generation++;
        for (Pending q:QUEUES.values()) q.order.forEach(Ticket::close);
        QUEUES.clear();
    }
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.HIGHEST) static void unload(net.neoforged.neoforge.event.level.LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            Pending q=QUEUES.remove(level);
            if (q!=null) q.order.forEach(Ticket::close);
        }
    }
    private record Ray(Vec3 from,Vec3 to,ClipContext.Block blocks,ClipContext.Fluid fluids) {}
    private static final class Pending {
        final Map<Ray,List<Ticket>> rays=new LinkedHashMap<>();
        final Map<Long,Map<WorldIndex.Key,List<Ticket>>> sections=new LinkedHashMap<>();
        final List<Ticket> order=new ArrayList<>();
        int uniqueSections;
    }
    static final class Ticket implements Subscription {
        ManagedScript manager;
        Consumer<Optional<BlockHitResult>> ray;
        LongConsumer block;
        Object result;
        Class<?> owner;
        public void close() { if (manager!=null) manager.disown(this); ray=null; block=null; result=null; owner=null; }
        @SuppressWarnings("unchecked")
        void deliver() {
            if (ray!=null) ray.accept((Optional<BlockHitResult>)result);
            else if (block!=null) for (long pos:(long[])result) {
                if (block==null) break;
                block.accept(pos);
            }
        }
    }
    private static Pending queue(ServerLevel level) {
        if (!level.getServer().isSameThread() || level.getServer().getLevel(level.dimension())!=level)
            throw new IllegalArgumentException("Expected real server level on owner thread");
        var q=QUEUES.computeIfAbsent(level,l -> new Pending());
        if (q.order.size()>=8192) throw new IllegalStateException("Too many pending queries");
        return q;
    }

    /** Identical entity-independent block rays share a clip. Empty if the bounding columns
     * are not all loaded. MISS is a present result. No entity or portal traversal. */
    public static Subscription ray(ServerLevel level,Vec3 from,Vec3 to,ClipContext.Block blocks,
                                   ClipContext.Fluid fluids,Consumer<Optional<BlockHitResult>> callback) {
        if (!(from.distanceToSqr(to)<=256*256) || Math.abs(from.x)>30000000 || Math.abs(from.z)>30000000
                || Math.abs(from.y)>30000000) throw new IllegalArgumentException("Invalid ray or over 256 blocks");
        Ticket t=new Ticket();
        t.ray=Objects.requireNonNull(callback);
        Ray ray=new Ray(from,to,Objects.requireNonNull(blocks),Objects.requireNonNull(fluids));
        Pending q=queue(level);
        var same=q.rays.computeIfAbsent(ray,k -> new ArrayList<>());
        ScriptProfile.event(ScriptProfile.Metric.RAY,!same.isEmpty());
        same.add(t);
        t.owner=callback.getClass();
        q.order.add(t);
        return t;
    }

    /** Different matcher keys requested for one section are prepared together. */
    public static Subscription section(ServerLevel level,SectionPos pos,WorldIndex.Key key,LongConsumer visitor) {
        Ticket t=new Ticket();
        t.block=Objects.requireNonNull(visitor);
        Pending q=queue(level);
        Objects.requireNonNull(key);
        var keys=q.sections.get(pos.asLong());
        if (keys==null || !keys.containsKey(key)) {
            if (q.uniqueSections>=512) throw new IllegalStateException("Too many distinct section queries");
            q.uniqueSections++;
        }
        if (keys==null) q.sections.put(pos.asLong(),keys=new LinkedHashMap<>());
        keys.computeIfAbsent(key,k -> new ArrayList<>()).add(t);
        t.owner=visitor.getClass();
        q.order.add(t);
        return t;
    }

    private static Optional<BlockHitResult> clip(ServerLevel level,Ray r) {
        for (int x=(int)Math.floor(Math.min(r.from.x,r.to.x)/16);x<=Math.floor(Math.max(r.from.x,r.to.x)/16);x++)
            for (int z=(int)Math.floor(Math.min(r.from.z,r.to.z)/16);z<=Math.floor(Math.max(r.from.z,r.to.z)/16);z++)
                if (level.getChunkSource().getChunkNow(x,z)==null) return Optional.empty();
        return Optional.of(level.clip(new ClipContext(r.from,r.to,r.blocks,r.fluids,CollisionContext.empty())));
    }

    @SubscribeEvent static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || QUEUES.isEmpty()) return;
        Pending q=QUEUES.remove(level);
        if (q==null) return;
        long epoch=generation;
        try {
            q.rays.forEach((r,list) -> {
                if (list.stream().noneMatch(t -> t.ray!=null)) return;
                try {
                    var hit=clip(level,r);
                    for (Ticket t:list) t.result=hit;
                } catch (RuntimeException ex) { failed(ex); }
            });
            q.sections.forEach((packed,requests) -> {
                SectionPos pos=SectionPos.of(packed);
                requests.values().removeIf(list -> list.stream().noneMatch(t -> t.block!=null));
                var keys=requests.keySet().toArray(WorldIndex.Key[]::new);
                for (int i=0;i<keys.length;i+=64) {
                    int end=Math.min(i+64,keys.length);
                    boolean prepared=true;
                    try { WorldIndex.prepare(level,pos,Arrays.copyOfRange(keys,i,end)); }
                    catch (RuntimeException ex) { failed(ex); prepared=false; }
                    for (int j=i;j<end;j++) try {
                        var rows=prepared ? WorldIndex.preparedRows(level,pos,keys[j])
                                          : WorldIndex.snapshotRows(level,pos,keys[j]);
                        for (Ticket t:requests.get(keys[j])) t.result=rows;
                    } catch (RuntimeException ex) { failed(ex); }
                }
            });
            for (Ticket t:q.order) {
                if (epoch!=generation) break;
                if (t.result!=null && t.owner!=null) try (var span=
                        com.gaodynasty.gdynworld.internal.script.CallbackProfiler.enter(t.owner,"batch",
                                t.ray==null ? "section" : "ray")) {
                    t.deliver();
                } catch (RuntimeException ex) {
                    if (t.owner==null || ScriptFaults.record(t.owner,"query",t.manager,ex)) failed(ex);
                } finally { t.close(); }
            }
        } finally { q.order.forEach(Ticket::close); }
    }
    private static void failed(RuntimeException ex) {
        com.mojang.logging.LogUtils.getLogger().error("Deferred script query failed",ex);
    }
}
