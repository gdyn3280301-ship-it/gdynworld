package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.*;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import java.util.*;

/** One named fixed-width table per real level. Server thread only. Close on detach.
 * Rows are world block positions. Updates coalesce until level tick end. */
@EventBusSubscriber(modid=GdynWorld.MOD_ID)
public final class DeltaSync implements AutoCloseable {
    public static final String CHANNEL="lordera:delta_rows";
    private static final Map<ServerLevel,Map<String,DeltaSync>> ALL=PerLevel.map();
    private final ServerLevel level;
    private final String name;
    private final int width;
    private final Long2ObjectOpenHashMap<Page> pages=new Long2ObjectOpenHashMap<>();
    private final LongOpenHashSet dirty=new LongOpenHashSet();
    private boolean closed;
    private static final class Page {
        final Long2ObjectOpenHashMap<float[]> rows=new Long2ObjectOpenHashMap<>();
        final LongOpenHashSet edits=new LongOpenHashSet();
    }

    public DeltaSync(ServerLevel level,String name,int width) {
        if (width<1 || width>16 || level.getServer().getLevel(level.dimension())!=level)
            throw new IllegalArgumentException("Expected real level and 1..16 columns");
        this.level=level;
        this.name=net.minecraft.resources.ResourceLocation.parse(name).toString();
        this.width=width;
        check();
        if (ALL.computeIfAbsent(level,k->new HashMap<>()).putIfAbsent(this.name,this)!=null)
            throw new IllegalStateException("Duplicate table "+name);
    }
    private void check() {
        if (closed || !level.getServer().isSameThread()) throw new IllegalStateException("Inactive or off thread");
    }
    private final float[] scalar=new float[1];
    /** Avoid a temporary varargs array on single-column hot paths. */
    public void put(BlockPos pos,float value) {
        check();
        scalar[0]=value;
        put(pos,scalar);
    }

    public void put(BlockPos pos,float... values) {
        check();
        if (values.length!=width) throw new IllegalArgumentException("Row width");
        long c=ChunkPos.asLong(pos), k=pos.asLong();
        Page page=pages.get(c);
        if (page==null) pages.put(c,page=new Page());
        float[] old=page.rows.get(k);
        boolean same=Arrays.equals(old,values);
        ScriptProfile.event(ScriptProfile.Metric.DELTA_ROW,same || page.edits.contains(k));
        if (same) return;
        if (old==null) page.rows.put(k,values.clone());
        else System.arraycopy(values,0,old,0,width);
        page.edits.add(k);
        dirty.add(c);
    }
    public void remove(BlockPos pos) {
        check();
        long c=ChunkPos.asLong(pos), k=pos.asLong();
        Page page=pages.get(c);
        if (page==null || page.rows.remove(k)==null) return;
        page.edits.add(k);
        dirty.add(c);
    }

    private ScriptEvents.Data packet(long c,boolean reset) {
        var msg=ScriptEvents.of(CHANNEL).str("table",name).str("level",level.dimension().location().toString())
                .integer("width",width).bool("reset",reset);
        msg.tag().putLong("chunk",c);
        return msg;
    }
    // A bundle is scoped to one tracked chunk, so every table has exactly the same recipients.
    private static final class Bundle {
        final List<ServerPlayer> players;
        ScriptEvents.Data first;
        net.minecraft.nbt.ListTag parts;
        int bytes;
        Bundle(List<ServerPlayer> players) { this.players=players; }
        void add(ScriptEvents.Data msg,int size) {
            if (first!=null && (bytes+size>48*1024 || parts!=null && parts.size()>=32
                    || first.str("table").equals(msg.str("table")))) flush();
            ScriptProfile.event(ScriptProfile.Metric.DELTA_PACKET,first!=null);
            if (first==null) first=msg;
            else {
                if (parts==null) {
                    parts=new net.minecraft.nbt.ListTag();
                    parts.add(first.tag());
                }
                parts.add(msg.tag());
            }
            bytes+=size;
        }
        void flush() {
            if (first==null) return;
            ScriptEvents.Data out=first;
            if (parts!=null) {
                out=ScriptEvents.of(CHANNEL).str("level",first.str("level"));
                out.tag().put("parts",parts);
            }
            for (var player:players) out.to(player);
            first=null;
            parts=null;
            bytes=0;
        }
    }

    private void send(long c,Page page,boolean full,Bundle target) {
        if (target.players.isEmpty()) return;
        LongSet keys=full ? page.rows.keySet() : page.edits;
        var it=keys.iterator();
        int remaining=keys.size();
        do {
            int n=Math.min(remaining,512);
            long[] positions=new long[n];
            int[] values=new int[n*(width+1)];
            for (int i=0;i<n;i++) {
                float[] row=page.rows.get(positions[i]=it.nextLong());
                if (row==null) continue;
                int offset=i*(width+1);
                values[offset]=1;
                for (int j=0;j<width;j++) values[offset+1+j]=Float.floatToRawIntBits(row[j]);
            }
            var msg=packet(c,full);
            msg.tag().putLongArray("positions",positions);
            msg.tag().putIntArray("values",values);
            target.add(msg,positions.length*8+values.length*4+256+3*(name.length()+msg.str("level").length()));
            full=false;
            remaining-=n;
        } while (remaining>0);
    }

    @SubscribeEvent static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var tables=ALL.get(level);
        if (tables==null) return;
        Long2ObjectOpenHashMap<Bundle> pending=null;
        for (var table:tables.values()) {
            if (table.dirty.isEmpty()) continue;
            if (pending==null) pending=new Long2ObjectOpenHashMap<>();
            var it=table.dirty.iterator();
            while (it.hasNext()) {
                long c=it.nextLong();
                Bundle bundle=pending.get(c);
                if (bundle==null) {
                    bundle=new Bundle(level.getChunkSource().chunkMap.getPlayers(new ChunkPos(c),false));
                    pending.put(c,bundle);
                }
                Page page=table.pages.get(c);
                table.send(c,page,false,bundle);
                page.edits.clear();
                if (page.rows.isEmpty()) table.pages.remove(c);
            }
            table.dirty.clear();
        }
        if (pending!=null) for (Bundle bundle:pending.values()) bundle.flush();
    }
    @SubscribeEvent static void watch(ChunkWatchEvent.Sent event) {
        var tables=ALL.get(event.getLevel());
        if (tables==null) return;
        long c=event.getPos().toLong();
        Bundle target=null;
        for (var t:tables.values()) {
            Page page=t.pages.get(c);
            if (page==null) continue;
            if (target==null) target=new Bundle(List.of(event.getPlayer()));
            t.send(c,page,true,target);
        }
        if (target!=null) target.flush();
    }
    @SubscribeEvent static void leave(ChunkWatchEvent.UnWatch event) {
        var tables=ALL.get(event.getLevel());
        if (tables==null) return;
        long c=event.getPos().toLong();
        for (var t:tables.values()) if (t.pages.containsKey(c)) t.packet(c,true).to(event.getPlayer());
    }
    @SubscribeEvent static void unload(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var tables=ALL.remove(level);
        if (tables!=null) for (var t:tables.values()) t.dispose();
    }
    private void dispose() { closed=true; pages.clear(); dirty.clear(); }
    @Override public void close() {
        if (closed) return;
        check();
        var tables=ALL.get(level);
        if (tables!=null) tables.remove(name,this);
        dispose();
        packet(0,false).bool("clear",true).dimension(level);
    }
}
