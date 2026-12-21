package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import com.gaodynasty.gdynworld.internal.pack.Packs;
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
        return n.startsWith("COL_BOX_") || n.startsWith("COL_CONVEX_") || n.startsWith("COL_MESH_");
    }
    public static Shape asset(String asset) {
        var id=ResourceLocation.parse(asset.endsWith(".glb")?asset:asset+".glb");
        if(!id.getPath().startsWith("models/") || id.getPath().contains(".."))
            throw new IllegalArgumentException("Expected namespace:models/path.glb");
        for(var root:Packs.roots(Packs.ASSETS,true)) if(root.namespace().equals(id.getNamespace())) {
            try {
                var base=root.dir().toRealPath();
                var path=base.resolve(id.getPath()).toRealPath();
                if(!path.startsWith(base) || !Files.isRegularFile(path) || Files.size(path)>LIMIT)
                    throw new IllegalArgumentException("Invalid collision asset "+id);
                try(var stream=Files.newInputStream(path)) { return decode(stream.readNBytes(LIMIT+1)); }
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
                parts.add(readMesh(get("meshes",node.get("mesh").getAsInt()),world,name.toUpperCase(Locale.ROOT)));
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

    private Shape readMesh(JsonObject mesh,Matrix4d world,String name) {
        boolean box=name.startsWith("COL_BOX_"), hull=name.startsWith("COL_CONVEX_");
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
        var lo=new Vector3d(Double.POSITIVE_INFINITY);
        var hi=new Vector3d(Double.NEGATIVE_INFINITY);
        for(var p:points) {
            var v=new Vector3d(p.x,p.y,p.z); lo.min(v); hi.max(v);
        }
        var center=world.transformPosition(lo.lerp(hi,.5,new Vector3d()));
        var scale=world.getScale(new Vector3d());
        var size=hi.sub(lo).mul(scale);
        if(world.determinant3x3()<0) world=new Matrix4d(world).scale(-1,1,1);
        var unit=new Matrix4d(world).scale(1/scale.x,1/scale.y,1/scale.z);
        check(Math.abs(unit.determinant3x3()-1)<1e-7,"Sheared box, use COL_CONVEX_");
        return Colliders.compound(new Box(new Pose(new Vec3(center.x,center.y,center.z),
                unit.getNormalizedRotation(new Quaterniond())),new Vec3(size.x,size.y,size.z)));
    }
}
