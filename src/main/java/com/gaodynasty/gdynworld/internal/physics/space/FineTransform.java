package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.api.physics.SizedBlocks;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.physics.backend.Materials;
import com.gaodynasty.gdynworld.internal.physics.backend.Room;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Local sixteenths and 15-degree steps. The server reconstructs the frame from the actual use packet. */
public record FineTransform(int dx, int dy, int dz, int sx, int sy, int sz, int rx, int ry, int rz,
                            int gap, boolean snap) {
    public boolean valid() {
        return dx >= -32 && dx <= 32 && dy >= -32 && dy <= 32 && dz >= -32 && dz <= 32
                && sx >= 1 && sx <= 64 && sy >= 1 && sy <= 64 && sz >= 1 && sz <= 64
                && rx >= -12 && rx <= 12 && ry >= -12 && ry <= 12 && rz >= -12 && rz <= 12
                && gap >= 0 && gap <= 15;
    }

    void write(ByteBuf b) {
        b.writeByte(dx).writeByte(dy).writeByte(dz).writeByte(sx).writeByte(sy).writeByte(sz)
                .writeByte(rx).writeByte(ry).writeByte(rz).writeByte(gap).writeBoolean(snap);
    }
    static FineTransform read(ByteBuf b) {
        return new FineTransform(b.readByte(),b.readByte(),b.readByte(),b.readByte(),b.readByte(),b.readByte(),
                b.readByte(),b.readByte(),b.readByte(),b.readByte(),b.readBoolean());
    }

    public Vec3 size() { return new Vec3(sx,sy,sz).scale(1.0/16); }

    private double tangent(double value) {
        long steps = Math.round(value * 16);
        return snap && Math.abs(steps) <= 2 ? 0 : steps/16.0;
    }

    /** The client ray is in world coordinates. The vanilla use packet carries ship-local coordinates. */
    public @Nullable Pose pose(Level level, BlockHitResult hit) {
        if (!valid()) return null;
        var pos = hit.getBlockPos();
        Ship ship = FarZone.ship(level, pos);
        if (FarZone.far(pos) && (ship == null || ship.fold() != null)) return null;
        Vec3 click = hit.getLocation();
        if (!Double.isFinite(click.lengthSqr())) return null;
        if (ship != null && FarZone.far(click.x,click.z)) click = ship.real(click);
        Pose frame = ship == null ? new Pose(Vec3.atCenterOf(pos))
                : new Pose(ship.real(Vec3.atCenterOf(pos)), ship.pose().rotation());
        Vec3 local = frame.local(click);
        Vec3 n = Vec3.atLowerCornerOf(hit.getDirection().getNormal());
        Vec3 anchor = new Vec3(n.x == 0 ? tangent(local.x) : local.x,
                n.y == 0 ? tangent(local.y) : local.y, n.z == 0 ? tangent(local.z) : local.z);
        Vec3 offset = new Vec3(dx,dy,dz).add(n.scale(gap)).scale(1.0/16);
        return SizedBlocks.aligned(new Pose(frame.world(anchor),frame.rotation()), n, size(), offset,
                new Vec3(rx,ry,rz).scale(Math.PI/12));
    }

    public boolean fits(Level level, BlockState state, Pose at) {
        BlockPos cell = BlockPos.containing(at.position());
        if (state.hasBlockEntity() || state.isAir() || !state.isCollisionShapeFullBlock(level,cell)) return false;
        Vec3 size = size();
        var half = size.scale(.5);
        for (int i=0; i<8; i++) {
            var corner = at.world(new Vec3((i&1)==0 ? half.x : -half.x, (i&2)==0 ? half.y : -half.y,
                    (i&4)==0 ? half.z : -half.z));
            BlockPos block = BlockPos.containing(corner.lerp(at.position(),1e-6));
            if (level.isOutsideBuildHeight(block) || !level.getWorldBorder().isWithinBounds(block)
                    || !level.hasChunkAt(block)) return false;
        }
        return Room.fitsFine(level,at,size);
    }

    InteractionResult place(ScriptBase owner, ServerPlayer player, ItemStack stack, BlockHitResult hit) {
        var level = player.serverLevel();
        if (!valid() || !player.isCreative() || !player.hasPermissions(2) || stack.isEmpty()
                || !(stack.getItem() instanceof BlockItem item) || player.getCooldowns().isOnCooldown(item)
                || !Bodies.available(level)) return InteractionResult.FAIL;
        Ship ship = FarZone.ship(level,hit.getBlockPos());
        if (ship instanceof PartCells.Cell cell && !cell.there()) return InteractionResult.FAIL;
        Pose world = pose(level,hit);
        if (world == null || player.getEyePosition().distanceTo(world.position()) > player.blockInteractionRange()+2
                || !level.mayInteract(player,BlockPos.containing(world.position()))) return InteractionResult.FAIL;
        BlockState state = item.getBlock().defaultBlockState();
        if (!state.getBlock().isEnabled(level.enabledFeatures())) return InteractionResult.FAIL;
        double mass = Materials.weight(state)*sx*sy*sz/4096.0;
        if (!(mass > 1e-6 && mass < 1e9) || !fits(level,state,world)) return InteractionResult.FAIL;
        var body = ship instanceof Piece piece ? piece.body() : ship instanceof PartCells.Cell part ? part.body : null;
        if (ship != null && (body == null || !body.active() || body.level() != level)) return InteractionResult.FAIL;
        if (body != null && !body.still()) {
            if (!Bodies.supports(level,Bodies.Feature.COMPOUND) || !body.shape().meshes().isEmpty()
                    || body.shape().boxes().size() >= Colliders.Shape.MAX_PARTS)
                return InteractionResult.FAIL;
            Pose parent = body.pose();
            var local = new Pose(parent.local(world.position()),parent.rotation().conjugate().mul(world.rotation()));
            if (body.mount("fine",local,plan -> plan.box(Vec3.ZERO,size(),mass).look(state)
                    .breakable(state,ItemStack.EMPTY)) == null) return InteractionResult.FAIL;
        } else {
            if (!Bodies.supports(level,Bodies.Feature.KEEP)) return InteractionResult.FAIL;
            Bodies.create(owner,level,Colliders.box(sx/16.0,sy/16.0,sz/16.0)).at(world.position())
                    .rotation(world.rotation()).mass(mass).look(state).breakable(state,ItemStack.EMPTY)
                    .still().keep("lordera:fine").spawn();
        }
        var sound = state.getSoundType(level,BlockPos.containing(world.position()),player);
        var p = world.position();
        level.playSound(null,p.x,p.y,p.z,sound.getPlaceSound(),SoundSource.BLOCKS,
                (sound.getVolume()+1)/2,sound.getPitch()*.8F);
        return InteractionResult.SUCCESS;
    }
}
