package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** 一个零件自己的外观：方块贴在它的盒子上，或者一个模型，原点放在物体上的 {@code at}。 */
public record PartLook(@Nullable BlockState block, @Nullable ScriptModel model, Pose at) {
    public static final Pose ORIGIN = new Pose(Vec3.ZERO);

    public static PartLook of(BlockState block) {
        return new PartLook(block, null, ORIGIN);
    }

    void write(RegistryFriendlyByteBuf b) {
        b.writeBoolean(block != null);
        if (block != null) b.writeVarInt(Block.getId(block));
        else {
            b.writeNbt(model.save());
            pose(b, at);
        }
    }

    static PartLook read(RegistryFriendlyByteBuf b) {
        return b.readBoolean() ? of(Block.stateById(b.readVarInt())) : new PartLook(null, ScriptModel.load(b.readNbt()), pose(b));
    }

    public static void pose(RegistryFriendlyByteBuf b, Pose p) {
        b.writeVec3(p.position());
        b.writeDouble(p.x()).writeDouble(p.y()).writeDouble(p.z()).writeDouble(p.w());
    }

    public static Pose pose(RegistryFriendlyByteBuf b) {
        return new Pose(b.readVec3(), b.readDouble(), b.readDouble(), b.readDouble(), b.readDouble());
    }

    /** 不含 {@code at}，存档自己写位置。 */
    public CompoundTag save() {
        var t = new CompoundTag();
        if (block != null) t.put("block", NbtUtils.writeBlockState(block));
        else t.put("model", model.save());
        return t;
    }

    public static PartLook load(CompoundTag t, HolderGetter<Block> blocks, Pose at) {
        return t.contains("block") ? of(NbtUtils.readBlockState(blocks, t.getCompound("block"))) : new PartLook(null, ScriptModel.load(t.getCompound("model")), at);
    }
}
