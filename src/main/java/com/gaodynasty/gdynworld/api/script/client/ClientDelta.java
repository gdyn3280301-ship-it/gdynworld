package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import java.util.HashMap;

/** Read-only client mirror. Stored independently of client-script listener reloads. */
@EventBusSubscriber(modid=GdynWorld.MOD_ID,value=Dist.CLIENT)
public final class ClientDelta {
    private static final HashMap<String,ClientDelta> TABLES=new HashMap<>();
    private static Level level;
    private static long clock;
    private final Long2ObjectOpenHashMap<Long2ObjectOpenHashMap<float[]>> chunks=new Long2ObjectOpenHashMap<>();
    private long revision;
    private ClientDelta() {}

    public static long version(String name) {
        var t=TABLES.get(name);
        return t==null || level!=Minecraft.getInstance().level ? 0 : t.revision;
    }
    public static float get(String name,BlockPos pos,int column,float fallback) {
        var t=TABLES.get(name);
        if (t==null || level!=Minecraft.getInstance().level) return fallback;
        var page=t.chunks.get(ChunkPos.asLong(pos));
        var row=page==null ? null : page.get(pos.asLong());
        return row==null || column<0 || column>=row.length ? fallback : row[column];
    }
    // Initial chunk packets can precede script startup and the first render callback.
    @SubscribeEvent static void load(LevelEvent.Load event) {
        if (event.getLevel() instanceof net.minecraft.client.multiplayer.ClientLevel)
            ScriptEvents.clientSink=ClientEvents::emit;
    }
    @SubscribeEvent static void unload(LevelEvent.Unload event) {
        if (event.getLevel()==level) { TABLES.clear(); level=null; }
    }
    static void receive(ScriptEvents.Data msg) {
        var current=Minecraft.getInstance().level;
        if (current==null || !current.dimension().location().toString().equals(msg.str("level"))) return;
        if (current!=level) { TABLES.clear(); level=current; }
        if (!msg.tag().contains("parts")) { apply(msg.tag()); return; }
        var parts=msg.tag().getList("parts",net.minecraft.nbt.Tag.TAG_COMPOUND);
        if (parts.size()>32) return;
        for (int i=0;i<parts.size();i++) {
            var part=parts.getCompound(i);
            if (msg.str("level").equals(part.getString("level"))) apply(part);
        }
    }
    private static void apply(net.minecraft.nbt.CompoundTag tag) {
        String name=tag.getString("table");
        if (tag.getBoolean("clear")) { TABLES.remove(name); return; }
        long key=tag.getLong("chunk");
        long[] positions=tag.getLongArray("positions");
        int[] values=tag.getIntArray("values");
        int width=tag.getInt("width");
        if (width<1 || width>16 || positions.length>512 || values.length!=positions.length*(width+1)) return;
        var table=TABLES.computeIfAbsent(name,k -> new ClientDelta());
        if (tag.getBoolean("reset")) table.chunks.remove(key);
        var page=table.chunks.get(key);
        for (int i=0;i<positions.length;i++) {
            long p=positions[i];
            int base=i*(width+1);
            if (values[base]==0) { if (page!=null) page.remove(p); continue; }
            if (page==null) table.chunks.put(key,page=new Long2ObjectOpenHashMap<>());
            float[] row=page.get(p);
            if (row==null || row.length!=width) page.put(p,row=new float[width]);
            for (int j=0;j<width;j++) row[j]=Float.intBitsToFloat(values[base+1+j]);
        }
        if (page!=null && page.isEmpty()) table.chunks.remove(key);
        table.revision=++clock;
    }
}
