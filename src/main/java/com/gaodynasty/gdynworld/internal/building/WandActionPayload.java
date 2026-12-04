package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端到服务端：发送一个来自鼠标、键盘或建筑法杖窗口的操作。{@code text}、{@code text2}、{@code value} 和 {@code pos} 的含义由操作类型决定。
 */
public record WandActionPayload(Action action, String text, String text2, int value, BlockPos pos) implements CustomPacketPayload {
    public enum Action {
        SET_MODE,          // 值 = 模式序列
        SET_POS1,          // 标签：
        SET_POS2,          // 标签：
        CLEAR_SELECTION,
        EXPAND,            // 值 =方向 (方向顺序),文字 = "-"缩小
        SAVE,              // 文本 =名称，值 =类别
        SELECT_TYPE,       // 文本 = 类型 id, "" = 没有
        PLACE,             // pos =来源 (高度抵消之前)
        ROTATE,            // 值 = ±1
        OFFSET_Y,          // 值 = ±1
        SET_REGISTER,      // 价值 = 0/1
        PICK_AT,           // 按模式选择/类型/编辑目标
        CLEAR_TARGET,
        UPDATE_BLUEPRINT,  // 修改目标 → 蓝图从世界重新捕获
        UNREGISTER,        // 修改目标 → 建筑记录被删除，方块仍然存在
        DEMOLISH,          // 编辑目标 → 删除其方块和记录删除
        RENAME_TYPE,       // 文本 = 类型 id,文本2 = 新名称
        SET_CATEGORY,      // 文本 = 类型 id,值 = 类别
        DELETE_TYPE        // 文字 = 类型 id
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
