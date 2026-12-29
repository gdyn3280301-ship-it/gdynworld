package creation.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.*;

/** Vertical gravity loads on a grid frame. Forces in solver units, moments in force-blocks.
 * Distribute once along shortest paths to the footings. No world reads or mutations. */
public final class FrameLoads {
    private FrameLoads() {}
    public record Member(double weight,double compression,double shear,double bending) {
        public Member {
            if (!(weight>=0 && compression>0 && shear>0 && bending>0
                    && Double.isFinite(weight+compression+shear+bending)))
                throw new IllegalArgumentException("Invalid member capacity");
        }
    }

    public record Load(double force,double momentX,double momentZ,double utilization) {}
    public record Result(Map<BlockPos,Load> loads,Set<BlockPos> unsupported,BlockPos weakest,double peak) {}
    private static final Direction[] SIDES = Direction.values();

    private static final class Node {
        final BlockPos at;
        final Member member;
        int distance = -1;
        double force,mx,mz,peak;
        Node(BlockPos at,Member member) {
            this.at = at.immutable();
            this.member = member;
            force = member.weight;
        }
    }

    public static Result solve(Map<BlockPos,Member> members,Set<BlockPos> anchors) {
        var nodes = new LinkedHashMap<BlockPos,Node>();
        var order = new ArrayList<Node>(members.size());
        members.forEach((pos,member) -> {
            Node n = new Node(pos,member);
            nodes.put(n.at,n);
            if (anchors.contains(n.at)) { n.distance=0; order.add(n); }
        });
        for (int i=0;i<order.size();i++) {
            Node n = order.get(i);
            for (var d : SIDES) {
                Node child = nodes.get(n.at.relative(d));
                if (child==null || child.distance>=0) continue;
                child.distance=n.distance+1;
                order.add(child);
            }
        }
        Node[] parents = new Node[6];
        double[] weights = new double[6];
        for (int i=order.size()-1;i>=0;i--) {
            Node n = order.get(i);
            if (n.distance==0) {
                n.peak=Math.max(n.peak,n.force/n.member.compression+Math.hypot(n.mx,n.mz)/n.member.bending);
                continue;
            }
            int count=0;
            double sum=0;
            for (var d : SIDES) {
                Node support = nodes.get(n.at.relative(d));
                if (support==null || support.distance!=n.distance-1) continue;
                parents[count]=support;
                boolean column = d.getAxis()==Direction.Axis.Y;
                double capacity=column ? Math.min(n.member.compression,support.member.compression)
                        : Math.min(n.member.shear,support.member.shear);
                weights[count++]=capacity;
                sum+=capacity;
            }
            for (int j=0;j<count;j++) {
                Node support=parents[j];
                double share=weights[j]/sum, f=n.force*share;
                double dx=n.at.getX()-support.at.getX(), dz=n.at.getZ()-support.at.getZ();
                double mx=n.mx*share+dz*f, mz=n.mz*share-dx*f;
                double bend=Math.hypot(mx,mz)/Math.min(n.member.bending,support.member.bending);
                n.peak=Math.max(n.peak,f/weights[j]+bend);
                support.force+=f;
                support.mx+=mx;
                support.mz+=mz;
            }
        }
        var loads=new LinkedHashMap<BlockPos,Load>();
        var unsupported=new LinkedHashSet<BlockPos>();
        double peak=0;
        BlockPos weakest=null;
        for (Node n : nodes.values()) {
            if (n.distance<0) { unsupported.add(n.at); continue; }
            loads.put(n.at,new Load(n.force,n.mx,n.mz,n.peak));
            if (n.peak>peak) { peak=n.peak; weakest=n.at; }
        }
        return new Result(Collections.unmodifiableMap(loads),Collections.unmodifiableSet(unsupported),weakest,peak);
    }
}
