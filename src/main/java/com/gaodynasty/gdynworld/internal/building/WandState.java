package com.gaodynasty.gdynworld.internal.building;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Rotation;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * 建筑法杖 条款，存储在物品中作为数据组件 (存储和同步像任何物品数据):模式，选择角落，选择放置的建筑物及其旋转和高度抵消，是否放置建筑物注册，以及正在编辑的建筑物。
 */
public record WandState(Mode mode, Optional<BlockPos> pos1, Optional<BlockPos> pos2, Optional<ResourceLocation> building,
                        int rotation, int offsetY, boolean register, Optional<UUID> target) {

    public enum Mode {
        SELECT, PLACE, EDIT;

        public Mode next() {
            return values()[(ordinal() + 1) % values().length];
        }

        public String translationKey() {
            return "gui.gdynworld.wand.mode." + name().toLowerCase(Locale.ROOT);
        }

        static Mode byId(int id) {
            return id >= 0 && id < values().length ? values()[id] : SELECT;
        }
    }

    public static final WandState EMPTY = new WandState(Mode.SELECT, Optional.empty(), Optional.empty(), Optional.empty(),
            0, 0, true, Optional.empty());

    public static final Codec<WandState> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.optionalFieldOf("mode", 0).forGetter(s -> s.mode.ordinal()),
            BlockPos.CODEC.optionalFieldOf("pos1").forGetter(WandState::pos1),
            BlockPos.CODEC.optionalFieldOf("pos2").forGetter(WandState::pos2),
            ResourceLocation.CODEC.optionalFieldOf("building").forGetter(WandState::building),
            Codec.INT.optionalFieldOf("rotation", 0).forGetter(WandState::rotation),
            Codec.INT.optionalFieldOf("offset_y", 0).forGetter(WandState::offsetY),
            Codec.BOOL.optionalFieldOf("register", true).forGetter(WandState::register),
            UUIDUtil.CODEC.optionalFieldOf("target").forGetter(WandState::target)
    ).apply(i, (mode, p1, p2, b, rot, off, reg, t) -> new WandState(Mode.byId(mode), p1, p2, b, rot, off, reg, t)));

    public static final StreamCodec<ByteBuf, WandState> STREAM_CODEC = StreamCodec.of(
            (raw, s) -> {
                FriendlyByteBuf buf = new FriendlyByteBuf(raw);
                buf.writeVarInt(s.mode.ordinal());
                buf.writeOptional(s.pos1, (b, v) -> b.writeBlockPos(v));
                buf.writeOptional(s.pos2, (b, v) -> b.writeBlockPos(v));
                buf.writeOptional(s.building, (b, v) -> b.writeResourceLocation(v));
                buf.writeVarInt(s.rotation);
                buf.writeVarInt(s.offsetY);
                buf.writeBoolean(s.register);
                buf.writeOptional(s.target, (b, v) -> b.writeUUID(v));
            },
            raw -> {
                FriendlyByteBuf buf = new FriendlyByteBuf(raw);
                return new WandState(Mode.byId(buf.readVarInt()), buf.readOptional(b -> b.readBlockPos()),
                        buf.readOptional(b -> b.readBlockPos()), buf.readOptional(b -> b.readResourceLocation()),
                        buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readOptional(b -> b.readUUID()));
            });

    public Rotation rotationValue() {
        return Rotation.values()[Math.floorMod(rotation, 4)];
    }

    public WandState withMode(Mode m) {
        return new WandState(m, pos1, pos2, building, rotation, offsetY, register, target);
    }

    public WandState withPos1(BlockPos pos) {
        return new WandState(mode, Optional.of(pos), pos2, building, rotation, offsetY, register, target);
    }

    public WandState withPos2(BlockPos pos) {
        return new WandState(mode, pos1, Optional.of(pos), building, rotation, offsetY, register, target);
    }

    public WandState withSelection(BlockPos a, BlockPos b) {
        return new WandState(mode, Optional.of(a), Optional.of(b), building, rotation, offsetY, register, target);
    }

    public WandState clearSelection() {
        return new WandState(mode, Optional.empty(), Optional.empty(), building, rotation, offsetY, register, target);
    }

    public WandState withBuilding(Optional<ResourceLocation> id) {
        return new WandState(mode, pos1, pos2, id, rotation, offsetY, register, target);
    }

    public WandState rotated(int steps) {
        return new WandState(mode, pos1, pos2, building, Math.floorMod(rotation + steps, 4), offsetY, register, target);
    }

    public WandState offset(int dy) {
        return new WandState(mode, pos1, pos2, building, rotation, offsetY + dy, register, target);
    }

    public WandState withRegister(boolean value) {
        return new WandState(mode, pos1, pos2, building, rotation, offsetY, value, target);
    }

    public WandState withTarget(Optional<UUID> id) {
        return new WandState(mode, pos1, pos2, building, rotation, offsetY, register, id);
    }
}
