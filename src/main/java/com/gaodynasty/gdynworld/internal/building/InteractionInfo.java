package com.gaodynasty.gdynworld.internal.building;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * 一座建筑现在提供的一个交互（同步给客户端做右键菜单）：{@code reason} 不为空表示现在用不了（菜单里变灰并显示原因），
 * {@code color} 是它的颜色（ARGB，0 = 默认）。
  * {@code label} 不为空时是菜单上显示的语言键（比如职位名），{@code detail} 跟在后面（「1/2」）。
 */
public record InteractionInfo(String id, String reason, int color, int relations, String label, String detail) {
    public InteractionInfo(String id, String reason, int color, int relations) {
        this(id, reason, color, relations, "", "");
    }

    public static final int DEFAULT_COLOR = 0xFFE0C36B;

    public static final StreamCodec<RegistryFriendlyByteBuf, InteractionInfo> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(256), InteractionInfo::id,
            ByteBufCodecs.stringUtf8(256), InteractionInfo::reason,
            ByteBufCodecs.INT, InteractionInfo::color,
            ByteBufCodecs.VAR_INT, InteractionInfo::relations,
            ByteBufCodecs.stringUtf8(256), InteractionInfo::label,
            ByteBufCodecs.stringUtf8(64), InteractionInfo::detail,
            InteractionInfo::new);

    public boolean usable() {
        return reason.isEmpty();
    }

    public int colorOrDefault() {
        return color != 0 ? color : DEFAULT_COLOR;
    }
}
