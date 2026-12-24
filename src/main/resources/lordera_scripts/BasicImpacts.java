package core;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Decor;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 核心内置规则脚本 core:BasicImpacts：物理物体（船、车、场景物品）撞到东西的声音和碎屑，撞到人掉血、撞飞；
 * 快压断时最吃紧的地方开裂、掉渣、嘎吱响，断的时候沿着断面喷碎屑和灰。
 * 用的都是公开接口 {@link Bodies#IMPACT} 和 {@link Bodies#BLOW}，关掉这个脚本就只剩物理。
 * 某一种物体要特别的声音，在它自己的脚本里用 {@code body.onHit}。
 */
@Script(defaultOn = true)
public class BasicImpacts extends RuleScript {
    static final Param.Dbl VOLUME = Param.decimal("volume", 1).range(0, 2).step(0.1);
    static final Param.Dbl DAMAGE = Param.decimal("damage", 1).range(0, 5).step(0.1);
    static final Param.Dbl SAFE = Param.decimal("safe", 5).range(0, 40).step(0.5);
    static final Param.Dbl KNOCKBACK = Param.decimal("knockback", 1).range(0, 3).step(0.1);

    static final Param.Dbl DENTS = Param.decimal("dents", 1).range(0, 3).step(0.25);
    static final Param.Dbl CRACKS = Param.decimal("cracks", 1).range(0, 3).step(0.25);
    /** 用掉几成强度开始有动静。 */
    private static final double WARN = 0.65;

    /** 一个物体几刻里只响一次，滚下坡不会响成一片。 */
    private final Map<RigidBody, Integer> rang = new WeakHashMap<>();

    @Override
    public void onAttach(MinecraftServer server) {
        own(Bodies.IMPACT.on(this::bang));
        own(Bodies.IMPACT.on(this::dent));
        own(Bodies.BLOW.on(this::blow));
        own(Bodies.SPLIT.on(this::split));
    }

    private void bang(RigidBody.Hit h) {
        RigidBody b = h.body();
        ServerLevel level = b.level();
        int now = level.getServer().getTickCount();
        if (VOLUME.get(this) <= 0 || now - rang.getOrDefault(b, -100) < 5) return;
        rang.put(b, now);
        // 两个物体相撞两边都会来，对面那一份不再响
        if (h.other() != null) rang.put(h.other(), now);
        double speed = h.impulse() / b.mass();
        BlockState own = made(b, h.point().add(h.normal().scale(0.2)));
        BlockState hit = h.other() != null ? made(h.other(), h.point().subtract(h.normal().scale(0.2))) : level.getBlockState(BlockPos.containing(h.point().subtract(h.normal().scale(0.2))));
        float loud = (float) (Math.min(1.5, 0.15 + speed * 0.08) * VOLUME.get(this)), low = (float) Math.clamp(1.1 - Math.log10(1 + b.mass()) * 0.25, 0.5, 1.1);
        Vec3 p = h.point();
        var a = own.getSoundType();
        level.playSound(null, p.x, p.y, p.z, speed > 6 ? a.getBreakSound() : a.getHitSound(), SoundSource.BLOCKS, loud, a.getPitch() * low);
        if (hit.isAir()) return;
        var g = hit.getSoundType();
        level.playSound(null, p.x, p.y, p.z, g.getFallSound(), SoundSource.BLOCKS, loud, g.getPitch() * low);
        if (speed > 3) level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, hit), p.x, p.y, p.z, (int) Math.min(40, speed * 3), 0.3, 0.1, 0.3, 0.05);
    }

    /** 比这慢的磕碰只掉漆，格/秒。 */
    private static final double FIRM = 4;

    /** 模型外壳撞凹：按两边轻的那个的速度变化算深浅，撞上硬的更深。只改画面。 */
    private void dent(RigidBody.Hit h) {
        double times = DENTS.get(this);
        if (times <= 0) return;
        RigidBody b = h.body();
        for (var p : b.pieces()) if (!p.get(p.cellAt(h.point().add(h.normal().scale(0.2)))).isAir()) return;   // 撞的是身上的方块，不是外壳
        double small = h.other() == null ? b.mass() : Math.min(b.mass(), h.other().mass()), over = h.impulse() / small - FIRM;
        if (over <= 0) return;
        BlockState hit = h.other() != null ? made(h.other(), h.point().subtract(h.normal().scale(0.2))) : b.level().getBlockState(BlockPos.containing(h.point().subtract(h.normal().scale(0.2))));
        double hard = hit.isAir() ? 1 : Math.clamp(0.3 + hit.getDestroySpeed(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO) * 0.5, 0.3, 1);
        double depth = Math.min(0.45, over * 0.022 * Math.sqrt(Math.min(1, small)) * hard * times);
        if (depth < 0.02) return;
        b.dent(h.point(), h.normal(), Math.min(1.4, 0.35 + depth * 2), depth);
    }

    private record Crack(BlockPiece piece, List<BlockPos> cells, int id) {}

    /** 正裂着的，和画在哪几格上。 */
    private final Map<RigidBody, Crack> cracked = new HashMap<>();
    private int next;

    /** 快断了：裂纹走原版挖方块的那一套，所以什么方块都有；越吃紧裂得越深、响得越勤。 */
    @Update(interval = 4)
    public void strain(MinecraftServer server) {
        cracked.entrySet().removeIf(e -> {
            RigidBody b = e.getKey();
            if (b.active() && b.stress() > WARN - 0.05 && CRACKS.get(this) > 0) return false;
            clear(e.getValue());
            return true;
        });
        if (CRACKS.get(this) <= 0) return;
        for (ServerLevel level : server.getAllLevels()) for (RigidBody b : Bodies.near(level, Vec3.ZERO, 1e9)) {
            if (b.asleep() || b.stress() < WARN) continue;
            Vec3 at = b.weakest();   // 后台随时会换，只取一次
            if (at != null) show(level, b, at, Math.min(1, (b.stress() - WARN) / (1 - WARN)));
        }
    }

    private void show(ServerLevel level, RigidBody b, Vec3 at, double bad) {
        BlockPiece piece = null;
        List<BlockPos> cells = new ArrayList<>();
        for (var p : b.pieces()) {
            BlockPos c = p.cellAt(at);
            for (BlockPos n : BlockPos.betweenClosed(c.offset(-2, -2, -2), c.offset(2, 2, 2)))
                if (!p.get(n).isAir() && p.world(n).distanceTo(at) < 1.6) cells.add(n.immutable());
            if (cells.isEmpty()) continue;
            piece = p;
            break;
        }
        if (piece == null) return;
        Crack old = cracked.get(b);
        if (old != null && (old.piece != piece || !old.cells.equals(cells))) clear(old);
        if (old == null || old.piece != piece || !old.cells.equals(cells)) cracked.put(b, old = new Crack(piece, cells, -1000 - (next = (next + 1) % 100000) * 64));
        int stage = (int) Math.round(1 + bad * 8);
        for (int i = 0; i < Math.min(60, cells.size()); i++) piece.level().destroyBlockProgress(old.id - i, piece.at(cells.get(i)), stage);
        var random = level.random;
        BlockState what = piece.get(cells.get(random.nextInt(cells.size())));
        level.sendParticles(new BlockParticleOption(ParticleTypes.FALLING_DUST, what), at.x, at.y - 0.3, at.z, (int) Math.ceil((1 + bad * 5) * CRACKS.get(this)), 0.6, 0.3, 0.6, 0);
        if (random.nextDouble() > 0.15 + bad * 0.35) return;
        var sound = what.getSoundType();
        level.playSound(null, at.x, at.y, at.z, sound.getHitSound(), SoundSource.BLOCKS, (float) ((0.4 + bad * 0.8) * VOLUME.get(this)), sound.getPitch() * (0.45F + random.nextFloat() * 0.25F));
    }

    private static void clear(Crack c) {
        if (!c.piece.body().active() || !c.piece.body().pieces().contains(c.piece)) return;   // 那一片已经整个没了
        for (int i = 0; i < Math.min(60, c.cells.size()); i++) c.piece.level().destroyBlockProgress(c.id - i, c.piece.at(c.cells.get(i)), -1);
    }

    /** 断开：整个断面上那种方块碎掉的声音、碎屑和灰，压断的更猛。 */
    private void split(Bodies.Split s) {
        Crack old = cracked.remove(s.from());
        if (old != null) clear(old);
        if (!s.from().active() || !s.to().active()) return;   // 刚断就又没了：炸光了、被收走了
        ServerLevel level = s.from().level();
        Vec3 p = s.at();
        BlockState what = made(s.to(), p);
        if (what.isAir()) what = made(s.from(), p);
        if (what.isAir()) return;
        var sound = what.getSoundType();
        double loud = VOLUME.get(this), size = Math.min(3, 0.6 + Math.cbrt(s.to().mass()) * 0.25);
        if (loud > 0) {
            level.playSound(null, p.x, p.y, p.z, sound.getBreakSound(), SoundSource.BLOCKS, (float) ((s.overloaded() ? 1.6 : 0.8) * loud), sound.getPitch() * 0.7F);
            if (s.overloaded()) level.playSound(null, p.x, p.y, p.z, sound.getBreakSound(), SoundSource.BLOCKS, (float) (size * loud), sound.getPitch() * 0.4F);
        }
        double much = CRACKS.get(this);
        if (much <= 0) return;
        record Face(Vec3 at, Vec3 out, BlockState what) {}
        List<Face> faces = new ArrayList<>();
        for (var a : s.to().pieces()) a.each((cell, state) -> {
            Vec3 c = a.world(cell);
            if (c.distanceToSqr(p) > 24 * 24) return;
            for (Direction d : Direction.values()) {
                if (!a.get(cell.relative(d)).isAir()) continue;
                Vec3 out = a.direction(d);
                for (var b : s.from().pieces()) if (!b.get(b.cellAt(c.add(out))).isAir()) faces.add(new Face(c.add(out.scale(0.5)), out, state));
            }
        });
        if (faces.isEmpty()) faces.add(new Face(p, Vec3.ZERO, what));
        int each = (int) Math.ceil(Math.clamp((s.overloaded() ? 320.0 : 80.0) / faces.size(), 1, s.overloaded() ? 45 : 12) * much);
        Collections.shuffle(faces);
        for (Face f : faces.subList(0, Math.min(200, faces.size()))) {
            // 断面朝哪边就往旁边散，不往方块里钻
            double x = 0.45 * (1 - Math.abs(f.out.x)) + 0.05, y = 0.45 * (1 - Math.abs(f.out.y)) + 0.05, z = 0.45 * (1 - Math.abs(f.out.z)) + 0.05;
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, f.what), f.at.x, f.at.y, f.at.z, each, x, y, z, 0.2);
            if (!s.overloaded()) continue;
            level.sendParticles(new BlockParticleOption(ParticleTypes.DUST_PILLAR, f.what), f.at.x, f.at.y, f.at.z, (int) Math.ceil(each / 4.0), x, y, z, 0.05);
            if (level.random.nextInt(faces.size()) < 10 * much) chunk(level, f.what, f.at, f.out);
            if (level.random.nextInt(faces.size()) < 14) level.sendParticles(ParticleTypes.POOF, f.at.x, f.at.y, f.at.z, 2, x, y, z, 0.03);
        }
    }

    /** 崩下来的一小块，只有样子。 */
    private static void chunk(ServerLevel level, BlockState what, Vec3 at, Vec3 out) {
        var r = level.random;
        Decor.block(what).size(0.12 + r.nextDouble() * 0.2, 0.1 + r.nextDouble() * 0.15, 0.12 + r.nextDouble() * 0.2).life(100 + r.nextInt(100))
                .velocity(out.scale(2).add(r.nextGaussian() * 2, 1.5 + r.nextDouble() * 3, r.nextGaussian() * 2), new Vec3(r.nextGaussian() * 8, r.nextGaussian() * 8, r.nextGaussian() * 8))
                .spawn(level, at);
    }

    /** 这一点是什么做的：方块看方块，贴方块外观的看外观，模型当铁的。 */
    private static BlockState made(RigidBody b, Vec3 at) {
        for (var p : b.pieces()) {
            BlockState s = p.get(p.cellAt(at));
            if (!s.isAir()) return s;
        }
        return b.block() != null ? b.block() : b.pieces().isEmpty() || !b.parts().isEmpty() ? Blocks.IRON_BLOCK.defaultBlockState() : b.pieces().get(0).get(BlockPos.ZERO);
    }

    /**
     * 撞伤、夹伤一个算法：只看迎着接触面的速度，慢的不疼；碰到的越软越不疼；轻的东西撞不疼。
     * 连着撞几下由原版的无敌时间合并，只算最狠的一下。
     */
    private void blow(Bodies.Blow r) {
        LivingEntity who = r.victim();
        RigidBody by = r.body();
        double over = Math.max(0, r.speed() - SAFE.get(this)), heavy = by == null ? 1 : Math.min(1, by.mass() / 2);
        // 夹住了躲不开，很慢也疼，看压过来的东西多重
        double squeeze = r.pinned() && by != null ? Math.min(6, by.mass() / 8 * (0.3 + r.speed())) : 0;
        float damage = (float) ((over * heavy + squeeze) * r.hard() * DAMAGE.get(this));
        if (over <= 0 && damage < 0.5F) return;
        ServerLevel level = (ServerLevel) who.level();
        var type = r.pinned() ? DamageTypes.CRAMMING : DamageTypes.FLY_INTO_WALL;
        var source = new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(type), by == null ? null : driver(by));
        if (damage > 0.5F && !who.hurt(source, damage)) return;   // 刚撞过，还在无敌时间里
        if (over <= 0) return;
        Vec3 fly = r.push().scale(r.speed() * 0.05 * heavy * KNOCKBACK.get(this) * (by == null ? 0.2 : 1));
        who.push(fly.x, Math.max(fly.y, 0) + (by == null ? 0 : Math.min(0.4, over * 0.03 * heavy)), fly.z);
        who.hurtMarked = true;
        if (who instanceof net.minecraft.server.level.ServerPlayer p && damage > 2) com.gaodynasty.gdynworld.api.script.Hud.shake(level, p.position(), 2, Math.min(8, damage), 0.35);
        level.playSound(null, r.point().x, r.point().y, r.point().z, net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.NEUTRAL, (float) (0.8 * VOLUME.get(this)), 0.7F);
    }

    /** 谁在开，死亡信息和仇恨算他的。 */
    private static LivingEntity driver(RigidBody b) {
        for (var p : b.level().players()) if (Seats.of(p) == b) return p;
        return null;
    }
}
