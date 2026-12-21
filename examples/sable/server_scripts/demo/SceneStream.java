package demo;

import com.gaodynasty.gdynworld.api.physics.SpatialNode;
import com.gaodynasty.gdynworld.api.physics.PartRay;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import java.util.ArrayList;
import java.util.UUID;

/** One compact group of nearby parts. Wire slots are local to a layout version. */
public final class SceneStream implements AutoCloseable {
    private static final String CHANNEL="demo:rigid_scene";
    private final UUID id=UUID.randomUUID();
    private com.gaodynasty.gdynworld.api.physics.MovingSpaces.Anchor anchor;
    /** Slot zero is the block-center frame, with all mounted parts in its local space. */
    public SpatialNode anchor(com.gaodynasty.gdynworld.api.physics.MovingSpaces.Anchor frame) {
        if(!nodes.isEmpty()) throw new IllegalStateException("Anchor must be first");
        anchor=java.util.Objects.requireNonNull(frame);
        return add("",null);
    }
    private final ServerLevel level;
    private final ArrayList<SpatialNode> nodes=new ArrayList<>();
    private final java.util.IdentityHashMap<SpatialNode,Integer> slots=new java.util.IdentityHashMap<>();
    private final String[] visuals=new String[64];
    private final String[] keys=new String[64];
    private final PartRay.Region[] regions=new PartRay.Region[64];
    private int surfaceCount;
    private final java.util.Map<String,CompoundTag> visualFrames=new java.util.HashMap<>();
    /** Align the visual to a native moving plot, without changing server physics or hierarchy. */
    public void frame(String key,com.gaodynasty.gdynworld.api.physics.MovingSpaces.Anchor anchor,Vec3 offset) {
        if(anchor==null) {
            if(visualFrames.remove(key)!=null) layout=true;
            return;
        }
        var tag=new CompoundTag();
        tag.put("anchor",anchor.encode());
        tag.putDouble("x",offset.x); tag.putDouble("y",offset.y); tag.putDouble("z",offset.z);
        visualFrames.put(key,tag);
        layout=true;
    }
    private final java.util.Set<String> names=new java.util.HashSet<>();
    private final long[] sent=new long[64];
    private final int[] parents=new int[64];
    private final Quaterniond q=new Quaterniond();
    private boolean layout=true, closed;
    private int version;
    private long collider;
    private int actions;
    private final java.util.Map<String,Integer> damage=new java.util.HashMap<>();
    void actions(int mask) { actions=mask; layout=true; }
    public void cracks(String key,int stage) {
        if(damage.getOrDefault(key,0)==stage) return;
        if(stage<=0) damage.remove(key); else damage.put(key,stage);
        layout=true;
    }
    public void follow(long id) {
        if(anchor!=null || nodes.isEmpty() || nodes.getFirst().parent()!=null) throw new IllegalStateException();
        if(collider!=id) { collider=id; layout=true; }
    }
    private Vec3 last;
    private long next,refresh;

    public SceneStream(ServerLevel level) { this.level=level; }
    public UUID id() { return id; }
    public SpatialNode node(String key) {
        for(int i=0;i<nodes.size();i++) if(key.equals(keys[i])) return nodes.get(i);
        return null;
    }
    public boolean hasRoom(PartSpec spec) {
        return hasRoom() && (spec.region()==null || surfaceCount+spec.region().surfaces().size()<=64);
    }
    public boolean hasRoom() { return !closed && nodes.size()<visuals.length; }

    /** Compact the layout only on edits. The next packet must be a full snapshot. */
    public void removeLeaf(SpatialNode node) {
        Integer slot=slots.get(node);
        if(slot==null) throw new IllegalArgumentException("Unknown node");
        for(var other:nodes) if(other.parent()==node) throw new IllegalStateException("Has children");
        node.reparent(null,true);
        slots.remove(node);
        nodes.remove((int)slot);
        visualFrames.remove(keys[slot]);
        damage.remove(keys[slot]);
        names.remove(keys[slot]);
        if(regions[slot]!=null) surfaceCount-=regions[slot].surfaces().size();
        int end=nodes.size();
        for(int i=slot;i<end;i++) {
            slots.put(nodes.get(i),i);
            visuals[i]=visuals[i+1];
            keys[i]=keys[i+1];
            regions[i]=regions[i+1];
        }
        visuals[end]=keys[end]=null;
        regions[end]=null;
        layout=true;
    }

    /** A reusable part definition. Instance keys and transforms belong to the scene. */
    public record PartSpec(String visual,PartRay.Region region) {
        public SpatialNode mount(SceneStream stream,String key,SpatialNode parent) {
            if(key.isBlank() || key.length()>64 || !key.matches("[a-zA-Z0-9_./-]+") || stream.names.contains(key))
                throw new IllegalArgumentException("Invalid or duplicate part key");
            int count=region==null?0:region.surfaces().size();
            if(stream.surfaceCount+count>64) throw new IllegalArgumentException("More than 64 surface patches");
            int slot=stream.nodes.size();
            var node=stream.add(visual,parent);
            stream.names.add(key);
            stream.keys[slot]=key;
            stream.regions[slot]=region;
            stream.surfaceCount+=count;
            return node;
        }
    }

    /** Submit all pickable parts to a shared query. */
    public void query(PartRay ray) {
        for(int i=0;i<nodes.size();i++)
            if(regions[i]!=null) ray.test(id,keys[i],nodes.get(i),regions[i]);
    }

    public SpatialNode add(String visual,SpatialNode parent) {
        if(closed || nodes.size()>=64 || visual.length()>128 || !visual.matches("[a-zA-Z0-9_./:-]*")
                || (parent!=null && !slots.containsKey(parent)))
            throw new IllegalArgumentException("Invalid scene part");
        var node=new SpatialNode().reparent(parent,false);
        visuals[nodes.size()]=visual;
        slots.put(node,nodes.size());
        nodes.add(node);
        layout=true;
        return node;
    }

    private ScriptEvents.Data event(String dimension) {
        var data=ScriptEvents.of(CHANNEL).str("level",dimension).integer("version",version);
        data.tag().putUUID("id",id);
        return data;
    }

    /** Call once after updating all parts. Forward one delta per two ticks, full layout once per second. */
    public void publish() {
        var data=snapshot(level.getGameTime(),level.dimension().location().toString());
        if(data==null) return;
        last=nodes.getFirst().worldPosition();
        data.near(level,last,96);
    }

    ScriptEvents.Data snapshot(long now,String dimension) {
        if(closed || nodes.isEmpty() || now<next) return null;
        next=now+2;
        for(int i=0;i<nodes.size();i++) {
            var node=nodes.get(i);
            if(!layout && sent[i]==node.localRevision()) continue;
            var parent=node.parent();
            int index=parent==null?-1:slots.getOrDefault(parent,-1);
            if(index<0 && parent!=null) throw new IllegalArgumentException("Parent outside scene");
            if(parents[i]!=index) layout=true;
            parents[i]=index;
        }
        if(layout) version++;
        boolean full=layout || now>=refresh;
        ListTag changes=null;
        for(int i=0;i<nodes.size();i++) {
            var node=nodes.get(i);
            if(!full && (sent[i]==node.localRevision() || (i==0 && (anchor!=null || collider!=0)))) continue;
            if(changes==null) changes=new ListTag();
            var t=new CompoundTag();
            t.putInt("i",i);
            if(full) {
                t.putInt("p",parents[i]);
                t.putString("v",visuals[i]);
                if(visualFrames.containsKey(keys[i])) t.put("frame",visualFrames.get(keys[i]).copy());
                if(actions!=0 && keys[i]!=null) {
                    t.putInt("actions",actions);
                    t.putInt("cracks",damage.getOrDefault(keys[i],0));
                }
                if(keys[i]!=null) t.putString("key",keys[i]);
                if(regions[i]!=null && !regions[i].surfaces().isEmpty()) {
                    var patches=new ListTag();
                    for(var surface:regions[i].surfaces()) {
                        var entry=new CompoundTag();
                        entry.putString("id",surface.name());
                        long[] xyz=new long[surface.vertices().size()*3];
                        int j=0;
                        for(var vertex:surface.vertices()) {
                            xyz[j++]=Double.doubleToLongBits(vertex.x);
                            xyz[j++]=Double.doubleToLongBits(vertex.y);
                            xyz[j++]=Double.doubleToLongBits(vertex.z);
                        }
                        entry.putLongArray("xyz",xyz);
                        patches.add(entry);
                    }
                    t.put("surfaces",patches);
                } else if(regions[i]!=null) {
                    var r=regions[i].bounds();
                    t.putDouble("x0",r.minX); t.putDouble("y0",r.minY); t.putDouble("z0",r.minZ);
                    t.putDouble("x1",r.maxX); t.putDouble("y1",r.maxY); t.putDouble("z1",r.maxZ);
                }
            }
            Vec3 p=node.offset();
            node.rotation(q);
            t.putDouble("x",p.x); t.putDouble("y",p.y); t.putDouble("z",p.z);
            t.putFloat("a",(float)q.x); t.putFloat("b",(float)q.y);
            t.putFloat("c",(float)q.z); t.putFloat("d",(float)q.w);
            changes.add(t);
            sent[i]=node.localRevision();
        }
        if(changes==null) return null;
        if(full) { refresh=now+20; layout=false; }
        var data=event(dimension).bool("full",full);
        if(full && collider!=0) data.tag().putLong("collider",collider);
        if(full && anchor!=null) data.tag().put("anchor",anchor.encode());
        data.tag().put("parts",changes);
        return data;
    }

    @Override public void close() {
        if(closed) return;
        closed=true;
        if(last!=null) event(level.dimension().location().toString()).bool("remove",true).near(level,last,96);
        nodes.clear();
        slots.clear();
    }
}
