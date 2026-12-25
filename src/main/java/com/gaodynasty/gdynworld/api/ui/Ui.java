package com.gaodynasty.gdynworld.api.ui;

import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import com.gaodynasty.gdynworld.internal.client.uikit.UiScreen;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiAnimator;
import com.gaodynasty.gdynworld.internal.client.uikit.style.Themes;
import com.gaodynasty.gdynworld.internal.client.uikit.world.WorldUiPanel;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.joml.Quaternionf;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 领主纪元自有界面库入口：打开、关闭界面、通知条、减少动画开关与脚本热重载清理。
 * <pre>{@code
 * Ui.open(new ShopView());
 * // 或简单界面直接传 lambda：
 * Ui.open(ui -> ui.window("提示").width(240).build(() -> ui.text("完成")));
 * }</pre>
 */
public final class Ui {
    public enum ToastKind { INFO, GOOD, WARN, BAD }

    private static UiScreen currentScreen;
    private static Class<?> currentOwner;

    private Ui() {}

    /** 正在操作的那个界面，可能是拖出去的窗口。 */
    private static com.gaodynasty.gdynworld.internal.client.uikit.UiHost host() {
        var active = com.gaodynasty.gdynworld.internal.client.uikit.UiHost.active();
        return active != null ? active : currentScreen != null && Minecraft.getInstance().screen == currentScreen ? currentScreen.host() : null;
    }

    /** 设置「减少动画」开关：开启时所有过渡动画立即完成。 */
    public static void setReducedMotion(boolean reduced) {
        UiAnimator.setReducedMotion(reduced);
    }

    public static boolean isReducedMotion() {
        return UiAnimator.isReducedMotion();
    }

    /** 在当前界面右上角弹出一条轻量通知条（自动消失）。 */
    public static void toast(Component message, ToastKind kind) {
        toast(message == null ? "" : message.getString(), kind);
    }

    public static void toast(String message, ToastKind kind) {
        if (message == null || message.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            var host = host();
            if (host != null) host.toast(message, kind == null ? ToastKind.INFO : kind);
        });
    }

    /** 通知条右边带一个按钮，比如「撤销」。 */
    public static void toast(String message, ToastKind kind, String action, Runnable run) {
        Minecraft.getInstance().execute(() -> {
            var host = host();
            if (host != null) host.toast(message, kind, action, run);
        });
    }

    /** 屏幕吸管：让玩家点一下画面上任意一点，把那里的颜色给你。Esc 或右键取消，就不会调。 */
    public static void pickColor(java.util.function.IntConsumer then) {
        var host = host();
        if (host != null) host.pick(then);
    }

    /** 在指定屏幕坐标弹出右键上下文菜单。 */
    public static void contextMenu(java.util.List<UiCommand> items, double x, double y) {
        if (items == null || items.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            var host = host();
            if (host != null) host.menu(items, (float) x, (float) y);
        });
    }

    /** 打开一个声明式界面。若同类脚本正在热重载替换，原地热替换并保留状态。 */
    public static void open(View view) {
        playerTheme();
        Objects.requireNonNull(view, "view");
        Class<?> owner = ScriptOwner.caller();
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (currentScreen != null && mc.screen == currentScreen
                    && currentScreen.view().getClass().getName().equals(view.getClass().getName())) {
                currentOwner = owner;
                currentScreen.hotSwap(view);
                return;
            }
            UiScreen screen = new UiScreen(view, () -> {
                if (currentScreen != null && currentScreen.view() == view) {
                    currentScreen = null;
                    currentOwner = null;
                }
            });
            currentScreen = screen;
            currentOwner = owner;
            mc.setScreen(screen);
        });
    }

    /** 快速打开一个无需继承 {@link View} 的简单界面。 */
    public static void open(Consumer<Build> builder) {
        Objects.requireNonNull(builder, "builder");
        open(new View() {
            @Override protected void build(Build ui) {
                builder.accept(ui);
            }
        });
    }

    /** 关闭当前由界面库打开的屏幕。 */
    public static void close() {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (currentScreen != null && mc.screen == currentScreen) {
                mc.setScreen(null);
            }
            currentScreen = null;
            currentOwner = null;
        });
    }

    public static boolean isOpen() {
        Minecraft mc = Minecraft.getInstance();
        return currentScreen != null && mc.screen == currentScreen;
    }

    /** 开着的是不是这一种界面。 */
    public static boolean isOpen(Class<? extends View> kind) {
        return isOpen() && kind.isInstance(currentScreen.view());
    }

    private static boolean themed;

    /** 第一次用界面时换成玩家在客户端设置里选的主题。 */
    private static void playerTheme() {
        if (themed) return;
        themed = true;
        Themes.setActive(com.gaodynasty.gdynworld.internal.config.GdynClientConfig.uiTheme().name().toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * 换全局主题（{@code "dusk"} 暮色 / {@code "paper"} 浅色纸 / {@code "vanilla"} 原版方角 / {@code "glass"} 液态玻璃），立即生效。
     * 只管到退出游戏；玩家自己选的在客户端设置里。
     */
    public static void setTheme(String themeId) {
        themed = true;
        Themes.setActive(themeId);
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (currentScreen != null && mc.screen == currentScreen) {
                currentScreen.applyActiveTheme();
            }
        });
    }

    public static String theme() {
        playerTheme();
        return Themes.activeId();
    }

    public static List<String> themes() {
        return Themes.available();
    }

    /** 从 {@code .ui.json} 文本加载声明式界面蓝图（纯数据，不含代码，可链式 {@code .bind(...)} 后打开）。 */
    public static UiBlueprint loadJson(String json) {
        return UiBlueprint.fromJson(json);
    }

    /** 在世界空间挂载一块可交互 3D 面板（支持贴在方块、物理船仪表盘或 NPC 头顶）。 */
    public static WorldPanel world(Supplier<WorldPanel.Pose> poseSupplier,
                                     float widthBlocks, float heightBlocks, View view) {
        playerTheme();
        Class<?> owner = ScriptOwner.caller();
        int pxW = Math.max(64, Math.round(widthBlocks * 128f));
        int pxH = Math.max(64, Math.round(heightBlocks * 128f));
        return new WorldUiPanel(poseSupplier, widthBlocks, heightBlocks, pxW, pxH, view, owner);
    }

    /**
     * 装在刚体（船、车）上的面板，跟着它走。{@code syncId} 由服务端脚本用 {@code RigidBody.syncId()} 发过来；
     * {@code at} 和 {@code turn} 是物体自己的坐标，面板正面朝 +Z。物体没了或太远就不画。
     */
    public static WorldPanel onBody(int syncId, net.minecraft.world.phys.Vec3 at, Quaternionf turn, float widthBlocks, float heightBlocks, View view) {
        var local = new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(at, new org.joml.Quaterniond(turn));
        return world(() -> {
            var body = com.gaodynasty.gdynworld.api.script.client.ClientPhysics.pose(syncId, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true));
            if (body == null) return null;
            var p = body.then(local);
            return new WorldPanel.Pose(p.position().x, p.position().y, p.position().z, new Quaternionf(p.rotation()));
        }, widthBlocks, heightBlocks, view);
    }

    /** 在固定世界坐标与朝向挂载一块可交互 3D 面板。 */
    public static WorldPanel world(double x, double y, double z, Quaternionf rotation,
                                     float widthBlocks, float heightBlocks, View view) {
        playerTheme();
        WorldPanel.Pose fixed = new WorldPanel.Pose(x, y, z, new Quaternionf(rotation));
        return world(() -> fixed, widthBlocks, heightBlocks, view);
    }

    /**
     * 登记服务端会话 {@code viewId} 在客户端长什么样：服务端 {@link UiSession#open} 时用它建界面。
     * 在客户端脚本的 {@code init} 里登记，脚本重载时自动撤。
     */
    public static void session(String viewId, java.util.function.Function<UiLink, View> view) {
        com.gaodynasty.gdynworld.internal.client.uikit.ClientSessions.register(viewId, view);
    }

    public static void purge(Predicate<Class<?>> stale) { purge(stale, name -> null); }

    /**
     * 引擎用：脚本热重载。{@code fresh} 按类名给新一代的类。开着的界面有无参构造的，原地换成新的，状态留着；
     * 其余被换掉的脚本开的界面、世界面板、会话登记都撤掉。
     */
    public static void purge(Predicate<Class<?>> stale, java.util.function.Function<String, Class<?>> fresh) {
        com.gaodynasty.gdynworld.internal.client.uikit.ClientSessions.purge(stale);
        WorldUiPanel.purge(stale);
        if (currentScreen == null) return;
        Class<?> type = currentScreen.view().getClass();
        if (!ScriptOwner.stale(stale, currentOwner) && !(ScriptOwner.isScript(type) && stale.test(type))) return;
        View next = null;
        try {
            Class<?> now = fresh.apply(type.getName());
            if (now != null && now != type && View.class.isAssignableFrom(now) && !type.isAnonymousClass()) {
                var make = now.getDeclaredConstructor();
                make.setAccessible(true);
                next = (View) make.newInstance();
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            com.mojang.logging.LogUtils.getLogger().debug("Reloaded view {} is closed instead of replaced", type.getName(), e);
        }
        if (next == null) {
            close();
            return;
        }
        currentOwner = next.getClass().getNestHost();
        currentScreen.hotSwap(next);
    }
}
