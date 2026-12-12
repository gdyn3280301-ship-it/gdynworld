package core;

import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Properties;
import com.gaodynasty.gdynworld.api.script.Role;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Select;
import com.gaodynasty.gdynworld.api.script.SelectionSpec;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.internal.network.SelectUnitsPayload;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientView;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingStorage;
import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.BuildingTypes;
import com.gaodynasty.gdynworld.internal.building.Housing;
import com.gaodynasty.gdynworld.internal.building.Interactions;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.EnterBuildingTask;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Map;

/**
 * 核心内置脚本 core:BuildingBasics：每座建筑都有的交互（入住、存放、取出）。交互和别的技能一样写（{@code @Effect(interact = true)}：
 * 发动者是选中的 NPC，目标是这座建筑），所以附属可以用编译期改写、或者自己的脚本加 / 替换。优先级最低。
 */
@Script(defaultOn = true)
public class BuildingBasics extends BuildingScript {
    /** 有住房的建筑有一个「住户」职位，容量来自建筑类型。别的脚本可以加自己的职位（取并集）。 */
    @Override
    public List<Role> roles(BuildingInstance b) {
        if (b.level() == null) {
            return List.of();
        }
        BuildingType type = BuildingTypes.get(b.level().getServer()).get(b.typeId());
        return type != null && type.housing() > 0 ? List.of(Role.of(Role.RESIDENT, type.housing())) : List.of();
    }

    /**
     * 入住：选项节点按建筑的职位列出（菜单里每个职位一项，写「已有/容量」），执行的人走到门口、到了再看那个职位还有没有空位。
     * 根节点的 {@code ownerCheck} 判断这座建筑（交互的根节点条件都是对提供它的建筑）。
     */
    @Effect(interact = true, color = 0xFF8BE08B, order = -10)
    public static class Enter extends Skill<BuildingInstance> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().ownerCheck(Enter::checkRoom)
                    .then(Select.option("role").from(Enter::roleOptions));
        }

        static List<Select.Option> roleOptions(BuildingInstance b) {
            if (b.level() == null) {
                return List.of();
            }
            List<Select.Option> out = new java.util.ArrayList<>();
            for (Role role : com.gaodynasty.gdynworld.internal.script.ScriptRuntime.roles(b.level(), b)) {
                int have = Housing.occupants(b, role.id());
                var o = Select.Option.of(role.id(), role.name()).detail(have + "/" + role.capacity()).color(role.color());
                out.add(have >= role.capacity() ? o.disabled("message.gdynworld.housing_full") : o);
            }
            return out;
        }

        private static Usable checkRoom(BuildingInstance b) {
            if (b.level() == null || Housing.capacity(b.level(), b) <= 0) {
                return Usable.hidden();
            }
            return Usable.when(Housing.hasRoom(b.level(), b), "message.gdynworld.housing_full");
        }

        @Override
        public Node task(SkillTarget target) {
            return new EnterBuildingTask(target.building().id(), target.args().string("role"));
        }
    }

    /** 存放背包物品：建筑有自己的普通容器时才出现。 */
    @Effect(interact = true, order = -5)
    public static class Deposit extends Skill<BuildingInstance> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().ownerCheck(BuildingBasics::hasStorage);
        }

        @Override
        public Node task(SkillTarget target) {
            if (!Properties.allows(target.building(), target.actor(GdynNpc.class), Properties.Access.Kind.DEPOSIT)) {
                return Properties.refused();
            }
            return Interactions.visit(target.building(), "depositing", Interactions::deposit);
        }
    }

    /** 取出物品：建筑有自己的普通容器时才出现。 */
    @Effect(interact = true, order = -4)
    public static class Withdraw extends Skill<BuildingInstance> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().ownerCheck(BuildingBasics::hasStorage);
        }

        @Override
        public Node task(SkillTarget target) {
            if (!Properties.allows(target.building(), target.actor(GdynNpc.class), Properties.Access.Kind.WITHDRAW)) {
                return Properties.refused();
            }
            return Interactions.visit(target.building(), "withdrawing", (n, b, storage) -> {
                boolean any = false;
                for (int i = 0; i < storage.getSlots() && !any; i++) {
                    any = !storage.getStackInSlot(i).isEmpty();
                }
                if (!any) {
                    n.fail("fail.gdynworld.storage_empty");
                } else if (Interactions.withdraw(n, b, storage, s -> true, Integer.MAX_VALUE) == 0) {
                    n.fail("fail.gdynworld.backpack_full");
                }
            });
        }
    }

    static Usable hasStorage(BuildingInstance b) {
        return b.level() != null && BuildingStorage.hasContainers(b.level(), b) && !Interactions.hasCustomStorage(b.typeId())
                ? Usable.ready() : Usable.hidden();
    }

    /**
     * 住户离屋（单人）：可改写的技能。不填 {@code resident} 就是全部出来（O 键、「全部出来」都调它）。
     * 出来的人马上选中；进屋前排着的命令会接着做（核心在出屋时放回）。
     * 换职位（右键住户头像）：填 {@code swap}，出来以后把「回这座建筑、换到下一个有空位的职位」插到队首。
     */
    @Effect(button = false)
    public static class Leave extends Skill<BuildingInstance> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().then(Select.value("resident").optional()).then(Select.value("swap").optional());
        }

        @Override
        public void cast(SkillTarget target) {
            var casters = target.participants(BuildingInstance.class);
            List<Integer> out = new java.util.ArrayList<>();
            for (BuildingInstance b : casters.all()) {
                if (target.args().has("resident")) {
                    int index;
                    try {
                        index = Integer.parseInt(target.args().string("resident"));
                    } catch (NumberFormatException e) {
                        continue;
                    }
                    if (index < 0 || index >= b.residents().size()) {
                        continue;
                    }
                    String was = Housing.roleOf(b.residents().get(index));
                    var e = Housing.evict(casters.level(), b, index);
                    if (e != null) {
                        out.add(e.getId());
                        if (target.args().has("swap") && e instanceof GdynNpc npc) {
                            String next = nextRole(casters.level(), b, was);
                            if (next != null) {
                                com.gaodynasty.gdynworld.api.script.Tasks.front(npc, new EnterBuildingTask(b.id(), next));   // 回同一座、换职位
                            }
                        }
                    }
                } else {
                    Housing.evictAll(casters.level(), b).forEach(e -> out.add(e.getId()));
                }
            }
            if (casters.player() != null && !out.isEmpty()) {
                SelectUnitsPayload.send(casters.player(), out);   // 请出来的人马上选中
            }
        }
    }

    /** 换职位：职位列表里排在 {@code was} 后面、有空位的第一个（转一圈；只有一个职位就是原来那个）。 */
    static String nextRole(net.minecraft.server.level.ServerLevel level, BuildingInstance b, String was) {
        List<Role> roles = com.gaodynasty.gdynworld.internal.script.ScriptRuntime.roles(level, b);
        int at = 0;
        for (int i = 0; i < roles.size(); i++) {
            if (roles.get(i).id().equals(was)) {
                at = i;
            }
        }
        for (int k = 1; k <= roles.size(); k++) {
            Role r = roles.get((at + k) % roles.size());
            if (Housing.occupants(b, r.id()) < r.capacity()) {
                return r.id();
            }
        }
        return null;
    }

    // ---- 客户端：建筑的虚影（正在摆放的新建筑；没建完 / 损坏的建筑缺的格位） ----

    public static class Client extends ClientScript {
        private static final double RANGE = 96.0;
        /** 能放：蓝；被挡住：红；缺的格位：淡蓝。高位是透明度。 */
        private static final int FREE = 0x788CCCFF, BLOCKED = 0x96FF4D4D, MISSING = 0x5A99D9FF;

        @Override
        public void renderWorld(WorldDraw draw) {
            if (!ClientView.controlling()) {
                return;
            }
            if (ClientView.placing()) {
                for (Map.Entry<BlockPos, BlockState> e : ClientView.placeCells().entrySet()) {
                    boolean free = ClientView.cellFree(e.getKey(), e.getValue());
                    if (free && ClientView.matches(ClientView.blockAt(e.getKey()), e.getValue())) {
                        continue;
                    }
                    if (!draw.ghostBlock(e.getKey(), e.getValue(), free ? FREE : BLOCKED)) {
                        return;
                    }
                }
            }
            for (var view : ClientView.buildings()) {
                if (view.completeness() >= 0.9999F || view.bounds().getCenter().getCenter().distanceTo(draw.camera()) > RANGE) {
                    continue;
                }
                for (Map.Entry<BlockPos, BlockState> e : ClientView.blueprintCells(view).entrySet()) {
                    BlockState current = ClientView.blockAt(e.getKey());
                    if (ClientView.matches(current, e.getValue()) || !current.canBeReplaced()) {
                        continue;
                    }
                    if (!draw.ghostBlock(e.getKey(), e.getValue(), MISSING)) {
                        return;
                    }
                }
            }
        }
    }
}
