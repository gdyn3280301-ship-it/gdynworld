package com.gaodynasty.gdynworld.api.test;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.CoFailed;
import com.gaodynasty.gdynworld.api.script.NpcSpawn;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;
import com.gaodynasty.gdynworld.internal.testing.Shots;
import com.gaodynasty.gdynworld.internal.testing.TestLink;
import com.gaodynasty.gdynworld.internal.testing.Trace;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleSupplier;

/**
 * 一条测试的场地：一块悬空的石头地板，周围什么都没有。坐标都是场地自己的：{@code (0, 0, 0)} 是地板上表面的中心，
 * 传给游戏接口前用 {@link #at} / {@link #block} 换成世界坐标。
 */
public final class TestSite {
    private static final int FLOOR = 149;
    private static int next;

    /** 一次断言，写进结果。 */
    public record Checked(String name, String value, String wanted, boolean ok) {}

    private record Film(String name, int every, int count, Vec3 from, Vec3 to, int start, List<Path> frames) {}

    private final ServerLevel level;
    private final Path out;
    private final BlockPos origin;
    private final int sizeX, sizeZ;
    private final List<ChunkPos> chunks = new ArrayList<>();
    private final List<TestPlayer> players = new ArrayList<>();
    private final List<TestLink> links = new ArrayList<>();
    private final List<Checked> checks = new ArrayList<>();
    private final Map<String, String> notes = new LinkedHashMap<>();
    private final List<String> shots = new ArrayList<>();
    private final List<Film> films = new ArrayList<>();
    private final Trace trace = new Trace();
    private int tick;
    private boolean overlay;

    /** 测试框架用。 */
    public TestSite(ServerLevel level, Path out, int sizeX, int sizeZ) {
        this.level = level;
        this.out = out;
        this.sizeX = sizeX;
        this.sizeZ = sizeZ;
        // 从来不重复用，上一条留下的方块碰不到。两个坐标都落在 2^16 和 2^17 之间：浮点舍入处处一样，同一条测试每次结果才一样
        if (next >= 62 * 62) throw new IllegalStateException("Out of test ground, restart with: python test/run.py --restart");
        origin = new BlockPos(65536 + 1024 * (1 + next / 62), FLOOR + 1, 65536 + 1024 * (1 + next % 62));
        next++;
        for (int x = (origin.getX() - sizeX / 2 >> 4) - 1; x <= (origin.getX() + sizeX / 2 >> 4) + 1; x++)
            for (int z = (origin.getZ() - sizeZ / 2 >> 4) - 1; z <= (origin.getZ() + sizeZ / 2 >> 4) + 1; z++) chunks.add(new ChunkPos(x, z));
        for (ChunkPos c : chunks) level.setChunkForced(c.x, c.z, true);
    }

    // ---- 框架调的 ----

    public boolean ready() {
        for (ChunkPos c : chunks) if (!level.isPositionEntityTicking(new BlockPos(c.getMinBlockX(), FLOOR, c.getMinBlockZ()))) return false;
        return true;
    }

    private boolean laid;
    private int lit;

    /** 拍照的客户端收齐场地了没有（没开画面就是 true）。拍的时候服务端停着，不会再发区块，所以要先等齐。 */
    public boolean seen() {
        var camera = Shots.camera;
        if (!laid) {   // 先铺地再叫镜头过来：客户端已经有的区块，凌空铺一层地光照不会补发，拍出来是黑的
            laid = true;
            floor(Blocks.STONE.defaultBlockState());
        }
        if (camera == null) return true;
        if (lit < 20) {
            if (!level.getChunkSource().getLightEngine().hasLightWork()) lit++;
            return false;
        }
        var eye = eye();
        if (eye == null) return false;
        if (lit == 20) {
            lit++;
            eye.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            eye.teleportTo(level, origin.getX(), FLOOR + 12, origin.getZ(), 0, 30);
            return false;
        }
        ChunkPos center = new ChunkPos(origin);
        for (ChunkPos c : chunks) if (c.getChessboardDistance(center) <= 7 && !camera.loaded(c)) return false;
        return true;
    }

    public void prepare() {
        level.random.setSeed(20261223);
    }

    /** 每刻末尾。 */
    public void tick() {
        for (TestPlayer p : players) p.tick();
        trace.sample(tick);
        for (Film f : films) {
            if (f.frames.size() < f.count && (tick - f.start) % f.every == 0) {
                Path file = Shots.take(out.resolve(f.name + "." + f.frames.size() + ".png"), level, f.from, f.to, overlay);
                if (file != null) f.frames.add(file);
            }
        }
        tick++;
    }

    public void close() {
        Shots.keepScreens = false;
        for (Film f : films) if (!f.frames.isEmpty()) shots.add(Shots.strip(out.resolve(f.name + ".png"), f.frames).getFileName().toString());
        for (int i = 0; i < players.size(); i++) links.get(i).leave(players.get(i).raw());
        Vec3 c = at(0, 0, 0);
        double r = Math.max(sizeX, sizeZ) / 2.0 + 64;
        for (RigidBody b : Bodies.near(level, c, r)) b.close();
        for (Entity e : level.getEntities((Entity) null, new AABB(c, c).inflate(r), e -> !(e instanceof net.minecraft.server.level.ServerPlayer))) e.discard();
        for (ChunkPos p : chunks) level.setChunkForced(p.x, p.z, false);
    }

    public List<Checked> checks() {
        return checks;
    }

    public Map<String, String> notes() {
        return notes;
    }

    public List<String> shots() {
        return shots;
    }

    public Trace trace() {
        return trace;
    }

    void checked(String name, String value, String wanted, boolean ok) {
        checks.add(new Checked(name, value, wanted, ok));
    }

    // ---- 坐标和方块 ----

    public ServerLevel level() {
        return level;
    }

    /** 这条测试跑了多少刻。 */
    public int ticks() {
        return tick;
    }

    public Vec3 at(double x, double y, double z) {
        return new Vec3(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
    }

    /** 世界坐标换回场地坐标，打印和比较用。 */
    public Vec3 local(Vec3 world) {
        return world.subtract(origin.getX(), origin.getY(), origin.getZ());
    }

    /** {@code y = -1} 是地板那一层。 */
    public BlockPos block(int x, int y, int z) {
        return origin.offset(x, y, z);
    }

    public void set(int x, int y, int z, BlockState state) {
        level.setBlockAndUpdate(block(x, y, z), state);
    }

    /** 两个角之间（含两头）填满。 */
    public void fill(int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {
        for (BlockPos p : BlockPos.betweenClosed(block(x0, y0, z0), block(x1, y1, z1))) level.setBlock(p, state, 2);
    }

    /** 整块地板换一种方块。 */
    public void floor(BlockState state) {
        fill(-sizeX / 2, -1, -sizeZ / 2, sizeX / 2 - 1, -1, sizeZ / 2 - 1, state);
    }

    // ---- 放东西 ----

    /** 按刚体脚本造一台机器（{@code Bodies.assemble}）。 */
    public RigidBody machine(String script, double x, double y, double z) {
        return machine(script, x, y, z, new Quaterniond());
    }

    public RigidBody machine(String script, double x, double y, double z, Quaterniondc rotation) {
        return Bodies.assemble(level, script, at(x, y, z), rotation);
    }

    /** 像退出世界再进来：带标签的刚体存下、关掉、读回来。手上的旧 {@link RigidBody} 都作废，用 {@code Bodies.kept} 重新找。 */
    public void reopen() {
        com.gaodynasty.gdynworld.internal.physics.builtin.BuiltinBackend.reopen(level);
    }

    /** 刚体上挂着的脚本或组件里这种类型的，没有就报错。 */
    public <T> T part(RigidBody body, Class<T> type) {
        List<T> all = parts(body, type);
        if (all.isEmpty()) throw new IllegalStateException("No " + type.getSimpleName() + " on this body");
        return all.getFirst();
    }

    /** 全部这种类型的，按声明顺序（两扇门、四个轮子）。 */
    public <T> List<T> parts(RigidBody body, Class<T> type) {
        return ScriptRuntime.bodyParts((BodyBase) body, type);
    }

    /** 连进来的真远程客户端（{@code @Test(guests = 1)}），开始时已经站在场地中间，生存模式。 */
    public TestGuest guest() {
        return com.gaodynasty.gdynworld.internal.testing.Guests.get(this);
    }

    /** 开着画面（{@code --view}）时那个真的玩家，平时是旁观的镜头；没开画面是 null。要它动手先改成别的模式。 */
    public net.minecraft.server.level.@org.jetbrains.annotations.Nullable ServerPlayer eye() {
        var owner = Shots.camera == null ? null : level.getServer().getSingleplayerProfile();
        return owner == null ? null : level.getServer().getPlayerList().getPlayer(owner.getId());
    }

    /**
     * 让 {@link #eye} 站到 from 看着 to，按住左键或右键这么多刻：准星、点击、客户端预测都是真的，{@link TestPlayer} 测不到这些。
     * 不会停下来等，之后写 {@code sleep(ticks + 10)}。
     */
    public void press(Vec3 from, Vec3 to, boolean attack, int ticks) {
        Shots.camera.press(from, to, attack ? 1 : 0, ticks);
    }

    /** 同 {@link #press}，按一下中键（选取方块）。 */
    public void pick(Vec3 from, Vec3 to) {
        Shots.camera.press(from, to, 2, 1);
    }

    /** 从现在起 {@link #eye} 的客户端放过的声音 ID。没开画面是空的。 */
    public List<String> sounds() {
        return Shots.sounds;
    }

    /** {@link #eye} 的客户端打开过哪些界面（类名），打开就会被自动关掉。 */
    public List<String> screens() {
        return Shots.screens;
    }

    public TestPlayer player(double x, double y, double z) {
        var link = new TestLink();
        var p = new TestPlayer(link.join(level, at(x, y, z), "Tester" + players.size()), link);
        // 同名的玩家会读回存档，上一项改过的属性、退出时的速度别留给这一项
        p.raw().setDeltaMovement(Vec3.ZERO);
        p.raw().fallDistance = 0;
        var usual = net.minecraft.world.entity.ai.attributes.DefaultAttributes.getSupplier(net.minecraft.world.entity.EntityType.PLAYER);
        net.minecraft.core.registries.BuiltInRegistries.ATTRIBUTE.holders().forEach(h -> {
            if (usual.hasAttribute(h) && p.raw().getAttribute(h) != null) p.raw().getAttribute(h).setBaseValue(usual.getBaseValue(h));
        });
        com.gaodynasty.gdynworld.internal.physics.movement.Movement.LOCAL.add(p.raw());
        links.add(link);
        players.add(p);
        return p;
    }

    public GdynNpc npc(double x, double y, double z) {
        return npc(NpcSpawn.at(level, at(x, y, z)));
    }

    /** 自己配好的 NPC。 */
    public GdynNpc npc(NpcSpawn spawn) {
        GdynNpc npc = spawn.spawn();
        if (npc == null) throw new IllegalStateException("The NPC could not spawn");
        return npc;
    }

    public <E extends Entity> E spawn(EntityType<E> type, double x, double y, double z) {
        E e = type.spawn(level, block(0, 0, 0), MobSpawnType.COMMAND);
        if (e == null) throw new IllegalStateException("Could not spawn " + type);
        Vec3 p = at(x, y, z);
        e.moveTo(p.x, p.y, p.z, 0, 0);
        return e;
    }

    // ---- 断言 ----

    public Expect expect(String name, double value) {
        return new Expect(this, name, value);
    }

    /** 要成立；不成立这条测试就停在这里。 */
    public void expect(String name, boolean ok) {
        checked(name, Boolean.toString(ok), "true", ok);
        if (!ok) throw new CoFailed(name + " is false");
    }

    /** 记一个数或一句话，列在结果里，不判断对错。扫参数时用它列表。 */
    public void note(String name, Object value) {
        notes.put(name, value instanceof Number n ? Expect.number(n.doubleValue()) : String.valueOf(value));
    }

    // ---- 每刻记录（trace.csv） ----

    /** 每刻记它的位置（场地坐标）、速度（格/秒）、朝上程度，睡着没有。 */
    public void track(String name, RigidBody body) {
        trace.add(name, new String[]{"x", "y", "z", "vx", "vy", "vz", "up", "asleep"}, () -> {
            if (!body.active()) return null;
            Vec3 p = local(body.position()), v = body.velocity();
            return new double[]{p.x, p.y, p.z, v.x, v.y, v.z, body.pose().rotate(new Vec3(0, 1, 0)).y, body.asleep() ? 1 : 0};
        });
    }

    public void track(String name, Entity entity) {
        trace.add(name, new String[]{"x", "y", "z", "vx", "vy", "vz", "ground"}, () -> {
            if (entity.isRemoved()) return null;
            Vec3 p = local(entity.position()), v = entity.getDeltaMovement().scale(20);
            return new double[]{p.x, p.y, p.z, v.x, v.y, v.z, entity.onGround() ? 1 : 0};
        });
    }

    /** 连接的受力和力矩，和 {@code breakAt} 同一个口径。失败时会列出最大值。 */
    public void track(String name, Joints.Joint joint) {
        joint.force();
        trace.add(name, new String[]{"force", "torque"}, () -> joint.active() ? new double[]{joint.force(), joint.torque()} : null);
        trace.peak(name + ".force");
        trace.peak(name + ".torque");
    }

    /** 随便什么数。失败时会列出最大值。 */
    public void track(String name, DoubleSupplier value) {
        trace.add(name, new String[]{""}, () -> new double[]{value.getAsDouble()});
        trace.peak(name);
    }

    // ---- 画面（{@code run.py --view}；没开画面时跳过，不算失败） ----

    /** 之后的图叠加碰撞箱、连接点和速度箭头。 */
    public void overlay(boolean on) {
        overlay = on;
    }

    /** 从 {@code from} 看向 {@code to} 拍一张（世界坐标，用 {@link #at}）。拍完才往下走，游戏时间不动。 */
    public void shot(String name, Vec3 from, Vec3 to) {
        Path file = Shots.take(out.resolve(name + ".png"), level, from, to, overlay);
        if (file != null) shots.add(file.getFileName().toString());
    }

    /**
     * 在 {@link #eye} 的客户端线程上做一件事并等它做完：打开界面、点按钮。从这时起到这条测试结束，打开的界面不会自动关掉。
     * 只在开了画面时能用。
     */
    public void client(Runnable what) {
        Shots.keepScreens = true;
        net.minecraft.client.Minecraft.getInstance().submit(what).join();
    }

    /** 这一项拍过的图存在哪，自己读出来比亮度、比颜色用。 */
    public Path image(String name) {
        return out.resolve(name + ".png");
    }

    /** 拍客户端现在开着的界面。 */
    public void screenShot(String name) {
        Path file = Shots.screen(out.resolve(name + ".png"));
        if (file != null) shots.add(file.getFileName().toString());
    }

    /** 从斜上方拍一个东西，{@code distance} 格远。 */
    public void shot(String name, Vec3 target, double distance) {
        shot(name, target.add(distance * 0.62, distance * 0.42, distance * 0.66), target);
    }

    // ---- 跑分（{@code run.py --bench}；平时跳过，不花时间） ----

    private final com.google.gson.JsonObject benches = new com.google.gson.JsonObject();

    /**
     * 镜头钉在 from 看着 to，记这么多秒里每帧、每刻、显卡每一步多久。写 {@code await(t.bench(...))}，做完才往下走。
     * 没开画面时只记每刻。结果和上次存的基准比，见 docs/AI-TESTING.md。
     */
    public java.util.concurrent.CompletableFuture<Void> bench(String name, Vec3 from, Vec3 to, double seconds) {
        return bench(name, from, to, seconds, null);
    }

    /** 同一次运行里把一个开关来回切着比，比两次运行准得多。{@code toggle} 在客户端线程上调，做完停在关。没开画面时跳过。 */
    public java.util.concurrent.CompletableFuture<Void> compare(String name, Vec3 from, Vec3 to, double seconds, java.util.function.Consumer<Boolean> toggle) {
        return Shots.camera == null ? java.util.concurrent.CompletableFuture.completedFuture(null) : bench(name, from, to, seconds, toggle);
    }

    private java.util.concurrent.CompletableFuture<Void> bench(String name, Vec3 from, Vec3 to, double seconds, java.util.function.@org.jetbrains.annotations.Nullable Consumer<Boolean> toggle) {
        return com.gaodynasty.gdynworld.internal.testing.TickBench.run(level.getServer(), from, to, seconds, toggle).thenAccept(o -> {
            if (o != null) benches.add(name, o);
        });
    }

    /** 这次是不是在跑分。搭场景很慢的，不是就直接返回。 */
    public boolean benching() {
        return Shots.benching;
    }

    public com.google.gson.JsonObject benches() {
        return benches;
    }

    /** 从现在起每 {@code every} 刻拍一张，共 {@code count} 张，拼成一张大图。不停下来等。 */
    public void film(String name, int every, int count, Vec3 from, Vec3 to) {
        films.add(new Film(name, Math.max(1, every), Math.clamp(count, 1, 36), from, to, tick, new ArrayList<>()));
    }
}
