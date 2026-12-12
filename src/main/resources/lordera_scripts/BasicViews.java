package core;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ViewData;
import com.gaodynasty.gdynworld.api.script.ViewTarget;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientUi;
import com.gaodynasty.gdynworld.api.script.client.Layout;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.data.NpcTable;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * 核心内置脚本 core:BasicViews：界面视图的数据和排版。
 * <ul>
 *   <li>服务端（规则脚本）：玩家打开界面时填数据——{@code lordera:npc_detail}（I 详情）、{@code lordera:unit_stats}（单位面板的数值行）；</li>
 *   <li>客户端：按数据排版这两个面板，加上纯客户端的说明书 {@code lordera:manual}（按当前绑定的键写）。</li>
 * </ul>
 * 附属可以写自己的规则脚本往同一个视图里加数据，或者用客户端脚本换掉面板。
 */
@Script(defaultOn = true)
public class BasicViews extends RuleScript {
    @Override
    public void view(String viewId, ServerPlayer player, ViewTarget target, ViewData out) {
        if (viewId.equals("lordera:building_detail")) {
            building(player, target, out);
            return;
        }
        if (!viewId.equals("lordera:npc_detail") && !viewId.equals("lordera:unit_stats")) {
            return;
        }
        GdynNpc npc = target.npc(player.serverLevel());
        if (npc == null) {
            return;
        }
        out.put("health", npc.getHealth()).put("maxHealth", npc.getMaxHealth())
                .put("absorption", npc.getAbsorptionAmount());   // 金苹果这类的金心（原版不同步给客户端，所以放在视图数据里）
        int row = NpcTable.row(npc);
        if (row >= 0) {
            for (var column : NpcTable.columns()) {
                var display = column.spec.display();
                if (display == null) {
                    continue;
                }
                out.add("columns").put("icon", display.icon()).put("color", display.color()).put("max", display.max())
                        .put("label", display.label()).put("value", column.syncValue(row));
            }
        }
        if (viewId.equals("lordera:npc_detail")) {
            out.put("task", npc.taskLabel()).put("queue", npc.queueSteps().size()).put("obeying", npc.obeying());
            String prof = com.gaodynasty.gdynworld.api.script.Professions.get(npc);
            out.put("profession", com.gaodynasty.gdynworld.api.script.Professions.langKey(prof))
                    .put("professionLocked", com.gaodynasty.gdynworld.api.script.Professions.locked(npc))
                    .put("canLock", com.gaodynasty.gdynworld.internal.npc.NpcCommands.canCommand(player, npc));
            property(player, npc, out);
        }
    }

    /** 财产：它拥有的建筑和寄放在别处的东西（按引用，不复制物品）。 */
    private static void property(ServerPlayer player, GdynNpc npc, ViewData out) {
        var types = com.gaodynasty.gdynworld.internal.building.BuildingTypes.get(player.server);
        for (var b : com.gaodynasty.gdynworld.api.script.Properties.of(npc)) {
            var t = types.get(b.typeId());
            out.add("owned").put("type", b.typeId().toString()).put("name", t != null ? t.name() : b.typeId().toString())
                    .put("estate", b.estate());
        }
        for (var d : com.gaodynasty.gdynworld.api.script.Holdings.deposits(npc)) {
            var t = types.get(d.building().typeId());
            out.add("deposits").put("res", resKey(d.res())).put("present", (int) Math.min(d.present(), Integer.MAX_VALUE))
                    .put("recorded", (int) Math.min(d.recorded(), Integer.MAX_VALUE))
                    .put("type", d.building().typeId().toString()).put("name", t != null ? t.name() : d.building().typeId().toString());
        }
    }

    private static String resKey(com.gaodynasty.gdynworld.api.script.Res res) {
        return switch (res.kind()) {
            case ITEM -> res.asItem().getDescriptionId();
            case FLUID -> res.asFluid().getFluidType().getDescriptionId();
            default -> res.toString();
        };
    }

    /** I 详情里点「锁定职业」：能指挥这个 NPC 的人才行。 */
    @Override
    public void viewAction(String viewId, ServerPlayer player, ViewTarget target, String action) {
        if (!viewId.equals("lordera:npc_detail") || !action.equals("lordera:toggle_profession_lock")) {
            return;
        }
        GdynNpc npc = target.npc(player.serverLevel());
        if (npc != null && com.gaodynasty.gdynworld.internal.npc.NpcCommands.canCommand(player, npc)) {
            com.gaodynasty.gdynworld.api.script.Professions.lock(npc, !com.gaodynasty.gdynworld.api.script.Professions.locked(npc));
        }
    }

    /** 建筑详情的头部：状态、完整度、在做的配方和进度。 */
    private static void building(ServerPlayer player, ViewTarget target, ViewData out) {
        var b = target.building(player.serverLevel());
        if (b == null) {
            return;
        }
        boolean working = b.functional();
        out.put("state", b.demolishing() ? "demolishing" : !b.activated() ? "constructing" : working ? "working" : "damaged")
                .put("completeness", b.completeness());
        for (var skill : com.gaodynasty.gdynworld.internal.script.ScriptRuntime.buildingSkills(player.serverLevel(), b)) {
            if (skill instanceof com.gaodynasty.gdynworld.api.script.ProductionSkill p) {
                var recipe = p.productionTree().current(b);
                if (recipe != null) {
                    out.put("recipe", recipe.id()).put("progress", p.productionTree().progress(b));
                    break;
                }
            }
        }
    }

    // ---- 客户端：排版 ----

    public static class Client extends ClientScript {
        private static final int HEALTH = 0xFFFF453A;
        private static final int GOLD = 0xFFFFD23F;

        @Override
        public void init() {
            // NPC 的询问（行为树 Tasks.ask）：标题前加上是谁问的，然后按默认流程选（带选择树的进控制模式瞄准，选项列表弹窗）。
            // 别的脚本可以按种类换成头顶气泡、HUD 提示：读 r.tree() 的节点，自己选完用 ClientChoices.answer 交
            com.gaodynasty.gdynworld.api.script.client.ClientChoices.renderer(com.gaodynasty.gdynworld.api.script.Choices.NPC, r -> {
                var src = com.gaodynasty.gdynworld.api.script.client.ClientChoices.source(r);
                var titled = src == null ? r : r.withTitle(net.minecraft.network.chat.Component.translatable("gui.gdynworld.choice.from", src.getDisplayName(), r.title()));
                if (titled.selecting()) {
                    com.gaodynasty.gdynworld.api.script.client.ClientChoices.select(titled);
                } else {
                    com.gaodynasty.gdynworld.api.script.client.ClientChoices.popup(titled);
                }
            });
            ClientUi.panel("lordera:unit_stats", true, (data, out) -> stats(data, out, 5));
            ClientUi.panel("lordera:npc_detail", true, (data, out) -> {
                stats(data, out, 6);
                if (!data.has("task")) {
                    return;
                }
                out.space(2);
                String task = data.text("task");
                out.text(task.isEmpty() ? Component.translatable("view.gdynworld.idle")
                        : Component.translatable("view.gdynworld.task", Component.translatable(task)), 0);
                if (data.integer("queue") > 0) {
                    out.text(Component.translatable("view.gdynworld.queue", data.integer("queue")), 0xFF8E8E93);
                }
                if (data.flag("obeying")) {
                    out.text(Component.translatable("view.gdynworld.obeying"), 0xFFFFD60A);
                }
                if (data.has("profession")) {   // 职业：附属按经验自动转，锁定后不自动转
                    boolean locked = data.flag("professionLocked");
                    out.row(Component.translatable("view.gdynworld.profession"), Component.translatable(data.text("profession")), 0xFF8E8E93,
                            locked ? 0xFFFFD60A : 0);
                    if (data.flag("canLock")) {
                        out.button(Component.translatable(locked ? "view.gdynworld.profession_unlock" : "view.gdynworld.profession_lock"),
                                () -> com.gaodynasty.gdynworld.api.script.client.ClientViews.act("lordera:npc_detail", "lordera:toggle_profession_lock"));
                    }
                }
                List<ViewData> owned = data.list("owned"), deposits = data.list("deposits");
                if (!owned.isEmpty() || !deposits.isEmpty()) {   // 财产（按引用）
                    out.space(2);
                    out.section(Component.translatable("view.gdynworld.property"), 0xFFFFD60A);
                    for (ViewData b : owned) {
                        out.row(buildingName(b), Component.translatable(b.flag("estate") ? "view.gdynworld.property_estate"
                                : "view.gdynworld.property_owned"), 0, b.flag("estate") ? 0xFFFF6A5F : 0xFF8E8E93);
                    }
                    for (ViewData d : deposits) {
                        int present = d.integer("present"), recorded = d.integer("recorded");
                        out.row(Component.translatable("view.gdynworld.property_deposit", Component.translatable(d.text("res")), buildingName(d)),
                                Component.literal(present < recorded ? present + "/" + recorded : String.valueOf(present)),
                                0, present < recorded ? 0xFFFF6A5F : 0xFF8E8E93);
                    }
                }
            });
            ClientUi.panel("lordera:manual", false, (data, out) -> manual(out));
            ClientUi.panel("lordera:building_detail", true, (data, out) -> {
                if (!data.has("state")) {
                    return;
                }
                String state = data.text("state");
                int color = switch (state) {
                    case "working" -> 0xFF8BE08B;
                    case "constructing" -> 0xFFFFB347;
                    default -> 0xFFFF6A5F;
                };
                Component right = data.has("recipe")   // 在生产：写配方和进度，不然写完整度
                        ? Component.translatable("view.gdynworld.producing", Component.translatable("recipe." + data.text("recipe").replace(':', '.')),
                                Math.round(data.number("progress") * 100))
                        : Component.literal(Math.round(data.number("completeness") * 100) + "%");
                out.row(Component.translatable("gui.gdynworld.building.state." + state), right, color, 0);
                out.bar("", (float) data.number("completeness") * 100, 100, color);
            });
        }

        private static Component buildingName(ViewData d) {
            var id = net.minecraft.resources.ResourceLocation.parse(d.text("type"));
            return Component.translatableWithFallback("building." + id.getNamespace() + "." + id.getPath(), d.text("name"));
        }

        /** 生命值 + 脚本注册的数值列（最多 {@code maxRows} 行）。 */
        private static void stats(ViewData data, Layout out, int maxRows) {
            if (!data.has("maxHealth")) {
                return;   // 数据还没到
            }
            out.bar("lordera:heart", (float) data.number("health"), (float) data.number("maxHealth"), HEALTH);
            float absorption = (float) data.number("absorption");
            if (absorption > 0) {   // 金心：额外的一条金色
                out.bar("lordera:gold_heart", absorption, absorption, GOLD);
            }
            int n = 1;
            for (ViewData c : data.list("columns")) {
                if (n++ >= maxRows) {
                    break;
                }
                out.bar("lordera:" + c.text("icon"), (float) c.number("value"), (float) c.number("max"), c.integer("color"));
            }
        }

        // ---- 说明书 ----

        private static final int OP_COLOR = 0xFFFFD60A;

        private static Component k(net.minecraft.client.KeyMapping m) {
            return m.getTranslatedKeyMessage();
        }

        private static void key(Layout out, net.minecraft.client.KeyMapping m, String desc) {
            out.row(k(m), Component.translatable("manual.gdynworld." + desc), 0, 0);
        }

        private static void combo(Layout out, String keys, String desc, net.minecraft.client.KeyMapping... args) {
            Object[] a = new Object[args.length];
            for (int i = 0; i < args.length; i++) {
                a[i] = k(args[i]);
            }
            out.row(Component.translatable("manual.gdynworld.keys." + keys, a), Component.translatable("manual.gdynworld." + desc), 0, 0);
        }

        private static void section(Layout out, String name) {
            out.section(Component.translatable("manual.gdynworld.section." + name), 0);
        }

        private static void manual(Layout out) {
            // 键位的类在客户端核心里：只在客户端用，服务端编译时整个 Client 类都去掉
            section(out, "mouse");
            combo(out, "select", "select", com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.SELECT);
            combo(out, "command", "command", com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.ROTATE);
            combo(out, "hold_menu", "hold_menu", com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.ROTATE);
            combo(out, "rotate", "rotate", com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.ROTATE);
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.PAN, "pan");
            combo(out, "zoom", "zoom");

            section(out, "orders");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.MOVE, "move");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.ATTACK, "attack");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.STOP, "stop");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.HOLD, "hold");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.PATROL, "patrol");
            combo(out, "shift_tap", "shift_tap");
            combo(out, "shift_hold", "shift_hold");
            combo(out, "front_tap", "front_tap", com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.QUEUE_FRONT);
            combo(out, "front_hold", "front_hold", com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.QUEUE_FRONT);
            // 命令修饰（小键盘）：每个槽是什么由客户端脚本定，这里按现在绑的写
            for (int i = 0; i < com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.MODIFIER_SLOTS.length; i++) {
                String mod = com.gaodynasty.gdynworld.api.script.client.ClientInputs.modifier(i);
                if (mod != null) {
                    String name = mod.substring(mod.indexOf(':') + 1);
                    out.row(Component.translatable("manual.gdynworld.keys.modifier", k(com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.MODIFIER_SLOTS[i])),
                            Component.translatable("manual.gdynworld.modifier." + name), 0, 0);
                }
            }
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.UNQUEUE, "unqueue");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.SKIP_STEP, "skip_step");
            combo(out, "destroy", "destroy", com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.DESTROY_MODIFIER);
            combo(out, "clear_move", "clear_move", com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.DESTROY_MODIFIER,
                    com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.ROTATE);
            combo(out, "build", "build", com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.BUILD_MODIFIER);
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.SELECT_ALL_ON_SCREEN, "select_all");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.CENTER_SELECTION, "center");

            section(out, "skills");
            var skills = com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.SKILLS;
            for (int i = 0; i < skills.length; i++) {
                key(out, skills[i], "skill_" + (i + 1));
            }
            combo(out, "aim_cancel", "aim_cancel", com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.ROTATE);
            combo(out, "mode_switch", "mode_switch", com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.MODE_PREV,
                    com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.MODE_NEXT);

            section(out, "player_skills");   // 不在控制模式时：玩家自己的技能（玩家脚本）
            for (var pk : com.gaodynasty.gdynworld.internal.client.player.PlayerSkillInput.KEYS) {
                out.row(k(pk), Component.translatable("manual.gdynworld.player_skill"), 0, 0);
            }
            out.row(k(com.gaodynasty.gdynworld.internal.client.player.PlayerSkillInput.PAGE), Component.translatable("key.gdynworld.player_skill_page"), 0, 0);

            section(out, "groups");
            combo(out, "group_assign", "group_assign");
            combo(out, "group_add", "group_add");
            combo(out, "group_recall", "group_recall");

            section(out, "buildings");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.BUILDINGS, "buildings");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.DEMOLISH, "demolish");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.EVICT_ALL, "evict_all");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.ABANDON_BUILDING, "abandon");

            section(out, "windows");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.UNITS_WINDOW, "units_window");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.NPC_DETAIL, "detail");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.WINDOW_COLLAPSE, "collapse");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.WINDOW_RESET, "reset");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.CHUNK_VIEW, "chunk_view");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.TOP_DOWN, "top_down");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.HELP, "help");
            key(out, com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.TOGGLE, "toggle");

            var player = net.minecraft.client.Minecraft.getInstance().player;
            if (player != null && player.hasPermissions(2)) {
                out.section(Component.translatable("manual.gdynworld.section.op"), OP_COLOR);
                net.minecraft.client.KeyMapping mod = com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.OP_MODIFIER;
                out.row(k(mod), Component.translatable("manual.gdynworld.op_modifier"), OP_COLOR, 0xFFE6C84F);
                // 说明文字按键位自己的名字找（key.gdynworld.op.xxx → manual.gdynworld.op.xxx），新加的 OP 键不会漏
                for (var op : com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys.OP_KEYS) {
                    String name = op.getName().substring(op.getName().lastIndexOf('.') + 1);
                    out.row(Component.translatable("manual.gdynworld.keys.op", k(mod), k(op)),
                            Component.translatable("manual.gdynworld.op." + name), OP_COLOR, 0xFFE6C84F);
                }
                out.section(Component.translatable("manual.gdynworld.section.op_commands"), OP_COLOR);
                for (String c : new String[] {"script", "shader", "vfx", "modelfx"}) {
                    out.row(Component.translatable("manual.gdynworld.cmd." + c), Component.translatable("manual.gdynworld.cmd." + c + ".desc"),
                            OP_COLOR, 0xFFE6C84F);
                }
            }
        }
    }
}
