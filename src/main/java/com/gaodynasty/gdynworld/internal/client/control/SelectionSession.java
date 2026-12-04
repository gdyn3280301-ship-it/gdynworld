package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.api.script.Select;
import com.gaodynasty.gdynworld.api.script.SelectionSpec;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.script.ScriptNet;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

/**
 * 客户端的选择会话：按技能的选择树一个节点一个节点地选（每个节点复用现有的瞄准：选单位 / 建筑 / 地点 / 模式）。
 * <ul>
 *   <li>声明式规则（存活、敌我、血量、不重复）本地马上判断；带 {@code where} 的节点每选一个问服务端一次，回答带会话 ID 和步序，过期的丢掉。</li>
 *   <li>数量：到 max 自动进下一个节点；到了 min 可以按 Enter 提前确认。模式节点：←/→ 选，左键确认，然后走那个分支。</li>
 *   <li>全部选完才提交（{@link ScriptNet.SubmitPayload}），服务端再复核一遍；技能的冷却从真正生效时才开始。</li>
 * </ul>
 */
public final class SelectionSession {
    private static int nextId = 1;
    @Nullable
    private static SelectionSession current;

    private final int id;
    private final String key;
    private final boolean buildings;
    private final int color;
    private final double skillRange;
    private final Deque<Select> todo = new ArrayDeque<>();
    private final CompoundTag args = new CompoundTag();
    @Nullable
    private Select node;
    private final List<Object> picked = new ArrayList<>();
    private int step;
    /** 等服务端判定的候选。 */
    @Nullable
    private CompoundTag pending;
    @Nullable
    private Object pendingObject;

    private SelectionSession(String key, boolean buildings, int color, double skillRange) {
        this.id = nextId++;
        this.key = key;
        this.buildings = buildings;
        this.color = color;
        this.skillRange = skillRange;
    }

    public static boolean active() {
        return current != null;
    }

    /** 开始选（技能有选择树时）。 */
    static void begin(String key, CompoundTag selection, boolean buildings, int color, double skillRange) {
        begin(key, selection, buildings, color, skillRange, new CompoundTag());
    }

    /**
     * 同上，{@code prefill} 是按钮 / 快捷键预先填好的参数（节点 ID → 值列表，格式同提交）：填好的节点直接跳过，
     * 全都填好了就直接提交，不进瞄准。
     */
    static void begin(String key, CompoundTag selection, boolean buildings, int color, double skillRange, CompoundTag prefill) {
        SelectionSession s = new SelectionSession(key, buildings, color, skillRange);
        s.args.merge(prefill);
        s.todo.addAll(SelectionSpec.load(selection).nodes());
        current = s;
        s.next();
    }

    static void cancel() {
        current = null;
    }

    static boolean picksBlock() {
        return current != null && current.node != null && current.node.rules().contains("block");
    }

    /** 左键确认（ControlTargeting 转过来）。返回处理了没有。 */
    static boolean pick(@Nullable Entity hovered, @Nullable ClientBuildings.View building, @Nullable Vec3 ground) {
        SelectionSession s = current;
        if (s == null || s.node == null) {
            return false;
        }
        if (s.pending != null) {
            return true; // 还在等服务端
        }
        Select n = s.node;
        CompoundTag t = new CompoundTag();
        Object obj;
        switch (n.kind()) {
            case UNITS -> {
                if (!(hovered instanceof LivingEntity le)) {
                    ControlToasts.local("fail.gdynworld.need_unit");
                    return true;
                }
                t.putString("t", "e");
                t.putInt("id", le.getId());
                obj = le;
            }
            case BUILDING -> {
                if (building == null) {
                    ControlToasts.local("fail.gdynworld.need_building");
                    return true;
                }
                t.putString("t", "b");
                t.putUUID("u", building.id());
                obj = building.id();
            }
            case POINT -> {
                if (ground == null) {
                    ControlToasts.local("fail.gdynworld.need_point");
                    return true;
                }
                t.putString("t", "p");
                t.putDouble("x", ground.x);
                t.putDouble("y", ground.y);
                t.putDouble("z", ground.z);
                obj = ground;
            }
            case MODE -> {
                t.putString("t", "m");
                t.putString("v", ControlTargeting.currentMode());
                obj = ControlTargeting.currentMode();
            }
            default -> {
                UUID site = ControlDigMarks.hoveredSite;
                if (site == null) {
                    ControlToasts.local("fail.gdynworld.select.task");
                    return true;
                }
                t.putString("t", "k");
                t.putUUID("u", site);
                obj = site;
            }
        }
        String why = s.localCheck(n, obj);
        if (why != null) {
            ControlToasts.local(why);
            return true;
        }
        if (n.rules().stream().anyMatch(r -> r.startsWith("where:"))) {
            s.pending = t;                     // 自定义规则：问服务端
            s.pendingObject = obj;
            s.step++;
            PacketDistributor.sendToServer(new ScriptNet.PickPayload(s.id, s.step, s.key, s.npcIds(), s.buildingIds(), n.id(), t));
            return true;
        }
        s.accept(t, obj);
        return true;
    }

    /** 服务端的判定。 */
    public static void onVerdict(int session, int step, String reason) {
        SelectionSession s = current;
        if (s == null || s.id != session || s.step != step || s.pending == null) {
            return; // 过期的
        }
        CompoundTag t = s.pending;
        Object o = s.pendingObject;
        s.pending = null;
        s.pendingObject = null;
        if (!reason.isEmpty()) {
            ControlToasts.local(reason);
            return;
        }
        s.accept(t, o);
    }

    /** Enter：数量够 min 了，提前确认这个节点。 */
    static boolean confirmNode() {
        SelectionSession s = current;
        if (s == null || s.node == null || s.picked.size() < s.node.min()) {
            return false;
        }
        s.finishNode();
        return true;
    }

    private void accept(CompoundTag t, Object obj) {
        ListTag list = args.getList(node.id(), net.minecraft.nbt.Tag.TAG_COMPOUND);
        list.add(t);
        args.put(node.id(), list);
        picked.add(obj);
        if (node.kind() != Select.Kind.MODE && obj instanceof Vec3 v) {
            ControlWorldMarkers.ping(v);
        }
        if (picked.size() >= node.max()) {
            finishNode();
        }
    }

    private void finishNode() {
        if (node.kind() == Select.Kind.MODE) {
            List<Select> branch = node.branches().get(ControlTargeting.currentMode());
            if (branch != null) {
                for (int i = branch.size() - 1; i >= 0; i--) {
                    todo.addFirst(branch.get(i));
                }
            }
        }
        next();
    }

    private void next() {
        picked.clear();
        node = todo.poll();
        // 预填好的、只能由输入层填的值节点：跳过（模式节点按填好的值接上分支）
        while (node != null && (args.contains(node.id()) || node.kind() == Select.Kind.VALUE)) {
            if (node.kind() == Select.Kind.MODE) {
                var list = args.getList(node.id(), net.minecraft.nbt.Tag.TAG_COMPOUND);
                List<Select> branch = list.isEmpty() ? null : node.branches().get(list.getCompound(0).getString("v"));
                if (branch != null) {
                    for (int i = branch.size() - 1; i >= 0; i--) {
                        todo.addFirst(branch.get(i));
                    }
                }
            }
            node = todo.poll();
        }
        if (node == null) {
            submit();
            return;
        }
        TargetType t = switch (node.kind()) {
            case UNITS -> TargetType.UNIT;
            case BUILDING -> TargetType.BUILDING;
            case POINT, TASK -> TargetType.POINT;
            case MODE, VALUE, OPTION -> TargetType.NONE;
        };
        List<String> modes = node.kind() == Select.Kind.MODE ? List.copyOf(node.branches().keySet()) : List.of();
        double range = switch (node.kind()) {
            case UNITS, BUILDING, POINT -> nodeRange(node);
            default -> 0.0;
        };
        ControlTargeting.armForSelection(key, t, modes, color, buildings, range);
    }

    private double nodeRange(Select select) {
        double range = Double.POSITIVE_INFINITY;
        for (String rule : select.rules()) {
            if (rule.startsWith("within:")) {
                range = Math.min(range, Math.abs(Double.parseDouble(rule.substring("within:".length()))));
            }
        }
        return range == Double.POSITIVE_INFINITY ? skillRange : range;
    }

    private void submit() {
        current = null;
        ControlCommands.sendOrder(new ScriptNet.SubmitPayload(key, npcIds(), buildingIds(), args));
        if (!ControlCommands.queued()) {
            ControlTargeting.cancel();
        }
    }

    private List<Integer> npcIds() {
        return buildings ? List.of() : ControlSelection.ids();
    }

    private List<UUID> buildingIds() {
        return buildings ? ControlSelection.buildingViews().stream().map(ClientBuildings.View::id).toList() : List.of();
    }

    /** 声明式规则本地先判（服务端还会复核）。 */
    @Nullable
    private String localCheck(Select n, Object o) {
        for (String r : n.rules()) {
            LivingEntity le = o instanceof LivingEntity l ? l : null;
            if (r.equals("alive") && (le == null || !le.isAlive())) return "fail.gdynworld.select.alive";
            if (r.equals("npcs") && !(o instanceof GdynNpc)) return "fail.gdynworld.select.npc";
            if (r.equals("unique") && picked.contains(o)) return "fail.gdynworld.select.unique";
            if (r.startsWith("health>") && (le == null || le.getHealth() <= Float.parseFloat(r.substring(7)))) return "fail.gdynworld.select.health_above";
            if (r.startsWith("health<") && (le == null || le.getHealth() >= Float.parseFloat(r.substring(7)))) return "fail.gdynworld.select.health_below";
            if ((r.equals("enemies") || r.equals("allies")) && o instanceof GdynNpc npc) {
                var rel = ClientRelations.to(npc.faction() != null ? com.gaodynasty.gdynworld.internal.faction.Factions.sideOf(npc.faction()) : null);
                boolean ally = rel == com.gaodynasty.gdynworld.api.script.Relation.SELF || rel == com.gaodynasty.gdynworld.api.script.Relation.ALLY;
                if (r.equals("allies") && !ally) return "fail.gdynworld.select.ally";
                if (r.equals("enemies") && ally) return "fail.gdynworld.select.enemy";
            }
        }
        return null;
    }

    /** 光标旁的提示：第几个节点、选了几个。 */
    @Nullable
    static Component hint() {
        SelectionSession s = current;
        if (s == null || s.node == null) {
            return null;
        }
        String count = s.node.max() > 1 ? " (" + s.picked.size() + "/" + s.node.max() + ")" : "";
        return Component.translatable("gui.gdynworld.select.node", Component.translatable("select." + s.key + "." + s.node.id()), count);
    }
}
