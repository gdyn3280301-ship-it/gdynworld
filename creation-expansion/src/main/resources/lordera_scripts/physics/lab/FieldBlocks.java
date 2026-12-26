package creation.physics.lab;

import com.gaodynasty.gdynworld.api.physics.Gravity;
import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.physics.Magnets;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 磁铁和引力方块，地上、船上都能放，{@code /lordera give @s lab:magnet} 这样拿。要在服务端设置「拟真」里打开「磁力」「引力源」。
 * <ul>
 *   <li>{@code lab:magnet} 永磁铁：红的是 N 极，蓝的是 S 极。右键点哪面，N 极就朝哪面。烧到七百七十度以上就废了。</li>
 *   <li>{@code lab:electromagnet} 电磁铁：通红石才有磁性，信号越强吸得越紧，自己会慢慢变热。换方向同上，换了就是反接。</li>
 *   <li>{@code lab:gravity_core} 引力核心：右键换往里拉、往外推、关。</li>
 *   <li>{@code lab:gravity_plate} 重力板：上面 17×9×17 的范围都往板子这边落，装在船上船怎么歪都一样。右键换正常、月球、失重。</li>
 * </ul>
 */
@Script(defaultOn = true)
public final class FieldBlocks extends RuleScript {
    private static final Direction[] WAYS = {Direction.UP, Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
    private static final int DEAD = 6;

    static final ScriptBlock MAGNET = magnet();
    static final ScriptBlock ELECTROMAGNET = electromagnet();
    static final ScriptBlock CORE = core();
    static final ScriptBlock PLATE = plate();

    private static String model(String name, int way) {
        return "lordera_creation.builtin:blocks/" + name + "_" + WAYS[way].getName();
    }

    private static Vec3 way(int i, double size) {
        return Vec3.atLowerCornerOf(WAYS[i].getNormal()).scale(size);
    }

    private static int index(Direction d) {
        for (int i = 0; i < WAYS.length; i++) if (WAYS[i] == d) return i;
        return 0;
    }

    private static void warn(Level level, Player p, PhysicsRule rule, String key) {
        if (!level.isClientSide && !rule.on()) p.displayClientMessage(Component.translatable(key), true);
    }

    private static ScriptBlock magnet() {
        var b = ScriptBlock.define("lab:magnet").model(model("magnet", 0)).hardness(3).sound("metal").tool("pickaxe").onTick(4, (state, level, pos, data) -> {
            int s = ScriptBlock.stageOf(state);
            if (s == DEAD) return;
            if (Heat.get(level, pos) > 770) ScriptBlock.setStage(level, pos, DEAD);
            else Magnets.hold(level, pos, way(s, 12), 8, 7);
        }).onUse((state, level, pos, player, hit) -> {
            if (ScriptBlock.stageOf(state) == DEAD) return InteractionResult.PASS;
            if (level instanceof ServerLevel l) {
                int s = index(hit.getDirection());
                ScriptBlock.setStage(l, pos, s);
                Magnets.hold(l, pos, way(s, 12), 8, 7);
            }
            warn(level, player, PhysicsRule.MAGNETS, "message.lab.magnet.off");
            return InteractionResult.SUCCESS;
        });
        for (int i = 1; i < WAYS.length; i++) {
            int k = i;
            b.stage(i, s -> s.model(model("magnet", k)));
        }
        return b.stage(DEAD, s -> s.cube("minecraft:block/iron_block"));
    }

    /** 状态 0～5 没通电，6～11 通着电。 */
    private static ScriptBlock electromagnet() {
        var b = ScriptBlock.define("lab:electromagnet").model(model("electromagnet", 0)).hardness(3).sound("copper").tool("pickaxe").onTick(2, (state, level, pos, data) -> {
            int s = ScriptBlock.stageOf(state), power = level.getBestNeighborSignal(pos), now = s % 6 + (power > 0 ? 6 : 0);
            if (now != s) ScriptBlock.setStage(level, pos, now);
            Magnets.hold(level, pos, way(s % 6, power * 2), 12, 5);
            if (power > 0 && PhysicsRule.MAGNETS.on()) Heat.add(level, pos, power);
        }).onUse((state, level, pos, player, hit) -> {
            if (!level.isClientSide) ScriptBlock.setStage(level, pos, index(hit.getDirection()) + ScriptBlock.stageOf(state) / 6 * 6);
            warn(level, player, PhysicsRule.MAGNETS, "message.lab.magnet.off");
            return InteractionResult.SUCCESS;
        });
        for (int i = 1; i < 12; i++) {
            int k = i;
            b.stage(i, s -> s.model(model("electromagnet", k % 6)).emissive(k >= 6).light(k >= 6 ? 6 : 0));
        }
        return b;
    }

    private static ScriptBlock core() {
        return ScriptBlock.define("lab:gravity_core").cube("minecraft:block/obsidian").hardness(3).sound("stone").tool("pickaxe").onTick(10, (state, level, pos, data) -> {
            int s = ScriptBlock.stageOf(state);
            if (s > 0) Gravity.hold(level, pos, new Gravity.Well(s == 1 ? 1.5 : -1.5, 4, 24), 15);
        }).onUse((state, level, pos, player, hit) -> cycle(state, level, pos, player, "message.lab.gravity_core."))
                .stage(1, s -> s.cube("minecraft:block/crying_obsidian").emissive().light(8))
                .stage(2, s -> s.cube("minecraft:block/magma").emissive().light(8));
    }

    private static final double[] PULL = {1, 0.16, 0};

    private static ScriptBlock plate() {
        return ScriptBlock.define("lab:gravity_plate").cube("minecraft:block/lodestone_top", "minecraft:block/polished_deepslate", "minecraft:block/polished_deepslate").hardness(3).sound("metal").tool("pickaxe").onTick(10, (state, level, pos, data) ->
                Gravity.hold(level, pos, new Gravity.Zone(new AABB(-8.5, -0.5, -8.5, 8.5, 8.5, 8.5), new Vec3(0, -PULL[ScriptBlock.stageOf(state)], 0)), 15)
        ).onUse((state, level, pos, player, hit) -> cycle(state, level, pos, player, "message.lab.gravity_plate."))
                .stage(1, s -> s.cube("minecraft:block/chiseled_quartz_block_top", "minecraft:block/polished_deepslate", "minecraft:block/polished_deepslate"))
                .stage(2, s -> s.cube("minecraft:block/end_stone_bricks", "minecraft:block/polished_deepslate", "minecraft:block/polished_deepslate"));
    }

    private static InteractionResult cycle(net.minecraft.world.level.block.state.BlockState state, Level level, BlockPos pos, Player player, String key) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        int next = (ScriptBlock.stageOf(state) + 1) % 3;
        ScriptBlock.setStage(level, pos, next);
        player.displayClientMessage(Component.translatable(PhysicsRule.GRAVITY.on() ? key + next : "message.lab.gravity.off"), true);
        return InteractionResult.SUCCESS;
    }
}
