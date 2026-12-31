package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import com.gaodynasty.gdynworld.internal.physics.space.PieceSync.*;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** One snapshot in flight per viewer. No queue of deltas on the server. */
final class PieceStream {
    private static final int PAGES = 4;
    private final it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap<Piece> waiting =
            new it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap<>();
    private final Piece[] closest = new Piece[PAGES];
    private final double[] distances = new double[PAGES];
    private Piece current;
    private Full snapshot;
    private List<Section> order;
    private int section, data;
    private final byte[][] templates = new byte[32][];

    void offer(Piece p) { waiting.put(p.net,p); }
    void cancel(int id) {
        waiting.remove(id);
        if (current != null && current.net == id) clear();
    }
    boolean busy() { return current!=null || !waiting.isEmpty(); }
    boolean sending(int id) { return current!=null && current.net==id; }
    boolean waiting(int id) { return waiting.containsKey(id); }

    private void clear() {
        current=null;
        snapshot=null;
        order=null;
        Arrays.fill(templates,null);
    }

    // One pass per send, never across ticks. Strict comparison preserves offer order on ties.
    private int select(ServerPlayer viewer, int limit) {
        int count = 0;
        for (Piece p : waiting.values()) {
            double d = viewer.distanceToSqr(p.middle());
            if (!(d < Double.POSITIVE_INFINITY) || (count == limit && d >= distances[count-1])) continue;
            int i = Math.min(count, limit-1);
            while (i > 0 && d < distances[i-1]) {
                closest[i] = closest[i-1];
                distances[i] = distances[i-1];
                i--;
            }
            closest[i] = p;
            distances[i] = d;
            if (count < limit) count++;
        }
        return count;
    }

    private static double distance(Vec3 eye, Section section) {
        long at = section.at();
        return eye.distanceToSqr((SectionPos.x(at)<<4)+8.5, (SectionPos.y(at)<<4)+8.5,
                (SectionPos.z(at)<<4)+8.5);
    }

    private void start(ServerPlayer viewer, Map<Piece,Full> shared, Piece next) {
        waiting.remove(next.net);
        current=next;
        snapshot=shared.computeIfAbsent(next,Piece::full);
        section=data=0;
        order=snapshot.sections();
        if (order.size()>1) {
            Vec3 eye=current.pose().local(viewer.position());
            order=new ArrayList<>(order);
            order.sort(Comparator.comparingDouble(s -> distance(eye,s)));
        }
    }

    private int page(ServerPlayer viewer) {
        boolean first=section==0 && data==0;
        int slot=-1, cost=256;
        long at=0;
        List<Section> blocks=List.of();
        if (section<order.size()) {
            Section s=order.get(section++);
            at=s.at();
            blocks=List.of(s);
            byte[] raw=s.encoded();
            if (order.size()>1) {
                slot=Arrays.hashCode(raw)&31;
                if (Arrays.equals(raw,templates[slot])) blocks=List.of();
                else templates[slot]=raw;
            }
            if (!blocks.isEmpty()) cost+=raw.length;
        }
        int from=data;
        if (section==order.size()) while (data<snapshot.data().size() && data-from<64) {
            var d=snapshot.data().get(data);
            int bytes=16+(d.tag()==null ? 0 : d.tag().sizeInBytes());
            if (cost+bytes>32768 && (data>from || !blocks.isEmpty() || slot>=0)) break;
            cost+=bytes;
            ++data;
        }
        boolean last=section==order.size() && data==snapshot.data().size();
        var part=new Full(snapshot.body(),snapshot.piece(),snapshot.land(),snapshot.local(),snapshot.on(),
                snapshot.skin(),snapshot.decorative(),blocks,snapshot.data().subList(from,data));
        if (first && last) PacketDistributor.sendToPlayer(viewer,part);
        else PacketDistributor.sendToPlayer(viewer,new Page(part,first,last,slot,at));
        if (last) {
            var bend=current.bentAlready();
            if (bend!=null) PacketDistributor.sendToPlayer(viewer,bend);
            var wear=current.worn(true);
            if (wear!=null) PacketDistributor.sendToPlayer(viewer,wear);
            var air=current.air.now();
            if (air!=null) PacketDistributor.sendToPlayer(viewer,air);
            clear();
        }
        return cost;
    }

    void send(ServerPlayer viewer,Map<Piece,Full> shared) {
        int budget=65536;
        int count = 0, cursor = 0;
        try {
            for (int pages=0; pages<PAGES && budget>0; ++pages) {
                if (current==null) {
                    if (waiting.isEmpty()) break;
                    if (count == 0) count = select(viewer, PAGES-pages);
                    while (cursor<count && waiting.get(closest[cursor].net)!=closest[cursor]) cursor++;
                    if (cursor==count) break;
                    start(viewer,shared,closest[cursor++]);
                }
                budget-=page(viewer);
            }
        } finally {
            Arrays.fill(closest,null);
        }
    }
}
