package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.Relation;
import com.gaodynasty.gdynworld.api.script.Select;
import com.gaodynasty.gdynworld.api.script.SelectedArgs;
import com.gaodynasty.gdynworld.api.script.SelectionSpec;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.faction.Factions;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 选择树的规则：服务端权威判断（客户端只是预先过滤声明式规则）。{@code where} 自定义规则是节点上的函数。
 * <p>
 * 客户端提交的参数格式（NBT）：节点 ID → 列表，每项 {@code {t:"e",id}}（实体）/ {@code {t:"b",u}}（建筑）/
 * {@code {t:"p",x,y,z}}（地点）/ {@code {t:"m",v}}（模式）/ {@code {t:"k",u}}（已有任务）。
 */
final class SelectionRules {
    private SelectionRules() {}

    /** 一个候选过不过这个节点：过了返回 null，不过返回原因（语言键）。 */
    @Nullable
    static String check(Select node, Object candidate, ServerPlayer player, Object owner, @Nullable ScriptHost.SkillEntry e,
                        List<Object> picked, Vec3 casterPos) {
        for (String rule : rules(node, e)) {
            String why = checkRule(node, rule, candidate, player, owner, e, picked, casterPos);
            if (why != null) {
                return why;
            }
        }
        return null;
    }

    @Nullable
    private static String checkRule(Select node, String rule, Object c, ServerPlayer player, Object owner, @Nullable ScriptHost.SkillEntry e,
                                    List<Object> picked, Vec3 casterPos) {
        LivingEntity le = c instanceof LivingEntity l ? l : null;
        if (rule.equals("alive")) {
            return le != null && le.isAlive() ? null : "fail.gdynworld.select.alive";
        }
        if (rule.equals("npcs")) {
            return c instanceof GdynNpc ? null : "fail.gdynworld.select.npc";
        }
        if (rule.equals("unique")) {
            return picked.contains(c) ? "fail.gdynworld.select.unique" : null;
        }
        if (rule.equals("enemies") || rule.equals("allies")) {
            Relation r = relation(player, c);
            boolean enemy = r == Relation.HOSTILE || le instanceof net.minecraft.world.entity.monster.Enemy;
            boolean ally = r == Relation.SELF || r == Relation.ALLY;
            return rule.equals("enemies") ? (enemy ? null : "fail.gdynworld.select.enemy") : (ally ? null : "fail.gdynworld.select.ally");
        }
        if (rule.startsWith("health>")) {
            return le != null && le.getHealth() > Float.parseFloat(rule.substring(7)) ? null : "fail.gdynworld.select.health_above";
        }
        if (rule.startsWith("health<")) {
            return le != null && le.getHealth() < Float.parseFloat(rule.substring(7)) ? null : "fail.gdynworld.select.health_below";
        }
        if (structural && (rule.startsWith("within:") || rule.startsWith("where:"))) {
            return null;   // 只查结构：距离、自定义条件按每个发动者另外查（{@link #checkActor}）
        }
        if (rule.startsWith("within:")) {
            double r = Double.parseDouble(rule.substring(7));
            return position(c).distanceToSqr(casterPos) <= r * r ? null : "fail.gdynworld.out_of_range";
        }
        if (rule.startsWith("where:")) {
            return where(node, rule.substring(6), owner, c);
        }
        return null;
    }

    /**
     * 节点的规则：写了的照用；空间节点（单位、点、建筑）没写 {@code within} 时，不走过去的技能默认按技能射程（属性 {@code lordera:range} 的有效值）筛。
     */
    static List<String> rules(Select node, @Nullable ScriptHost.SkillEntry e) {
        if (e == null) {
            return node.rules();   // 行为树的询问：没有技能射程
        }
        boolean spatial = node.kind() == Select.Kind.UNITS || node.kind() == Select.Kind.POINT || node.kind() == Select.Kind.BUILDING;
        double range = e.skill.spec().range();
        if (!spatial || e.skill.spec().walkTo() || range <= 0 || node.rules().stream().anyMatch(r -> r.startsWith("within:"))) {
            return node.rules();
        }
        List<String> out = new ArrayList<>(node.rules());
        out.add("within:" + range);
        return out;
    }

    /** 提交时只查结构（数量、种类、目标还在、和发动者无关的规则）。 */
    private static boolean structural;

    /** 提交：按树复核结构，距离和自定义条件不按某一个发动者查（翻转选区顺序结果一样）。 */
    static Resolved resolveStructure(SelectionSpec spec, CompoundTag args, ServerPlayer player, Object owner, ScriptHost.SkillEntry e,
                                     Vec3 casterPos) {
        structural = true;
        try {
            return resolve(spec, args, player, owner, e, casterPos);
        } finally {
            structural = false;
        }
    }

    /**
     * 一个发动者自己过不过和它有关的规则（{@code within} 距离、{@code where} 自定义条件）：根节点的 admit 逐人调，过不了的人剔掉，不影响别人。
     */
    @Nullable
    static String checkActor(SelectionSpec spec, com.gaodynasty.gdynworld.api.script.SelectedArgs args, ServerPlayer player, ScriptHost host,
                             ScriptHost.SkillEntry e, Vec3 actorPos) {
        if (spec.nodes().isEmpty() || args.raw().isEmpty()) {
            return null;
        }
        List<Select> todo = new ArrayList<>(spec.nodes());
        while (!todo.isEmpty()) {
            Select node = todo.remove(0);
            List<Object> values = args.raw().getOrDefault(node.id(), List.of());
            if (node.kind() == Select.Kind.MODE) {
                List<Select> next = values.isEmpty() ? null : node.branches().get(String.valueOf(values.get(0)));
                if (next != null) {
                    todo.addAll(0, next);
                }
                continue;
            }
            if (node.kind() == Select.Kind.VALUE || node.kind() == Select.Kind.OPTION) {
                continue;
            }
            for (Object v : values) {
                for (String rule : rules(node, e)) {
                    if (rule.startsWith("within:") || rule.startsWith("where:")) {
                        String why = checkRule(node, rule, v, player, host.owner, e, List.of(), actorPos);
                        if (why != null) {
                            return why;
                        }
                    }
                }
            }
        }
        return null;
    }

    /** 节点上的自定义规则：{@code (所属者, 候选) -> Usable}。 */
    @Nullable
    private static String where(Select node, String index, Object owner, Object candidate) {
        java.util.function.BiFunction<Object, Object, Usable> rule;
        try {
            rule = node.whereRule(Integer.parseInt(index));
        } catch (NumberFormatException ex) {
            rule = null;
        }
        if (rule == null) {
            return "gui.gdynworld.skill.bad_target";
        }
        try {
            Usable u = rule.apply(owner, candidate);
            return u == null || u.isReady() ? null : !u.reason().isEmpty() ? u.reason() : "gui.gdynworld.skill.bad_target";
        } catch (RuntimeException ex) {
            return "gui.gdynworld.skill.bad_target";
        }
    }

    /**
     * 单目标瞄准提交的目标按注解生成的隐式节点复核（{@code Skill.tree()}）：种类对不对、节点上的规则（含 where）过不过。
     * 没有隐式节点（脚本自己写了树，或者不用选目标）时不管。
     */
    @Nullable
    static String checkImplied(ScriptHost host, ScriptHost.SkillEntry e, SkillTarget t, ServerPlayer player, Vec3 casterPos) {
        Select node = e.spec.implicitTarget();
        if (node == null || t.type() == com.gaodynasty.gdynworld.api.script.TargetType.NONE) {
            return null;
        }
        Object candidate = t.entity() != null ? t.entity() : t.building() != null ? t.building() : t.pos();
        if (!kindMatches(node, candidate)) {
            return "gui.gdynworld.skill.bad_target";
        }
        return check(node, candidate, player, host.owner, e, List.of(), casterPos);
    }

    private static Relation relation(ServerPlayer player, Object c) {
        Factions f = Factions.get(player.server);
        String mine = f.ownerKey(player.getUUID());
        if (c instanceof net.minecraft.world.entity.Entity e) {   // NPC、玩家、原版和模组生物同一套
            return com.gaodynasty.gdynworld.api.script.Sides.relation(mine, com.gaodynasty.gdynworld.api.script.Sides.key(e), player.server);
        }
        if (c instanceof BuildingInstance b) {
            return f.relation(mine, b.ownerKey(f));
        }
        return Relation.NONE;
    }

    private static Vec3 position(Object c) {
        if (c instanceof LivingEntity l) {
            return l.position();
        }
        if (c instanceof BuildingInstance b) {
            return Vec3.atCenterOf(b.bounds().getCenter());
        }
        return c instanceof Vec3 v ? v : Vec3.ZERO;
    }

    /** 按树的顺序列出这次走到的节点（模式节点按选的值走分支），给服务端跑每个节点的 check / apply。 */
    static List<Select> path(SelectionSpec spec, com.gaodynasty.gdynworld.api.script.Selecting<Object> s) {
        List<Select> out = new ArrayList<>();
        List<Select> todo = new ArrayList<>(spec.nodes());
        while (!todo.isEmpty()) {
            Select node = todo.remove(0);
            out.add(node);
            if (node.kind() == Select.Kind.MODE) {
                List<Object> v = s.values(node.id());
                List<Select> next = v.isEmpty() ? null : node.branches().get(String.valueOf(v.get(0)));
                if (next != null) {
                    todo.addAll(0, next);
                }
            }
        }
        return out;
    }

    // ---- 提交：解码 + 整棵树复核 ----

    record Resolved(@Nullable SkillTarget target, @Nullable String reason) {}

    /**
     * 按树的顺序（模式节点按选的值走分支）解码并复核：数量在 min～max 之间、每个值过规则。
     * 通过就给出 SkillTarget（主位置 = 第一个选的东西，参数全在 args 里）。
     */
    static Resolved resolve(SelectionSpec spec, CompoundTag args, ServerPlayer player, Object owner, @Nullable ScriptHost.SkillEntry e,
                            Vec3 casterPos) {
        ServerLevel level = player.serverLevel();
        Map<String, List<Object>> out = new LinkedHashMap<>();
        List<Select> todo = new ArrayList<>(spec.nodes());
        String mode = "";
        while (!todo.isEmpty()) {
            Select node = todo.remove(0);
            ListTag list = args.getList(node.id(), Tag.TAG_COMPOUND);
            if (list.size() < node.min() || list.size() > node.max()) {
                return new Resolved(null, "fail.gdynworld.select.count");
            }
            List<Object> values = new ArrayList<>();
            for (int i = 0; i < list.size(); i++) {
                Object v = decode(level, list.getCompound(i));
                if (v == null) {
                    return new Resolved(null, "fail.gdynworld.select.gone");   // 目标没了
                }
                if (!kindMatches(node, v)) {
                    return new Resolved(null, "gui.gdynworld.skill.bad_target");
                }
                String why = node.kind() == Select.Kind.MODE || node.kind() == Select.Kind.VALUE ? null : check(node, v, player, owner, e, values, casterPos);
                if (why == null && e == null && node.kind() == Select.Kind.OPTION) {
                    why = optionAllowed(node, owner, (String) v);   // 询问：选项按服务端最新的列表复核
                }
                if (why != null) {
                    return new Resolved(null, why);
                }
                values.add(v);
            }
            out.put(node.id(), values);
            if (node.kind() == Select.Kind.MODE) {
                String chosen = (String) values.get(0);
                List<Select> next = node.branches().get(chosen);
                if (next == null) {
                    return new Resolved(null, "gui.gdynworld.skill.bad_target");
                }
                mode = mode.isEmpty() ? chosen : mode;
                todo.addAll(0, next);
            }
        }
        LivingEntity entity = null;
        BuildingInstance building = null;
        Vec3 pos = null;
        for (List<Object> vs : out.values()) {
            for (Object v : vs) {
                if (entity == null && v instanceof LivingEntity l) entity = l;
                if (building == null && v instanceof BuildingInstance b) building = b;
                if (pos == null && !(v instanceof String) && !(v instanceof UUID)) pos = position(v);
            }
        }
        var type = entity != null ? com.gaodynasty.gdynworld.api.script.TargetType.UNIT
                : building != null ? com.gaodynasty.gdynworld.api.script.TargetType.BUILDING
                : pos != null ? com.gaodynasty.gdynworld.api.script.TargetType.POINT : com.gaodynasty.gdynworld.api.script.TargetType.NONE;
        return new Resolved(new SkillTarget(type, pos != null ? pos : casterPos, entity, building, null, mode, SelectedArgs.of(out)), null);
    }

    @Nullable
    static String optionAllowed(Select node, Object owner, String id) {
        if (node.optionsFn() == null) {
            return null;
        }
        for (Select.Option o : node.optionsFn().apply(owner)) {
            if (o.id().equals(id)) {
                return o.reason().isEmpty() ? null : o.reason();
            }
        }
        return "gui.gdynworld.skill.bad_target";
    }

    private static boolean kindMatches(Select node, Object v) {
        return switch (node.kind()) {
            case UNITS -> v instanceof LivingEntity;
            case BUILDING -> v instanceof BuildingInstance;
            case POINT -> v instanceof Vec3;
            case MODE -> v instanceof String s && node.branches().containsKey(s);
            case TASK -> v instanceof UUID;
            case VALUE, OPTION -> v instanceof String;
        };
    }

    @Nullable
    static Object decode(ServerLevel level, CompoundTag t) {
        return switch (t.getString("t")) {
            case "e" -> level.getEntity(t.getInt("id")) instanceof LivingEntity l && l.isAlive() ? l : null;
            case "b" -> t.hasUUID("u") ? BuildingManager.get(level).get(t.getUUID("u")) : null;
            case "p" -> new Vec3(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"));
            case "m" -> t.getString("v");
            case "k" -> t.hasUUID("u") && com.gaodynasty.gdynworld.internal.exec.Groups.get(level).byId(t.getUUID("u")) != null
                    ? t.getUUID("u") : null;
            default -> null;
        };
    }
}
