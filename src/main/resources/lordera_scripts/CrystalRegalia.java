package core;

import com.gaodynasty.gdynworld.api.script.PlayerScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.api.script.client.ClientPlayerModels;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** 多部位玩家模型示例。跟随原版骨骼，不占用装备栏。 */
@Script(defaultOn = false)
public class CrystalRegalia extends PlayerScript {
    private static final String MODEL = "gdynworld:crystal_regalia";

    @Override
    public String bodyModel() { return MODEL; }

    private static final ScriptModel CROWN = ScriptModel.define("gdynworld:crystal_crown")
            .texture("minecraft:block/amethyst_block")
            .attach(ScriptModel.Bone.HEAD).offset(0, -9, -4);

    @Override
    public java.util.List<ScriptModel> models() { return java.util.List.of(CROWN); }

    public static class Client extends ClientScript {
        @Override
        public void init() {
            ClientPlayerModels.register(MODEL, f -> {
                var m = f.model();
                f.part(m.head, () -> {
                    box(f, Blocks.GOLD_BLOCK, 0, -8.5f, 0, 9.5f, 1, 9.5f);
                });
                f.part(m.body, () -> {
                    box(f, Blocks.GOLD_BLOCK, 0, 3, -2.7f, 3, 3, 1);
                    box(f, Blocks.AMETHYST_BLOCK, 0, 3, -3.4f, 2, 2, 1);
                });
                f.part(m.leftArm, () -> shoulder(f, 1));
                f.part(m.rightArm, () -> shoulder(f, -1));
            });
        }

        private static void shoulder(ClientPlayerModels.Frame f, int side) {
            box(f, Blocks.GOLD_BLOCK, side, -2.5f, 0, 5, 1, 6);
            box(f, Blocks.AMETHYST_BLOCK, side * 2, -3.5f, 0, 3, 1.5f, 4);
        }

        private static void box(ClientPlayerModels.Frame f, Block block, float x, float y, float z,
                                float width, float height, float depth) {
            var pose = f.pose();
            pose.pushPose();
            try {
                pose.translate(x / 16, y / 16, z / 16);
                pose.scale(width / 16, -height / 16, -depth / 16);
                pose.translate(-0.5, -0.5, -0.5);
                net.minecraft.client.Minecraft.getInstance().getBlockRenderer().renderSingleBlock(
                        block.defaultBlockState(), pose, f.buffers(), f.light(),
                        net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
            } finally { pose.popPose(); }
        }
    }
}
