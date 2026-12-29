package creation.tools;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.*;

/** Opt-in construction session. Only newly placed timbers can become debris. */
@Script(defaultOn = false)
public final class BuildFrame extends RuleScript {
    private record Project(ServerLevel level,UUID builder) {}
    private final Map<Project,FrameRegions> projects = new LinkedHashMap<>();
    private static final Direction[] SIDES = Direction.values();
    private int cursor;

    private static FrameLoads.Member member(BlockState state) {
        double weight = 9.81*com.gaodynasty.gdynworld.internal.physics.backend.Materials.weight(state);
        double scale = state.is(BlockTags.LOGS) ? 1.6 : 1;
        return new FrameLoads.Member(weight,480*scale,180*scale,360*scale);
    }

    @Override public void onAttach(MinecraftServer server) {
        listen(BlockEvent.EntityPlaceEvent.class,event -> {
            if (!(event.getLevel() instanceof ServerLevel level) || level instanceof SpaceLevel
                    || !(event.getEntity() instanceof ServerPlayer player) || !player.isCreative()
                    || !player.hasPermissions(2) || !player.getOffhandItem().is(Items.SCAFFOLDING)
                    || !event.getBlockSnapshot().getState().isAir()) return;
            BlockState s = event.getPlacedBlock();
            if (!(s.is(BlockTags.LOGS) || s.is(BlockTags.PLANKS)) || s.hasBlockEntity()
                    || !s.isCollisionShapeFullBlock(level,event.getPos())) return;
            var key = new Project(level,player.getUUID());
            if (!projects.containsKey(key) && projects.size()>=32) return;
            projects.computeIfAbsent(key,k -> new FrameRegions()).add(event.getPos().immutable(),s);
        });
    }

    @Update(interval = 5)
    public void update(MinecraftServer server) {
        if (projects.isEmpty()) return;
        if (cursor>=projects.size()) cursor = 0;
        var key = projects.keySet().stream().skip(cursor++).findFirst().orElseThrow();
        var regions = projects.get(key);
        if (regions.empty()) { projects.remove(key); return; }
        var level = key.level;
        if (!Bodies.available(level) || !Bodies.backend(level).equals("builtin")) return;
        var player = server.getPlayerList().getPlayer(key.builder);
        if (player == null || !player.isCreative() || !player.hasPermissions(2)) { projects.remove(key); return; }
        if (player.serverLevel() != level) return;
        var region = regions.next();

        var cells = region.cells;
        var anchors = new ArrayDeque<BlockPos>();
        var footings = new LinkedHashSet<BlockPos>();
        var buildings = BuildingManager.get(level);
        Set<BlockPos> removed=null;
        for (var e : cells.entrySet()) {
            var pos=e.getKey();
            if (!level.isLoaded(pos)) return;
            if (level.getBlockState(pos)!=e.getValue() || buildings.at(pos)!=null) {
                if (removed==null) removed=new LinkedHashSet<>();
                removed.add(pos);
            }
        }
        if (removed!=null) {
            regions.remove(region,removed);
            return;
        }
        // Revisit deferred joins after edits. Never extract an unregistered bridge.
        for (var it=region.oversizedJoints.iterator();it.hasNext();) {
            var pos=it.next();
            boolean adjacent=false;
            for (var d : SIDES) if (cells.containsKey(pos.relative(d))) { adjacent=true; break; }
            if (adjacent && (!level.isLoaded(pos) || !level.isEmptyBlock(pos))) return;
            it.remove();
        }
        for (var pos : cells.keySet()) {
            var below = pos.below();
            if (!cells.containsKey(below) && level.getBlockState(below).isFaceSturdy(level,below,Direction.UP)) {
                footings.add(pos);
            }
        }
        if (footings.equals(region.stable)) return;
        var members = new LinkedHashMap<BlockPos,FrameLoads.Member>();
        cells.forEach((pos,state) -> members.put(pos,member(state)));
        var result = FrameLoads.solve(members,footings);
        var floating = new LinkedHashSet<>(result.unsupported());
        if (floating.isEmpty()) {
            if (result.peak()<=1) { region.stable=footings; return; }
            // Release only the critical member. Recompute load paths before any further release.
            floating.add(result.weakest());
        }
        // At most one unsupported island per update, never collect adjacent world blocks.
        var island = new LinkedHashSet<BlockPos>();
        var root = floating.iterator().next();
        anchors.add(root);
        floating.remove(root);
        while (!anchors.isEmpty() && island.size()<256) {
            var here = anchors.remove();
            if (level.getBlockState(here)!=cells.get(here) || buildings.at(here)!=null
                    || !level.mayInteract(player,here) || !level.getWorldBorder().isWithinBounds(here)) return;
            island.add(here);
            for (var d : SIDES) {
                var n = here.relative(d);
                if (floating.remove(n)) anchors.add(n);
            }
        }
        if (!Bodies.lift(this,level,island,b -> b.keep("lordera_creation:fallen_frame")).isEmpty())
            regions.remove(region,island);
    }
}
