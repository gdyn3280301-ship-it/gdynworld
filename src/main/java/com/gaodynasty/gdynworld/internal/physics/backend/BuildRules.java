package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import net.minecraft.network.RegistryFriendlyByteBuf;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 往模型上放东西的规矩，两端各有一份：客户端照原版先放一遍（动作、声音、手里的数量），结果才会和服务端一样。
 *
 * @param on    能不能往上放
 * @param feels 点了要告诉脚本，这时潜行拿着东西才是放，和原版的箱子一样
 * @param parts 每个盒子属于哪个零件
 */
public record BuildRules(boolean on, boolean feels, List<String> parts, Set<String> closed, List<BuildArea> areas) {
    public static final BuildRules NONE = new BuildRules(false, false, List.of(), Set.of(), List.of());

    public String part(int box) {
        return box < parts.size() ? parts.get(box) : "";
    }

    void write(RegistryFriendlyByteBuf b) {
        b.writeByte((on ? 1 : 0) | (feels ? 2 : 0));
        if (!on) return;
        List<String> names = parts.stream().distinct().toList();
        b.writeCollection(names, (o, s) -> o.writeUtf(s));
        b.writeVarInt(parts.size());
        for (String s : parts) b.writeVarInt(names.indexOf(s));
        b.writeCollection(closed, (o, s) -> o.writeUtf(s));
        b.writeVarInt(areas.size());
        for (BuildArea a : areas) {
            b.writeUtf(a.part());
            b.writeVec3(a.at().position());
            b.writeDouble(a.at().x()).writeDouble(a.at().y()).writeDouble(a.at().z()).writeDouble(a.at().w());
            b.writeDouble(a.width()).writeDouble(a.depth());
        }
    }

    static BuildRules read(RegistryFriendlyByteBuf b) {
        int f = b.readByte();
        if ((f & 1) == 0) return f == 0 ? NONE : new BuildRules(false, true, List.of(), Set.of(), List.of());
        List<String> names = b.readList(o -> o.readUtf()), parts = new ArrayList<>();
        for (int n = b.readVarInt(); n > 0; n--) parts.add(names.get(b.readVarInt()));
        Set<String> closed = b.readCollection(HashSet::new, o -> o.readUtf());
        List<BuildArea> areas = new ArrayList<>(0);
        for (int n = b.readVarInt(); n > 0; n--)
            areas.add(new BuildArea(b.readUtf(), new Colliders.Pose(b.readVec3(), b.readDouble(), b.readDouble(), b.readDouble(), b.readDouble()), b.readDouble(), b.readDouble()));
        return new BuildRules(true, (f & 2) != 0, parts, closed, areas);
    }
}
