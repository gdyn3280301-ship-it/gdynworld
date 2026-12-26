package creation.physics.machines;

import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import physics.parts.SeatPart;

import java.util.HashMap;
import java.util.Map;

/**
 * 飞行甲板：整艘都是真方块，能走、能拆、能接着盖，箱子熔炉红石照用。
 * 右键座位开船：W S 前后（抬头往上、低头往下），A D 转向，潜行下来。没人开就停在原地。
 * 推力和船多重无关，盖得越多越慢；最快多快由推力和空气阻力抵消出来，没有写死的上限。
 */
public class HoverDeck extends BodyScript {
    /** 最大推力，和推进器的功率：飞得越快，同样功率给的力越小。 */
    static final Param.Dbl THRUST = Param.decimal("thrust", 260).range(20, 5000);
    static final Param.Dbl POWER = Param.decimal("power", 2600).range(100, 50000);
    static final Param.Dbl TURN = Param.decimal("turn", 40).range(5, 180);

    final SeatPart helm = new SeatPart(new Vec3(0, 0.8, 4));

    private static void put(Map<BlockPos, BlockState> m, int x, int y, int z, BlockState s) {
        m.put(new BlockPos(x, y, z), s);
    }

    @Override public void plan(BodyPlan plan) {
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int z = -5; z <= 5; z++) for (int x = -3; x <= 3; x++) {
            if (z == 5 && Math.abs(x) > 1 || z == 4 && Math.abs(x) > 2) continue;   // 船头收窄
            put(m, x, 0, z, (x == 0 ? Blocks.DARK_OAK_PLANKS : Blocks.SPRUCE_PLANKS).defaultBlockState());
        }
        for (int z = -5; z <= 3; z++) for (int x : new int[]{-3, 3}) put(m, x, 1, z, Blocks.SPRUCE_FENCE.defaultBlockState()
                .setValue(BlockStateProperties.NORTH, z > -5).setValue(BlockStateProperties.SOUTH, z < 3));
        put(m, -2, 1, -5, Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
        put(m, -1, 1, -5, Blocks.CRAFTING_TABLE.defaultBlockState());
        put(m, 1, 1, -5, Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
        put(m, 2, 1, -5, Blocks.REDSTONE_LAMP.defaultBlockState());
        put(m, 2, 1, -4, Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.WALL).setValue(LeverBlock.FACING, Direction.SOUTH));
        for (int x : new int[]{-3, 3}) put(m, x, 2, 3, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false));
        plan.look(Blocks.RED_WOOL.defaultBlockState()).gravityScale(0).blocks(new Colliders.Pose(new Vec3(-0.5, -0.5, -0.5)), m);
    }

    @Override public void onAttach(RigidBody deck) {
        // 座位是模型零件，右键坐上去；对着方块右键不会来这里
        deck.onTouch(this, t -> {
            if (!t.attack() && t.part().equals(helm.name())) helm.sit(t.player());
        });
    }

    @Update(interval = 1)
    public void fly(RigidBody deck) {
        LivingEntity pilot = helm.rider();
        if (pilot == null && deck.asleep()) return;
        control(deck, helm.input(), pilot == null ? 0 : -Math.sin(Math.toRadians(pilot.getXRot())));
    }

    /** 一刻的操作，{@code climb} 是往上看多少（-1～1）。测试也直接调它。 */
    public void control(RigidBody deck, Seats.Input in, double climb) {
        Vec3 nose = deck.pose().rotate(new Vec3(0, 0, 1)), flat = new Vec3(nose.x, 0, nose.z).normalize();
        Vec3 v = deck.velocity(), way = flat.scale(in.forward()).add(0, in.forward() * climb, 0);
        double most = Math.min(THRUST.get(this), POWER.get(this) / Math.max(1, v.length())) / deck.mass() * 0.05, along = way.lengthSqr() < 1e-6 ? 0 : v.dot(way.normalize());
        // 往前推，同时把横着漂的、没人开时剩下的速度刹掉：刹也是同一套推进器，力一样大
        Vec3 drift = v.subtract(way.lengthSqr() < 1e-6 || along < 0 ? Vec3.ZERO : way.normalize().scale(along)), dv = drift.scale(-0.2);
        if (dv.length() > most) dv = dv.normalize().scale(most);
        dv = dv.add(way.scale(Math.sqrt(Math.max(0, most * most - dv.lengthSqr())) / Math.max(1, way.length())));
        // 空气阻力由引擎按船的迎风面积算
        // 船身自己扶正
        Vec3 up = deck.pose().rotate(new Vec3(0, 1, 0)), level = up.cross(new Vec3(0, 1, 0)).scale(3);
        Vec3 turn = new Vec3(level.x, Math.toRadians(in.left() * TURN.get(this)), level.z).subtract(deck.spin()).scale(0.15);
        if (in.equals(Seats.Input.NONE) && dv.lengthSqr() < 1e-4 && turn.lengthSqr() < 1e-6) return;   // 停稳了就让它睡
        deck.velocity(deck.velocity().add(dv), deck.spin().add(turn));
    }
}
