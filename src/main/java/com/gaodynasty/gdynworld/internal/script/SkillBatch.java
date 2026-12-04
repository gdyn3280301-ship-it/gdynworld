package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.Autonomy;
import com.gaodynasty.gdynworld.api.script.Casters;
import com.gaodynasty.gdynworld.api.script.Command;
import com.gaodynasty.gdynworld.api.script.Select;
import com.gaodynasty.gdynworld.api.script.SelectedArgs;
import com.gaodynasty.gdynworld.api.script.Selecting;
import com.gaodynasty.gdynworld.api.script.SelectionSpec;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.network.FailPayload;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.NpcCommands;
import com.gaodynasty.gdynworld.internal.npc.task.JoinTask;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import com.gaodynasty.gdynworld.internal.npc.task.Task;
import com.gaodynasty.gdynworld.internal.npc.task.TaskManager;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * 技能的整批发动（玩家提交以后，服务端权威）：
 * <ol>
 *   <li>完整选区（框选顺序）里每个人自己能不能放（技能索引、阵营权限、冷却、消耗、距离、where），作为 {@link Selecting#admit}；</li>
 *   <li>选择树的服务端部分：根节点 check / apply（默认有人能放就放行、剔掉放不了的人），再按树的顺序跑每个节点的 check / apply；</li>
 *   <li>权限独立复核，调一次 {@link Skill#cast(SkillTarget)}，参与者随目标传入，默认整批一个共享任务。</li>
 * </ol>
 * 没有发动者时不调 {@code cast}：不建任务、不扣消耗、不进冷却。这里只管玩家提交；调度器、任务、世界脚本直接调用效果（{@code Effects}）。
 */
final class SkillBatch {
    private static final Logger LOGGER = LogUtils.getLogger();

    private SkillBatch() {}

    /** 一个发动者用哪份技能：自己的（扣消耗、进冷却），或者借第一个会的人那份（不扣）。 */
    record Actor(ScriptHost host, ScriptHost.SkillEntry entry, boolean charge) {}

    static void run(ServerPlayer player, String key, List<Integer> npcIds, List<UUID> buildingIds, @Nullable SkillTarget target,
                    String chosenMode) {
        boolean queued = NpcCommands.queued(player);
        runNpcs(player, key, NpcCommands.inRange(player, npcIds), target, chosenMode, queued);
        List<BuildingInstance> buildings = new ArrayList<>();
        for (UUID id : buildingIds) {
            BuildingInstance b = BuildingManager.get(player.serverLevel()).get(id);
            if (b != null) {
                buildings.add(b);
            }
        }
        runBuildings(player, key, buildings, target, chosenMode);
    }

    // ---- NPC ----

    private static void runNpcs(ServerPlayer player, String key, List<GdynNpc> selected, @Nullable SkillTarget target, String chosenMode,
                                boolean queued) {
        if (selected.isEmpty()) {
            return;
        }
        // 每个人自己能不能放：给根节点的 admit 用（判断和剔除都在选择树的节点里做）
        Map<GdynNpc, Actor> own = new LinkedHashMap<>();
        Map<GdynNpc, String> refused = new HashMap<>();
        String playerSide = com.gaodynasty.gdynworld.internal.faction.Factions.get(player.server).ownerKey(player.getUUID());
        ScriptHost leadHost = null;
        ScriptHost.SkillEntry lead = null;
        GdynNpc first = selected.get(0);
        int leadPriority = -1;
        for (GdynNpc npc : selected) {
            if (!ScriptRuntime.hasSkill(npc.getUUID(), key)) {   // 技能 → 拥有者索引
                continue;
            }
            ScriptHost host = ScriptRuntime.hostOf(npc);
            ScriptHost.SkillEntry e = host != null ? ScriptNet.entry(host, key) : null;
            if (e == null || e.skill.interacts()) {   // 交互是提供给别人用的，NPC 自己不放
                continue;
            }
            int priority = rootLeadPriority(playerSide.equals(npc.ownerKey()), false);
            if (priority > leadPriority) {
                leadHost = host;
                lead = e;
                first = npc;
                leadPriority = priority;
            }
            SkillTarget t = ScriptNet.withMode(target != null ? target : SkillTarget.none(npc.position()), e, chosenMode);
            Usable admission = ScriptRuntime.admission(host, e, queued);
            String reason = admission.isReady() ? null : admission.reason().isEmpty()
                    ? "gui.gdynworld.skill.unavailable" : admission.reason();
            if (reason == null) {
                reason = SelectionRules.checkImplied(host, e, t, player, npc.position());
            }
            if (reason == null) {
                reason = SelectionRules.checkActor(e.spec, t.args(), player, host, e, npc.position());   // 距离、自定义条件按自己查
            }
            if (reason != null) {
                refused.put(npc, reason);
                continue;
            }
            own.put(npc, new Actor(host, e, true));
            if (++priority > leadPriority) {
                leadHost = host;
                lead = e;
                first = npc;
                leadPriority = priority;
            }
        }
        if (lead == null) {
            return;   // 选区里没人会这个技能
        }
        SkillTarget leadTarget = ScriptNet.withMode(target != null ? target : SkillTarget.none(first.position()), lead, chosenMode);
        final com.gaodynasty.gdynworld.api.script.SelectionSpec leadSpec = lead.spec;
        Selecting<GdynNpc> s = new Selecting<>(player, selected, leadTarget,
                c -> own.containsKey(c) ? Usable.ready() : refused.containsKey(c) ? Usable.disabled(refused.get(c)) : Usable.hidden(),
                c -> ScriptRuntime.hasSkill(c.getUUID(), key),
                c -> leadSpec.allowsViewer(ScriptNet.viewerRelation(player, c.ownerKey())),   // 根节点的 viewers
                c -> NpcCommands.canCommand(player, c), GdynNpc::position, false);
        if (!runTree(player, lead, s)) {
            return;
        }
        // 权限独立复核：会的人看技能的 Use（上面已经算过），借用的人要能指挥
        Map<GdynNpc, Actor> actors = new LinkedHashMap<>();
        for (GdynNpc npc : s.casters()) {
            if (!selected.contains(npc) || actors.containsKey(npc)) {
                continue;
            }
            Actor a = own.get(npc);
            if (a == null && !refused.containsKey(npc) && NpcCommands.canCommand(player, npc)) {
                a = new Actor(leadHost, lead, false);
            }
            if (a != null) {
                actors.put(npc, a);
            }
        }
        if (actors.isEmpty()) {
            return;   // 没有发动者：不建任务、不扣消耗、不进冷却
        }
        SkillTarget result = s.result();
        NpcCasters casters = new NpcCasters(player, key, actors, result, target == null, NpcCommands.command(player));
        try {
            lead.skill.cast(result.withParticipants(casters));
        } catch (Throwable t) {
            LOGGER.error("Skill {} failed in cast and is now off for this attachment", key, t);
            lead.broken = true;
        }
    }

    /**
     * 跑选择树的服务端部分：根节点 check / apply，再按树的顺序（模式节点按选的值走分支）跑每个节点的 check / apply。
     * 哪一步 check 不过就拒绝整次请求，返回 false。
     */
    @SuppressWarnings("unchecked")
    private static <O> boolean runTree(ServerPlayer player, ScriptHost.SkillEntry lead, Selecting<O> s) {
        Selecting<Object> any = (Selecting<Object>) s;
        try {
            SelectionSpec spec = lead.spec;
            if (spec == null) {
                spec = SelectionSpec.root();
            }
            if (!accepted(player, spec.evaluateRoot(any))) {
                return false;
            }
            for (Select node : SelectionRules.path(spec, any)) {
                if (!step(player, node.checkFn(), node.applyFn(), any)) {
                    return false;
                }
            }
            return true;
        } catch (Throwable t) {
            LOGGER.error("Skill {} failed in its selection tree and is now off for this attachment", lead.key, t);
            lead.broken = true;
            return false;
        }
    }

    private static boolean step(ServerPlayer player, @Nullable java.util.function.Function<Selecting<Object>, Usable> check,
                                @Nullable java.util.function.Consumer<Selecting<Object>> apply, Selecting<Object> s) {
        if (check != null && !accepted(player, check.apply(s))) {
            return false;
        }
        if (apply != null) {
            apply.accept(s);
        }
        return true;
    }

    private static boolean accepted(ServerPlayer player, @Nullable Usable result) {
        if (result != null && result.isReady()) {
            return true;
        }
        FailPayload.toPlayer(player, result != null && !result.reason().isEmpty()
                ? result.reason() : "fail.gdynworld.skill.rejected");
        return false;
    }

    /** 优先使用同阵营的技能实例，同阵营内优先选当前能放的。 */
    static int rootLeadPriority(boolean sameFaction, boolean ready) {
        return (sameFaction ? 2 : 0) + (ready ? 1 : 0);
    }

    static final class NpcCasters extends Casters<GdynNpc> {
        private final ServerPlayer player;
        private final String key;
        private final Map<GdynNpc, Actor> actorOf;
        /** 没有目标的技能：每个人「在自己脚下」放。 */
        private final boolean perActorNone;

        NpcCasters(ServerPlayer player, String key, Map<GdynNpc, Actor> actors, SkillTarget target, boolean perActorNone, Command command) {
            super(GdynNpc.class, new ArrayList<>(actors.keySet()), target, command);
            this.player = player;
            this.key = key;
            this.actorOf = actors;
            this.perActorNone = perActorNone;
        }

        @Override
        public boolean hasSkill(GdynNpc actor) {
            Actor a = actorOf.get(actor);
            return a != null && a.charge();
        }

        @Override
        public Vec3 position(GdynNpc actor) {
            return actor.position();
        }

        private List<GdynNpc> members(List<GdynNpc> group) {
            return group.stream().filter(actorOf::containsKey).distinct().toList();
        }

        private SkillTarget targetFor(GdynNpc npc, SkillTarget t) {
            return perActorNone && t.type() == TargetType.NONE ? t.atPos(npc.position()) : t;   // 只换位置，根节点给的参数留着
        }

        @Override
        public void together(List<GdynNpc> group, SkillTarget t) {
            List<GdynNpc> members = members(group);
            if (members.isEmpty()) {
                return;
            }
            SkillTarget executionTarget = t.withParticipants(null);
            TaskManager tasks = TaskManager.get(player.serverLevel());
            var lead0 = actorOf.get(members.get(0)).entry().skill;
            if (lead0.interacts() && (t.building() != null || t.entity() != null)) {
                // 交互：同一个提供者（建筑或 NPC）、同一个交互和选项已经有任务就加入（和之前去的人一起），没有就新建；每人做自己那份，走普通命令的入队
                Object identity = List.of(t.building() != null ? t.building().id() : t.entity().getUUID(), key, t.args().raw().toString());
                Actor lead = actorOf.get(members.get(0));
                Task existing = tasks.find("lordera:interact", identity);
                Task joined = existing != null ? existing : tasks.create(TaskManager.simple("lordera:interact", identity,
                        npc -> new CastTask(lead.host(), lead.entry(), executionTarget, false)));   // 后来加入的人也用建筑那份
                TaskManager.orderJoin(player, members, joined, BlockPos.containing(t.currentPos()));
                return;
            }
            Task task = tasks.create(TaskManager.simple("lordera:skill", List.of(key, new Object()), npc -> {
                Actor a = actorOf.get(npc);
                return a == null ? null : new CastTask(a.host(), a.entry(), targetFor(npc, executionTarget), a.charge());
            }));
            boolean approach = lead0.walksTo() && lead0.range() > 0 && t.type() != TargetType.NONE;
            if (!approach) {
                // 原地放的技能（不用走过去）：不管替换、排队尾还是插队首，都作为并发任务马上开始，不打断手上的事。
                // 排队是按身体部位排的：比如边走边吃，吃只用手、走只用腿，不用等走完；要的部位真被占着（手在挖）就由仲裁等它空出来。
                for (GdynNpc npc : members) {
                    tasks.pend(task, npc);
                    if (!npc.runConcurrent(new JoinTask(task.id, null), Autonomy.ORDER)) {
                        tasks.unpend(task, npc);
                    }
                }
                return;
            }
            TaskManager.orderJoin(player, members, task, t.type() == TargetType.NONE ? null : BlockPos.containing(t.currentPos()));
        }

        @Override
        @Nullable
        public UUID findTask(String kind, Object identity) {
            Task t = TaskManager.get(player.serverLevel()).find(kind, identity);
            return t != null ? t.id : null;
        }

        @Override
        public UUID newTask(String kind, Object identity, Function<GdynNpc, NpcTask> behaviour) {
            return TaskManager.get(player.serverLevel()).create(TaskManager.simple(kind, identity, behaviour)).id;
        }

        @Override
        public void join(UUID taskId, List<GdynNpc> group) {
            Task task = TaskManager.get(player.serverLevel()).byId(taskId);
            if (task == null) {
                FailPayload.toPlayer(player, "fail.gdynworld.task_gone");
                return;
            }
            TaskManager.orderJoin(player, members(group), task,
                    target.type() == TargetType.NONE ? null : BlockPos.containing(target.currentPos()));
        }

        @Override
        @Nullable
        public Task task(UUID id) {
            return TaskManager.get(level()).byId(id);
        }

        @Override
        public <T extends Task> List<T> tasks(Class<T> type, java.util.function.Predicate<T> filter) {
            return TaskManager.get(level()).query(type, filter);
        }

        @Override
        public <T extends Task> T create(Function<net.minecraft.server.level.ServerLevel, T> factory) {
            return TaskManager.get(level()).create(factory);
        }

        @Override
        public <T extends Task> T add(T task) {
            return TaskManager.get(level()).add(task);
        }

        @Override
        public net.minecraft.server.level.ServerLevel level() {
            return player.serverLevel();
        }

        @Override
        @Nullable
        public ServerPlayer player() {
            return player;
        }
    }

    // ---- 交互：建筑提供的技能，选中的 NPC 是发动者 ----

    /**
     * 交互的提交：只带一座建筑、它提供这个键的交互时由这里处理（返回 true）。和别的技能走同一套：根节点（{@code ownerCheck} 判断这座建筑，
     * {@code viewers} 看玩家和建筑的关系）、选项节点按服务端最新的选项复核、然后整批调一次 {@code cast}。执行者用建筑那份技能，不扣消耗。
     */
    static boolean interaction(ServerPlayer player, ScriptNet.SubmitPayload p) {
        if (p.npcIds().isEmpty()) {
            return false;
        }
        var level = player.serverLevel();
        // 提供者：一座建筑（buildings 里只有它），或者一个 NPC（参数里的实体 ID）
        BuildingInstance b = null;
        GdynNpc providerNpc = null;
        ScriptHost host;
        if (p.args().contains(ScriptNet.PROVIDER_ARG)) {
            if (!(level.getEntity(p.args().getInt(ScriptNet.PROVIDER_ARG)) instanceof GdynNpc n) || !n.isAlive()) {
                return false;
            }
            providerNpc = n;
            host = ScriptRuntime.hostOf(n);
        } else if (p.buildings().size() == 1) {
            b = BuildingManager.get(level).get(p.buildings().get(0));
            host = b != null ? ScriptRuntime.buildingHost(level, b.id()) : null;
        } else {
            return false;
        }
        ScriptHost.SkillEntry entry = host != null ? ScriptNet.entry(host, p.key()) : null;
        if (entry == null || !entry.skill.interacts()) {
            return false;
        }
        Vec3 center = b != null ? Vec3.atCenterOf(b.bounds().getCenter()) : providerNpc.position();
        if (center.distanceToSqr(player.position()) > NpcCommands.COMMAND_RANGE * NpcCommands.COMMAND_RANGE) {
            return true;
        }
        Object provider = b != null ? b : providerNpc;
        boolean queued = NpcCommands.queued(player);
        // 马上做的：现在就得能用。排队的：轮到它时再查（那时可能有空位、建筑可能修好了），见 CastTask。
        if (!queued) {
            if (b != null && (!b.functional() || b.demolishing())) {
                FailPayload.toPlayer(player, "message.gdynworld.housing_not_working");
                return true;
            }
            Usable u = ScriptRuntime.admission(host, entry, false);
            if (!u.isReady()) {
                FailPayload.toPlayer(player, u.reason().isEmpty() ? "gui.gdynworld.interact.unavailable" : u.reason());
                return true;
            }
        }
        // 菜单选项：放进选项节点的参数，按服务端最新的选项复核
        Map<String, List<Object>> values = new LinkedHashMap<>();
        Select optionNode = ScriptRuntime.optionNode(entry.spec);
        if (optionNode != null) {
            String picked = p.args().getString(ScriptNet.OPTION_ARG);
            Select.Option o = null;
            try {
                for (Select.Option x : optionNode.optionsFn().apply(provider)) {
                    if (x.id().equals(picked)) {
                        o = x;
                    }
                }
            } catch (Throwable t) {
                LOGGER.error("Interaction {} failed to list options", entry.key, t);
            }
            if (o == null) {
                FailPayload.toPlayer(player, "fail.gdynworld.interact_gone");
                return true;
            }
            if (!queued && !o.reason().isEmpty()) {
                FailPayload.toPlayer(player, o.reason());
                return true;
            }
            values.put(optionNode.id(), List.of(o.id()));
        }
        var factions = com.gaodynasty.gdynworld.internal.faction.Factions.get(player.server);
        var viewer = ScriptNet.viewerRelation(player, b != null ? b.ownerKey(factions) : providerNpc.ownerKey());
        SkillTarget target = b != null
                ? new SkillTarget(TargetType.BUILDING, Vec3.atBottomCenterOf(com.gaodynasty.gdynworld.internal.building.Housing.exitSpot(level, b)),
                        null, b, null, "", SelectedArgs.of(values))
                : new SkillTarget(TargetType.UNIT, providerNpc.position(), providerNpc, null, null, "", SelectedArgs.of(values));
        final GdynNpc self = providerNpc;
        List<GdynNpc> selected = new ArrayList<>(NpcCommands.inRange(player, p.npcIds()));
        selected.removeIf(n -> n == self);   // 提供者自己不算发动者
        final SelectionSpec spec = entry.spec;
        Selecting<GdynNpc> s = new Selecting<>(player, selected, target,
                c -> NpcCommands.canCommand(player, c) ? Usable.ready() : Usable.hidden(),
                c -> true,   // 执行者用建筑那份技能
                c -> spec.allowsViewer(viewer),
                c -> NpcCommands.canCommand(player, c), GdynNpc::position, false);
        if (!runTree(player, entry, s)) {
            return true;
        }
        Map<GdynNpc, Actor> actors = new LinkedHashMap<>();
        boolean refused = false;
        for (GdynNpc npc : s.casters()) {
            if (!selected.contains(npc) || actors.containsKey(npc) || !NpcCommands.canCommand(player, npc)) {
                continue;
            }
            actors.put(npc, new Actor(host, entry, false));
        }
        if (actors.isEmpty()) {
            if (!refused) {
                FailPayload.toPlayer(player, "fail.gdynworld.no_commandable");
            }
            return true;
        }
        NpcCasters casters = new NpcCasters(player, entry.key, actors, s.result(), false, NpcCommands.command(player));
        try {
            entry.skill.cast(s.result().withParticipants(casters));
        } catch (Throwable t) {
            LOGGER.error("Interaction {} failed in cast and is now off for this attachment", entry.key, t);
            entry.broken = true;
        }
        return true;
    }

    // ---- 建筑 ----

    private static void runBuildings(ServerPlayer player, String key, List<BuildingInstance> selected, @Nullable SkillTarget target,
                                     String chosenMode) {
        if (selected.isEmpty()) {
            return;
        }
        var level = player.serverLevel();
        var factions = com.gaodynasty.gdynworld.internal.faction.Factions.get(player.server);
        String playerSide = factions.ownerKey(player.getUUID());
        Map<BuildingInstance, Actor> own = new LinkedHashMap<>();
        Map<BuildingInstance, String> refused = new HashMap<>();
        Map<BuildingInstance, SkillTarget> targets = new LinkedHashMap<>();
        ScriptHost.SkillEntry lead = null;
        BuildingInstance first = selected.get(0);
        int leadPriority = -1;
        for (BuildingInstance b : selected) {
            if (!ScriptRuntime.hasSkill(b.id(), key)) {
                continue;
            }
            ScriptHost host = ScriptRuntime.buildingHost(level, b.id());
            ScriptHost.SkillEntry e = host != null ? ScriptNet.entry(host, key) : null;
            if (e != null && e.skill.interacts()) {
                e = null;   // 交互由选中的 NPC 执行，建筑自己不放
            }
            if (e == null) {
                continue;
            }
            String side = b.ownerKey(factions);
            int priority = rootLeadPriority(playerSide.equals(side), false);
            if (priority > leadPriority) {
                lead = e;
                first = b;
                leadPriority = priority;
            }
            Vec3 center = Vec3.atCenterOf(b.bounds().getCenter());
            SkillTarget t = ScriptNet.withMode(target != null ? target : SkillTarget.none(center), e, chosenMode);
            String reason = e.skill.range() > 0 && t.type() != TargetType.NONE && center.distanceTo(t.currentPos()) > e.skill.range()
                    ? "fail.gdynworld.out_of_range" : ScriptRuntime.blockReason(host, e, t);
            if (reason == null) {
                reason = SelectionRules.checkImplied(host, e, t, player, center);
            }
            if (reason == null) {
                reason = SelectionRules.checkActor(e.spec, t.args(), player, host, e, center);
            }
            if (reason != null) {
                refused.put(b, reason);
                continue;
            }
            if (++priority > leadPriority) {
                lead = e;
                first = b;
                leadPriority = priority;
            }
            own.put(b, new Actor(host, e, true));
            targets.put(b, t);
        }
        if (lead == null) {
            return;
        }
        SkillTarget leadTarget = targets.getOrDefault(first,
                ScriptNet.withMode(target != null ? target : SkillTarget.none(Vec3.atCenterOf(first.bounds().getCenter())), lead, chosenMode));
        final com.gaodynasty.gdynworld.api.script.SelectionSpec leadSpec = lead.spec;
        Selecting<BuildingInstance> s = new Selecting<>(player, selected, leadTarget,
                b -> own.containsKey(b) ? Usable.ready() : refused.containsKey(b) ? Usable.disabled(refused.get(b)) : Usable.hidden(),
                b -> ScriptRuntime.hasSkill(b.id(), key),
                b -> leadSpec.allowsViewer(ScriptNet.viewerRelation(player, b.ownerKey(factions))),
                b -> false,   // 建筑不能借用别人的技能
                b -> Vec3.atCenterOf(b.bounds().getCenter()), false);
        if (!runTree(player, lead, s)) {
            return;
        }
        Map<BuildingInstance, Actor> actors = new LinkedHashMap<>();
        for (BuildingInstance b : s.casters()) {
            Actor a = own.get(b);
            if (a != null && !actors.containsKey(b)) {
                actors.put(b, a);
            }
        }
        if (actors.isEmpty()) {
            return;
        }
        SkillTarget result = s.result();
        var casters = new BuildingCasters(player, actors, targets, target == null, result, NpcCommands.command(player));
        try {
            lead.skill.cast(result.withParticipants(casters));
        } catch (Throwable t) {
            LOGGER.error("Skill {} failed in cast and is now off for this attachment", key, t);
            lead.broken = true;
        }
    }

    /** 建筑发动的：不会走、不加入任务，当场放。 */
    static final class BuildingCasters extends Casters<BuildingInstance> {
        private final Map<BuildingInstance, Actor> actorOf;
        private final ServerPlayer player;
        private final net.minecraft.server.level.ServerLevel level;
        private final Map<BuildingInstance, SkillTarget> targets;
        private final boolean perActorNone;

        BuildingCasters(ServerPlayer player, Map<BuildingInstance, Actor> actors, Map<BuildingInstance, SkillTarget> targets, boolean perActorNone,
                        SkillTarget target, Command command) {
            super(BuildingInstance.class, new ArrayList<>(actors.keySet()), target, command);
            this.player = player;
            this.level = player.serverLevel();
            this.actorOf = actors;
            this.targets = targets;
            this.perActorNone = perActorNone;
        }

        @Override
        public boolean hasSkill(BuildingInstance actor) {
            return actorOf.containsKey(actor);
        }

        @Override
        public Vec3 position(BuildingInstance actor) {
            return Vec3.atCenterOf(actor.bounds().getCenter());
        }

        @Override
        public void together(List<BuildingInstance> group, SkillTarget t) {
            for (BuildingInstance b : group.stream().distinct().toList()) {
                Actor a = actorOf.get(b);
                if (a != null) {
                    SkillTarget mine = perActorNone && t.type() == TargetType.NONE ? t.atPos(Vec3.atCenterOf(b.bounds().getCenter())) : t;
                    ScriptRuntime.begin(a.host(), a.entry(), mine.withParticipants(null));
                }
            }
        }

        @Override
        @Nullable
        public UUID findTask(String kind, Object identity) {
            return null;
        }

        @Override
        public UUID newTask(String kind, Object identity, Function<GdynNpc, NpcTask> behaviour) {
            throw new UnsupportedOperationException("buildings do not join tasks");
        }

        @Override
        public void join(UUID taskId, List<BuildingInstance> group) {}

        @Override
        @Nullable
        public Task task(UUID id) {
            return TaskManager.get(level()).byId(id);
        }

        @Override
        public <T extends Task> List<T> tasks(Class<T> type, java.util.function.Predicate<T> filter) {
            return TaskManager.get(level()).query(type, filter);
        }

        @Override
        public <T extends Task> T create(Function<net.minecraft.server.level.ServerLevel, T> factory) {
            return TaskManager.get(level()).create(factory);
        }

        @Override
        public <T extends Task> T add(T task) {
            return TaskManager.get(level()).add(task);
        }

        @Override
        public net.minecraft.server.level.ServerLevel level() {
            return level;
        }

        @Override
        @Nullable
        public ServerPlayer player() {
            return player;
        }
    }
}
