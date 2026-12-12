package com.gaodynasty.gdynworld.internal.slot.content;

import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.network.RegistryFriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * 一个脚本物品 / 方块发给客户端的全部描述（外观和客户端也要算的性质）。行为回调只在服务端的句柄里，不在这里。
 * <p>
 * 外观 {@code look}：{@link #FLAT} 平面贴图（{@code textures} 是各层）、{@link #HANDHELD} 手持握法的平面贴图、
 * {@link #MODEL} Java 模型 json（{@code model}，外置 {@code server:} 或内置模型 ID）、{@link #OBJ} OBJ 模型、
 * {@link #GEO} Bedrock 几何体（3D，自定义渲染器画，贴图 {@code textures[0]}）、{@link #CUBE} 方块六面（{@code textures}：
 * 一张 = 全部，三张 = 顶、侧、底）。
 * <p>
 * {@code entity}：方块要不要方块实体（3D 几何体、着色器特效、定时回调、存数据要）。
 */
public record ContentSpec(String id, int look, List<String> textures, String model, boolean emissive, String renderType,
                          String shader, int shaderColor, boolean facing, int light, float hardness, String tool, boolean needsTool,
                          String sound, List<float[]> shape, boolean hasUse, DataComponentPatch components, boolean entity) {
    public static final int FLAT = 0, HANDHELD = 1, MODEL = 2, OBJ = 3, GEO = 4, CUBE = 5;

    /** 用到的外置文件（不带扩展名的 {@code server:} 引用），客户端提前下齐。 */
    public List<String> externalRefs() {
        List<String> out = new ArrayList<>();
        for (String t : textures) {
            if (t.startsWith("server:")) {
                out.add(t);
            }
        }
        if (model.startsWith("server:")) {
            out.add(model);
        }
        return out;
    }

    static void write(RegistryFriendlyByteBuf buf, ContentSpec s) {
        buf.writeUtf(s.id);
        buf.writeByte(s.look);
        buf.writeVarInt(s.textures.size());
        s.textures.forEach(buf::writeUtf);
        buf.writeUtf(s.model);
        buf.writeBoolean(s.emissive);
        buf.writeUtf(s.renderType);
        buf.writeUtf(s.shader);
        buf.writeInt(s.shaderColor);
        buf.writeBoolean(s.facing);
        buf.writeByte(s.light);
        buf.writeFloat(s.hardness);
        buf.writeUtf(s.tool);
        buf.writeBoolean(s.needsTool);
        buf.writeUtf(s.sound);
        buf.writeVarInt(s.shape.size());
        for (float[] b : s.shape) {
            for (int i = 0; i < 6; i++) {
                buf.writeFloat(b[i]);
            }
        }
        buf.writeBoolean(s.hasUse);
        DataComponentPatch.STREAM_CODEC.encode(buf, s.components);
        buf.writeBoolean(s.entity);
    }

    static ContentSpec read(RegistryFriendlyByteBuf buf) {
        String id = buf.readUtf();
        int look = buf.readByte();
        int n = Math.min(buf.readVarInt(), 16);
        List<String> tex = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            tex.add(buf.readUtf());
        }
        String model = buf.readUtf();
        boolean emissive = buf.readBoolean();
        String rt = buf.readUtf();
        String shader = buf.readUtf();
        int sc = buf.readInt();
        boolean facing = buf.readBoolean();
        int light = buf.readByte();
        float hardness = buf.readFloat();
        String tool = buf.readUtf();
        boolean needsTool = buf.readBoolean();
        String sound = buf.readUtf();
        int boxes = Math.min(buf.readVarInt(), 64);
        List<float[]> shape = new ArrayList<>(boxes);
        for (int i = 0; i < boxes; i++) {
            float[] b = new float[6];
            for (int j = 0; j < 6; j++) {
                b[j] = buf.readFloat();
            }
            shape.add(b);
        }
        boolean hasUse = buf.readBoolean();
        DataComponentPatch comps = DataComponentPatch.STREAM_CODEC.decode(buf);
        boolean entity = buf.readBoolean();
        return new ContentSpec(id, look, List.copyOf(tex), model, emissive, rt, shader, sc, facing, light, hardness, tool, needsTool,
                sound, List.copyOf(shape), hasUse, comps, entity);
    }
}
