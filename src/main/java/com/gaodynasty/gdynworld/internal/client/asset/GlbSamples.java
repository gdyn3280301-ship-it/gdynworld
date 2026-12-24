package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.client.GlbAnimation;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import net.minecraft.world.entity.LivingEntity;
import java.util.*;
import java.util.function.Predicate;

/** Only observed attachments retain clocks. All LOD meshes share one stream. */
final class GlbSamples {
    private static final class Watch {
        final String id;
        final GlbAnimation.Observer listener;
        Watch(String id,GlbAnimation.Observer listener) { this.id=id; this.listener=listener; }
    }
    private static final class Stream {
        final WeakHashMap<LivingEntity,Clock> clocks=new WeakHashMap<>();
        List<Watch> watches=List.of();
    }
    private static long nextSequence;
    private static final Map<String,Stream> streams=new HashMap<>();
    private static final ScriptOwner.Tags<Watch> owners=ScriptOwner.Tags.byIdentity();

    static void observe(String id,GlbAnimation.Observer listener) {
        var stream=streams.computeIfAbsent(id,k->new Stream());
        var next=new ArrayList<>(stream.watches);
        next.add(owners.tag(new Watch(id,listener)));
        stream.watches=List.copyOf(next);
    }
    private static void remove(Watch watch) {
        var stream=streams.get(watch.id);
        if(stream==null) return;
        stream.watches=stream.watches.stream().filter(w->w!=watch).toList();
        if(stream.watches.isEmpty()) streams.remove(watch.id);
    }
    static void drop(GlbAnimation.Events events) {
        for(var stream:List.copyOf(streams.values())) for(var watch:stream.watches)
            if(watch.listener instanceof GlbEvents e && e.serves(events)) {
                owners.forget(watch);
                remove(watch);
            }
    }
    static void purge(Predicate<Class<?>> stale) { owners.purge(stale,GlbSamples::remove); }
    static void clear() { streams.clear(); owners.clear(); }
    static void clearPlayers() { streams.values().forEach(s->s.clocks.clear()); }
    static void reset(String id) {
        var s=streams.get(id);
        if(s!=null) s.clocks.clear();
    }
    static void detach(String id,UUID uuid) {
        var s=streams.get(id);
        if(s!=null) s.clocks.keySet().removeIf(e->e.getUUID().equals(uuid));
    }
    static boolean wanted(String id) { return streams.containsKey(id); }

    static final class Clock {
        private GlbAnimation.Sample last;
        private long event;
        GlbAnimation.Sample next(String name,double duration,List<GlbAnimation.Marker> markers,GlbModel.Playback state,double time) {
            if(name==null || duration<=0 || state.seconds<0) { last=null; return null; }
            boolean restart=last==null || last.looping()==state.action || !name.equals(last.clip())
                    || state.action && event!=state.event || time<last.time() || state.seconds<last.seconds();
            if(!restart && last.time()==time) return null;
            event=state.event;
            long sequence=restart ? ++nextSequence : last.sequence();
            return last=new GlbAnimation.Sample(name,state.seconds,duration,state.rate,!state.action,sequence,time,markers);
        }
    }
    static void publish(String id,LivingEntity entity,String name,double duration,List<GlbAnimation.Marker> markers,
                        GlbModel.Playback state,double time) {
        var stream=streams.get(id);
        if(stream==null) return;
        var clock=stream.clocks.computeIfAbsent(entity,k->new Clock());
        var previous=clock.last;
        var sample=clock.next(name,duration,markers,state,time);
        // A natural one-shot returns to the loop before the final key would be observed.
        if(previous!=null && !previous.looping() && previous.seconds()<previous.duration()
                && (clock.last==null || previous.sequence()!=clock.last.sequence())
                && previous.seconds()+(time-previous.time())*previous.rate()>=previous.duration()) {
            notify(stream,entity,new GlbAnimation.Sample(previous.clip(),previous.duration(),previous.duration(),
                    previous.rate(),false,previous.sequence(),time,previous.markers()));
        }
        if(sample!=null) notify(stream,entity,sample);
    }
    private static void notify(Stream stream,LivingEntity entity,GlbAnimation.Sample sample) {
        for(var watch:stream.watches) {
            try { watch.listener.sample(entity,sample); }
            catch(RuntimeException ex) {
                owners.forget(watch);
                remove(watch);
                com.mojang.logging.LogUtils.getLogger().error("Disabled GLB observer {}",watch.id,ex);
            }
        }
    }
}
