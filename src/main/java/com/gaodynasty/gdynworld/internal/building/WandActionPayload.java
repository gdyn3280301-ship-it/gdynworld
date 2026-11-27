package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client → server: one building-wand action (from mouse/keyboard input or the wand window).
 * {@code text}/{@code text2}/{@code value}/{@code pos} meaning depends on the action.
 */
public record WandActionPayload(Action action, String text, String text2, int value, BlockPos pos) implements CustomPacketPayload {
    public enum Action {
        SET_MODE,          // value = mode ordinal
        SET_POS1,          // pos
        SET_POS2,          // pos
        CLEAR_SELECTION,
        EXPAND,            // value = direction (Direction ordinal), text = "-" to shrink
        SAVE,              // text = name, value = category
        SELECT_TYPE,       // text = type id, "" = none
        PLACE,             // pos = origin (before height offset)
        ROTATE,            // value = ±1
        OFFSET_Y,          // value = ±1
        SET_REGISTER,      // value = 0/1
        PICK_AT,           // pos: building there → selection / type / edit target, by mode
        CLEAR_TARGET,
        UPDATE_BLUEPRINT,  // edit target → blueprint recaptured from the world
        UNREGISTER,        // edit target → building record removed, blocks stay
        DEMOLISH,          // edit target → its blocks removed and record removed
        RENAME_TYPE,       // text = type id, text2 = new name
        SET_CATEGORY,      // text = type id, value = category
        DELETE_TYPE        // text = type id
    }

    public WandActionPayload(Action action) {
        this(action, "", "", 0, BlockPos.ZERO);
    }

    public WandActionPayload(Action action, int value) {
        this(action, "", "", value, BlockPos.ZERO);
    }

    public WandActionPayload(Action action, BlockPos pos) {
        this(action, "", "", 0, pos);
    }

    public WandActionPayload(Action action, String text, int value) {
        this(action, text, "", value, BlockPos.ZERO);
    }

    public static final Type<WandActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "wand_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, WandActionPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeEnum(p.action);
                buf.writeUtf(p.text, 128);
                buf.writeUtf(p.text2, 64);
                buf.writeVarInt(p.value);
                buf.writeBlockPos(p.pos);
            },
            buf -> new WandActionPayload(buf.readEnum(Action.class), buf.readUtf(128), buf.readUtf(64), buf.readVarInt(), buf.readBlockPos()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
