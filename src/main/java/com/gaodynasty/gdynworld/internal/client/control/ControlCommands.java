package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.internal.network.DigSitePayload;
import com.gaodynasty.gdynworld.internal.network.NpcCommandPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/** 指令的客户端：查找光标指向和发送选择指令的地方。 */
public final class ControlCommands {
    private static final double PICK_RANGE = 256.0;

    private ControlCommands() {}

    /** 返回光标指向的方块表面。指向天空时返回 null。 */
    @Nullable
    static Vec3 groundUnderCursor(double guiX, double guiY, int guiWidth, int guiHeight) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return null;
        }
        Vec3 start = ViewProjector.cameraPosition();
        Vec3 end = start.add(ViewProjector.rayDirection(guiX, guiY, guiWidth, guiHeight).scale(PICK_RANGE));
        HitResult hit = mc.level.clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() == HitResult.Type.MISS) {
            return null;
        }
        // 落到有效踏面上（半砖、楼梯、耕地按实际碰撞面）。命中点顺着命中面往外挪一点：点方块顶面就是这一列，
        // 点侧面就是面前那一列（不然东、南面正好落在格子边界上，取整以后会跑到方块里面去）
        Vec3 at = hit.getLocation();
        if (hit instanceof BlockHitResult b) {
            at = at.add(net.minecraft.world.phys.Vec3.atLowerCornerOf(b.getDirection().getNormal()).scale(0.01));
        }
        Vec3 feet = com.gaodynasty.gdynworld.api.script.Footing.snap(mc.level, at);
        return feet != null ? feet : hit.getLocation();
    }

    /** 阻塞标记器指向 (固体块本身，而不是前面的空气),或 null. */
    @Nullable
    static BlockPos blockUnderCursor(double guiX, double guiY, int guiWidth, int guiHeight) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return null;
        }
        Vec3 start = ViewProjector.cameraPosition();
        Vec3 end = start.add(ViewProjector.rayDirection(guiX, guiY, guiWidth, guiHeight).scale(PICK_RANGE));
        HitResult hit = mc.level.clip(new ClipContext(start, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        return hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK ? block.getBlockPos() : null;
    }

    /** 返回光标命中的方块和命中面。没有命中时返回 null。 */
    @Nullable
    static BlockHitResult hitUnderCursor(double guiX, double guiY, int guiWidth, int guiHeight) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return null;
        }
        Vec3 start = ViewProjector.cameraPosition();
        Vec3 end = start.add(ViewProjector.rayDirection(guiX, guiY, guiWidth, guiHeight).scale(PICK_RANGE));
        HitResult hit = mc.level.clip(new ClipContext(start, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        return hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK ? block : null;
    }

    // ---- 基础命令都是内置脚本 core:BasicCommands 的技能：这里只填好参数、提交 ----

    /**
     * 用一个手势：手势绑了技能（客户端脚本注册的，见 {@code ClientInputs}）就按绑定的参数节点填好提交，没绑就什么都不做。
     * {@code values} 按手势的参数顺序：点（Vec3）、单位（Entity）、值（String）。返回发没发。
     */
    static boolean useGesture(com.gaodynasty.gdynworld.api.script.client.ClientInputs.Gesture gesture, Object... values) {
        var binding = com.gaodynasty.gdynworld.api.script.client.ClientInputs.binding(gesture);
        return binding != null && useBinding(binding, values);
    }

    static boolean useBinding(com.gaodynasty.gdynworld.api.script.client.ClientInputs.Binding binding, Object... values) {
        MODIFIERS.addAll(java.util.List.of(binding.modifiers()));   // 手势自带的修饰（清路移动、攻击移动……）
        var args = new net.minecraft.nbt.CompoundTag();
        for (int i = 0; i < values.length; i++) {
            Object v = values[i];
            String node = binding.node(i, "arg" + i);
            if (v instanceof Vec3 p) {
                point(args, node, p);
            } else if (v instanceof Entity e) {
                entity(args, node, e);
            } else if (v instanceof String s) {
                value(args, node, s);
            }
        }
        return useSkill(binding.skill(), args);
    }

    /** 这个手势有没有绑技能（没绑的手势没反应）。 */
    static boolean bound(com.gaodynasty.gdynworld.api.script.client.ClientInputs.Gesture gesture) {
        return com.gaodynasty.gdynworld.api.script.client.ClientInputs.binding(gesture) != null;
    }

    /** 用一个技能，参数都已经填好（不进瞄准）。返回发没发。 */
    static boolean useSkill(String key, net.minecraft.nbt.CompoundTag args) {
        List<Integer> ids = selectionIds();
        if (ids.isEmpty()) {
            return false;
        }
        sendOrder(new com.gaodynasty.gdynworld.internal.script.ScriptNet.SubmitPayload(key, ids, List.of(), args));
        return true;
    }

    /** 参数：一个点。 */
    static net.minecraft.nbt.CompoundTag point(net.minecraft.nbt.CompoundTag args, String node, Vec3 v) {
        net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
        t.putString("t", "p");
        t.putDouble("x", v.x);
        t.putDouble("y", v.y);
        t.putDouble("z", v.z);
        return add(args, node, t);
    }

    /** 参数：一个单位。 */
    static net.minecraft.nbt.CompoundTag entity(net.minecraft.nbt.CompoundTag args, String node, Entity e) {
        net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
        t.putString("t", "e");
        t.putInt("id", e.getId());
        return add(args, node, t);
    }

    /** 参数：一个模式 / 值。 */
    static net.minecraft.nbt.CompoundTag value(net.minecraft.nbt.CompoundTag args, String node, String v) {
        net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
        t.putString("t", "m");
        t.putString("v", v);
        return add(args, node, t);
    }

    private static net.minecraft.nbt.CompoundTag add(net.minecraft.nbt.CompoundTag args, String node, net.minecraft.nbt.CompoundTag value) {
        net.minecraft.nbt.ListTag list = args.getList(node, net.minecraft.nbt.Tag.TAG_COMPOUND);
        list.add(value);
        args.put(node, list);
        return args;
    }

    /** 挖掘：两个方块坐标（单击时两个相同）。单击和拖拽是同一个入口。 */
    static void dig(BlockPos from, BlockPos to) {
        useGesture(com.gaodynasty.gdynworld.api.script.client.ClientInputs.Gesture.DESTROY_BOX, Vec3.atCenterOf(from), Vec3.atCenterOf(to));
    }

    /** 选择的NPC加入现有挖掘地点。 */
    static void joinSite(UUID site) {
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            sendOrder(new DigSitePayload(DigSitePayload.Action.JOIN, site, ids));
        }
    }

    /** 选择的NPC建造/修复建筑物。 */
    static void workOnBuilding(UUID building) {
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            sendOrder(new com.gaodynasty.gdynworld.internal.building.BuildingWorkPayload(building, ids));
        }
    }

    /** 建筑的管理操作（拆除、弃置）。 */
    static void buildingAction(com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action action, UUID building, int index) {
        List<Integer> ids = action != com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action.ABANDON ? selectionIds() : List.of();
        sendOrder(new com.gaodynasty.gdynworld.internal.building.BuildingActionPayload(action, building, ids, index));
    }

    /** 住户离屋：调建筑的离屋技能（core:BuildingBasics.Leave，可以被脚本改写）。{@code resident} &lt; 0 = 全部出来。 */
    static void leave(UUID building, int resident) {
        leave(building, resident, false);
    }

    /** {@code swap}：出来以后回去换到下一个职位（右键住户头像）。 */
    static void leave(UUID building, int resident, boolean swap) {
        var args = new net.minecraft.nbt.CompoundTag();
        if (resident >= 0) {
            value(args, "resident", Integer.toString(resident));
        }
        if (swap) {
            value(args, "swap", "1");
        }
        sendOrder(new com.gaodynasty.gdynworld.internal.script.ScriptNet.SubmitPayload("BuildingBasics.Leave", List.of(), List.of(building), args));
    }

    /**
     * 选中的 NPC 用建筑的交互 {@code id}（{@code 技能键} 或 {@code 技能键#选项}）。交互就是建筑提供的技能，走技能的提交入口：
     * 建筑是提供者，选中的 NPC 是发动者，选项进选项节点的参数（服务端按技能的选择树复核）。
     */
    static void interact(UUID building, String id) {
        List<Integer> ids = selectionIds();
        if (ids.isEmpty()) {
            return;
        }
        int hash = id.indexOf('#');
        var args = new net.minecraft.nbt.CompoundTag();
        if (hash >= 0) {
            args.putString(com.gaodynasty.gdynworld.internal.script.ScriptNet.OPTION_ARG, id.substring(hash + 1));
        }
        sendOrder(new com.gaodynasty.gdynworld.internal.script.ScriptNet.SubmitPayload(hash >= 0 ? id.substring(0, hash) : id, ids,
                List.of(building), args));
    }

    /** 选中的 NPC 用另一个 NPC 提供的交互（NPC 脚本里 {@code interact = true} 的技能）。提供者放在参数里。 */
    static void interactNpc(int provider, String id) {
        List<Integer> ids = selectionIds();
        if (ids.isEmpty()) {
            return;
        }
        int hash = id.indexOf('#');
        var args = new net.minecraft.nbt.CompoundTag();
        if (hash >= 0) {
            args.putString(com.gaodynasty.gdynworld.internal.script.ScriptNet.OPTION_ARG, id.substring(hash + 1));
        }
        args.putInt(com.gaodynasty.gdynworld.internal.script.ScriptNet.PROVIDER_ARG, provider);
        sendOrder(new com.gaodynasty.gdynworld.internal.script.ScriptNet.SubmitPayload(hash >= 0 ? id.substring(0, hash) : id,
                ids.stream().filter(i -> i != provider).toList(), List.of(), args));
    }

    /** 取消挖掘场 (所有工人停止). */
    static void cancelSite(UUID site) {
        sendOrder(new DigSitePayload(DigSitePayload.Action.CANCEL, site, List.of()));
    }

    /** 指令选择行走到 {@code target}. 返回 false,如果没有选择。 */
    /** 在路上可以通过自然方块和桥梁挖掘的移动 (按键+右键). */
    static void clearMove(Vec3 target) {
        if (useGesture(com.gaodynasty.gdynworld.api.script.client.ClientInputs.Gesture.CLEAR_MOVE, target)) {
            ControlWorldMarkers.clearingPing(target);
        }
    }

    static boolean move(Vec3 target) {
        if (!useGesture(com.gaodynasty.gdynworld.api.script.client.ClientInputs.Gesture.MOVE, target)) {
            return false;
        }
        ControlWorldMarkers.ping(target);
        return true;
    }

    /** 攻击这个单位 (直到它死亡或指令被取代). */
    static void attack(Entity target) {
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            useGesture(com.gaodynasty.gdynworld.api.script.client.ClientInputs.Gesture.ATTACK, target);
            ControlWorldMarkers.attackPing(target.position());
        }
    }

    /** 让攻击技能以落点为中心选敌。 */
    static void attackAt(Vec3 target) {
        if (useGesture(com.gaodynasty.gdynworld.api.script.client.ClientInputs.Gesture.ATTACK, null, target)) {
            ControlWorldMarkers.attackPing(target);
        }
    }

    /** 多步模式：单按一下多步键打开 / 关闭。开着意味着什么（排不排队）由客户端脚本的入队规则定。 */
    static boolean multiStep;
    /** 插队首开着：按一下开、再按一下关，开着的时候每个命令都插到队首（和多步模式一样一直生效）。 */
    static boolean frontArmed;
    /** 插队首键正按着（按着的时候生效，松手就不算，和按住 Shift 一样）。 */
    static boolean frontHeld;
    /** 按着插队首键的时候发过命令（松手时就不再当成单按切换）。 */
    static boolean frontUsed;

    /** 插队首生效没有：开着（单按切换的），或者正按着。 */
    public static boolean frontArmed() {
        return frontArmed || frontHeld;
    }

    public static boolean multiStepOn() {
        return multiStep;
    }

    /** 按现在的输入，这个命令怎么入队（客户端脚本的规则；没有规则就替换）。 */
    static com.gaodynasty.gdynworld.api.script.Command.Enqueue enqueueNow() {
        return com.gaodynasty.gdynworld.api.script.client.ClientInputs.enqueue(new com.gaodynasty.gdynworld.api.script.client.ClientInputs.InputState(
                net.minecraft.client.gui.screens.Screen.hasShiftDown(), net.minecraft.client.gui.screens.Screen.hasControlDown(),
                net.minecraft.client.gui.screens.Screen.hasAltDown(), multiStep, frontArmed()));
    }

    /** 这个命令会不会排队（不是替换）。 */
    public static boolean queued() {
        return enqueueNow() != com.gaodynasty.gdynworld.api.script.Command.Enqueue.REPLACE;
    }

    /** 发一个命令：先告诉服务端这次排不排队，再发命令本身（所有命令都能排队）。 */
    /** 下一个命令的一次性修饰（发完就清空）。 */
    static final java.util.Set<String> MODIFIERS = new java.util.LinkedHashSet<>();
    private static long batch;
    /** 上一个命令带的修饰。 */
    static java.util.Set<String> lastMods = java.util.Set.of();

    static void sendOrder(net.minecraft.network.protocol.common.custom.CustomPacketPayload order) {
        // 入队方式由客户端脚本的入队规则定；修饰来自手势绑定和命令修饰槽
        byte enqueue = (byte) enqueueNow().ordinal();
        java.util.Set<String> mods = new java.util.LinkedHashSet<>(MODIFIERS);
        mods.addAll(CommandModifiers.active());   // 小键盘修饰：短按的这次用掉，长按的按住期间一直有
        PacketDistributor.sendToServer(new com.gaodynasty.gdynworld.internal.network.OrderModePayload(enqueue, List.copyOf(mods), ++batch));
        lastMods = java.util.Set.copyOf(mods);   // 确认标记按这次的修饰画样式
        MODIFIERS.clear();
        CommandModifiers.consumed();
        if (frontHeld) {
            frontUsed = true;
        }
        PacketDistributor.sendToServer(order);
    }

    /** 巡逻：在自己（排队时是路线的最后一站）和这个点之间来回走，路上碰到敌人就打。 */
    static void patrol(Vec3 target) {
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            useGesture(com.gaodynasty.gdynworld.api.script.client.ClientInputs.Gesture.PATROL, target);
            ControlWorldMarkers.ping(target);
        }
    }

    /** 把现在排好的路线变成一圈巡逻。 */
    static void patrolLoop() {
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            sendOrder(new NpcCommandPayload(NpcCommandPayload.Kind.PATROL_LOOP, ids, Vec3.ZERO, -1, false));
        }
    }

    /** 跳过当前这一步，接着做下一步。 */
    static void skipStep() {
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            PacketDistributor.sendToServer(new NpcCommandPayload(NpcCommandPayload.Kind.SKIP, ids, Vec3.ZERO, -1, false));
        }
    }

    /** 删掉队列的最后一步。 */
    static void unqueue() {
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            PacketDistributor.sendToServer(new NpcCommandPayload(NpcCommandPayload.Kind.UNQUEUE, ids, Vec3.ZERO, -1, false));
        }
    }

    static void hold() {
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            PacketDistributor.sendToServer(new NpcCommandPayload(NpcCommandPayload.Kind.OBEY, ids, Vec3.ZERO, -1, false)); // 开关，不排队
        }
    }

    /** 给选中的原版生物下令（服务端按阵营或 OP 复核）。Shift 排到后面。 */
    static void mobOrder(com.gaodynasty.gdynworld.internal.mob.MobOrderPayload.Kind kind, Vec3 pos, int target) {
        List<Integer> ids = ControlSelection.mobIds();
        if (!ids.isEmpty()) {
            net.neoforged.neoforge.network.PacketDistributor.sendToServer(new com.gaodynasty.gdynworld.internal.mob.MobOrderPayload(kind,
                    ids.size() > NpcCommandPayload.MAX_NPCS ? ids.subList(0, NpcCommandPayload.MAX_NPCS) : ids, pos, target,
                    net.minecraft.client.gui.screens.Screen.hasShiftDown()));
        }
    }

    static void stop() {
        if (ControlSelection.hasMobs()) {
            mobOrder(com.gaodynasty.gdynworld.internal.mob.MobOrderPayload.Kind.STOP, Vec3.ZERO, -1);
            return;
        }
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            sendOrder(new NpcCommandPayload(NpcCommandPayload.Kind.STOP, ids, Vec3.ZERO));
        }
    }

    private static List<Integer> selectionIds() {
        List<Integer> ids = ControlSelection.ids();
        return ids.size() > NpcCommandPayload.MAX_NPCS ? ids.subList(0, NpcCommandPayload.MAX_NPCS) : ids;
    }
}
