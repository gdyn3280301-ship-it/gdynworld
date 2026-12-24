package core;

import com.gaodynasty.gdynworld.api.render.SceneLights;
import com.gaodynasty.gdynworld.api.render.SpatialData;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 会动的光：掉在地上的火把、玩家和生物手里拿的灯、着火的东西照亮周围。开不开光影都有。只是画面，不影响刷怪。
 * 每刻找一遍附近哪些东西在发光，每帧只更新位置。
 */
@Script(defaultOn = true)
public final class BasicGlow extends RuleScript {

    public static final class Client extends ClientScript {
        static final Param<Boolean> DROPPED = Param.bool("dropped", true).label("param.gdynworld.glow.dropped");
        static final Param<Boolean> HELD = Param.bool("held", true).label("param.gdynworld.glow.held");
        static final Param<Boolean> BURNING = Param.bool("burning", true).label("param.gdynworld.glow.burning");
        private static final double SIGHT = 48;
        private static final int FIRE = 0xFFB060;

        /** 哪个东西、亮度 0～15、什么颜色、离脚多高、往手那边偏多少。 */
        private record Lamp(Entity entity, float level, int color, double up, double side) {}

        private List<Lamp> lamps = List.of();

        @Override public void tick() {
            var mc = Minecraft.getInstance();
            if (mc.level == null || mc.player == null) {
                lamps = List.of();
                return;
            }
            List<Lamp> out = new ArrayList<>();
            Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
            for (Entity e : mc.level.entitiesForRendering()) {
                if (e.distanceToSqr(eye) > SIGHT * SIGHT || e.isSpectator()) continue;
                if (e instanceof ItemEntity item) {
                    if (DROPPED.get(this)) add(out, e, item.getItem(), 0.3, 0);
                } else if (e instanceof FallingBlockEntity f) {
                    if (DROPPED.get(this)) add(out, e, f.getBlockState(), 0.5, 0);
                } else if (e instanceof PrimedTnt) {
                    if (BURNING.get(this)) out.add(new Lamp(e, 6, FIRE, 1, 0));
                } else if (e instanceof LivingEntity l && HELD.get(this)) {
                    double right = l.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT ? 1 : -1, wide = l.getBbWidth() * 0.6;
                    add(out, e, l.getMainHandItem(), l.getBbHeight() * 0.75, right * wide);
                    add(out, e, l.getOffhandItem(), l.getBbHeight() * 0.75, -right * wide);
                }
                if (e.isOnFire() && BURNING.get(this)) out.add(new Lamp(e, 12, FIRE, e.getBbHeight() * 0.5, 0));
            }
            // 一堆火把掉在一起只算一盏，名额留给别处
            List<Lamp> kept = new ArrayList<>();
            next:
            for (Lamp l : out) {
                for (int i = 0; i < kept.size(); i++) {
                    Lamp k = kept.get(i);
                    if (k.entity != l.entity && l.entity instanceof ItemEntity && k.entity instanceof ItemEntity && k.entity.distanceToSqr(l.entity) < 4) {
                        if (l.level > k.level) kept.set(i, l);
                        continue next;
                    }
                }
                kept.add(l);
            }
            lamps = kept;
        }

        private static void add(List<Lamp> out, Entity e, ItemStack stack, double up, double side) {
            if (stack.isEmpty()) return;
            if (stack.is(Items.LAVA_BUCKET)) add(out, e, Blocks.LAVA.defaultBlockState(), up, side);
            else if (stack.getItem() instanceof BlockItem b) add(out, e, b.getBlock().defaultBlockState(), up, side);
        }

        private static void add(List<Lamp> out, Entity e, BlockState s, double up, double side) {
            int level = s.getLightEmission(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            if (level >= 3) out.add(new Lamp(e, level, SpatialData.glow(s), up, side));
        }

        @Override public void renderStage(WorldDraw.Stage stage, WorldDraw draw) {
            if (stage != WorldDraw.Stage.ENTITIES || lamps.isEmpty()) return;
            var mc = Minecraft.getInstance();
            var camera = mc.gameRenderer.getMainCamera();
            float partial = mc.getTimer().getGameTimeDeltaPartialTick(false);
            double time = mc.level.getGameTime() + partial;
            for (int i = 0; i < lamps.size(); i++) {
                Lamp l = lamps.get(i);
                if (l.entity.isRemoved()) continue;
                double turn = Math.toRadians(l.entity instanceof LivingEntity b ? net.minecraft.util.Mth.rotLerp(partial, b.yBodyRotO, b.yBodyRot) : 0);
                Vec3 at = l.entity.getPosition(partial).add(-Math.cos(turn) * l.side, l.up, -Math.sin(turn) * l.side);
                // 自己第一人称拿着：放到镜头前面一点，别贴着脸
                if (l.entity == camera.getEntity() && !camera.isDetached()) at = camera.getPosition().add(new Vec3(camera.getLookVector()).scale(0.3));
                double flicker = 0.95 + 0.05 * Math.sin(time * 0.5 + l.entity.getId()) * Math.sin(time * 0.23 + l.entity.getId() * 2);
                SceneLights.glow(1L << 62 | (long) l.entity.getId() << 2 | (l.side > 0 ? 1 : l.side < 0 ? 2 : 0), at, l.color, (float) (l.level / 15 * flicker), 3 + l.level * 0.5F);
            }
        }
    }
}
