package core;

import com.gaodynasty.gdynworld.api.physics.*;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.level.BlockEvent;
import java.util.*;

@Script(defaultOn = true)
public class LooseSand extends RuleScript {
    private static final String TAG = "core:loose_sand";
    // Never identify a loose cell by the temporary slot of its hidden chunk.
    private record Site(ServerLevel level, UUID piece, BlockPos pos) {}
    private static Site site(ServerLevel level,BlockPos pos) {
        if (!(level instanceof SpaceLevel space)) return new Site(level,null,pos.immutable());
        var piece=space.piece(pos);
        return piece==null ? null : new Site(space.owner(),piece.pieceId(),piece.cell(pos));
    }

    private void track(Site site,BlockState state) {
        if (site==null) return;
        placed.remove(site);
        if (GdynServerConfig.fallPhysics() && sand(state) && placed.size()<4096) placed.put(site,state);
    }
    private final Map<Site,BlockState> placed = new LinkedHashMap<>();
    private static final class Rest {
        Bodies.LandingSite target;
        int samples;
        boolean stable(Bodies.LandingSite site) {
            if (!Objects.equals(target,site)) { target=site; samples=0; }
            return ++samples>=3;
        }
        void reset() { target=null; samples=0; }
    }
    private final Map<RigidBody,Rest> flight = new IdentityHashMap<>();
    private int tick, started;
    private boolean recovered;

    private static boolean sand(BlockState state) {
        return state.is(Blocks.SAND) || state.is(Blocks.RED_SAND);
    }

    @Override public void onAttach(MinecraftServer server) {
        listen(BlockEvent.EntityPlaceEvent.class, e -> {
            if (!GdynServerConfig.fallPhysics() || !(e.getEntity() instanceof ServerPlayer)
                    || !(e.getLevel() instanceof ServerLevel level)) return;
            track(site(level,e.getPos()),e.getPlacedBlock());
        });
        listen(BlockEvent.BreakEvent.class, e -> {
            if (!placed.isEmpty() && e.getLevel() instanceof ServerLevel level)
                placed.remove(site(level,e.getPos()));
        });
        own(Bodies.PIECE_TRANSFER.on(event -> {
            if (placed.isEmpty()) return;
            var id=event.from().pieceId();
            Map<Site,BlockState> moved=null;
            for (var it=placed.entrySet().iterator();it.hasNext();) {
                var entry=it.next();
                var key=entry.getKey();
                if (!id.equals(key.piece) || !event.moved().test(key.pos)) continue;
                if (moved==null) moved=new LinkedHashMap<>();
                moved.put(new Site(event.to().body().level(),event.to().pieceId(),event.map(key.pos)),entry.getValue());
                it.remove();
            }
            if (moved!=null) placed.putAll(moved);
        }));
        own(Bodies.FALL.on(this::fall));
    }

    private void fall(Bodies.Fall event) {
        var source = event.level();
        var level = source instanceof SpaceLevel space ? space.owner() : source;
        var pos = event.pos();
        if (!sand(event.state()) || placed.remove(site(source,pos)) != event.state()
                || source.getBlockState(pos) != event.state() || !Bodies.backend(level).equals("builtin")
                || !Bodies.available(level) || !recovered || flight.size()>=48) return;
        int now = level.getServer().getTickCount();
        if (tick != now) { tick = now; started = 0; }
        if (started>=4) return;
        if (source instanceof SpaceLevel) {
            var piece = BlockPiece.of(source,pos);
            if (piece == null) return;
            var body = Bodies.release(this,piece,piece.cell(pos),TAG);
            if (body != null) { flight.put(body,new Rest()); started++; }
            return;
        }
        for (var body : Bodies.lift(this,level,List.of(pos),b -> b.keep(TAG))) {
            flight.put(body,new Rest());
            started++;
        }
    }

    @Update(interval = 5)
    public void settle(MinecraftServer server) {
        if (!GdynServerConfig.fallPhysics() && !placed.isEmpty()) placed.clear();
        if (!recovered || server.getTickCount()%100 == 0 && (GdynServerConfig.fallPhysics() || !flight.isEmpty())) {
            for (var level : server.getAllLevels())
                for (var body : Bodies.kept(level,TAG)) flight.computeIfAbsent(body,b -> new Rest());
            recovered = true;
        }
        int budget = 4;
        for (var it = flight.entrySet().iterator(); it.hasNext() && budget>0;) {
            var entry = it.next();
            var body = entry.getKey();
            if (!body.active() || body.pieces().size()!=1 || body.pieces().getFirst().size()!=1) {
                it.remove();
                continue;
            }
            var rest=entry.getValue();
            if (!body.simulated()) { rest.reset(); continue; }
            var piece = body.pieces().getFirst();
            var cell = piece.cellAt(body.center());
            if (!sand(piece.get(cell))) { it.remove(); continue; }
            // Local rest on a translating or rotating deck does not imply world-space sleep.
            var target=Bodies.landingSite(body);
            if (target!=null) {
                if (rest.stable(target) && Bodies.landOn(body,target)==Bodies.Landing.DONE) {
                    var dst=target.piece();
                    track(new Site(dst.body().level(),dst.pieceId(),target.cell()),dst.get(target.cell()));
                    it.remove();
                    budget--;
                }
                continue;
            }
            if (!body.asleep() || body.velocity().lengthSqr()>.001 || body.spin().lengthSqr()>.001) {
                rest.reset();
                continue;
            }
            if (!rest.stable(null)) continue;
            var point = piece.world(cell);
            var pos = BlockPos.containing(point);
            var level = body.level();
            if (!level.isLoaded(pos) || !level.isEmptyBlock(pos) || point.distanceToSqr(Vec3.atCenterOf(pos))>.01
                    || piece.direction(Direction.UP).y<.995 || !level.getWorldBorder().isWithinBounds(pos)
                    || !level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),Direction.UP)
                    || BuildingManager.get(level).at(pos)!=null || !level.getEntities(null,new AABB(pos).deflate(.001)).isEmpty()) continue;
            var axis = piece.direction(Direction.EAST);
            if (Math.max(Math.abs(axis.x),Math.abs(axis.z))<.995) continue;
            if (Bodies.landExactly(body,pos)==Bodies.Landing.DONE) {
                track(site(level,pos),level.getBlockState(pos));
                it.remove();
                budget--;
            }
        }
    }
}
