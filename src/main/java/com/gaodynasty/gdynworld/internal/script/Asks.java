package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.Choices;
import com.gaodynasty.gdynworld.api.script.Select;
import com.gaodynasty.gdynworld.api.script.SelectedArgs;
import com.gaodynasty.gdynworld.api.script.SelectionSpec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 行为树询问（{@code Choices.select} / {@code Tasks.ask}）的服务端复核：和技能共用 {@link SelectionRules}，
 * 区别只是没有技能（不按射程补默认距离），所属者是问话的 NPC，{@code within} 从它的位置量。
 */
public final class Asks {
    /** 客户端选的时候带 {@code where} 的节点要问服务端：选择会话的键写成 {@code ask:<请求 ID>}。 */
    public static final String KEY_PREFIX = "ask:";

    private Asks() {}

    public record Result(@Nullable SelectedArgs args, @Nullable String reason) {}

    public static Result resolve(SelectionSpec tree, CompoundTag args, ServerPlayer player, Object owner) {
        SelectionRules.Resolved r = SelectionRules.resolve(tree, args, player, owner, null, position(owner, player));
        if (r.reason() != null || r.target() == null) {
            return new Result(null, r.reason() != null ? r.reason() : "gui.gdynworld.skill.bad_target");
        }
        return new Result(r.target().args(), null);
    }

    /** 选的过程中一个候选过不过（带 {@code where} 的节点）。 */
    @Nullable
    public static String verify(ServerPlayer player, String key, String nodeId, CompoundTag candidate) {
        int id;
        try {
            id = Integer.parseInt(key.substring(KEY_PREFIX.length()));
        } catch (NumberFormatException e) {
            return "gui.gdynworld.skill.bad_target";
        }
        Object[] state = Choices.asking(id, player);
        if (state == null) {
            return "fail.gdynworld.choice.cancelled";
        }
        SelectionSpec tree = (SelectionSpec) state[0];
        Select node = find(tree.nodes(), nodeId);
        Object v = SelectionRules.decode(player.serverLevel(), candidate);
        if (node == null || v == null) {
            return "gui.gdynworld.skill.bad_target";
        }
        return SelectionRules.check(node, v, player, state[1], null, List.of(), position(state[1], player));
    }

    private static Vec3 position(Object owner, ServerPlayer player) {
        return owner instanceof Entity e ? e.position() : player.position();
    }

    @Nullable
    private static Select find(List<Select> nodes, String id) {
        for (Select n : nodes) {
            if (n.id().equals(id)) {
                return n;
            }
            for (List<Select> b : n.branches().values()) {
                Select f = find(b, id);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }
}
