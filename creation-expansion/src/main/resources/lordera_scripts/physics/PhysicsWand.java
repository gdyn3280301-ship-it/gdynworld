package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 物理法杖：试刚体用（创造模式）。右键使用，潜行右键换功能。
 * 倒箱子、搭塔、吊桥、推、抓、爆破、清空。造出来的都存档（标签 demo:physics），退出重进还在原处。
 * {@code /lordera give @s demo:physics_wand}
 */
public final class PhysicsWand extends ItemScript {
    private static final String TAG = "demo:physics";
    private static final List<Block> LOOKS = List.of(Blocks.OAK_PLANKS, Blocks.BARREL, Blocks.STONE_BRICKS, Blocks.COPPER_BLOCK,
            Blocks.BOOKSHELF, Blocks.MELON, Blocks.RED_WOOL, Blocks.LAPIS_BLOCK);

    private enum Mode { PILE, TOWER, BRIDGE, PUSH, GRAB, BLAST, CLEAR }

    private static final class Hold {
        Mode mode = Mode.PILE;
        RigidBody body;
        double distance;
    }

    private final Map<UUID, Hold> holds = new HashMap<>();
    private long soundTick;
    private int sounds;

    @Override
    public String id() {
        return "demo:physics_wand";
    }

    @Override
    public void configure(ScriptItem def) {
        def.texture("minecraft:item/breeze_rod").handheld().stackSize(1);
    }

    @Override
    public InteractionResult onUse(Level level, LivingEntity user, InteractionHand hand, ItemStack stack) {
        return use(user, hand);
    }

    @Override
    public InteractionResult onUseOn(UseOnContext ctx) {
        return use(ctx.getPlayer(), ctx.getHand());
    }

    private InteractionResult use(LivingEntity user, InteractionHand hand) {
        if (!(user instanceof ServerPlayer player) || hand != InteractionHand.MAIN_HAND || !player.isCreative()) return InteractionResult.PASS;
        if (player.getCooldowns().isOnCooldown(item())) return InteractionResult.FAIL;
        player.getCooldowns().addCooldown(item(), 4);
        ServerLevel level = player.serverLevel();
        Hold hold = holds.computeIfAbsent(player.getUUID(), k -> new Hold());
        if (player.isShiftKeyDown()) {
            hold.body = null;
            hold.mode = Mode.values()[(hold.mode.ordinal() + 1) % Mode.values().length];
            tell(player, "message.demo.physics_wand." + hold.mode.name().toLowerCase(java.util.Locale.ROOT));
            return InteractionResult.SUCCESS;
        }
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        var block = level.clip(new ClipContext(eye, eye.add(look.scale(40)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        Vec3 aim = block.getLocation();
        var hit = Bodies.ray(level, eye, aim);
        Vec3 flat = Vec3.directionFromRotation(0, player.getYRot());
        switch (hold.mode) {
            case PILE -> {
                Vec3 base = hit == null ? aim : hit.point();
                var random = level.random;
                for (int i = 0; i < 24; i++) {
                    double s = 0.6 + random.nextDouble() * 0.6;
                    box(level, base.add(i % 3 * 1.4 - 1.4, 3 + i / 9 * 1.6 + s, i / 3 % 3 * 1.4 - 1.4), new Vec3(s, s, s),
                            new Quaterniond().rotateXYZ(random.nextDouble(), random.nextDouble(), random.nextDouble()), LOOKS.get(random.nextInt(LOOKS.size())));
                }
            }
            case TOWER -> {
                Vec3 base = hit == null ? aim : hit.point();
                for (int i = 0; i < 12; i++) box(level, base.add(0, 0.51 + i, 0), new Vec3(1, 1, 1), new Quaterniond(), LOOKS.get(i % LOOKS.size()));
            }
            case BRIDGE -> bridge(level, player.position().add(flat.scale(2)).add(0, 2, 0), flat);
            case PUSH -> {
                if (hit != null) hit.body().pushAt(hit.point(), look.scale(12 * Math.sqrt(hit.body().mass())));
            }
            case GRAB -> {
                if (hold.body != null) hold.body = null;
                else if (hit != null) {
                    hold.body = hit.body();
                    hold.distance = Math.max(3, Math.min(12, hit.distance()));
                }
            }
            case BLAST -> {
                Vec3 at = hit == null ? aim : hit.point();
                level.explode(null, at.x, at.y + 0.1, at.z, 4, Level.ExplosionInteraction.NONE);
            }
            case CLEAR -> {
                var all = Bodies.kept(level, TAG);
                all.forEach(RigidBody::close);
                player.displayClientMessage(Component.translatable("message.gdynworld.physics.cleared", all.size()), true);
            }
        }
        return InteractionResult.SUCCESS;
    }

    /** 抓着的：每刻给一个朝手前方去的速度，重力和碰撞照旧，撞到东西会被挡住。 */
    @Override
    public void onTick(ItemStack stack, Level level, Entity holder, int slot, boolean selected) {
        if (!(holder instanceof ServerPlayer player)) return;
        Hold hold = holds.get(player.getUUID());
        if (hold == null || hold.body == null) return;
        if (!selected || !hold.body.active() || !hold.body.simulated() || hold.body.level() != level) {
            hold.body = null;
            return;
        }
        Vec3 want = player.getEyePosition().add(player.getLookAngle().scale(hold.distance)).subtract(hold.body.center()).scale(8);
        if (want.length() > 25) want = want.normalize().scale(25);
        hold.body.velocity(want, hold.body.spin().scale(0.85));
    }

    /** 十二块木板用铰链连起来，两头挂在空中的两根桩上。 */
    private void bridge(ServerLevel level, Vec3 from, Vec3 dir) {
        Vec3 side = new Vec3(-dir.z, 0, dir.x);
        var turn = new Quaterniond().rotationY(Math.atan2(dir.x, dir.z));
        RigidBody last = null;
        for (int i = 0; i < 12; i++) {
            Vec3 c = from.add(dir.scale(0.5 + i));
            RigidBody plank = box(level, c, new Vec3(2, 0.2, 0.92), turn, i % 2 == 0 ? Blocks.OAK_PLANKS : Blocks.SPRUCE_PLANKS);
            Vec3 pivot = from.add(dir.scale(i));
            Joints.hinge(this, plank, last, pivot, side);
            last = plank;
        }
        Joints.hinge(this, last, null, from.add(dir.scale(12)), side);
    }

    private RigidBody box(ServerLevel level, Vec3 at, Vec3 size, Quaterniond turn, Block look) {
        var body = Bodies.create(this, level, Colliders.box(size.x, size.y, size.z)).at(at).rotation(turn)
                .look(look.defaultBlockState()).keep(TAG).spawn();
        var sound = look.defaultBlockState().getSoundType();
        body.onHit(this, body.mass() * 2.5, hit -> {
            // 一堆箱子同时落地会占满声音通道，每刻最多放三声
            long now = level.getGameTime();
            if (now != soundTick) {
                soundTick = now;
                sounds = 0;
            }
            if (++sounds > 3) return;
            float loud = (float) Math.min(1, hit.impulse() / hit.body().mass() / 12);
            level.playSound(null, hit.point().x, hit.point().y, hit.point().z, sound.getHitSound(), SoundSource.BLOCKS, 0.2F + loud, sound.getPitch() * 0.8F);
        });
        return body;
    }

    private static void tell(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable(key), true);
    }
}
