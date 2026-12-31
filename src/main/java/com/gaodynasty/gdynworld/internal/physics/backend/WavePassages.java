package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.portal.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Cut stencil edges at apertures. A transmitted pulse uses the strongest exposed
 * opening sample, never a full-strength duplicate of the source explosion. */
final class WavePassages {
    private record Edge(Door in, Vec3 hit, double distance) {}
    private final Int2ObjectOpenHashMap<Edge> edges=new Int2ObjectOpenHashMap<>();
    private final BitSet cut=new BitSet();
    private final Map<Door,Exit> exits=new LinkedHashMap<>();
    private final ServerLevel level;
    private final Vec3 center;
    private final double radius;
    private final Doors doors;

    static WavePassages find(ServerLevel level,Vec3 center,double radius,BlockPos base,java.util.function.Predicate<Vec3> inside) {
        if (!GdynServerConfig.portals() || Doors.all(level).isEmpty()) return null;
        var result=new WavePassages(level,center,radius,base,inside);
        return result.edges.isEmpty() ? null : result;
    }

    private WavePassages(ServerLevel level,Vec3 center,double radius,BlockPos base,java.util.function.Predicate<Vec3> inside) {
        this.level=level;
        this.center=center;
        this.radius=radius;
        doors=Doors.of(level);
        for (Door in:doors.nearby(doors.list(),center,radius+1,new ArrayList<>())) {
            if (in.to()==0 && !doors.interdimensional(in.id())) continue;
            var box=in.bounds().inflate(1);
            if (!box.inflate(radius).contains(center)) continue;
            for (int z=lo(box.minZ,base.getZ());z<=hi(box.maxZ,base.getZ());z++)
                for (int y=lo(box.minY,base.getY());y<=hi(box.maxY,base.getY());y++)
                    for (int x=lo(box.minX,base.getX());x<=hi(box.maxX,base.getX());x++) {
                        Vec3 a=base.offset(x,y,z).getCenter();
                        if (in.front(a)<0) continue;
                        int i=x+y*32+z*1024;
                        for (int d=0;d<6;d++) {
                            double s=(d&1)==0 ? -1 : 1;
                            Vec3 b=a.add(d<2?s:0,d==2||d==3?s:0,d>=4?s:0);
                            Vec3 hit=in.hit(in,a,b);
                            if (hit==null || hit.distanceToSqr(center)>=radius*radius || !inside.test(hit)) continue;
                            int key=i*6+d;
                            Edge before=edges.get(key);
                            double distance=hit.distanceToSqr(a);
                            if (before!=null && before.distance<=distance) continue;
                            edges.put(key,new Edge(in,hit,distance));
                            cut.set(key);
                            cut.set((i+PressureWave.OFF[d])*6+(d^1));
                        }
                    }
        }
    }

    private static int lo(double v,int base) { return Math.max(1,(int)Math.floor(v)-base); }
    private static int hi(double v,int base) { return Math.min(31,(int)Math.floor(v)-base); }

    boolean cut(int key) { return cut.get(key); }

    void sample(int key,float pressure) {
        if (pressure<=.001f) return;
        Edge edge=edges.get(key);
        if (edge==null) return;
        Door in=edge.in;
        Exit previous=exits.get(in);
        if (previous!=null && previous.pressure>=pressure) return;
        exits.put(in,new Exit(edge.hit,pressure));
    }

    private record Exit(Vec3 point,float pressure) {}

    List<PressureWave.Outlet> outlets() {
        List<PressureWave.Outlet> out=new ArrayList<>();
        for (var e:exits.entrySet()) {
            Door in=e.getKey();
            if (doors.get(in.id())!=in) continue;
            Doors.Exit other=doors.exit(in.id());
            ServerLevel target=other==null ? level : other.level();
            Door door=other==null ? doors.get(in.to()) : other.door();
            if (door==null || (other==null && door.to()!=in.id()) || target.getServer().getLevel(target.dimension())!=target) continue;
            Way way=new Way(in,door);
            Vec3 point=way.point(e.getValue().point);
            if (!door.within(point,0)) continue;
            Vec3 at=point.add(door.normal().scale(.51));
            BlockPos pos=BlockPos.containing(at);
            if (!target.isInWorldBounds(pos) || !target.hasChunkAt(pos)
                    || !target.getWorldBorder().isWithinBounds(pos)) continue;
            double remaining=radius-center.distanceTo(e.getValue().point);
            if (remaining<.5) continue;
            float amplitude=(float)(Math.min(1,e.getValue().pressure)*.8/Math.max(1,way.scale()));
            out.add(new PressureWave.Outlet(target,at,door,(float)remaining,amplitude));
        }
        out.sort(Comparator.comparingDouble(PressureWave.Outlet::amplitude).reversed());
        if (out.size()>4) out.subList(4,out.size()).clear();
        double sum=out.stream().mapToDouble(PressureWave.Outlet::amplitude).sum();
        if (sum>1) out.replaceAll(o -> new PressureWave.Outlet(o.level(),o.center(),o.door(),
                o.radius(),(float)(o.amplitude()/sum)));
        return out;
    }
}
