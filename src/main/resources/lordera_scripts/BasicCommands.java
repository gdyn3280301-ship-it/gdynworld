package core;

import com.gaodynasty.gdynworld.api.script.Casters;
import com.gaodynasty.gdynworld.api.script.Command;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Select;
import com.gaodynasty.gdynworld.api.script.SelectionSpec;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTags;
import com.gaodynasty.gdynworld.api.script.Work;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.api.script.client.ClientInputs;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientView;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.NpcCommands;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy;
import com.gaodynasty.gdynworld.internal.npc.task.BuildOrder;
import com.gaodynasty.gdynworld.internal.npc.task.DigOrder;
import com.gaodynasty.gdynworld.internal.npc.task.PatrolTask;
import com.gaodynasty.gdynworld.internal.exec.Group;
import com.gaodynasty.gdynworld.internal.exec.Groups;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * 核心内置脚本 core:BasicCommands：基础命令都是技能（不在技能栏里显示，由右键、快捷键触发）。
 * 怎么复用任务写在各自的 cast 里：移动去同一点、攻击同一目标加入已有的；挖掘点到已有工地就加入。
 * 优先级最低，附属可以用编译期改写或者自己的脚本换掉。
 * <p>
 * 命令修饰（小键盘）：{@code lordera:clear} 清路，{@code lordera:attack_move} 攻击移动，{@code lordera:swim} 可以游泳。
 */
@Script(defaultOn = true)
public class BasicCommands extends NpcScript {
    public static final String CLEAR = "lordera:clear", ATTACK_MOVE = "lordera:attack_move", SWIM = "lordera:swim";

    @Override
    public void processes(GdynNpc npc, com.gaodynasty.gdynworld.api.script.Processes out) {
        out.add("core:build").out(com.gaodynasty.gdynworld.api.script.Res.CONSTRUCTION, 1).work("lordera:build");
    }

    // ---- 头顶的短时图标：捡到东西闪一下 ----

    @com.gaodynasty.gdynworld.api.script.Before("pickUpItem")
    void flashPickup(GdynNpc npc, com.gaodynasty.gdynworld.api.script.Args a) {
        if (a.get(0) instanceof net.minecraft.world.entity.item.ItemEntity item) {
            com.gaodynasty.gdynworld.api.script.Badges.flash(npc, item.getItem(), 40);
        }
    }

    // ---- 移动 ----

    @Effect(button = false, tags = SkillTags.MOBILITY)
    public static class Move extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().point("at");
        }

        @Override
        public void cast(SkillTarget target) {
            var casters = target.participants(GdynNpc.class);
            if (casters.isEmpty()) {
                return;
            }
            // 服务端按最新地形复核踏面（半砖、楼梯、耕地的实际碰撞面），和客户端的落点用同一个规则
            Vec3 snapped = com.gaodynasty.gdynworld.api.script.Footing.snap(casters.level(), target.currentPos());
            Vec3 at = snapped != null ? snapped : target.currentPos();
            if (casters.player() != null && at.distanceTo(casters.player().position()) > NpcCommands.COMMAND_RANGE) {
                return;
            }
            // 移动技能只传修饰、组织分组：攻击移动（0）、清路（1）、游泳（2）都是规则脚本按修饰改移动子树（core:BasicMoveRules）
            java.util.Set<String> mods = java.util.Set.copyOf(casters.command().modifiers());
            // 去同一点（同样的修饰）就加入那个移动任务、往外排阵位；近的人先加入、站里面
            List<GdynNpc> byDistance = new ArrayList<>(casters.all());
            byDistance.sort(Comparator.comparingDouble(npc -> npc.distanceToSqr(at)));
            Object identity = List.of(BlockPos.containing(at), PathPolicy.BRIDGE, java.util.Set.copyOf(mods));
            Group task = casters.groups(Group.class, t -> t.key.kind().equals(Groups.MOVE) && t.key.identity().equals(identity))
                    .stream().findFirst().orElse(null);
            if (task == null) {
                task = casters.create(Groups.move(at, PathPolicy.BRIDGE, mods));
            }
            casters.join(task, byDistance);
        }
    }

    // ---- 攻击 ----

    @Effect(button = false, work = Work.COMBAT, tags = SkillTags.ATTACK)
    public static class Attack extends Skill<GdynNpc> {
        private static final double CLICK_SEARCH_RANGE = 10.0;

        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root()
                    .then(Select.units("target").alive().optional(), Select.point("at").optional());
        }


        @Override
        public void cast(SkillTarget target) {
            var casters = target.participants(GdynNpc.class);
            if (casters.isEmpty()) {
                return;
            }
            LivingEntity picked = target.entity();
            Vec3 at = target.args().point("at");
            LivingEntity victim = picked;
            Group task = null;
            if (victim == null && at != null) {
                double range = CLICK_SEARCH_RANGE;
                double nearestDistance = Double.POSITIVE_INFINITY;
                double battleDistance = Double.POSITIVE_INFINITY;
                LivingEntity battleTarget = null;
                for (LivingEntity enemy : casters.level().getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(range))) {
                    double distance = enemy.distanceToSqr(at);
                    if (distance > range * range || distance >= battleDistance
                            || casters.all().stream().noneMatch(npc -> Fight.isEnemy(npc, enemy))) {
                        continue;
                    }
                    if (distance < nearestDistance) {
                        nearestDistance = distance;
                        victim = enemy;
                    }
                    Group existing = attackTask(casters, enemy);
                    if (existing != null) {
                        battleDistance = distance;
                        battleTarget = enemy;
                        task = existing;
                    }
                }
                if (battleTarget != null) {
                    victim = battleTarget;
                }
                if (victim == null) {
                    casters.fail("fail.gdynworld.no_enemy_near_aim");
                    return;
                }
            }
            if (victim == null || !victim.isAlive() || victim.isRemoved()) {
                return;
            }

            LivingEntity enemy = victim;
            List<GdynNpc> attackers = casters.all().stream()
                    .filter(npc -> npc != enemy && (picked != null || Fight.isEnemy(npc, enemy))).toList();
            if (attackers.isEmpty()) {
                return;
            }
            if (task == null && picked != null) {
                task = attackTask(casters, enemy);
            }
            if (task == null) {
                task = casters.create(Groups.attack(enemy));   // 普通攻击任务建好时自己登记目标
            }
            casters.join(task, attackers);
        }

        /** 以这个敌人为目标的普通攻击任务（目标索引查，只读这个敌人自己的桶）。 */
        private static Group attackTask(Casters<GdynNpc> casters, LivingEntity enemy) {
            for (Group t : com.gaodynasty.gdynworld.api.script.Targets.groups(enemy)) {
                if (t.key.kind().equals(Groups.ATTACK)) {
                    return t;
                }
            }
            return null;
        }
    }

    // ---- 巡逻：在自己现在（排队时是队尾那一站）和点之间来回 ----

    @Effect(button = false, work = Work.PATROL)
    public static class Patrol extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().point("at");
        }

        @Override
        public void cast(SkillTarget target) {
            var casters = target.participants(GdynNpc.class);
            if (casters.isEmpty()) {
                return;
            }
            Vec3 at = target.currentPos();
            boolean queued = casters.command().enqueue() != com.gaodynasty.gdynworld.api.script.Command.Enqueue.REPLACE;
            Map<java.util.UUID, List<Vec3>> routes = new HashMap<>();
            for (GdynNpc npc : casters.all()) {
                var planned = npc.plannedTasks();
                BlockPos last = queued && !planned.isEmpty() ? planned.get(planned.size() - 1).where() : null;
                routes.put(npc.getUUID(), List.of(last != null ? Vec3.atBottomCenterOf(last) : npc.position(), at));
            }
            casters.join(casters.create(Groups.simple("lordera:patrol", new Object(),
                    npc -> new PatrolTask(routes.getOrDefault(npc.getUUID(), List.of(npc.position(), at))))), casters.all());
        }
    }

    // ---- 挖掘：两个方块坐标（单击时两个相同） ----

    @Effect(button = false, work = Work.MINE, tags = SkillTags.UTILITY)
    public static class Dig extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().points("from", "to");
        }

        @Override
        public void cast(SkillTarget target) {
            var casters = target.participants(GdynNpc.class);
            if (casters.isEmpty()) {
                return;
            }
            var level = casters.level();
            BlockPos from = BlockPos.containing(target.args().point("from"));
            BlockPos to = BlockPos.containing(target.args().point("to"));
            if (casters.player() != null && Vec3.atCenterOf(from).distanceTo(casters.player().position()) > NpcCommands.COMMAND_RANGE) {
                return;
            }
            BoundingBox box = BoundingBox.fromCorners(from, to);
            if ((long) box.getXSpan() * box.getYSpan() * box.getZSpan() > NpcCommands.MAX_DIG_VOLUME) {
                casters.fail("message.gdynworld.dig_too_big", NpcCommands.MAX_DIG_VOLUME);
                return;
            }
            // 同一区域再提交一次：复用那个工地
            DigOrder same = casters.groups(DigOrder.class, d -> box.equals(d.box())).stream().findFirst().orElse(null);
            if (same != null) {
                casters.join(same, casters.all());
                return;
            }
            // 普通挖掘和附属提供的挖掘类工地共用占用表。
            List<Group> sites = casters.groups(Group.class, t -> t instanceof WorkSite site && site.kind() == WorkSite.Kind.DIG);
            Map<BlockPos, Group> claimed = new HashMap<>();
            for (Group task : sites) {
                for (BlockPos pos : ((WorkSite) task).remaining()) {
                    if (box.isInside(pos)) claimed.putIfAbsent(pos, task);
                }
            }
            // 单击已有工地就加入；部分重叠时只挖未认领的方块。
            if (from.equals(to) && claimed.containsKey(from)) {
                casters.join(claimed.get(from), casters.all());
                return;
            }
            List<BlockPos> blocks = new ArrayList<>();
            Map<Group, Integer> overlap = new java.util.LinkedHashMap<>();
            for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
                if (!level.isLoaded(pos) || !DigOrder.breakable(level, pos)) {
                    continue;
                }
                Group owner = claimed.get(pos);
                if (owner != null) {
                    overlap.merge(owner, 1, Integer::sum);
                } else {
                    blocks.add(pos.immutable());
                }
            }
            if (blocks.isEmpty()) {
                Group most = overlap.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
                if (most != null) {
                    casters.join(most, casters.all());
                } else {
                    casters.fail("fail.gdynworld.dig_nothing");
                }
                return;
            }
            casters.join(casters.add(new DigOrder(level, blocks, box)), casters.all());
        }
    }

    // ---- 快速建造：形状 + 两个点 + 高度 + 材料（不填就用这批人背包里最多的方块） ----

    @Effect(button = false, work = Work.BUILD, tags = SkillTags.UTILITY)
    public static class QuickBuild extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            Select shape = Select.mode("shape");
            for (var s : com.gaodynasty.gdynworld.internal.npc.task.QuickBuild.Shape.values()) {
                shape.branch(s.name());
            }
            return SelectionSpec.root().then(shape).points("from", "to")
                    .value("height").then(Select.value("material").optional());
        }

        @Override
        public void cast(SkillTarget target) {
            var casters = target.participants(GdynNpc.class);
            if (casters.isEmpty()) {
                return;
            }
            var level = casters.level();
            var args = target.args();
            var shape = com.gaodynasty.gdynworld.internal.npc.task.QuickBuild.Shape.valueOf(args.string("shape"));
            BlockPos from = BlockPos.containing(args.point("from"));
            BlockPos to = BlockPos.containing(args.point("to"));
            int height;
            try {
                height = Integer.parseInt(args.string("height"));
            } catch (NumberFormatException e) {
                height = 1;
            }
            BlockItem material = material(args.has("material") ? args.string("material") : "", casters.all());
            if (material == null) {
                casters.fail("message.gdynworld.build_no_material");
                return;
            }
            BlockState state = material.getBlock().defaultBlockState();
            Map<BlockPos, BlockState> cells = new LinkedHashMap<>();
            for (BlockPos pos : com.gaodynasty.gdynworld.internal.npc.task.QuickBuild.cells(shape, from, to, height)) {
                if (level.isLoaded(pos) && level.getBlockState(pos).canBeReplaced()) {
                    cells.put(pos, state);
                }
            }
            if (cells.isEmpty()) {
                casters.fail("fail.gdynworld.build_nothing");
                return;
            }
            casters.join(casters.add(new BuildOrder(level, cells)), casters.all());
        }

        /** 指定的方块物品，或者这批人背包里最多的方块。 */
        private static BlockItem material(String requested, List<GdynNpc> npcs) {
            if (!requested.isEmpty()) {
                ResourceLocation id = ResourceLocation.tryParse(requested);
                if (id != null && BuiltInRegistries.ITEM.get(id) instanceof BlockItem item) {
                    return item;
                }
            }
            Map<Item, Integer> counts = new HashMap<>();
            for (GdynNpc npc : npcs) {
                for (int i = 0; i < npc.backpack().getSlots(); i++) {
                    ItemStack stack = npc.backpack().getStackInSlot(i);
                    if (stack.getItem() instanceof BlockItem) {
                        counts.merge(stack.getItem(), stack.getCount(), Integer::sum);
                    }
                }
            }
            return counts.entrySet().stream().max(Map.Entry.comparingByValue()).map(e -> (BlockItem) e.getKey()).orElse(null);
        }
    }

    // ---- 客户端：挖掘的红框（拖拽预览、点着的方块、提交后的工地） ----

    public static class Client extends ClientScript {
        private static final int RED = 0xFFFF594D, SITE = 0xC8FF594D, SITE_HOT = 0xFFFFD24D;

        /** 输入手势绑到这些技能（没有这个脚本时，右键移动、Ctrl 挖掘这些输入都没有反应）。 */
        @Override
        public void init() {
            // 底部工具栏：左边是视图和窗口，右边是说明书（动作由引擎登记，放哪、什么图标由这里定）
            var L = com.gaodynasty.gdynworld.api.script.client.ClientUi.Side.LEFT;
            com.gaodynasty.gdynworld.api.script.client.ClientUi.toolbar("core:top_down", L, 0, "lordera:top_down",
                    net.minecraft.network.chat.Component.translatable("gui.gdynworld.control.top_down.tooltip"), "lordera:top_down");
            com.gaodynasty.gdynworld.api.script.client.ClientUi.toolbar("core:units", L, 10, "lordera:units",
                    net.minecraft.network.chat.Component.translatable("gui.gdynworld.toolbar.units"), "lordera:units_window");
            com.gaodynasty.gdynworld.api.script.client.ClientUi.toolbar("core:inventory", L, 20, "lordera:inventory",
                    net.minecraft.network.chat.Component.translatable("gui.gdynworld.toolbar.inventory"), "lordera:inventory");
            com.gaodynasty.gdynworld.api.script.client.ClientUi.toolbar("core:buildings", L, 30, "lordera:buildings",
                    net.minecraft.network.chat.Component.translatable("gui.gdynworld.toolbar.buildings"), "lordera:buildings");
            com.gaodynasty.gdynworld.api.script.client.ClientUi.toolbar("core:chunks", L, 40, "lordera:chunks",
                    net.minecraft.network.chat.Component.translatable("gui.gdynworld.toolbar.chunks"), "lordera:chunks");
            // 单位面板的命令格：选 NPC 时、选建筑时各一组（技能按钮排在它们后面）。不放技能，只绑界面动作
            var U = com.gaodynasty.gdynworld.api.script.client.ClientUi.For.UNITS;
            var B = com.gaodynasty.gdynworld.api.script.client.ClientUi.For.BUILDINGS;
            String[][] unitCmds = {
                    {"core:move", "lordera:move", "move"}, {"core:stop", "lordera:stop", "stop"}, {"core:attack", "lordera:attack", "attack"},
                    {"core:hold", "lordera:hold", "hold"}, {"core:dig", "lordera:dig", "dig"}, {"core:build", "lordera:build", "build"},
                    {"core:buildings", "lordera:buildings", "buildings"}, {"core:detail", "lordera:detail", "detail"}};
            for (int i = 0; i < unitCmds.length; i++) {
                com.gaodynasty.gdynworld.api.script.client.ClientUi.command(unitCmds[i][0], U, i * 10, "lordera:" + unitCmds[i][2],
                        net.minecraft.network.chat.Component.translatable("gui.gdynworld.command." + unitCmds[i][2]), unitCmds[i][1]);
            }
            com.gaodynasty.gdynworld.api.script.client.ClientUi.command("core:building_detail", B, 0, "lordera:inventory",
                    net.minecraft.network.chat.Component.translatable("gui.gdynworld.command.building_detail"), "lordera:building_detail");
            com.gaodynasty.gdynworld.api.script.client.ClientUi.command("core:evict_all", B, 10, "lordera:units",
                    net.minecraft.network.chat.Component.translatable("gui.gdynworld.command.evict_all"), "lordera:evict_all");
            com.gaodynasty.gdynworld.api.script.client.ClientUi.command("core:demolish", B, 20, "lordera:dig",
                    net.minecraft.network.chat.Component.translatable("gui.gdynworld.command.demolish"), "lordera:demolish");
            com.gaodynasty.gdynworld.api.script.client.ClientUi.command("core:abandon", B, 30, "lordera:stop",
                    net.minecraft.network.chat.Component.translatable("gui.gdynworld.command.abandon"), "lordera:abandon");
            com.gaodynasty.gdynworld.api.script.client.ClientUi.toolbar("core:client_scripts", com.gaodynasty.gdynworld.api.script.client.ClientUi.Side.RIGHT, 10,
                    "lordera:build", net.minecraft.network.chat.Component.translatable("gui.gdynworld.client_scripts.title"), "lordera:client_scripts");
            com.gaodynasty.gdynworld.api.script.client.ClientUi.toolbar("core:manual", com.gaodynasty.gdynworld.api.script.client.ClientUi.Side.RIGHT, 0,
                    "lordera:help", net.minecraft.network.chat.Component.translatable("manual.gdynworld.help"), "lordera:manual");
            // 阵营标记下方的持续状态：生命低于三分之一画一颗心
            com.gaodynasty.gdynworld.api.script.client.NpcBadges.status("core:low_health", npc -> npc.getHealth() < npc.getMaxHealth() / 3
                    ? com.gaodynasty.gdynworld.api.script.client.NpcBadges.Icon.sprite(ResourceLocation.withDefaultNamespace("hud/heart/full")) : null);
            ClientInputs.bind(ClientInputs.Gesture.MOVE, "BasicCommands.Move", "at");
            ClientInputs.bindWith(ClientInputs.Gesture.CLEAR_MOVE, new String[] {CLEAR}, "BasicCommands.Move", "at");
            // 命令修饰槽（默认小键盘 0～3）：0 攻击移动，1 清路，2 游泳
            ClientInputs.modifier(0, ATTACK_MOVE);
            ClientInputs.modifier(1, CLEAR);
            ClientInputs.modifier(2, SWIM);
            // 目标点样式：清路是绿色空心三角，攻击移动是红色菱形，游泳是蓝色圆圈（普通移动是方框）
            ClientInputs.marker(ATTACK_MOVE, ClientInputs.MarkerShape.DIAMOND, 0xFF453A);
            ClientInputs.marker(CLEAR, ClientInputs.MarkerShape.TRIANGLE, 0x64FF8C);
            ClientInputs.marker(SWIM, ClientInputs.MarkerShape.CIRCLE, 0x4DB8FF);
            // NPC 复制库（OP）：工具栏右边一个按钮，图标是复制法杖
            com.gaodynasty.gdynworld.api.script.client.ClientUi.toolbar("core:npc_library", com.gaodynasty.gdynworld.api.script.client.ClientUi.Side.RIGHT, 5,
                    new net.minecraft.world.item.ItemStack(com.gaodynasty.gdynworld.internal.registry.GdynItems.NPC_COPY_WAND.get()),
                    net.minecraft.network.chat.Component.translatable("npc_library.gdynworld.title"),
                    () -> com.gaodynasty.gdynworld.api.script.client.ClientUi.run("lordera:npc_library"), () -> false);
            // 入队：单按过插队首键（F）就插到队首，优先级最高；否则 Shift（或多步模式）排到队尾；都没有就替换
            ClientInputs.enqueueRule(in -> in.front() ? Command.Enqueue.FRONT
                    : in.shift() || in.multiStep() ? Command.Enqueue.APPEND : Command.Enqueue.REPLACE);
            ClientInputs.bind(ClientInputs.Gesture.ATTACK, "BasicCommands.Attack", "target", "at");
            ClientInputs.bind(ClientInputs.Gesture.PATROL, "BasicCommands.Patrol", "at");
            ClientInputs.bind(ClientInputs.Gesture.DESTROY_BOX, "BasicCommands.Dig", "from", "to");
            ClientInputs.bind(ClientInputs.Gesture.QUICK_BUILD, "BasicCommands.QuickBuild", "shape", "from", "to", "height", "material");
        }

        /**
         * 下一个命令怎么提交，画成工具栏左上方的一排：小球是 Shift（排到队尾：按着 Shift 或多步模式开着时一闪一闪的红，不然是暗的空心），
         * 后面是插队首的 F 和生效中的命令修饰槽号（黄色，没有背景）。
         */
        @Override
        public void renderHud(net.minecraft.client.gui.GuiGraphics g, float partialTick) {
            if (!ClientView.controlling()) {
                return;
            }
            var font = net.minecraft.client.Minecraft.getInstance().font;
            int top = ClientView.toolbarTop() - 10;
            if (ClientView.queueing()) {
                float pulse = 0.65F + 0.35F * net.minecraft.util.Mth.sin(net.minecraft.Util.getMillis() / 180.0F);
                int a = (int) (pulse * 255) << 24;
                g.fill(4, top + 2, 9, top + 7, a | 0xFF453A);
                g.fill(5, top + 1, 8, top + 8, a | 0xFF453A);
                g.fill(3, top + 3, 10, top + 6, a | 0xFF453A);
            } else {
                g.fill(5, top + 1, 8, top + 2, 0xFF1D1B22);
                g.fill(5, top + 7, 8, top + 8, 0xFF1D1B22);
                g.fill(3, top + 3, 4, top + 6, 0xFF1D1B22);
                g.fill(9, top + 3, 10, top + 6, 0xFF1D1B22);
                g.fill(4, top + 2, 5, top + 3, 0xFF1D1B22);
                g.fill(8, top + 2, 9, top + 3, 0xFF1D1B22);
                g.fill(4, top + 6, 5, top + 7, 0xFF1D1B22);
                g.fill(8, top + 6, 9, top + 7, 0xFF1D1B22);
            }
            int x = 13;
            if (ClientView.frontArmed()) {
                g.drawString(font, "F", x, top + 1, 0xFF64D2FF, true);
                x += font.width("F") + 3;
            }
            for (int slot : ClientView.activeModifierSlots()) {
                String digit = String.valueOf(slot);
                g.drawString(font, digit, x, top + 1, 0xFFFFD23F, true);
                x += font.width(digit) + 3;
            }
            // 位置告警：不在屏幕里的贴着屏幕边缘画（朝着它的方向），在屏幕里的画在那个位置；重复的写次数
            int w = g.guiWidth(), h = g.guiHeight();
            for (ClientView.Alert a : ClientView.alerts()) {
                double[] s = ClientView.toScreen(a.pos());
                double sx = s != null ? s[0] : w / 2.0, sy = s != null ? s[1] : h - 40.0;
                boolean off = s == null || sx < 8 || sy < 8 || sx > w - 8 || sy > h - 40;
                int ax = (int) Math.max(8, Math.min(w - 8, sx)), ay = (int) Math.max(8, Math.min(h - 40, sy));
                g.fill(ax - 3, ay - 3, ax + 4, ay + 4, 0xFF000000);
                g.fill(ax - 2, ay - 2, ax + 3, ay + 3, a.color());
                var label = a.count() > 1 ? a.text().copy().append(" ×" + a.count()) : a.text();
                int tx = Math.max(2, Math.min(w - font.width(label) - 2, ax - font.width(label) / 2));
                g.drawString(font, label, tx, off && ay > h / 2 ? ay - 12 : ay + 6, a.color(), true);
            }
        }

        @Override
        public void renderWorld(WorldDraw draw) {
            if (!ClientView.controlling()) {
                return;
            }
            // 已经提交的工地：读服务端同步的任务 ID、方块。挖掘红框，快速建造蓝框（建筑的工地画成虚影，只在指着时描边）
            for (ClientView.Site site : ClientView.sites()) {
                boolean hot = site.id().equals(ClientView.hoveredSite());
                boolean build = !site.kind().equals(DigOrder.KIND);
                if (build && site.building().isPresent() && !hot) {
                    continue;
                }
                int color = build ? (hot ? 0xF24DA6FF : 0x734DA6FF) : hot ? SITE_HOT : SITE;
                if (site.blocks().size() <= 512) {
                    for (BlockPos pos : site.blocks()) {
                        draw.lineBox(new AABB(pos).inflate(0.005), color);
                    }
                } else {
                    draw.lineBox(ClientView.bounds(site.blocks()).inflate(0.01), color);
                }
            }
            // 正在拖的框、光标下的方块：客户端当前的两个方块坐标
            BoundingBox dragging = ClientView.digDrag();
            if (dragging != null) {
                AABB box = AABB.of(dragging).inflate(0.01);
                draw.lineBox(box, RED);
                draw.xrayLineBox(box, 0x73FF594D);   // 挖到地下的部分隔着地形也看得到
                draw.fillBox(box, 0x22FF594D);
            }
            BlockPos hovered = ClientView.digHover();
            if (hovered != null) {
                draw.lineBox(new AABB(hovered).inflate(0.01), RED);
            }
        }
    }
}
