package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 物理化工具：点两个角框住方块，变成会动的物体；对着物体点一下，对齐格子放回世界。箱子里的东西带着。潜行右键取消。 */
public final class PhysicalizerItem extends KitItem {
    public static final String TAG = NS + "lifted";
    /** 每边最多这么长，最多这么多块。 */
    private static final int SIDE = 48, MOST = 8000;

    private final Map<UUID, BlockPos> corner = new HashMap<>();

    @Override public String id() {
        return NS + "physicalizer";
    }

    @Override public void configure(ScriptItem def) {
        def.texture("lordera_creation:item/physicalizer").stackSize(1);
    }

    @Override protected void use(ServerPlayer p, boolean sneak) {
        BlockPos a = corner.remove(p.getUUID());
        show(p, null);
        if (sneak) {
            say(p, "cancel");
            return;
        }
        Spot at = look(p, 24);
        if (at == null) {
            say(p, "nothing");
            return;
        }
        if (at.body() != null && a == null) {
            say(p, "land." + Bodies.land(at.body()).name().toLowerCase(java.util.Locale.ROOT));
            return;
        }
        if (at.body() != null) {
            say(p, "not_body");
            return;
        }
        BlockPos b = BlockPos.containing(at.at().subtract(at.out().scale(0.01)));
        if (a == null) {
            corner.put(p.getUUID(), b);
            show(p, b);
            say(p, "corner");
            return;
        }
        BlockPos d = a.subtract(b);
        if (Math.max(Math.abs(d.getX()), Math.max(Math.abs(d.getY()), Math.abs(d.getZ()))) >= SIDE) {
            say(p, "too_big", SIDE);
            return;
        }
        List<BlockPos> cells = new ArrayList<>();
        for (BlockPos c : BlockPos.betweenClosed(a, b)) if (!p.level().getBlockState(c).isAir()) cells.add(c.immutable());
        if (cells.size() > MOST) {
            say(p, "too_many", MOST);
            return;
        }
        List<RigidBody> made = Bodies.lift(this, p.serverLevel(), cells, s -> s.keep(TAG));
        say(p, made.isEmpty() ? "none" : "lifted", made.size(), made.stream().mapToInt(x -> x.pieces().getFirst().size()).sum());
    }

    @Override public void onTick(ItemStack stack, Level level, Entity holder, int slot, boolean selected) {
        if (!selected && !corner.isEmpty() && holder instanceof ServerPlayer p && !is(p.getMainHandItem()) && corner.remove(p.getUUID()) != null) show(p, null);
    }

    private static void show(ServerPlayer p, BlockPos c) {
        var d = ScriptEvents.of("lordera_creation:physics_corner").bool("on", c != null);
        if (c != null) d.vec("at", Vec3.atLowerCornerOf(c));
        d.to(p);
    }
}
