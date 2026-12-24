package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** 物理调试物品的公共部分：创造模式才能用，点到的是物体还是地形，提示放在快捷栏上方。 */
public abstract class KitItem extends ItemScript {
    public static final String NS = "lordera_creation:";

    /** 点到的一处。{@code body} 是 null 就是世界上不动的一点。位置和朝外的方向都用它自己的坐标记，物体动了照样对。 */
    public record Spot(RigidBody body, Vec3 at, Vec3 out) {
        public boolean valid() {
            return body == null || body.active();
        }

        public Vec3 world() {
            return body == null ? at : body.pose().world(at);
        }

        public Vec3 normal() {
            return body == null ? out : body.pose().rotate(out);
        }
    }

    /** 视线碰到的东西，什么都没有是 null。 */
    public static Spot look(ServerPlayer p, double reach) {
        ServerLevel level = p.serverLevel();
        Vec3 eye = p.getEyePosition(), end = eye.add(p.getLookAngle().scale(reach));
        var body = Bodies.ray(level, eye, end);
        var block = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        if (body != null && (block.getType() == HitResult.Type.MISS || body.distance() <= block.getLocation().distanceTo(eye) + 0.05)) {
            Colliders.Pose pose = body.body().pose();
            return new Spot(body.body(), pose.local(body.point()), pose.local(body.point().add(body.normal())).subtract(pose.local(body.point())));
        }
        return block.getType() == HitResult.Type.MISS ? null : new Spot(null, block.getLocation(), Vec3.atLowerCornerOf(block.getDirection().getNormal()));
    }

    private static final int HOLD = 5;
    private final java.util.Map<java.util.UUID, Integer> pressed = new java.util.HashMap<>();

    /** 点到车、甲板这些自己会响应右键的东西也归工具管，不然人就坐上去了。 */
    @Override public boolean useFirst() {
        return true;
    }

    /** 右键，{@code sneak} 是潜行着。 */
    protected abstract void use(ServerPlayer p, boolean sneak);

    @Override public InteractionResult onUse(Level level, LivingEntity user, InteractionHand hand, ItemStack stack) {
        return go(user, hand);
    }

    @Override public InteractionResult onUseOn(UseOnContext ctx) {
        return go(ctx.getPlayer(), ctx.getHand());
    }

    private InteractionResult go(LivingEntity user, InteractionHand hand) {
        if (!(user instanceof ServerPlayer p) || hand != InteractionHand.MAIN_HAND || !p.isCreative()) return InteractionResult.PASS;
        // 按住不放原版每 4 刻再点一次，这里按一下只算一下
        int now = p.server.getTickCount();
        Integer was = pressed.put(p.getUUID(), now);
        if (was != null && now - was >= 0 && now - was <= HOLD) return InteractionResult.FAIL;
        use(p, p.isShiftKeyDown());
        return InteractionResult.SUCCESS;
    }

    @Override public void tooltip(ItemStack stack, java.util.List<Component> lines) {
        lines.add(Component.translatable("item." + id().replace(':', '.') + ".tip").withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    public static void say(ServerPlayer p, String key, Object... args) {
        p.displayClientMessage(Component.translatable("message.lordera_creation.physics." + key, args), true);
    }
}
