package demo;

import com.gaodynasty.gdynworld.api.physics.SpatialNode;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/** Script-owned assembly. Immutable definitions are shared, connections belong to one instance. */
public final class SceneAssembly {
    /** Outward +Z, tangent +Y. Offsets are in blocks, in the part's own frame. */
    public record Socket(String name,String type,Vec3 offset,Vec3 outward,Vec3 up) {
        public Socket {
            if(name.isBlank() || type.isBlank() || !Double.isFinite(offset.lengthSqr())
                    || !Double.isFinite(outward.lengthSqr()+up.lengthSqr())
                    || outward.lengthSqr()<1e-8 || up.lengthSqr()<1e-8)
                throw new IllegalArgumentException("Invalid socket");
            outward=outward.normalize();
            up=up.normalize();
            if(Math.abs(outward.dot(up))>1e-6) throw new IllegalArgumentException("Non-orthogonal socket");
        }
        public Quaterniond rotation() {
            return new Quaterniond().lookAlong(-outward.x,-outward.y,-outward.z,up.x,up.y,up.z).invert();
        }
    }

    public record Template(String id,SceneStream.PartSpec appearance,List<Socket> sockets) {
        public Template {
            if(id.isBlank()) throw new IllegalArgumentException("Missing type");
            Objects.requireNonNull(appearance);
            sockets=List.copyOf(sockets);
            if(sockets.stream().map(Socket::name).distinct().count()!=sockets.size())
                throw new IllegalArgumentException("Duplicate socket");
        }
        public Socket socket(String name) {
            for(var s:sockets) if(s.name().equals(name)) return s;
            return null;
        }
    }

    public static final class Part {
        public final String key;
        public final Template template;
        public final SpatialNode node;
        private final Part parent;
        private final String plug;
        private final Map<String,Part> children=new HashMap<>();
        private Part(String key,Template template,SpatialNode node,Part parent,String plug) {
            this.key=key; this.template=template; this.node=node; this.parent=parent; this.plug=plug;
        }
        public boolean free(String socket) {
            return template.socket(socket)!=null && !socket.equals(plug) && !children.containsKey(socket);
        }
        public boolean leaf() { return children.isEmpty(); }
        public Part parent() { return parent; }
        public Part child(String port) { return children.get(port); }
        public String plug() { return plug; }

        /** Non-occupying query. Reuse a standalone result node across ticks, even for occupied ports. */
        public boolean sample(String port,SpatialNode result) {
            var socket=template.socket(port);
            if(socket==null) return false;
            if(result==node || result.parent()!=null) throw new IllegalArgumentException("Expected a scratch root");
            result.local(node.toWorld(socket.offset),node.worldRotation(new Quaterniond()).mul(socket.rotation()));
            return true;
        }
    }

    private final SceneStream stream;
    private final Map<String,Part> parts=new HashMap<>();
    private final Part root;
    public SceneAssembly(SceneStream stream,SpatialNode frame,Template base,Vec3 offset,Quaterniond rotation) {
        this.stream=stream;
        var pose=new SpatialNode().local(offset,rotation);
        var node=base.appearance.mount(stream,"base",frame).local(offset,pose.rotation(new Quaterniond()));
        root=new Part("base",base,node,null,null);
        parts.put(root.key,root);
    }
    public Part root() { return root; }
    public Part find(String key) { return parts.get(key); }
    public boolean sample(String key,String port,SpatialNode result) {
        var part=find(key);
        return part!=null && part.sample(port,result);
    }
    public int size() { return parts.size(); }
    public boolean any(Predicate<Part> test) {
        for(var part:parts.values()) if(test.test(part)) return true;
        return false;
    }

    /** Calculate a candidate in parent-local space. No live nodes or occupancy are modified. */
    public static SpatialNode align(Socket target,Socket plug,int turns) {
        if(!target.type.equals(plug.type)) throw new IllegalArgumentException("Mismatched sockets");
        var q=target.rotation().rotateZ(Math.floorMod(turns,4)*Math.PI/2)
                .rotateY(Math.PI).mul(plug.rotation().invert()).normalize();
        var v=q.transform(new Vector3d(plug.offset.x,plug.offset.y,plug.offset.z));
        return new SpatialNode().local(target.offset.subtract(v.x,v.y,v.z),q);
    }

    /** The optional placement check receives a detached world-space pose. */
    public Part attach(String parentKey,String port,Template template,String plug,String key,int turns,
                       Predicate<SpatialNode> allowed) {
        var parent=parts.get(parentKey);
        if(parent==null || !parent.free(port) || parts.containsKey(key) || !stream.hasRoom()) return null;
        var target=parent.template.socket(port);
        var source=template.socket(plug);
        if(source==null || !source.type.equals(target.type)) return null;
        var local=align(target,source,turns);
        var q=local.rotation(new Quaterniond());
        if(allowed!=null) {
            var pose=new SpatialNode().local(parent.node.toWorld(local.offset()),
                    parent.node.worldRotation(new Quaterniond()).mul(q));
            if(!allowed.test(pose)) return null;
        }
        var node=template.appearance.mount(stream,key,parent.node).local(local.offset(),q);
        var part=new Part(key,template,node,parent,plug);
        parent.children.put(port,part);
        parts.put(key,part);
        return part;
    }

    public boolean removeLeaf(String key) {
        var part=find(key);
        if(part==null || part==root || !part.leaf()) return false;
        stream.removeLeaf(part.node);
        part.parent.children.values().remove(part);
        parts.remove(key);
        return true;
    }
}
