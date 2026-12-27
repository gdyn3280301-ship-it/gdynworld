package com.gaodynasty.gdynworld.internal.slot.content;

import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.network.RegistryFriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * 一个脚本物品 / 方块发给客户端的全部描述（外观和客户端也要算的性质）。行为回调只在服务端的句柄里，不在这里。
 * <p>
 * 外观 {@code look}：{@link #FLAT} 平面贴图（{@code textures} 是各层）、{@link #HANDHELD} 手持握法的平面贴图、
 * {@link #MODEL} Java 模型 json（{@code model}，外置 {@code local:} 或内置模型 ID）、{@link #OBJ} OBJ 模型、
 * {@link #GEO} Bedrock 几何体（3D，自定义渲染器画，贴图 {@code textures[0]}）、{@link #CUBE} 方块六面（{@code textures}：
 * 一张 = 全部，三张 = 顶、侧、底）。
 * <p>
 * {@code entity}：方块要不要方块实体（3D 几何体、着色器特效、定时回调、存数据要）。
 * <p>
 * 方块的 {@code signal} 是红石信号强度（0 = 不是信号源）；{@code stages} 是各个状态（方块的 {@code stage} 属性）各自的描述，
 * 没声明状态时为空，用本身。每个状态的外观、亮度、形状、信号可以不同，其余跟本身一样。
 */
public record ContentSpec(String id, int look, List<String> textures, String model, boolean emissive, String renderType,
                          String shader, int shaderColor, boolean facing, int light, float hardness, String tool, boolean needsTool,
                          String sound, List<float[]> shape, boolean hasUse, boolean useFirst, DataComponentPatch components, boolean entity,
                          int signal, List<ContentSpec> stages, boolean carved, List<net.minecraft.world.phys.Vec3> hull) {
    /** 方块最多几个状态（{@code stage} 属性 0～15）。 */
    public static final int MAX_STAGES = 16;

    /** 第 {@code stage} 个状态的描述（没声明的用本身）。 */
    public ContentSpec stage(int stage) {
        return stage >= 0 && stage < stages.size() ? stages.get(stage) : this;
    }

    public static final int FLAT = 0, HANDHELD = 1, MODEL = 2, OBJ = 3, GEO = 4, CUBE = 5;

    /** 用到的外置文件（不带扩展名的 {@code local:} 引用），客户端提前下齐。 */
    public List<String> externalRefs() {
        List<String> out = new ArrayList<>();
        for (String t : textures) {
            if (com.gaodynasty.gdynworld.internal.pack.Packs.externalRef(t)) {
                out.add(t);
            }
        }
        if (com.gaodynasty.gdynworld.internal.pack.Packs.externalRef(model)) {
            out.add(model);
        }
        for (ContentSpec s : stages) {
            out.addAll(s.externalRefs());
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
        buf.writeBoolean(s.useFirst);
        DataComponentPatch.STREAM_CODEC.encode(buf, s.components);
        buf.writeBoolean(s.entity);
        buf.writeByte(s.signal);
        buf.writeBoolean(s.carved);
        buf.writeVarInt(s.hull.size());
        for (var v : s.hull) buf.writeVec3(v);
        buf.writeVarInt(s.stages.size());
        s.stages.forEach(st -> write(buf, st));
    }

    static ContentSpec read(RegistryFriendlyByteBuf buf) {
        String id = buf.readUtf();
        int look = buf.readByte();
        int n = buf.readVarInt();
        if (n<0 || n>16) throw new IllegalArgumentException("Invalid texture count");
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
        int boxes = buf.readVarInt();
        if (boxes<0 || boxes>64) throw new IllegalArgumentException("Invalid boxes length");
        List<float[]> shape = new ArrayList<>(boxes);
        for (int i = 0; i < boxes; i++) {
            float[] b = new float[6];
            for (int j = 0; j < 6; j++) {
                b[j] = buf.readFloat();
            }
            shape.add(b);
        }
        boolean hasUse = buf.readBoolean(), useFirst = buf.readBoolean();
        DataComponentPatch comps = DataComponentPatch.STREAM_CODEC.decode(buf);
        boolean entity = buf.readBoolean();
        int signal = buf.readByte();
        boolean carved = buf.readBoolean();
        int vertices = buf.readVarInt();
        if (vertices < 0 || vertices > 64) throw new IllegalArgumentException("Invalid hull vertex count");
        var hull = new ArrayList<net.minecraft.world.phys.Vec3>(vertices);
        for (int i = 0; i < vertices; i++) hull.add(buf.readVec3());
        int count = buf.readVarInt();
        if (count<0 || count>MAX_STAGES) throw new IllegalArgumentException("Invalid count length");
        List<ContentSpec> stages = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            stages.add(read(buf));
        }
        return new ContentSpec(id, look, List.copyOf(tex), model, emissive, rt, shader, sc, facing, light, hardness, tool, needsTool,
                sound, List.copyOf(shape), hasUse, useFirst, comps, entity, signal, List.copyOf(stages), carved, List.copyOf(hull));
    }
}
