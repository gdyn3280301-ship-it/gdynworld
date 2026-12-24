package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import com.gaodynasty.gdynworld.internal.pack.Packs;
import com.gaodynasty.gdynworld.internal.physics.backend.BuildArea;
import com.google.gson.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.io.IOException;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/** Server-safe bind-pose GLB reader. No materials, external buffers, image or GPU access. */
public final class CollisionGlb {
    private static final int LIMIT=16*1024*1024;
    private final JsonObject doc;
    private final ByteBuffer bin;
    private final Set<Integer> visited=new HashSet<>();
    private final List<Shape> parts=new ArrayList<>();
    private int pointsLeft=8192,facesLeft=8192;
    private final String selected;

    public static boolean collisionNode(String name) {
        var n=name.toUpperCase(Locale.ROOT);
        return n.startsWith("BUILD_") || n.startsWith("TRG_") || n.startsWith("COL_BOX_") || n.startsWith("COL_CONVEX_") || n.startsWith("COL_MESH_");
    }
    /** 能放方块的平面，part 是空串。 */
    public static List<BuildArea> areas(String asset) {
        var found=areas(read(asset));
        if(found.isEmpty()) throw new IllegalArgumentException("No BUILD_ plane in "+asset);
        return found;
    }
    public static List<BuildArea> areas(byte[] glb) {
        return new CollisionGlb(glb,null).areas;
    }
    private final Map<String,Shape> triggers=new LinkedHashMap<>(0);
    /** TRG_ 开头的感应区，键是后面的名字。 */
    public static Map<String,Shape> triggers(String asset) { return triggers(read(asset)); }
    public static Map<String,Shape> triggers(byte[] glb) {
        return Collections.unmodifiableMap(new CollisionGlb(glb,null).triggers);
    }
    private final List<BuildArea> areas=new ArrayList<>(0);
    /** 任意摆放的长方形平面：四个角定出中心、朝外的方向和两条边。 */
    private BuildArea area(Shape plane,boolean mirrored) {
        var mesh=plane.meshes().get(0);
        var p=mesh.points().stream().distinct().toList();
        check(p.size()==4,"BUILD_ node must be one rectangle with 4 corners, found "+p.size());
        var f=mesh.faces().get(0);
        Vec3 a=mesh.points().get(f.a()),n=mesh.points().get(f.b()).subtract(a).cross(mesh.points().get(f.c()).subtract(a)).normalize().scale(mirrored?-1:1);
        Vec3 o=p.get(0);
        var rest=p.stream().skip(1).sorted(Comparator.comparingDouble(v->v.distanceTo(o))).toList();
        Vec3 u=rest.get(0).subtract(o),v=rest.get(1).subtract(o);
        check(Math.abs(u.dot(v))<1e-3*u.length()*v.length() && o.add(u).add(v).distanceTo(rest.get(2))<1e-3,"BUILD_ node is not a rectangle");
        // 右手系：X 沿 u，Y 朝外，Z = X × Y
        Vec3 x=u.normalize(),z=x.cross(n);
        var q=new Quaterniond().setFromNormalized(new org.joml.Matrix3d(x.x,x.y,x.z,n.x,n.y,n.z,z.x,z.y,z.z));
        return new BuildArea("",new Pose(o.add(u.scale(.5)).add(v.scale(.5)),q),u.length(),v.length());
    }
    public static Shape asset(String asset) { return decode(read(asset)); }
    private static byte[] read(String asset) {
        var id=ResourceLocation.parse(asset.endsWith(".glb")?asset:asset+".glb");
        if(!id.getPath().startsWith("models/") || id.getPath().contains(".."))
            throw new IllegalArgumentException("Expected namespace:models/path.glb");
        for(var root:Packs.roots(Packs.ASSETS,true)) if(root.namespace().equals(id.getNamespace())) {
            try {
                var base=root.dir().toRealPath();
                var path=base.resolve(id.getPath()).toRealPath();
                if(!path.startsWith(base) || !Files.isRegularFile(path) || Files.size(path)>LIMIT)
                    throw new IllegalArgumentException("Invalid collision asset "+id);
                try(var stream=Files.newInputStream(path)) { return stream.readNBytes(LIMIT+1); }
            } catch(IOException ex) { throw new IllegalArgumentException("Cannot load collision asset "+id,ex); }
        }
        throw new IllegalArgumentException("Unknown asset pack "+id.getNamespace());
    }

    public static Shape decode(byte[] data) { return decode(data,null); }
    public static Shape decode(byte[] data,String selected) {
        try {
            var glb=new CollisionGlb(data,selected);
            if(glb.parts.isEmpty()) throw new IllegalArgumentException("No matching COL_BOX_, COL_MESH_ or COL_CONVEX_ node");
            if(selected!=null && glb.parts.size()!=1) throw new IllegalArgumentException("Ambiguous collision node "+selected);
            return Colliders.combine(glb.parts.toArray(Shape[]::new));
        } catch(IllegalArgumentException ex) { throw ex; }
        catch(RuntimeException ex) { throw new IllegalArgumentException("Invalid collision GLB",ex); }
    }
    private static void check(boolean ok,String message) {
        if(!ok) throw new IllegalArgumentException(message);
    }
    private static int num(JsonObject obj,String key,int fallback) {
        return obj.has(key)?obj.get(key).getAsInt():fallback;
    }
    private JsonObject get(String array,int index) {
        return doc.getAsJsonArray(array).get(index).getAsJsonObject();
    }

    private CollisionGlb(byte[] data,String selected) {
        this.selected=selected;
        ByteBuffer b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        check(data.length>=28 && data.length<=LIMIT && b.getInt()==0x46546c67 &&
                b.getInt()==2 && b.getInt()==data.length,"Invalid GLB 2 header or size");
        int n=b.getInt();
        check(b.getInt()==0x4e4f534a && n>0 && n<=b.remaining()-8,"Invalid JSON chunk");
        doc=JsonParser.parseString(new String(data,b.position(),n,StandardCharsets.UTF_8)).getAsJsonObject();
        b.position(b.position()+n);
        int size=b.getInt();
        check(b.getInt()==0x004e4942 && size==b.remaining() && !get("buffers",0).has("uri"),"Expected embedded BIN");
        bin=b.slice().order(ByteOrder.LITTLE_ENDIAN);
        for(var id:get("scenes",num(doc,"scene",0)).getAsJsonArray("nodes"))
            visit(id.getAsInt(),new Matrix4d(),0);
    }
    private static double[] values(JsonObject node,String key,int count) {
        var a=node.getAsJsonArray(key);
        check(a.size()==count,"Invalid "+key);
        double[] v=new double[count];
        for(int i=0;i<count;i++) {
            v[i]=a.get(i).getAsDouble();
            check(Double.isFinite(v[i]),"Non-finite "+key);
        }
        return v;
    }
    private void visit(int id,Matrix4d parent,int depth) {
        check(depth<64 && visited.size()<1024 && visited.add(id),"Repeated or excessive GLB node "+id);
        var node=get("nodes",id);
        var world=new Matrix4d(parent);
        if(node.has("matrix")) world.mul(new Matrix4d().set(values(node,"matrix",16)));
        else {
            if(node.has("translation")) {
                var v=values(node,"translation",3); world.translate(v[0],v[1],v[2]);
            }
            if(node.has("rotation")) {
                var v=values(node,"rotation",4);
                world.rotate(new Quaterniond(v[0],v[1],v[2],v[3]).normalize());
            }
            if(node.has("scale")) {
                var v=values(node,"scale",3); world.scale(v[0],v[1],v[2]);
            }
        }
        var name=node.has("name")?node.get("name").getAsString():"";
        if(node.has("mesh") && collisionNode(name) && (selected==null || selected.equals(name))) {
            try {
                check(parts.size()<64 && !node.has("skin") && world.isAffine() && world.isFinite(),
                        "Expected finite rigid collision node without skin");
                var upper=name.toUpperCase(Locale.ROOT);
                var made=readMesh(get("meshes",node.get("mesh").getAsInt()),world,upper);
                if(upper.startsWith("BUILD_")) areas.add(area(made,world.determinant3x3()<0));
                else if(upper.startsWith("TRG_")) check(triggers.put(name.substring(4),made)==null,"Duplicate trigger name");
                else parts.add(made);
            } catch(RuntimeException ex) {
                throw new IllegalArgumentException("GLB collision node "+id+" ("+name+"): "+ex.getMessage(),ex);
            }
        }
        if(node.has("children")) for(var child:node.getAsJsonArray("children"))
            visit(child.getAsInt(),world,depth+1);
    }

    private record Access(ByteBuffer data,int offset,int stride,int count,int type) {
        int index(int i) {
            int p=offset+i*stride;
            return switch(type) {
                case 5121 -> data.get(p)&255;
                case 5123 -> data.getShort(p)&65535;
                default -> data.getInt(p);
            };
        }
    }
    private Access access(int id,boolean position) {
        var a=get("accessors",id);
        var view=get("bufferViews",num(a,"bufferView",-1));
        int type=num(a,"componentType",0);
        int width=position?12:type==5121?1:type==5123?2:4;
        check(!a.has("sparse") && num(view,"buffer",-1)==0 &&
                (position?type==5126 && a.get("type").getAsString().equals("VEC3"):
                (type==5121 || type==5123 || type==5125) && a.get("type").getAsString().equals("SCALAR")),
                "Expected FLOAT VEC3 positions and unsigned scalar indices");
        int count=num(a,"count",0), offset=num(a,"byteOffset",0),stride=num(view,"byteStride",width);
        var bytes=bin.slice(num(view,"byteOffset",0),num(view,"byteLength",-1)).order(ByteOrder.LITTLE_ENDIAN);
        check(count>0 && offset>=0 && stride>=width && offset+(count-1L)*stride+width<=bytes.remaining(),
                "Accessor out of bounds");
        return new Access(bytes,offset,stride,count,type);
    }

    /** 是不是一个没转过的长方体：八个角，每个坐标只有两种值。 */
    private static boolean boxed(List<Vec3> points) {
        var p=points.stream().distinct().toList();
        return p.size()==8 && p.stream().mapToDouble(v->v.x).distinct().count()==2
                && p.stream().mapToDouble(v->v.y).distinct().count()==2 && p.stream().mapToDouble(v->v.z).distinct().count()==2;
    }

    private Shape readMesh(JsonObject mesh,Matrix4d world,String name) {
        boolean trigger=name.startsWith("TRG_"), box=trigger || name.startsWith("COL_BOX_"), hull=name.startsWith("COL_CONVEX_");
        List<Vec3> points=new ArrayList<>();
        var faces=new ArrayList<Face>();
        for(var value:mesh.getAsJsonArray("primitives")) {
            var primitive=value.getAsJsonObject();
            check(num(primitive,"mode",4)==4 && !primitive.has("targets"),"Only rigid triangles supported");
            var pos=access(primitive.getAsJsonObject("attributes").get("POSITION").getAsInt(),true);
            var idx=primitive.has("indices")?access(num(primitive,"indices",-1),false):null;
            int count=idx==null?pos.count:idx.count;
            check(count%3==0 && count/3<=facesLeft && pos.count<=pointsLeft,"Collision geometry budget exceeded");
            pointsLeft-=pos.count;
            facesLeft-=count/3;
            int base=points.size();
            for(int i=0;i<pos.count;i++) {
                int p=pos.offset+i*pos.stride;
                var v=new Vector3d(pos.data.getFloat(p),pos.data.getFloat(p+4),pos.data.getFloat(p+8));
                check(v.isFinite(),"Non-finite position");
                if(!box) world.transformPosition(v);
                points.add(new Vec3(v.x,v.y,v.z));
            }
            for(int j=0;j<count;j+=3) {
                int a=idx==null?j:idx.index(j),b=idx==null?j+1:idx.index(j+1),c=idx==null?j+2:idx.index(j+2);
                check(a>=0 && b>=0 && c>=0 && a<pos.count && b<pos.count && c<pos.count,"Bad triangle index");
                faces.add(new Face(base+a,base+b,base+c));
            }
        }
        if(hull) return Colliders.convex(points.stream().distinct().toList());
        if(!box) return Colliders.mesh(points,faces);
        check(!points.isEmpty(),"Empty box");
        if(trigger && !boxed(points)) {   // 不是方盒子的感应区按凸包算
            var hullPoints=points.stream().distinct().map(p->world.transformPosition(new Vector3d(p.x,p.y,p.z)))
                    .map(v->new Vec3(v.x,v.y,v.z)).toList();
            return Colliders.convex(hullPoints);
        }
        var lo=new Vector3d(Double.POSITIVE_INFINITY);
        var hi=new Vector3d(Double.NEGATIVE_INFINITY);
        for(var p:points) {
            var v=new Vector3d(p.x,p.y,p.z); lo.min(v); hi.max(v);
        }
        var center=world.transformPosition(lo.lerp(hi,.5,new Vector3d()));
        var scale=world.getScale(new Vector3d());
        var size=hi.sub(lo).mul(scale);
        var turned=world.determinant3x3()<0?new Matrix4d(world).scale(-1,1,1):world;
        var unit=new Matrix4d(turned).scale(1/scale.x,1/scale.y,1/scale.z);
        check(Math.abs(unit.determinant3x3()-1)<1e-7,"Sheared box, use COL_CONVEX_");
        return Colliders.compound(new Box(new Pose(new Vec3(center.x,center.y,center.z),
                unit.getNormalizedRotation(new Quaterniond())),new Vec3(size.x,size.y,size.z)));
    }
}
