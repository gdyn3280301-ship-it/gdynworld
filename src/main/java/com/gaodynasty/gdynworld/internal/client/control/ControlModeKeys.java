package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.lwjgl.glfw.GLFW;

/**
 * 所有 GdynWorld 密钥绑定。它们会在选项 → 控制 → 密钥宾德中以自己的"GdynWorld" 类别出现，并可以反弹到任何鼠标按钮或密钥上(带有 Ctrl/Shift/Alt 修改符)。
 * <p>
 * 使用内部控制模式的绑定在他们自己的冲突上下文中存在，因此它们从不与原版键发生冲突(e.g. 选择在鼠标左键上，在1-9上分组)。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ControlModeKeys {
    public static final String CATEGORY = "key.categories." + GdynWorld.MOD_ID;

    /** 只有在控制模式屏幕开放时才会活跃。只会与自己发生冲突。 */
    public static final IKeyConflictContext CONTROL_MODE_CONTEXT = new IKeyConflictContext() {
        @Override
        public boolean isActive() {
            return Minecraft.getInstance().screen instanceof ControlLayer;
        }

        @Override
        public boolean conflicts(IKeyConflictContext other) {
            return other == this;
        }
    };

    /** 输入/ 离开控制模式。 默认：鼠标侧按钮( 按钮 4, 通常为“ 后方 ” )。 */
    public static final KeyMapping TOGGLE = new KeyMapping(
            key("control_mode"), InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_4, CATEGORY);

    // 摄像头和选择
    public static final KeyMapping SELECT = controlKey("select", InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_LEFT);
    public static final KeyMapping PAN = controlKey("pan", InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_MIDDLE);
    public static final KeyMapping ROTATE = controlKey("rotate", InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_RIGHT);
    // 换了默认键的都换了个 id（原版把已有的绑定存在 options.txt 里，不换 id 新默认键不会生效）。
    public static final KeyMapping TOP_DOWN = controlKey("top_down_view", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_TAB);
    /** 选择屏幕上可见的每一个 NPC. */
    public static final KeyMapping SELECT_ALL_ON_SCREEN = new KeyMapping(key("select_all_on_screen"), CONTROL_MODE_CONTEXT,
            KeyModifier.CONTROL, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_A, CATEGORY);
    /** 移动摄像头到选择。 */
    public static final KeyMapping CENTER_SELECTION = controlKey("center_selection", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_SPACE);

    // 订单
    /** 选择一个移动指令：下一个选择点击选择目的地。 */
    public static final KeyMapping MOVE = controlKey("move", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_M);
    public static final KeyMapping STOP = controlKey("stop", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_S);

    // 动作修改器：与click/drag (组合。Ctrl+A和Ctrl+1-9仍然select/group) 保持在一起。
    /** 摧毁：按住+左键按一个方块或拖动一个框 =使用选择的NPC打破这些方块。 */
    public static final KeyMapping DESTROY_MODIFIER = controlKey("destroy_modifier", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_CONTROL);
    /** 建造：按住修饰键再点击，建筑放置功能待接入。 */
    public static final KeyMapping BUILD_MODIFIER = controlKey("build_modifier", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_ALT);

    // 窗户
    // 物品栏窗口使用 原版自己的物品栏键 (无论玩家绑定它).
    public static final KeyMapping UNITS_WINDOW = controlKey("units_window", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_U);
    /** 折叠或展开光标下的窗口。 */
    public static final KeyMapping WINDOW_COLLAPSE = controlKey("collapse_window", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_GRAVE_ACCENT);
    /** 建筑物清单 (选择一个建筑物). */
    public static final KeyMapping BUILDINGS = controlKey("building_list", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_B);
    /** Chunk视图：地面上的领土网格，点击块以了解其细节。 */
    public static final KeyMapping CHUNK_VIEW = controlKey("chunk_view", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_N);
    /** 开关「建筑优先」：开着时选建筑按射线和建筑范围求交（方块没了也能点中），关着按点中的方块。 */
    public static final KeyMapping BUILDING_FIRST = controlKey("building_first", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_CAPS_LOCK);
    /** 设置缓冲器下方的窗口重新设置到其最初位置和大小。 */
    public static final KeyMapping WINDOW_RESET = controlKey("reset_windows", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_HOME);
    /** 打开单个选定的 NPC的细节窗口 (设备 + 背包). */
    public static final KeyMapping NPC_DETAIL = controlKey("npc_detail", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_I);
    /** 选择建筑物：它们不再是建筑物 (方块仍然存在). */
    public static final KeyMapping ABANDON_BUILDING = controlKey("abandon_building", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_DELETE);
    /** 攻击：然后点击单元 (强迫攻击) 或地面 (攻击移动). */
    public static final KeyMapping ATTACK = controlKey("attack", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_A);
    /** 保持位置。 */
    public static final KeyMapping HOLD = controlKey("hold", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H);
    /** 现在就吃吧 (每一个可以选择的单位). */
    /** 随着建筑的选择：居民出门。 */
    public static final KeyMapping EVICT_ALL = controlKey("evict_all", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_O);
    /** 随着建筑物的选择，居民将它们拆除。 */
    public static final KeyMapping DEMOLISH = controlKey("demolish", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_D);

    /** 巡逻：然后点一个点（排好队后按：把路线变成一圈）。 */
    public static final KeyMapping PATROL = controlKey("patrol", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_P);
    /** 删掉队列的最后一步。 */
    public static final KeyMapping UNQUEUE = controlKey("unqueue", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_BACKSPACE);
    /** 说明书（所有键位）。 */
    public static final KeyMapping HELP = controlKey("help", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F1);
    /** 跳过当前这一步：手上的停下，接着做队列里的下一步。 */
    public static final KeyMapping SKIP_STEP = controlKey("skip_step", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J);
    /** 瞄准技能时：换上一个 / 下一个模式。 */
    public static final KeyMapping MODE_PREV = controlKey("mode_prev", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT);
    public static final KeyMapping MODE_NEXT = controlKey("mode_next", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT);

    /** 命令修饰槽（默认小键盘 0～3）：内核不定义含义，由客户端脚本用 {@code ClientInputs.modifier(槽, 修饰ID)} 绑定。 */
    public static final KeyMapping[] MODIFIER_SLOTS = {
            controlKey("command_modifier_0", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_KP_0),
            controlKey("command_modifier_1", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_KP_1),
            controlKey("command_modifier_2", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_KP_2),
            controlKey("command_modifier_3", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_KP_3)};
    /** 多步模式开关（单按一下）：内核只记开没开，排不排队由客户端脚本的入队规则定。 */
    public static final KeyMapping MULTI_STEP = controlKey("multi_step", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_SHIFT);
    /** 插队首（单按一下：下一个命令插到队首；内核只记按没按，怎么入队由客户端脚本的入队规则定）。 */
    public static final KeyMapping QUEUE_FRONT = controlKey("queue_front", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F);

    /** 技能栏的 1～6 号技能，直接按（左手区，参考星际 2）。 */
    public static final KeyMapping[] SKILLS = {
            controlKey("skill_slot_1", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Z),
            controlKey("skill_slot_2", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_X),
            controlKey("skill_slot_3", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_C),
            controlKey("skill_slot_4", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V),
            controlKey("skill_slot_5", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_T),
            controlKey("skill_slot_6", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G)};

    // ---- OP 组合键：按住 OP 键（默认 Q）再按下面的键。只有 OP 能用，服务端也会再查一遍权限。 ----

    /** OP 组合键只和自己冲突（它们和普通键用同样的字母，但只在按住 OP 键时才算）。 */
    public static final IKeyConflictContext OP_CONTEXT = new IKeyConflictContext() {
        @Override
        public boolean isActive() {
            return Minecraft.getInstance().screen instanceof ControlLayer && isHeld(OP_MODIFIER);
        }

        @Override
        public boolean conflicts(IKeyConflictContext other) {
            return other == this;
        }
    };
    public static final String OP_CATEGORY = "key.categories." + GdynWorld.MOD_ID + ".op";
    public static final KeyMapping OP_MODIFIER = controlKey("op_modifier", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Q);

    private static KeyMapping opKey(String name, int code) {
        return new KeyMapping(key("op." + name), OP_CONTEXT, InputConstants.Type.KEYSYM, code, OP_CATEGORY);
    }

    public static final KeyMapping OP_GATHER = opKey("gather", GLFW.GLFW_KEY_G);
    public static final KeyMapping OP_TELEPORT = opKey("teleport", GLFW.GLFW_KEY_T);
    public static final KeyMapping OP_TELEPORT_SELF = opKey("teleport_self", GLFW.GLFW_KEY_Y);
    public static final KeyMapping OP_COPY = opKey("copy", GLFW.GLFW_KEY_C);
    public static final KeyMapping OP_PASTE = opKey("paste", GLFW.GLFW_KEY_V);
    public static final KeyMapping OP_UNDO = opKey("undo", GLFW.GLFW_KEY_Z);
    public static final KeyMapping OP_FACTION = opKey("faction", GLFW.GLFW_KEY_F);
    public static final KeyMapping OP_SPAWN = opKey("spawn", GLFW.GLFW_KEY_N);
    public static final KeyMapping OP_HEAL = opKey("heal", GLFW.GLFW_KEY_H);
    /** 打开世界（规则）脚本的挂载编辑。 */
    public static final KeyMapping OP_RULE_SCRIPTS = opKey("rule_scripts", GLFW.GLFW_KEY_L);
    /** 打开选中的 NPC（或建筑）的脚本挂载编辑。 */
    public static final KeyMapping OP_UNIT_SCRIPTS = opKey("unit_scripts", GLFW.GLFW_KEY_J);
    public static final KeyMapping OP_BUILD = opKey("instant_build", GLFW.GLFW_KEY_B);
    public static final KeyMapping OP_DEMOLISH = opKey("instant_demolish", GLFW.GLFW_KEY_D);
    public static final KeyMapping OP_DELETE = opKey("delete", GLFW.GLFW_KEY_K);
    public static final KeyMapping OP_CLEAR_EMPTY = opKey("clear_empty", GLFW.GLFW_KEY_X);
    /** 暂停 / 恢复所有 NPC 的时间。 */
    public static final KeyMapping OP_PAUSE = opKey("pause", GLFW.GLFW_KEY_P);
    /** NPC 复制库（记录、分类、放出来）。 */
    public static final KeyMapping OP_NPC_LIBRARY = opKey("npc_library", GLFW.GLFW_KEY_U);
    /** 清掉渲染范围内的所有 NPC（压力测试卡了用）。 */
    public static final KeyMapping OP_KILL_NPCS = opKey("kill_npcs", GLFW.GLFW_KEY_M);
    /** 清掉渲染范围内的所有掉落物。 */
    public static final KeyMapping OP_KILL_ITEMS = opKey("kill_items", GLFW.GLFW_KEY_I);

    /** 所有 OP 组合键（说明书和按键处理用），顺序就是说明书里的顺序。 */
    public static final KeyMapping[] OP_KEYS = {OP_GATHER, OP_TELEPORT, OP_TELEPORT_SELF, OP_COPY, OP_PASTE, OP_UNDO, OP_FACTION,
            OP_SPAWN, OP_HEAL, OP_BUILD, OP_DEMOLISH, OP_DELETE, OP_CLEAR_EMPTY, OP_RULE_SCRIPTS, OP_UNIT_SCRIPTS, OP_PAUSE, OP_NPC_LIBRARY, OP_KILL_NPCS, OP_KILL_ITEMS};

    /** 控制组：按一下来召回 (两次快速 = 移动摄像机),按一下Ctrl+key来分配。 */
    public static final KeyMapping[] GROUPS = new KeyMapping[9];

    static {
        for (int i = 0; i < GROUPS.length; i++) {
            GROUPS[i] = new KeyMapping(key("group_" + (i + 1)), CONTROL_MODE_CONTEXT, InputConstants.Type.KEYSYM,
                    GLFW.GLFW_KEY_1 + i, CATEGORY);
        }
    }

    private ControlModeKeys() {}

    private static String key(String name) {
        return "key." + GdynWorld.MOD_ID + "." + name;
    }

    private static KeyMapping controlKey(String name, InputConstants.Type type, int code) {
        return new KeyMapping(key(name), CONTROL_MODE_CONTEXT, type, code, CATEGORY);
    }

    /** 需要因为绑定在屏幕开放时不接收输入。 */
    static boolean matchesMouse(KeyMapping mapping, int button) {
        return !mapping.isUnbound() && mapping.matchesMouse(button);
    }

    /** 键盘匹配，包括绑定的修改器 (Ctrl/Shift/Alt) 和文本。 */
    static boolean matchesKey(KeyMapping mapping, int keyCode, int scanCode) {
        return !mapping.isUnbound() && mapping.isActiveAndMatches(InputConstants.getKey(keyCode, scanCode));
    }

    /** 与绑定键相同的物理键，忽略了修改符 (用于Ctrl+组分配). */
    static boolean sameKey(KeyMapping mapping, int keyCode, int scanCode) {
        return !mapping.isUnbound() && mapping.getKey().equals(InputConstants.getKey(keyCode, scanCode));
    }

    /** 输入物理 button/key 状态，无论是绑定在鼠标还是键盘上。 */
    static boolean isHeld(KeyMapping mapping) {
        if (mapping.isUnbound()) {
            return false;
        }
        InputConstants.Key key = mapping.getKey();
        long window = Minecraft.getInstance().getWindow().getWindow();
        if (key.getType() == InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(window, key.getValue()) == GLFW.GLFW_PRESS;
        }
        return InputConstants.isKeyDown(window, key.getValue());
    }

    @SubscribeEvent
    static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE);
        event.register(SELECT);
        event.register(PAN);
        event.register(ROTATE);
        event.register(TOP_DOWN);
        event.register(SELECT_ALL_ON_SCREEN);
        event.register(CENTER_SELECTION);
        event.register(MOVE);
        event.register(STOP);
        event.register(DESTROY_MODIFIER);
        event.register(BUILD_MODIFIER);
        event.register(BUILDING_FIRST);
        event.register(UNITS_WINDOW);
        event.register(WINDOW_COLLAPSE);
        event.register(WINDOW_RESET);
        event.register(NPC_DETAIL);
        event.register(ABANDON_BUILDING);
        event.register(BUILDINGS);
        event.register(CHUNK_VIEW);
        event.register(EVICT_ALL);
        event.register(ATTACK);
        event.register(HOLD);
        event.register(DEMOLISH);
        event.register(PATROL);
        event.register(UNQUEUE);
        event.register(HELP);
        event.register(SKIP_STEP);
        event.register(MODE_PREV);
        event.register(MODE_NEXT);
        for (KeyMapping slot : MODIFIER_SLOTS) {
            event.register(slot);
        }
        event.register(MULTI_STEP);
        event.register(QUEUE_FRONT);
        for (KeyMapping skill : SKILLS) {
            event.register(skill);
        }
        event.register(OP_MODIFIER);
        for (KeyMapping op : OP_KEYS) {
            event.register(op);
        }
        for (KeyMapping group : GROUPS) {
            event.register(group);
        }
    }
}
