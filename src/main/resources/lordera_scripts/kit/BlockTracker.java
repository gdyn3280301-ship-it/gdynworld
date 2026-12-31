package core.kit;

import com.gaodynasty.gdynworld.api.script.Subscription;
import com.gaodynasty.gdynworld.api.script.WorldWatch;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import com.gaodynasty.gdynworld.api.script.WorldIndex;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.function.BiConsumer;

/** Server thread. One subscription per nearby loaded column, shared across device types. */
public final class BlockTracker implements AutoCloseable {
    private record Watch(WeakReference<LevelChunk> chunk, Subscription sub) {}
    private final Map<Block,BiConsumer<ServerLevel,BlockPos>> handlers = new IdentityHashMap<>();
    private final Map<ServerLevel,Map<Long,Watch>> watches = new IdentityHashMap<>();

    private WorldIndex.Key keySet;

    public void register(BiConsumer<ServerLevel,BlockPos> handler, ResourceLocation... ids) {
        if (keySet!=null) throw new IllegalStateException("Register handlers before refresh");
        for (var id : ids) {
            Block b = BuiltInRegistries.BLOCK.get(id);
            if (b != Blocks.AIR) handlers.merge(b,handler,BiConsumer::andThen);
        }
    }

    public void refresh(MinecraftServer server, int radius) {
        if (keySet==null) {
            var blocks=Set.copyOf(handlers.keySet());
            keySet=WorldIndex.match(state -> blocks.contains(state.getBlock()));
        }
        Map<ServerLevel,Set<Long>> wanted = new IdentityHashMap<>();
        for (var player : server.getPlayerList().getPlayers()) {
            var center = player.chunkPosition();
            var keys = wanted.computeIfAbsent(player.serverLevel(), l -> new HashSet<>());
            for (int x=-radius;x<=radius;x++) for (int z=-radius;z<=radius;z++)
                keys.add(ChunkPos.asLong(center.x+x,center.z+z));
        }
        watches.forEach((level,map) -> {
            Set<Long> keys = wanted.get(level);
            map.entrySet().removeIf(entry -> {
                if (keys != null && keys.contains(entry.getKey())) return false;
                entry.getValue().sub().close();
                return true;
            });
        });
        watches.keySet().retainAll(wanted.keySet());
        wanted.forEach((level,keys) -> {
            var map = watches.computeIfAbsent(level,l -> new HashMap<>());
            for (long key : keys) {
                int x = ChunkPos.getX(key), z = ChunkPos.getZ(key);
                var chunk = level.getChunkSource().getChunkNow(x,z);
                Watch old = map.get(key);
                if (old != null) {
                    if (chunk != null && old.chunk().get() == chunk) continue;
                    old.sub().close();
                    map.remove(key);
                }
                if (chunk == null) continue;
                var sub = WorldWatch.onChange(level,chunk.getPos(),pos -> {
                    if (!level.isLoaded(pos)) return;
                    var handler = handlers.get(level.getBlockState(pos).getBlock());
                    if (handler != null) handler.accept(level,pos.immutable());
                });
                map.put(key,new Watch(new WeakReference<>(chunk),sub));
                java.util.function.LongConsumer discover = packed -> {
                    BlockPos pos=BlockPos.of(packed);
                    var handler=handlers.get(level.getBlockState(pos).getBlock());
                    if (handler!=null) handler.accept(level,pos);
                };
                for (int sy=level.getMinSection();sy<level.getMaxSection();sy++)
                    WorldIndex.visit(level,SectionPos.of(x,sy,z),keySet,discover);
            }
        });
    }

    @Override public void close() {
        watches.values().forEach(map -> map.values().forEach(w -> w.sub().close()));
        watches.clear();
        handlers.clear();
        keySet=null;
    }
}
