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
 *   <li>行为树的询问（{@link #beginAsk}）走同一套：节点、瞄准、{@code where} 问服务端都一样，只是答案交回那个请求
 *       （{@code ClientChoices.answer}），选项节点按服务端展开好的选项弹窗，语言键用 {@code ask.<询问 ID>.*}。</li>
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
    /** 落点标记（选择树带来的）。 */
    private com.gaodynasty.gdynworld.api.script.ReleaseMarkers markers = com.gaodynasty.gdynworld.api.script.ReleaseMarkers.none();
    @Nullable
    private Select node;
    private final List<Object> picked = new ArrayList<>();
    private int step;
    /** 等服务端判定的候选。 */
    @Nullable
    private CompoundTag pending;
    @Nullable
    private Object pendingObject;
    /** 询问的请求 ID（0 = 技能）。 */
    private int askId;
    private String askName = "";
    private Component askTitle = Component.empty();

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
        cancel();   // 正在答一个询问：当取消
        SelectionSession s = new SelectionSession(key, buildings, color, skillRange);
        s.args.merge(prefill);
        SelectionSpec spec = SelectionSpec.load(selection);
        s.markers = spec.markers();
        s.todo.addAll(spec.nodes());
        current = s;
        s.next();
    }

    static void cancel() {
        SelectionSession s = current;
        current = null;
        if (s != null && s.askId != 0) {
            com.gaodynasty.gdynworld.api.script.client.ClientChoices.reply(s.askId, -1);   // 询问：告诉服务端不答了
        }
    }

    /** 开始答一个询问（{@code ClientChoices.select} 调）。 */
    public static void beginAsk(com.gaodynasty.gdynworld.api.script.Choices.Request r) {
        cancel();
        SelectionSession s = new SelectionSession(com.gaodynasty.gdynworld.internal.script.Asks.KEY_PREFIX + r.id(), false, 0xFFFFD25A, 0);
        s.askId = r.id();
        s.askName = r.ask();
        s.askTitle = r.title();
        s.todo.addAll(r.tree().nodes());
        current = s;
        ControlToasts.local("gui.gdynworld.aim.choice_open");
        s.next();
    }

    /** 询问结束了（答了、撤回了）：还在答它就停。 */
    public static void askEnded(int id) {
        if (current != null && current.askId == id) {
            current = null;
            ControlTargeting.cancel();
        }
    }

    /** 正在答询问。 */
    static boolean asking() {
        return current != null && current.askId != 0;
    }

    /** 询问的模式名（不在答询问返回 null）。 */
    @Nullable
    static Component askModeName(String mode) {
        return asking() ? Component.translatable("ask." + current.askName + ".mode." + mode) : null;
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

    /** 一个要画的落点：位置、半径、颜色。 */
    record Marker(Vec3 pos, float radius, int color) {}

    /** 这一帧要画的落点（按已经选好的参数，跟着的单位按插值位置）。不在选就是空的。 */
    static List<Marker> markers(float partial) {
        SelectionSession s = current;
        if (s == null || s.markers.isEmpty()) {
            return List.of();
        }
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null) {
            return List.of();
        }
        List<Marker> out = new ArrayList<>();
        for (var m : s.markers.marks()) {
            if (!m.whenArg().isEmpty() && !m.whenValue().equals(s.modeOf(m.whenArg()))) {
                continue;
            }
            int color = m.color() != 0 ? m.color() : (0xC8 << 24) | (s.color & 0xFFFFFF);
            if (m.kind() == com.gaodynasty.gdynworld.api.script.ReleaseMarkers.Kind.CASTERS) {
                for (var npc : ControlSelection.npcs()) {
                    out.add(new Marker(npc.getPosition(partial), m.radius(), color));
                }
                continue;
            }
            List<Vec3> at = new ArrayList<>();
            ListTag list = s.args.getList(m.arg(), net.minecraft.nbt.Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag t = list.getCompound(i);
                switch (t.getString("t")) {
                    case "e" -> {
                        Entity e = level.getEntity(t.getInt("id"));
                        if (e != null) {
                            at.add(e.getPosition(partial));
                        }
                    }
                    case "p" -> at.add(new Vec3(t.getDouble("x"), t.getDouble("y"), t.getDouble("z")));
                    default -> {}
                }
            }
            if (at.size() < Math.max(1, m.needs())) {
                continue;
            }
            if (m.kind() == com.gaodynasty.gdynworld.api.script.ReleaseMarkers.Kind.AVERAGE) {
                Vec3 sum = Vec3.ZERO;
                for (Vec3 v : at) {
                    sum = sum.add(v);
                }
                out.add(new Marker(sum.scale(1.0 / at.size()), m.radius(), color));
            } else {
                at.forEach(v -> out.add(new Marker(v, m.radius(), color)));
            }
        }
        return out;
    }

    /** 模式节点选的值（还在选这个模式时是当前模式）。 */
    private String modeOf(String arg) {
        if (node != null && node.kind() == Select.Kind.MODE && node.id().equals(arg)) {
            return ControlTargeting.currentMode();
        }
        ListTag list = args.getList(arg, net.minecraft.nbt.Tag.TAG_COMPOUND);
        return list.isEmpty() ? "" : list.getCompound(0).getString("v");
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
        if (askId != 0 && node.kind() == Select.Kind.OPTION) {
            option(node);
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

    /** 询问里的选项节点：按服务端展开好的选项弹窗（不能选的灰掉）。 */
    private void option(Select n) {
        List<com.gaodynasty.gdynworld.api.script.Choices.Option> shown = new ArrayList<>();
        for (Select.Option o : n.listed()) {
            Component label = Component.translatable(o.name());
            if (!o.detail().isEmpty()) {
                label = label.copy().append(" ").append(Component.translatable(o.detail()));
            }
            var opt = com.gaodynasty.gdynworld.api.script.Choices.Option.of(label);
            shown.add(o.reason().isEmpty() ? opt : opt.disabled());
        }
        Component title = askTitle.copy().append(" · ").append(Component.translatable("ask." + askName + "." + n.id()));
        com.gaodynasty.gdynworld.api.script.client.ClientChoices.popupLocal(title, shown, i -> {
            if (current != this) {
                return;
            }
            if (i < 0 || i >= n.listed().size()) {
                cancel();
                ControlTargeting.cancel();
                return;
            }
            CompoundTag t = new CompoundTag();
            t.putString("t", "m");
            t.putString("v", n.listed().get(i).id());
            accept(t, n.listed().get(i).id());
        });
    }

    private void submit() {
        if (askId != 0) {
            current = null;
            com.gaodynasty.gdynworld.api.script.client.ClientChoices.answer(askId,
                    com.gaodynasty.gdynworld.api.script.client.ClientChoices.Answer.of(args));
            ControlTargeting.cancel();
            return;
        }
        current = null;
        ControlCommands.sendOrder(new ScriptNet.SubmitPayload(key, npcIds(), buildingIds(), args));
        if (!ControlCommands.queued()) {
            ControlTargeting.cancel();
        }
    }

    private List<Integer> npcIds() {
        return buildings || askId != 0 ? List.of() : ControlSelection.ids();
    }

    private List<UUID> buildingIds() {
        return buildings && askId == 0 ? ControlSelection.buildingViews().stream().map(ClientBuildings.View::id).toList() : List.of();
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
        if (s.askId != 0) {
            return s.askTitle.copy().append(" · ").append(Component.translatable("gui.gdynworld.select.node",
                    Component.translatable("ask." + s.askName + "." + s.node.id()), count));
        }
        return Component.translatable("gui.gdynworld.select.node", Component.translatable("select." + s.key + "." + s.node.id()), count);
    }
}
