package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.api.script.Choices;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 客户端脚本画选择请求（服务端 {@code Choices.request}、行为树节点 {@code Tasks.ask} 抛过来的）。
 * 按请求的种类登记渲染器；请求来了调 {@code open}，撤回或回答了调 {@code close}。没登记的种类用默认弹窗。
 * <pre>{@code
 * public void init() {
 *     // NPC 的问题画在它头顶：WorldDraw 每帧读 ClientChoices.open()，点了就 ClientChoices.reply(id, 下标)
 *     ClientChoices.renderer("mymod:bubble", new ClientChoices.Renderer() {
 *         public void open(Choices.Request r) { Alerts.at(...); }
 *     });
 * }
 * }</pre>
 * {@link #open()} 是还没回答的请求（按到达顺序），HUD、世界里画提示的脚本每帧读它；{@link #source} 取发起的实体。
 */
public final class ClientChoices {
    /** 一种请求的画法。 */
    public interface Renderer {
        /** 请求到了。 */
        void open(Choices.Request request);

        /** 请求结束了（回答了、撤回了、断线）。 */
        default void close(int id) {}
    }

    private static final Map<String, Renderer> RENDERERS = new HashMap<>();
    /** 客户端自己弹的选项（负数 ID）：选了交给回调，不发服务端。 */
    private static final Map<Integer, java.util.function.IntConsumer> LOCAL = new HashMap<>();
    private static int nextLocal = -1;
    private static final LinkedHashMap<Integer, Choices.Request> OPEN = new LinkedHashMap<>();
    /** 收到的时间（客户端游戏刻），给倒计时用。 */
    private static final Map<Integer, Long> RECEIVED = new HashMap<>();

    private ClientChoices() {}

    /** 登记一种请求的画法（同种类替换）。 */
    public static void renderer(String kind, Renderer renderer) {
        RENDERERS.put(OWNERS.tag(kind), renderer);
    }

    /** 还没回答的请求。 */
    public static List<Choices.Request> open() {
        return new ArrayList<>(OPEN.values());
    }

    @Nullable
    public static Choices.Request get(int id) {
        return OPEN.get(id);
    }

    /** 发起的实体（没有、或客户端没加载是 null）。 */
    @Nullable
    public static Entity source(Choices.Request r) {
        var level = Minecraft.getInstance().level;
        return r.source() >= 0 && level != null ? level.getEntity(r.source()) : null;
    }

    /** 还剩多少刻（没有时限是 -1）。 */
    public static int remaining(Choices.Request r) {
        var level = Minecraft.getInstance().level;
        if (r.timeoutTicks() <= 0 || level == null) {
            return -1;
        }
        long at = RECEIVED.getOrDefault(r.id(), level.getGameTime());
        return (int) Math.max(0, r.timeoutTicks() - (level.getGameTime() - at));
    }

    /** 回答（-1 取消）。只读视图（id 0）不用回答。询问（带选择树）也用它取消。 */
    public static void reply(int id, int index) {
        java.util.function.IntConsumer local = LOCAL.remove(id);
        if (local != null) {
            Minecraft.getInstance().tell(() -> local.accept(index));   // 客户端自己弹的（询问里的选项节点）：等弹窗关了再接着选
            return;
        }
        if (id != 0 && OPEN.containsKey(id)) {
            PacketDistributor.sendToServer(new Choices.PickPayload(id, index));
        }
        finish(id);
    }

    // ---- 询问（服务端 Choices.select / 行为树 Tasks.ask：按选择树选）----

    /**
     * 询问的默认画法：在控制模式里按树一个节点一个节点地选（和技能的选择树一样的瞄准，选项节点弹窗，模式节点 ←/→）。
     * 自己的渲染器想用默认流程（比如只改标题）就调它。
     */
    public static void select(Choices.Request r) {
        com.gaodynasty.gdynworld.internal.client.control.SelectionSession.beginAsk(r);
    }

    /** 交询问的答案（自己画的渲染器用）：参数用 {@link #args()} 拼。服务端复核不过会提示原因并重新发同一个请求。 */
    public static void answer(int id, Answer args) {
        if (OPEN.containsKey(id)) {
            PacketDistributor.sendToServer(new Choices.Answer(id, args.tag));
        }
        finish(id);
    }

    public static Answer args() {
        return new Answer();
    }

    /** 询问的答案：节点 ID → 选的值（可以同一个节点加几次）。 */
    public static final class Answer {
        final net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();

        private Answer add(String node, net.minecraft.nbt.CompoundTag v) {
            net.minecraft.nbt.ListTag l = tag.getList(node, net.minecraft.nbt.Tag.TAG_COMPOUND);
            l.add(v);
            tag.put(node, l);
            return this;
        }

        public Answer unit(String node, Entity e) {
            var t = new net.minecraft.nbt.CompoundTag();
            t.putString("t", "e");
            t.putInt("id", e.getId());
            return add(node, t);
        }

        public Answer building(String node, java.util.UUID id) {
            var t = new net.minecraft.nbt.CompoundTag();
            t.putString("t", "b");
            t.putUUID("u", id);
            return add(node, t);
        }

        public Answer point(String node, net.minecraft.world.phys.Vec3 p) {
            var t = new net.minecraft.nbt.CompoundTag();
            t.putString("t", "p");
            t.putDouble("x", p.x);
            t.putDouble("y", p.y);
            t.putDouble("z", p.z);
            return add(node, t);
        }

        /** 模式节点的值，或选项节点的选项 ID。 */
        public Answer value(String node, String v) {
            var t = new net.minecraft.nbt.CompoundTag();
            t.putString("t", "m");
            t.putString("v", v);
            return add(node, t);
        }

        public Answer task(String node, java.util.UUID id) {
            var t = new net.minecraft.nbt.CompoundTag();
            t.putString("t", "k");
            t.putUUID("u", id);
            return add(node, t);
        }

        /** 引擎用：已经拼好的 NBT。 */
        public static Answer of(net.minecraft.nbt.CompoundTag t) {
            Answer a = new Answer();
            a.tag.merge(t);
            return a;
        }
    }

    /** 客户端自己弹一个选项窗（不发服务端），选了 {@code onPick} 收到下标，关掉收到 -1。 */
    public static void popupLocal(net.minecraft.network.chat.Component title, List<Choices.Option> options, java.util.function.IntConsumer onPick) {
        int id = nextLocal--;
        LOCAL.put(id, onPick);
        popup(new Choices.Request(id, Choices.SCREEN, -1, title, options, 0, "", new net.minecraft.nbt.CompoundTag()));
    }

    // ---- 引擎用 ----

    public static void received(Choices.Request r) {
        if (r.id() != 0) {
            OPEN.put(r.id(), r);
            var level = Minecraft.getInstance().level;
            RECEIVED.put(r.id(), level != null ? level.getGameTime() : 0L);
        }
        Renderer renderer = RENDERERS.get(r.kind());
        try {
            if (renderer != null) {
                renderer.open(r);
                return;
            }
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("Choice renderer {} failed", r.kind(), t);
        }
        if (r.selecting()) {
            select(r);
        } else {
            popup(r);
        }
    }

    /** 默认画法：弹窗（客户端脚本可以按界面 ID {@code choices} 换掉）。 */
    public static void popup(Choices.Request r) {
        var mc = Minecraft.getInstance();
        mc.setScreen(ClientUi.screen("choices", mc.screen,
                () -> new com.gaodynasty.gdynworld.internal.client.ui.ChoiceScreen(mc.screen, r)));
    }

    public static void withdrawn(int id) {
        if (OPEN.containsKey(id)) {
            finish(id);
        }
    }

    private static void finish(int id) {
        Choices.Request r = OPEN.remove(id);
        RECEIVED.remove(id);
        if (r == null) {
            return;
        }
        Renderer renderer = RENDERERS.get(r.kind());
        if (renderer != null) {
            try {
                renderer.close(id);
            } catch (Throwable ignored) {
            }
        }
        com.gaodynasty.gdynworld.internal.client.control.SelectionSession.askEnded(id);
        if (Minecraft.getInstance().screen instanceof com.gaodynasty.gdynworld.internal.client.ui.ChoiceScreen s && s.data().id() == id) {
            s.closeSilently();   // 弹窗还开着（被撤回）：直接关
        }
    }

    /** 重新加载客户端脚本前清空画法；断线清请求。 */
    public static void clearRenderers() {
        RENDERERS.clear();
        OWNERS.clear();
    }

    /** 引擎用：热重载只换了几个脚本时，撤掉被换掉的脚本登记的。 */
    public static void purge(java.util.function.Predicate<Class<?>> stale) {
        OWNERS.purge(stale, RENDERERS::remove);
    }

    private static final com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags<String> OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey();

    public static void disconnect() {
        LOCAL.clear();
        OPEN.clear();
        RECEIVED.clear();
    }
}
