package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 客户端按选择顺序记录控制模式下选中 NPC 的实体 ID。{@link ControlWorldMarkers} 在其脚下绘制方框。
 */
public final class ControlSelection {
    private static final Set<Integer> selected = new LinkedHashSet<>();
    /**
     * 选择的建筑物 (StarCraft风格：单位和建筑物从来没有被选择在一起。选择一种类型清除了另一种类型). {@link #isEmpty()}仅涉及单位。
     */
    private static final Set<java.util.UUID> buildings = new LinkedHashSet<>();
    /** 选中的玩家（实体 ID）。NPC、玩家、建筑三类互斥，同一时间只会选中其中一类。 */
    private static final Set<Integer> players = new LinkedHashSet<>();
    /** 选中的原版和模组生物（实体 ID；设置里开了「框选原版生物」才会有）。和 NPC、玩家、建筑互斥。 */
    private static final Set<Integer> mobs = new LinkedHashSet<>();

    private ControlSelection() {}

    /** 控制界面里开着详情窗口的建筑（屏幕每帧更新），也要同步它们的技能、条和光圈。 */
    private static List<java.util.UUID> openBuildingWindows = List.of();

    static void setOpenBuildingWindows(List<java.util.UUID> ids) {
        openBuildingWindows = List.copyOf(ids);
    }

    /** 要同步技能状态的建筑：选中的 + 窗口开着的。 */
    public static List<java.util.UUID> watchedBuildings() {
        java.util.LinkedHashSet<java.util.UUID> out = new java.util.LinkedHashSet<>(buildings);
        out.addAll(openBuildingWindows);
        return new ArrayList<>(out);
    }

    public static boolean hasPlayers() {
        return !players.isEmpty();
    }

    /** 选中的、还在的玩家。 */
    public static List<net.minecraft.world.entity.player.Player> players() {
        Minecraft mc = Minecraft.getInstance();
        List<net.minecraft.world.entity.player.Player> result = new ArrayList<>();
        if (mc.level == null) {
            players.clear();
            return result;
        }
        players.removeIf(id -> !(mc.level.getEntity(id) instanceof net.minecraft.world.entity.player.Player p) || !p.isAlive());
        for (int id : players) {
            result.add((net.minecraft.world.entity.player.Player) mc.level.getEntity(id));
        }
        return result;
    }

    public static boolean hasMobs() {
        return !mobs.isEmpty();
    }

    /** 选中的、还在的原版和模组生物。 */
    public static List<net.minecraft.world.entity.Mob> mobs() {
        Minecraft mc = Minecraft.getInstance();
        List<net.minecraft.world.entity.Mob> result = new ArrayList<>();
        if (mc.level == null) {
            mobs.clear();
            return result;
        }
        mobs.removeIf(id -> !(mc.level.getEntity(id) instanceof net.minecraft.world.entity.Mob m) || !m.isAlive());
        for (int id : mobs) {
            result.add((net.minecraft.world.entity.Mob) mc.level.getEntity(id));
        }
        return result;
    }

    public static List<Integer> mobIds() {
        mobs();
        return List.copyOf(mobs);
    }

    public static boolean hasBuildings() {
        return !buildings.isEmpty();
    }

    public static boolean isBuildingSelected(java.util.UUID id) {
        return buildings.contains(id);
    }

    /** 选择一个建筑物 (单元被删除). */
    static void selectBuilding(java.util.UUID id) {
        clear();
        buildings.add(id);
    }

    /** Shift 点击：加选一座建筑。已经选着单位或玩家时不加（三类互斥）。 */
    static void addBuilding(java.util.UUID id) {
        if (!selected.isEmpty() || !players.isEmpty() || !mobs.isEmpty()) {
            return;
        }
        buildings.add(id);
    }

    /** 现在还存在的建筑物。废除其他建筑物。 */
    public static List<com.gaodynasty.gdynworld.internal.building.ClientBuildings.View> buildingViews() {
        List<com.gaodynasty.gdynworld.internal.building.ClientBuildings.View> result = new ArrayList<>();
        buildings.removeIf(id -> com.gaodynasty.gdynworld.internal.building.ClientBuildings.building(id) == null);
        for (java.util.UUID id : buildings) {
            result.add(com.gaodynasty.gdynworld.internal.building.ClientBuildings.building(id));
        }
        return result;
    }

    public static boolean isSelected(Entity entity) {
        return selected.contains(entity.getId()) || players.contains(entity.getId()) || mobs.contains(entity.getId());
    }

    public static boolean isEmpty() {
        return selected.isEmpty();
    }

    static void clear() {
        selected.clear();
        uuids.clear();
        inside.clear();   // 主动取消：进屋的人出来时不抢回选区
        buildings.clear();
        players.clear();
        mobs.clear();
        dead.clear();
    }

    /** 选中的 NPC 的 UUID（实体 ID 进出屋会变）。 */
    private static final Map<Integer, java.util.UUID> uuids = new HashMap<>();
    /** 选中后不见了的（多半是进屋了）：出来（同一个 UUID 的新实体）时自动选回来。 */
    private static final Set<java.util.UUID> inside = new LinkedHashSet<>();

    /** 每个客户端刻调：进屋的人出来了就选回来（只在有等着的时候扫一遍）。 */
    public static void resolveInside() {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (inside.isEmpty() || level == null || level.getGameTime() % 5 != 0) {
            return;
        }
        for (Entity e : level.entitiesForRendering()) {
            if (e instanceof GdynNpc npc && npc.isAlive() && inside.remove(npc.getUUID())) {
                dead.remove(npc.getId());
                add(npc);
            }
        }
    }

    /** 选中后死掉（或者走远看不见了）的单位：星际 2 那样，在单位面板里变灰留着，直到重新选择。 */
    private static final Set<Integer> dead = new LinkedHashSet<>();

    /** 选中的里面已经死掉的有几个（单位面板画灰格子用）。 */
    public static int deadCount() {
        return dead.size();
    }

    // ---- 服务端让选中的单位（刚请出来的住户）----

    /** 还没到客户端的实体（服务端刚生成，实体包可能晚一点到）。 */
    private static final Set<Integer> arriving = new LinkedHashSet<>();
    private static long arrivingUntil;
    /** 同一批（几座建筑一起请人）里第一个包先清空当前选择，后面的接着加。 */
    private static long batchUntil;

    /** 选中这些单位（替换当前选择；半秒内连着来的合成一批）。实体还没到的，等它到了再选上。 */
    public static void selectArriving(List<Integer> ids) {
        selectArriving(ids, false);
    }

    /** {@code append}：加到现有选区里，不清掉原来的。 */
    public static void selectArriving(List<Integer> ids, boolean append) {
        long now = net.minecraft.Util.getMillis();
        if (!append && now > batchUntil) {
            clear();
        }
        batchUntil = now + 500;
        arriving.addAll(ids);
        arrivingUntil = now + 3000;
        resolveArriving();
    }

    /** 每个客户端刻调用：把已经到了的实体选上。没有在等的就什么都不做。 */
    public static void resolveArriving() {
        if (arriving.isEmpty()) {
            return;
        }
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null || net.minecraft.Util.getMillis() > arrivingUntil) {
            arriving.clear();
            return;
        }
        for (var it = arriving.iterator(); it.hasNext(); ) {
            if (level.getEntity(it.next()) instanceof GdynNpc npc) {
                add(npc);
                it.remove();
            }
        }
    }

    static void selectOnly(Entity entity) {
        clear();
        add(entity);
    }

    /** 加选一个 NPC、玩家或原版生物。和当前已选的不是同一类时不加（几类互斥：先选了谁就是谁）。 */
    static void add(Entity entity) {
        Set<Integer> mine = entity instanceof GdynNpc ? selected : entity instanceof net.minecraft.world.entity.player.Player ? players : mobs;
        if (!buildings.isEmpty() || mine != selected && !selected.isEmpty() || mine != players && !players.isEmpty()
                || mine != mobs && !mobs.isEmpty()) {
            return;
        }
        mine.add(entity.getId());
        if (entity instanceof GdynNpc npc) {
            uuids.put(npc.getId(), npc.getUUID());
        }
    }

    static int size() {
        return selected.size();
    }

    public static List<Integer> ids() {
        return List.copyOf(selected);
    }

    // ---- 控制组 (StarCraft风格：Ctrl+N分配，N召回) ----

    private static final Map<Integer, List<Integer>> groups = new HashMap<>();

    static void assignGroup(int group) {
        groups.put(group, ids());
    }

    /** 取代选择的组成员仍然存在。返回 false如果组是空的。 */
    static boolean recallGroup(int group) {
        List<Integer> members = groups.get(group);
        if (members == null || members.isEmpty()) {
            return false;
        }
        clear();
        selected.addAll(members);
        npcs(); // 掉掉死亡或卸载的成员
        return !selected.isEmpty();
    }

    /** 返回所选目标的平均位置。没有选中任何目标时返回 null。 */
    @Nullable
    static Vec3 center() {
        List<GdynNpc> npcs = npcs();
        if (npcs.isEmpty()) {
            // 选的是建筑：它们中心的平均。
            var views = buildingViews();
            if (views.isEmpty()) {
                return null;
            }
            Vec3 sum = Vec3.ZERO;
            for (var v : views) {
                sum = sum.add(Vec3.atCenterOf(v.bounds().getCenter()));
            }
            return sum.scale(1.0 / views.size());
        }
        Vec3 sum = Vec3.ZERO;
        for (GdynNpc npc : npcs) {
            sum = sum.add(npc.position());
        }
        return sum.scale(1.0 / npcs.size());
    }

    /** 在此客户端中仍然存在的选择的NPC; 丢弃已死或未装载的ID. */
    public static List<GdynNpc> npcs() {
        Minecraft mc = Minecraft.getInstance();
        List<GdynNpc> result = new ArrayList<>(selected.size());
        if (mc.level == null) {
            selected.clear();
            return result;
        }
        selected.removeIf(id -> {
            boolean gone = !(mc.level.getEntity(id) instanceof GdynNpc npc) || !npc.isAlive();
            if (gone) {
                dead.add(id); // 不是直接少一个：留一个灰格子
                java.util.UUID u = uuids.remove(id);
                if (u != null && !(mc.level.getEntity(id) instanceof GdynNpc n && n.isDeadOrDying())) {
                    inside.add(u);   // 不是死了（进屋了）：出来时选回来
                }
            }
            return gone;
        });
        for (int id : selected) {
            result.add((GdynNpc) mc.level.getEntity(id));
        }
        return result;
    }
}
