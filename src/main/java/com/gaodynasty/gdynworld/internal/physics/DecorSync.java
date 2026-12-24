package com.gaodynasty.gdynworld.internal.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Decor;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 装饰物体：攒一刻，每个玩家一个包。服务端发完就忘。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class DecorSync {
    /** 一刻里一个维度最多放这么多，再多的不要了：客户端也留不住。 */
    private static final int MOST = 1024;

    public record One(Decor what, Colliders.Pose at) {}

    private static final Map<ServerLevel, List<One>> QUEUE = new HashMap<>();

    private DecorSync() {}

    public static void queue(ServerLevel level, Decor what, Colliders.Pose at) {
        var list = QUEUE.computeIfAbsent(level, l -> new ArrayList<>());
        if (list.size() < MOST) list.add(new One(what, at));
    }

    @SubscribeEvent
    static void tick(LevelTickEvent.Post event) {
        if (QUEUE.isEmpty() || !(event.getLevel() instanceof ServerLevel level)) return;
        var list = QUEUE.remove(level);
        if (list == null) return;
        for (var p : level.players()) {
            List<One> mine = new ArrayList<>();
            for (One o : list) if (o.at.position().distanceToSqr(p.position()) < Decor.SIGHT * Decor.SIGHT) mine.add(o);
            if (!mine.isEmpty()) PacketDistributor.sendToPlayer(p, new Payload(level.dimension().location(), mine));
        }
    }

    @SubscribeEvent
    static void stopped(ServerStoppedEvent event) {
        QUEUE.clear();
    }

    public record Payload(ResourceLocation dimension, List<One> list) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "decor"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> CODEC = StreamCodec.of((b, p) -> {
            b.writeResourceLocation(p.dimension);
            b.writeVarInt(p.list.size());
            for (One o : p.list) write(b, o);
        }, b -> {
            var dim = b.readResourceLocation();
            int n = b.readVarInt();
            if (n < 0 || n > MOST) throw new IllegalArgumentException("Invalid decor count");
            List<One> out = new ArrayList<>(n);
            while (n-- > 0) out.add(read(b));
            return new Payload(dim, out);
        });

        @Override public Type<Payload> type() {
            return TYPE;
        }

        public static void handle(Payload p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.physics.DecorWorld.receive(p));
        }
    }

    private static void write(RegistryFriendlyByteBuf b, One o) {
        Decor d = o.what;
        b.writeByte((d.block != null ? 1 : 0) | (d.model != null ? 2 : 0) | (d.pile ? 4 : 0) | (d.through ? 8 : 0));
        if (d.block != null) b.writeVarInt(Block.getId(d.block));
        if (d.model != null) b.writeNbt(d.model.save());
        ItemStack.OPTIONAL_STREAM_CODEC.encode(b, d.item);
        b.writeVarInt(d.shape.boxes().size());
        for (var box : d.shape.boxes()) {
            pose(b, box.local());
            Forms.write(b, box);
        }
        for (double v : new double[]{d.mass, d.friction, d.bounce, d.gravity}) b.writeFloat((float) v);
        vec(b, d.velocity);
        vec(b, d.spin);
        b.writeVarInt(d.life);
        b.writeVarInt(d.shrink);
        pose(b, o.at);
    }

    private static One read(RegistryFriendlyByteBuf b) {
        int flags = b.readByte();
        BlockState block = (flags & 1) != 0 ? Block.stateById(b.readVarInt()) : null;
        ScriptModel model = (flags & 2) != 0 ? ScriptModel.load(b.readNbt()) : null;
        ItemStack item = ItemStack.OPTIONAL_STREAM_CODEC.decode(b);
        int n = b.readVarInt();
        if (n < 1 || n > 1024) throw new IllegalArgumentException("Invalid decor shape");
        List<Colliders.Box> boxes = new ArrayList<>(n);
        while (n-- > 0) boxes.add(Forms.read(b, pose(b)));
        var shape = new Colliders.Shape(boxes);
        Decor d = block != null ? Decor.block(block).shaped(shape) : model != null ? Decor.model(model, shape)
                : item.isEmpty() ? Decor.shape(shape) : Decor.item(item).shaped(shape);
        d.mass(b.readFloat()).material(b.readFloat(), b.readFloat()).gravity(b.readFloat()).velocity(vec(b), vec(b)).life(b.readVarInt());
        d.shrink = b.readVarInt();
        d.pile = (flags & 4) != 0;
        d.through = (flags & 8) != 0;
        return new One(d, pose(b));
    }

    private static void vec(RegistryFriendlyByteBuf b, Vec3 v) {
        b.writeFloat((float) v.x).writeFloat((float) v.y).writeFloat((float) v.z);
    }

    private static Vec3 vec(RegistryFriendlyByteBuf b) {
        return new Vec3(b.readFloat(), b.readFloat(), b.readFloat());
    }

    private static void pose(RegistryFriendlyByteBuf b, Colliders.Pose p) {
        b.writeVec3(p.position());
        b.writeFloat((float) p.x()).writeFloat((float) p.y()).writeFloat((float) p.z()).writeFloat((float) p.w());
    }

    private static Colliders.Pose pose(RegistryFriendlyByteBuf b) {
        return new Colliders.Pose(b.readVec3(), b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat());
    }
}
