package creation.tools;

import com.gaodynasty.gdynworld.api.physics.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** A local workstation and its actual storage. No copied inventory or world building entry. */
public record ShipWorkshop(UUID id, UUID owner, UUID pieceId, BlockPos work, BlockPos storage, BlockPos entry) {
    private static final String KEY = "lordera_creation:workshops";
    private static final Direction[] FACES = Direction.values();
    private record Start(UUID body, UUID piece, BlockPos cell, int tick) {}
    private static final Map<UUID,Start> pending = new LinkedHashMap<>();

    private CompoundTag save() {
        var tag = new CompoundTag();
        tag.putUUID("id",id);
        tag.putUUID("owner",owner);
        tag.putUUID("piece",pieceId);
        tag.putLong("work",work.asLong());
        tag.putLong("storage",storage.asLong());
        tag.putLong("entry",entry.asLong());
        return tag;
    }

    public static List<ShipWorkshop> sites(RigidBody body) {
        if (!body.hasData(KEY)) return List.of();
        CompoundTag list = body.data().getCompound(KEY);
        List<ShipWorkshop> sites = new ArrayList<>();
        for (String key : list.getAllKeys()) {
            var t = list.getCompound(key);
            if (t.hasUUID("id") && t.hasUUID("owner") && t.hasUUID("piece"))
                sites.add(new ShipWorkshop(t.getUUID("id"),t.getUUID("owner"),t.getUUID("piece"),
                        BlockPos.of(t.getLong("work")),BlockPos.of(t.getLong("storage")),BlockPos.of(t.getLong("entry"))));
        }
        return List.copyOf(sites);
    }

    static void transfer(Bodies.PieceTransfer event) {
        var source=event.from().body();
        var target=event.to().body();
        for (var site : sites(source)) {
            if (!site.pieceId.equals(event.from().pieceId()) || !event.moved().test(site.work)) continue;
            var next=new ShipWorkshop(site.id,site.owner,event.to().pieceId(),event.map(site.work),
                    event.map(site.storage),event.map(site.entry));
            String key=site.id.toString();
            var registered=target.data().getCompound(KEY);
            registered.put(key,next.save());
            target.data().put(KEY,registered);
            if (source!=target) source.data().getCompound(KEY).remove(key);
        }
    }

    private static final String BARREL="lordera_creation:workshop_owner";
    private void unregister(RigidBody body) {
        for (var p : body.pieces()) if (pieceId.equals(p.pieceId()) && originalBarrel(p)) {
            var barrel=p.level().getBlockEntity(p.at(storage));
            if (barrel!=null) {
                barrel.getPersistentData().remove(BARREL);
                barrel.setChanged();
            }
        }
        body.data().getCompound(KEY).remove(id.toString());
    }

    private boolean originalBarrel(BlockPiece p) {
        var barrel=p.level().getBlockEntity(p.at(storage));
        if (barrel==null) return false;
        var data=barrel.getPersistentData();
        return data.hasUUID(BARREL) && id.equals(data.getUUID(BARREL));
    }

    public record Active(Vec3 workplace, Vec3 entrance, Vec3 velocity, Container inventory) {}

    /** Resolve only for the current operation. Missing worktop, severed path or blocked entrance pauses work. */
    public Active resolve(RigidBody body) {
        if (!body.active() || !body.simulated() || !body.hasData(KEY) || !body.data().getCompound(KEY).getCompound(id.toString()).equals(save())) return null;
        for (var p : body.pieces()) if (p.pieceId().equals(pieceId) && valid(p) && originalBarrel(p)
                && p.level().getBlockEntity(p.at(storage)) instanceof Container inventory)
            return new Active(p.world(work),p.world(entry),p.velocity(entry),inventory);
        return null;
    }

    private boolean valid(BlockPiece p) {
        if (!p.get(work).is(Blocks.CRAFTING_TABLE) || !p.get(storage).is(Blocks.BARREL)
                || !p.get(entry).isAir() || !p.get(entry.above()).isAir() || p.get(entry.below()).isAir()) return false;
        var queue = new ArrayDeque<BlockPos>();
        var seen = new HashSet<BlockPos>();
        queue.add(work);
        seen.add(work);
        while (!queue.isEmpty()) {
            var c = queue.remove();
            if (c.equals(storage)) return true;
            for (var d : FACES) {
                var n = c.relative(d);
                if (n.distManhattan(work)<=6 && seen.add(n) && !p.get(n).isAir()) queue.add(n);
            }
        }
        return false;
    }

    static String select(ServerPlayer player, BlockPiece p, BlockPos cell) {
        UUID who = player.getUUID();
        var body = p.body();
        int now = body.level().getServer().getTickCount();
        var start = pending.remove(who);
        if (!player.hasPermissions(2) || body.tag().isEmpty()) return "denied";
        var sites = sites(body);
        for (var site : sites) {
            if (!who.equals(site.owner)) continue;
            var original = body.pieces().stream().filter(x -> x.pieceId().equals(site.pieceId)).findFirst();
            if (original.isEmpty() || !original.get().get(site.work).is(Blocks.CRAFTING_TABLE)) {
                site.unregister(body);
                return "removed";
            }
        }
        for (var site : sites) {
            if (!site.pieceId.equals(p.pieceId())) continue;
            if (site.work.equals(cell)) {
                if (!who.equals(site.owner)) return "denied";
                site.unregister(body);
                return "removed";
            }
            if (site.storage.equals(cell)) return "busy";
        }
        if (p.get(cell).is(Blocks.CRAFTING_TABLE)) {
            if (pending.size()>=128) pending.remove(pending.keySet().iterator().next());
            pending.put(who,new Start(body.id(),p.pieceId(),cell.immutable(),now));
            return "storage";
        }
        if (start == null || !start.body.equals(body.id()) || !start.piece.equals(p.pieceId())
                || now-start.tick>600 || sites.size()>=32 || start.cell.distManhattan(cell)>6) return "invalid";
        for (var site : sites) if (site.pieceId.equals(p.pieceId()) && site.work.equals(start.cell)) return "busy";
        for (var d : Direction.Plane.HORIZONTAL) {
            var site = new ShipWorkshop(UUID.randomUUID(),who,p.pieceId(),start.cell,cell.immutable(),start.cell.relative(d));
            if (!site.valid(p)) continue;
            var barrel=p.level().getBlockEntity(p.at(cell));
            if (!(barrel instanceof Container)) return "invalid";
            barrel.getPersistentData().putUUID(BARREL,site.id);
            barrel.setChanged();
            var list = body.data().getCompound(KEY);
            list.put(site.id.toString(),site.save());
            body.data().put(KEY,list);
            return "registered";
        }
        return "invalid";
    }
}
