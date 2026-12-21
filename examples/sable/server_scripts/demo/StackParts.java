package demo;

import com.gaodynasty.gdynworld.api.physics.*;
import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import java.util.ArrayList;
import java.util.List;

/** Coordinates in blocks, local Y up, origin at the bottom centre. */
public final class StackParts {
    /** First block bottom centre in part coordinates. Local +Y is the build normal. */
    public record Site(String face,Vec3 first,int width,int depth) {
        public Site {
            if(face.isBlank() || !Double.isFinite(first.lengthSqr()) || width<1 || depth<1 || width>8 || depth>8)
                throw new IllegalArgumentException("Invalid build plane");
        }
        public Pose frame(SpatialNode node) {
            return new Pose(node.toWorld(first),node.worldRotation(new Quaterniond()));
        }
    }
    public record Piece(SceneAssembly.Template template,Shape shape,Site site) {
        public Piece socket(String name,int channel,Vec3 offset,boolean up) {
            var sockets=new ArrayList<>(template.sockets());
            sockets.add(new SceneAssembly.Socket(name,"mount",channel,offset,new Vec3(0,up?1:-1,0),new Vec3(0,0,1)));
            return new Piece(new SceneAssembly.Template(template.id(),template.appearance(),sockets),shape,site);
        }
        public Piece buildOn(String face,Vec3 first,int width,int depth) {
            if(template.appearance().region().surfaces().stream().noneMatch(f->f.name().equals(face)))
                throw new IllegalArgumentException("Unknown patch "+face);
            return new Piece(template,shape,new Site(face,first,width,depth));
        }
    }
    private record Panel(String face,double x,double bottom,double width,double height,double depth) {}
    public static final Piece DECK=piece("deck",new Panel("mount",0,0,3,.16,2)).buildOn("mount",new Vec3(-1,.16,-.5),3,2).socket("mount",2,new Vec3(0,.16,0),true);
    public static final Piece RACK=piece("rack",new Panel("slot",0,0,1.2,.12,1.2),
            new Panel("rim",-.5,.12,.2,.38,1.2),new Panel("rim",.5,.12,.2,.38,1.2));
    public static final Piece INSERT=piece("insert",new Panel("stack",0,0,.72,.54,1));
    public static final Piece CAP=piece("cap",new Panel("grid",0,0,1.2,.15,1.2)).buildOn("grid",new Vec3(0,.15,0),1,1).socket("grid",2,new Vec3(0,.15,0),true);
    public static final Piece WING=piece("wing",new Panel("engine_mount",0,0,2.6,.14,1.1)).socket("engine_mount",2,new Vec3(.5,.14,0),true);
    public static final Piece ENGINE=piece("engine",new Panel("housing",0,0,.6,.56,.92)).socket("base",2,Vec3.ZERO,false);
    public static Piece definition(SceneAssembly.Part part) {
        return switch(part.template.id()) {
            case "deck" -> DECK;
            case "wing" -> WING;
            case "engine" -> ENGINE;
            case "rack" -> RACK;
            case "insert" -> INSERT;
            case "cap" -> CAP;
            default -> throw new IllegalArgumentException(part.key);
        };
    }
    public record Fragment(String key,Piece piece,Pose local) {}
    public static List<Fragment> branch(SceneAssembly.Part part) {
        var result=new ArrayList<Fragment>();
        collect(part,pose(part.node),result);
        return List.copyOf(result);
    }
    private static void collect(SceneAssembly.Part part,Pose root,List<Fragment> result) {
        var p=pose(part.node);
        result.add(new Fragment(part.key,definition(part),new Pose(root.local(p.position()),root.rotation().invert().mul(p.rotation()))));
        for(var child:part.branches()) collect(child,root,result);
    }

    private static Piece piece(String id,Panel... panels) {
        var faces=new ArrayList<PartRay.Surface>();
        var boxes=new ArrayList<Box>();
        for(var p:panels) {
            boxes.add(new Box(new Pose(new Vec3(p.x,p.bottom+p.height/2,0)),new Vec3(p.width,p.height,p.depth)));
            double l=p.x-p.width/2,r=l+p.width,b=p.bottom,t=b+p.height,z=p.depth/2;
            var a=new Vec3(l,b,-z); var d=new Vec3(r,b,-z);
            var e=new Vec3(l,b,z); var f=new Vec3(r,b,z);
            var A=new Vec3(l,t,-z); var D=new Vec3(r,t,-z);
            var E=new Vec3(l,t,z); var F=new Vec3(r,t,z);
            faces.add(new PartRay.Surface(p.face,A,E,F,D));
            faces.add(new PartRay.Surface("bottom",a,d,f,e));
            faces.add(new PartRay.Surface("wall",a,A,D,d));
            faces.add(new PartRay.Surface("wall",e,f,F,E));
            faces.add(new PartRay.Surface("wall",a,e,E,A));
            faces.add(new PartRay.Surface(id.equals("deck")?"wing_root":"wall",d,D,F,f));
        }
        var spec=new SceneStream.PartSpec("stack_"+id,new PartRay.Region(faces));
        return new Piece(new SceneAssembly.Template(id,spec,List.of()),new Shape(boxes),null);
    }
    public static Pose pose(SpatialNode node) {
        return new Pose(node.worldPosition(),node.worldRotation(new Quaterniond()));
    }
    public static boolean intersects(Shape a,Pose pa,Shape b,Pose pb) {
        for(var first:a.boxes()) for(var second:b.boxes())
            if(Colliders.overlaps(pa,first,pb,second)) return true;
        return false;
    }
    public static Shape compound(SceneAssembly tree) {
        return compound(branch(tree.root()));
    }
    public static Shape compound(List<Fragment> fragments) {
        var boxes=new ArrayList<Box>();
        for(var fragment:fragments) {
            var frame=fragment.local;
            for(var box:fragment.piece.shape.boxes()) {
                var local=new Pose(frame.world(box.local().position()),
                        frame.rotation().mul(box.local().rotation()));
                boxes.add(new Box(local,box.size()));
            }
        }
        return new Shape(boxes);
    }
}
