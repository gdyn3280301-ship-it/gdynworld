package com.gaodynasty.gdynworld.api.script.client;

import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.Map;

/**
 * 输入手势 → 技能：内核只认手势（右键地面的一个点、点一个单位、Ctrl 拖框的两个方块坐标……），
 * 手势触发哪个技能、参数填到哪个节点，由客户端脚本在 {@link ClientScript#init()} 里注册。没有注册的手势什么都不做。
 * <pre>{@code
 * public void init() {
 *     ClientInputs.bind(ClientInputs.Gesture.MOVE, "BasicCommands.Move", "at");
 *     ClientInputs.bind(ClientInputs.Gesture.DESTROY_BOX, "BasicCommands.Dig", "from", "to");
 * }
 * }</pre>
 */
public final class ClientInputs {
    /** 一个滚轮处理（记着登记它的脚本，热重载换掉时撤）。 */
    record Scroll(java.util.function.DoublePredicate handler, @Nullable Class<?> owner) {}

    static final java.util.List<Scroll> scrollHandlers = new java.util.ArrayList<>();

    /**
     * 滚轮：没开界面时每滚一下按登记的倒序问（后登记的先问），{@code handler} 收到竖向滚动量（向上为正），
     * 返回 true 就吃掉这一下（快捷栏不切、后面的不再问）。比如开镜时调倍率：
     * <pre>{@code ClientInputs.onScroll(dy -> scoped && (zoom = clamp(zoom + dy, 1, 8)) > 0);}</pre>
     * 脚本被热重载换掉、整套重载时自动撤掉。
     */
    public static void onScroll(java.util.function.DoublePredicate handler) {
        scrollHandlers.add(new Scroll(java.util.Objects.requireNonNull(handler),
                com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.caller()));
    }

    /** 鼠标左键（打、挖）、右键（用）、中键（选取），按玩家自己改的键位。 */
    public enum Click { ATTACK, USE, PICK }

    record Clicker(java.util.function.Predicate<Click> handler, @Nullable Class<?> owner) {}

    static final java.util.List<Clicker> clickHandlers = new java.util.ArrayList<>();

    /**
     * 游戏里点鼠标：在原版处理之前问，返回 true 就吃掉这一下，原版不打也不挖不放。按住不放时原版每刻会再问一次。
     * 只该在拿着自己的物品时吃掉。顺序和撤销同 {@link #onScroll}。
     */
    public static void onClick(java.util.function.Predicate<Click> handler) {
        clickHandlers.add(new Clicker(java.util.Objects.requireNonNull(handler), com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.caller()));
    }

    /** 鼠标带着视角转：横、竖各多少（原版 {@code turn} 的单位，乘 0.15 是度）。 */
    @FunctionalInterface public interface Turn { boolean test(double dx, double dy); }

    record Turner(Turn handler, @Nullable Class<?> owner) {}

    static final java.util.List<Turner> turnHandlers = new java.util.ArrayList<>();

    /** 鼠标转视角之前问，返回 true 视角就不动，这一下归脚本用（比如转手里抓着的东西）。顺序和撤销同 {@link #onScroll}。 */
    public static void onTurn(Turn handler) {
        turnHandlers.add(new Turner(java.util.Objects.requireNonNull(handler), com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.caller()));
    }

    /** 引擎调。 */
    public static boolean engineTurn(double dx, double dy) {
        for (int i = turnHandlers.size() - 1; i >= 0; i--) try {
            if (turnHandlers.get(i).handler().test(dx, dy)) return true;
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().error("Script turn handler failed; removed", t);
            turnHandlers.remove(i);
        }
        return false;
    }

    @net.neoforged.fml.common.EventBusSubscriber(modid = com.gaodynasty.gdynworld.GdynWorld.MOD_ID, value = net.neoforged.api.distmarker.Dist.CLIENT)
    static final class ScrollEvents {
        @net.neoforged.bus.api.SubscribeEvent
        static void onClick(net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered event) {
            if (clickHandlers.isEmpty()) return;
            Click click = event.isAttack() ? Click.ATTACK : event.isUseItem() ? Click.USE : Click.PICK;
            for (int i = clickHandlers.size() - 1; i >= 0; i--) {
                try {
                    if (!clickHandlers.get(i).handler().test(click)) continue;
                    event.setCanceled(true);
                    event.setSwingHand(false);
                    return;
                } catch (Throwable t) {
                    com.mojang.logging.LogUtils.getLogger().error("Script click handler failed; removed", t);
                    clickHandlers.remove(i);
                }
            }
        }

        @net.neoforged.bus.api.SubscribeEvent
        static void onScroll(net.neoforged.neoforge.client.event.InputEvent.MouseScrollingEvent event) {
            if (scrollHandlers.isEmpty() || net.minecraft.client.Minecraft.getInstance().screen != null) {
                return;
            }
            for (int i = scrollHandlers.size() - 1; i >= 0; i--) {
                Scroll s = scrollHandlers.get(i);
                try {
                    if (s.handler().test(event.getScrollDeltaY())) {
                        event.setCanceled(true);
                        return;
                    }
                } catch (Throwable t) {
                    com.mojang.logging.LogUtils.getLogger().error("Script scroll handler failed; removed", t);
                    scrollHandlers.remove(i);
                }
            }
        }
    }

    /** 内核提供的手势。 */
    public enum Gesture {
        /** 右键地面：一个点。 */
        MOVE,
        /** 破坏修饰键 + 右键地面（清路移动）：一个点。 */
        CLEAR_MOVE,
        /** 攻击移动键 + 点地面：一个点。 */
        ATTACK_MOVE,
        /** 右键 / A 一个单位。 */
        ATTACK,
        /** 巡逻键 + 点地面：一个点。 */
        PATROL,
        /** 破坏修饰键（默认 Ctrl）+ 左键单击或拖框：两个方块坐标（单击时相同）。 */
        DESTROY_BOX,
        /** 建造修饰键（默认 Alt）+ 拖：形状、两个方块、高度、材料。 */
        QUICK_BUILD
    }

    /** 一个绑定：技能 key 和参数节点名（按手势给的参数顺序）。 */
    public record Binding(String skill, String[] nodes, String[] modifiers) {
        public String node(int i, String fallback) {
            return i < nodes.length ? nodes[i] : fallback;
        }
    }

    private static final Map<Gesture, Binding> BINDINGS = new EnumMap<>(Gesture.class);
    private record KeyChord(int key, int modifiers) {}
    public record Shortcut(Binding binding, boolean cursorBlock) {}
    private static final Map<KeyChord, Shortcut> SHORTCUTS = new java.util.HashMap<>();
    /** 命令修饰槽（内核的通用按键，默认小键盘 0～3）→ 修饰 ID。 */
    private static final String[] MODIFIERS = new String[4];
    /** 入队规则：按住的键、多步模式 → 入队方式。没有就一律替换。 */
    @Nullable
    private static EnqueueRule enqueueRule;

    /** 内核提供几个命令修饰槽。 */
    public static final int SLOTS = 4;

    /** 入队规则（Shift 排队这类写法由脚本定）。 */
    @FunctionalInterface
    public interface EnqueueRule {
        com.gaodynasty.gdynworld.api.script.Command.Enqueue decide(InputState input);
    }

    /**
     * 发命令这一刻的输入：按着的键、多步模式开没开、插队首生效没有（{@code front}：单按 F 切换开关，按住时一直生效直到松手）。
     */
    public record InputState(boolean shift, boolean ctrl, boolean alt, boolean multiStep, boolean front) {}

    /** 命令修饰槽 {@code slot}（0 起）按下时给命令带上修饰 {@code id}。短按给下一个命令，长按期间一直有，可以组合。 */
    public static void modifier(int slot, String id) {
        if (slot >= 0 && slot < SLOTS) {
            MODIFIERS[MODIFIER_OWNERS.tag(slot)] = id;
        }
    }

    @Nullable
    public static String modifier(int slot) {
        return slot >= 0 && slot < SLOTS ? MODIFIERS[slot] : null;
    }

    public static void enqueueRule(EnqueueRule rule) {
        enqueueRule = rule;
        enqueueOwner = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.caller();
    }

    /** 引擎用：按现在的输入算入队方式（没有规则就替换）。 */
    public static com.gaodynasty.gdynworld.api.script.Command.Enqueue enqueue(InputState input) {
        return enqueueRule != null ? enqueueRule.decide(input) : com.gaodynasty.gdynworld.api.script.Command.Enqueue.REPLACE;
    }

    private ClientInputs() {}

    // ---- 目标点样式：按命令带的修饰定形状和颜色 ----

    /** 目标点的形状（都是空心的，贴在踏面上）。 */
    public enum MarkerShape { SQUARE, TRIANGLE, DIAMOND, CIRCLE }

    /** 一种目标点样式：形状，颜色（RGB，0 = 用任务自己的颜色）。 */
    public record Marker(MarkerShape shape, int rgb) {}

    private static final java.util.LinkedHashMap<String, Marker> MARKERS = new java.util.LinkedHashMap<>();

    /**
     * 带修饰 {@code modifierId} 的命令，目标点画成这个样子（确认时的闪烁、执行中和排队的路点都一样）。
     * 几个修饰同时有时，先登记的优先。没登记的修饰不改样式（普通移动是方框）。
     */
    public static void marker(String modifierId, MarkerShape shape, int rgb) {
        MARKERS.put(MARKER_OWNERS.tag(modifierId), new Marker(shape, rgb));
    }

    /** 引擎用：这些修饰对应的样式，没有就是 null。 */
    @Nullable
    public static Marker markerFor(java.util.Collection<String> modifiers) {
        if (modifiers.isEmpty()) {
            return null;
        }
        for (var e : MARKERS.entrySet()) {
            if (modifiers.contains(e.getKey())) {
                return e.getValue();
            }
        }
        return null;
    }

    /** 把手势绑到一个技能（后注册的覆盖前面的）。 */
    public static void bind(Gesture gesture, String skillKey, String... nodes) {
        BINDINGS.put(BINDING_OWNERS.tag(gesture), new Binding(skillKey, nodes.clone(), new String[0]));
    }

    /** 同上，这个手势提交时还带上这些命令修饰（比如清路移动 = 移动技能 + {@code lordera:clear}）。 */
    public static void bindWith(Gesture gesture, String[] modifiers, String skillKey, String... nodes) {
        BINDINGS.put(BINDING_OWNERS.tag(gesture), new Binding(skillKey, nodes.clone(), modifiers.clone()));
    }

    public static void unbind(Gesture gesture) {
        BINDINGS.remove(gesture);
    }

    /**
     * 绑定控制模式组合键。按下时把光标命中的方块中心填入选择树的指定节点并提交。
     * 修饰键使用 GLFW_MOD_* 位，必须与按下时匹配。同一组合后注册的覆盖先注册的。
     */
    public static void bindBlockKey(int key, int modifiers, String skillKey, String node) {
        SHORTCUTS.put(SHORTCUT_OWNERS.tag(new KeyChord(key, modifiers)), new Shortcut(new Binding(skillKey, new String[]{node}, new String[0]), true));
    }

    /** 绑定控制模式组合键，提交无需鼠标目标的技能。 */
    public static void bindKey(int key, int modifiers, String skillKey) {
        SHORTCUTS.put(SHORTCUT_OWNERS.tag(new KeyChord(key, modifiers)), new Shortcut(new Binding(skillKey, new String[0], new String[0]), false));
    }

    @Nullable
    public static Shortcut shortcut(int key, int modifiers) {
        return SHORTCUTS.get(new KeyChord(key, modifiers));
    }

    /** 这个手势现在绑的技能，没有就是 null（内核据此决定这个手势有没有反应）。 */
    @Nullable
    public static Binding binding(Gesture gesture) {
        return BINDINGS.get(gesture);
    }

    /** 引擎用：重新加载客户端脚本前清空。 */
    public static void clear() {
        BINDINGS.clear();
        SHORTCUTS.clear();
        java.util.Arrays.fill(MODIFIERS, null);
        enqueueRule = null;
        MARKERS.clear();
        BINDING_OWNERS.clear();
        SHORTCUT_OWNERS.clear();
        MODIFIER_OWNERS.clear();
        MARKER_OWNERS.clear();
        enqueueOwner = null;
        scrollHandlers.clear();
        clickHandlers.clear();
        turnHandlers.clear();
    }

    /** 引擎用：热重载只换了几个脚本时，撤掉被换掉的脚本登记的。 */
    public static void purge(java.util.function.Predicate<Class<?>> stale) {
        BINDING_OWNERS.purge(stale, BINDINGS::remove);
        SHORTCUT_OWNERS.purge(stale, SHORTCUTS::remove);
        MODIFIER_OWNERS.purge(stale, slot -> MODIFIERS[slot] = null);
        MARKER_OWNERS.purge(stale, MARKERS::remove);
        if (com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.stale(stale, enqueueOwner)) {
            enqueueRule = null;
            enqueueOwner = null;
        }
        scrollHandlers.removeIf(h -> com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.stale(stale, h.owner()));
        turnHandlers.removeIf(h -> com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.stale(stale, h.owner()));
        clickHandlers.removeIf(h -> com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.stale(stale, h.owner()));
    }

    private static final com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags<Gesture> BINDING_OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey();
    private static final com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags<KeyChord> SHORTCUT_OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey();
    private static final com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags<Integer> MODIFIER_OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey();
    private static final com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags<String> MARKER_OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey();
    private static Class<?> enqueueOwner;
}
