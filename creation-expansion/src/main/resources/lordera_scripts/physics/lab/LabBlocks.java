package creation.physics.lab;

import com.gaodynasty.gdynworld.api.physics.AirRoom;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.Vec3;

/**
 * 物理实验方块，{@code /lordera give @s lab:ruler} 这样拿。性质都是用公开接口配的，照着改就能做自己的材料。
 * <ul>
 *   <li>{@code lab:ruler} 塑料尺：很容易弯，松手弹回来接着晃。</li>
 *   <li>{@code lab:brittle} 脆玻璃：一点不弯，一碰就碎。</li>
 *   <li>{@code lab:slick} 超滑块、{@code lab:rubber} 橡胶块：拿来做斜坡，看多陡才滑。</li>
 *   <li>{@code lab:airbag} 气囊：软、不弹，撞上去稳稳停住。</li>
 *   <li>{@code lab:thermo} 感温块：从蓝到红显示自己多热，越热红石信号越强。</li>
 *   <li>{@code lab:gauge} 舱压表：贴在密封舱的墙上，右键看气压、温度、氧气，红石信号跟着气压走。</li>
 * </ul>
 * 发电机在机械箱里（{@code demo/machines/Dynamo}）。
 */
@Script(defaultOn = true)
public final class LabBlocks extends RuleScript {
    static final ScriptBlock RULER = ScriptBlock.define("lab:ruler").cube("minecraft:block/light_blue_stained_glass").translucent().hardness(0.5F).sound("bamboo");
    static final ScriptBlock BRITTLE = ScriptBlock.define("lab:brittle").cube("minecraft:block/white_stained_glass").translucent().hardness(0.05F).sound("glass").drops(s -> java.util.List.of());
    static final ScriptBlock SLICK = ScriptBlock.define("lab:slick").cube("minecraft:block/white_concrete").hardness(1).sound("stone");
    static final ScriptBlock RUBBER = ScriptBlock.define("lab:rubber").cube("minecraft:block/black_concrete").hardness(0.6F).sound("wool");
    static final ScriptBlock AIRBAG = ScriptBlock.define("lab:airbag").cube("minecraft:block/white_wool").hardness(0.3F).sound("wool");

    private static final String[] COLORS = {"blue", "cyan", "lime", "yellow", "orange", "red", "magenta", "white"};
    /** 每一档从多少度起。 */
    private static final double[] STEPS = {-300, 40, 80, 150, 300, 500, 750, 1000};
    static final ScriptBlock THERMO = thermo();

    static final ScriptBlock GAUGE = gauge();

    private static ScriptBlock thermo() {
        var b = ScriptBlock.define("lab:thermo").cube("minecraft:block/blue_concrete").hardness(1).sound("stone").onTick(10, (state, level, pos, data) -> {
            double t = Heat.get(level, pos);
            int i = STEPS.length - 1;
            while (t < STEPS[i]) i--;
            if (ScriptBlock.stageOf(state) != i) ScriptBlock.setStage(level, pos, i);
        });
        for (int i = 1; i < COLORS.length; i++) {
            int k = i;
            b.stage(i, s -> {
                s.cube("minecraft:block/" + COLORS[k] + "_concrete").signal(k * 2);
                if (k > 4) s.emissive().light(k * 2);
            });
        }
        return b;
    }

    private static ScriptBlock gauge() {
        var b = ScriptBlock.define("lab:gauge").cube("minecraft:block/observer_side").hardness(1).sound("copper").onUse((state, level, pos, player, hit) -> {
            if (level instanceof ServerLevel s) {
                AirRoom r = room(s, pos);
                player.displayClientMessage(r == null ? Component.translatable("message.lab.gauge.none") : Component.translatable("message.lab.gauge",
                        String.format("%.2f", r.pressure()), Math.round(r.temperature()), Math.round(r.oxygen() * 100)), true);
            }
            return InteractionResult.SUCCESS;
        }).onTick(10, (state, level, pos, data) -> {
            AirRoom r = room(level, pos);
            int i = r == null ? 0 : (int) Math.clamp(Math.round(r.pressure() * 3), 0, 15);
            if (ScriptBlock.stageOf(state) != i) ScriptBlock.setStage(level, pos, i);
        });
        for (int i = 1; i < 16; i++) {
            int k = i;
            b.stage(i, s -> s.cube("minecraft:block/observer_side").signal(k));
        }
        return b;
    }

    /** 挨着这一格的密封舱。 */
    private static AirRoom room(ServerLevel level, BlockPos pos) {
        BlockPiece p = BlockPiece.of(level, pos);
        if (p == null) return null;
        for (AirRoom r : p.body().rooms()) if (r.sealed()) for (Direction d : Direction.values()) if (r.contains(p.world(p.cell(pos.relative(d))))) return r;
        return null;
    }

    @Override public void onAttach(MinecraftServer server) {
        Bodies.blockBend(this, RULER.block(), 14);
        Bodies.blockSet(this, RULER.block(), 0);
        Bodies.blockWeight(this, RULER.block(), 0.3);
        Bodies.blockBend(this, BRITTLE.block(), 0.1);
        Bodies.surface(this, SLICK.block(), 0.015, 0);
        Bodies.surface(this, RUBBER.block(), 1.5, 0.3);
        Bodies.surface(this, AIRBAG.block(), 0.9, 0);
        Bodies.blockWeight(this, AIRBAG.block(), 0.05);
        Bodies.blockBend(this, AIRBAG.block(), 6);
    }
}
