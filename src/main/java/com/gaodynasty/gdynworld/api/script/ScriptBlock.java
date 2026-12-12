package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.content.ContentSlots;
import com.gaodynasty.gdynworld.internal.slot.content.ContentSpec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 脚本方块：游戏运行中新加、热改的方块（占一个方块空位，带同名的方块物品）。写在任何脚本类里的静态常量：
 * <pre>{@code
 * static final ScriptBlock ORE = ScriptBlock.define("mypack:glow_ore")
 *         .cube("server:blocks/glow_ore").emissive().light(9)
 *         .hardness(3).tool("pickaxe").needsTool().sound("stone")
 *         .drops(b -> List.of(RUBY.stack(2)));
 * static final ScriptBlock ALTAR = ScriptBlock.define("mypack:altar")
 *         .model("server:blocks/altar").shape(0, 0, 0, 16, 12, 16).facing()
 *         .onUse((state, level, pos, player, hit) -> { ...; return InteractionResult.SUCCESS; });
 * }</pre>
 * 方块有些性质原版启动时就按方块定死了，所以空位分四个池子，按声明自动选：
 * 实心（默认）、透明（{@link #cutout} / {@link #translucent}，玻璃、树叶）、无碰撞（{@link #noCollision}，可以走进去）、
 * 自定义形状（{@link #shape}，台子、半砖）。硬度、亮度、声音、掉落、挖掘工具、行为随时可改。
 * 名字在脚本语言表 {@code block.命名空间.名字}。
 */
public final class ScriptBlock {
    @FunctionalInterface public interface Use { InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit); }
    @FunctionalInterface public interface Touch { void touch(BlockState state, Level level, BlockPos pos, Entity entity); }
    @FunctionalInterface public interface RandomTick { void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random); }
    @FunctionalInterface public interface Placed { void placed(BlockState state, Level level, BlockPos pos); }
    @FunctionalInterface public interface Broken { void broken(BlockState state, Level level, BlockPos pos, Player player); }
    @FunctionalInterface public interface Drops { List<ItemStack> drops(BlockState state); }
    /** 定时回调：{@code data} 是这一格自己存的数据（跟着存档，改了自动存）。 */
    @FunctionalInterface public interface Ticker { void tick(BlockState state, ServerLevel level, BlockPos pos, CompoundTag data); }

    final String id;
    int look = ContentSpec.CUBE;
    final List<String> textures = new ArrayList<>(List.of("minecraft:block/stone"));
    String model = "";
    boolean emissive, facing, noCollision, needsTool;
    String renderType = "";
    int light;
    float hardness = 1.5F;
    String tool = "", sound = "stone";
    final List<float[]> shape = new ArrayList<>();
    String shader = "";
    int shaderColor = 0xFFFFFFFF;
    boolean keepsData;
    int tickInterval;
    @Nullable public Ticker onTick;
    @Nullable public Use onUse;
    @Nullable public Touch onInside, onStep;
    @Nullable public RandomTick onRandomTick;
    @Nullable public Placed onPlace;
    @Nullable public Broken onBreak;
    @Nullable public Drops drops;

    private ScriptBlock(String id) {
        this.id = id;
    }

    public static ScriptBlock define(String id) {
        if (id.indexOf(':') < 0) {
            throw new IllegalArgumentException("Script block id needs a namespace: " + id);
        }
        return new ScriptBlock(id);
    }

    public String id() {
        return id;
    }

    // ---- 外观 ----

    /**
     * 3D 几何体（Blockbench 导出的 Bedrock {@code .geo.json}，贴图默认同名 {@code .png}），由方块实体画，跟着朝向转。
     * 破坏粒子用 {@code particle}（方块图集里的贴图，比如 {@code minecraft:block/stone}）。
     */
    public ScriptBlock geo(String ref, String particle) {
        look = ContentSpec.GEO;
        model = ref;
        textures.clear();
        textures.add(ref);
        textures.add(particle);
        return this;
    }

    /** 几何体换一张贴图。 */
    public ScriptBlock geoTexture(String ref) {
        textures.set(0, ref);
        return this;
    }

    /** 再叠一层着色器特效（写法同脚本物品的 {@code shader}；开光影包时不画）。 */
    public ScriptBlock shader(String shaderId, int argb) {
        shader = shaderId;
        shaderColor = argb;
        return this;
    }

    /** 每一格存自己的数据（{@link #data}），跟着存档。 */
    public ScriptBlock keepsData() {
        keepsData = true;
        return this;
    }

    /** 方块六面贴图：一张 = 全部，三张 = 顶、侧、底。外置 {@code server:blocks/x} 或内置 {@code minecraft:block/stone}。 */
    public ScriptBlock cube(String... faces) {
        if (faces.length != 1 && faces.length != 3) {
            throw new IllegalArgumentException("cube takes 1 or 3 textures");
        }
        look = ContentSpec.CUBE;
        textures.clear();
        textures.addAll(List.of(faces));
        return this;
    }

    /** Java 版方块模型 json（外置 {@code server:blocks/x} 或内置模型 ID）。 */
    public ScriptBlock model(String ref) {
        look = ContentSpec.MODEL;
        model = ref;
        return this;
    }

    /** OBJ 模型（外置 {@code server:blocks/x}）。 */
    public ScriptBlock obj(String ref) {
        look = ContentSpec.OBJ;
        model = ref;
        return this;
    }

    /** 六面贴图全亮（发光的纹路，配合 {@link #light} 真的照亮周围）。只对 {@link #cube} 生效；自己写模型 json 时用 NeoForge 的 {@code neoforge_data}。 */
    public ScriptBlock emissive() {
        emissive = true;
        return this;
    }

    /** 镂空（贴图里透明的地方看得穿，比如树叶），进透明池。 */
    public ScriptBlock cutout() {
        renderType = "cutout";
        return this;
    }

    /** 半透明（玻璃、冰），进透明池。 */
    public ScriptBlock translucent() {
        renderType = "translucent";
        return this;
    }

    /** 能走进去（火、毒雾、陷阱），进无碰撞池。走进去时调 {@link #onInside}。 */
    public ScriptBlock noCollision() {
        noCollision = true;
        return this;
    }

    /** 加一个盒子（像素，0～16），可以叠多个；进自定义形状池。按 {@link #facing} 跟着转。 */
    public ScriptBlock shape(float x1, float y1, float z1, float x2, float y2, float z2) {
        shape.add(new float[] {x1, y1, z1, x2, y2, z2});
        return this;
    }

    /** 放下时朝向玩家（模型和形状绕竖轴转）。 */
    public ScriptBlock facing() {
        facing = true;
        return this;
    }

    // ---- 性质 ----

    /** 亮度 0～15。 */
    public ScriptBlock light(int level) {
        light = Math.max(0, Math.min(15, level));
        return this;
    }

    /** 硬度（石头 1.5，黑曜石 50，-1 挖不动）。爆炸抗性跟着它。 */
    public ScriptBlock hardness(float h) {
        hardness = h;
        return this;
    }

    /** 用什么挖得快：{@code pickaxe} / {@code axe} / {@code shovel} / {@code hoe}（进原版的 {@code mineable/...} 标签）。 */
    public ScriptBlock tool(String kind) {
        tool = kind.toLowerCase(Locale.ROOT);
        return this;
    }

    /** 不用对的工具挖不掉落。 */
    public ScriptBlock needsTool() {
        needsTool = true;
        return this;
    }

    /** 声音：原版 {@code SoundType} 的名字（{@code stone}、{@code wood}、{@code glass}、{@code metal}、{@code amethyst}……）。 */
    public ScriptBlock sound(String name) {
        sound = name.toLowerCase(Locale.ROOT);
        return this;
    }

    /** 掉落（默认掉自己）。 */
    public ScriptBlock drops(Drops f) {
        drops = f;
        return this;
    }

    // ---- 行为（只在服务端调） ----

    /** 空手或拿着别的东西右键。 */
    public ScriptBlock onUse(Use f) {
        onUse = f;
        return this;
    }

    /** 实体在方块格子里（无碰撞方块最常用）。 */
    public ScriptBlock onInside(Touch f) {
        onInside = f;
        return this;
    }

    /** 实体踩在上面。 */
    public ScriptBlock onStep(Touch f) {
        onStep = f;
        return this;
    }

    /** 随机刻（像作物生长）。只对改了以后放下、或区块重新加载后的方块生效。 */
    public ScriptBlock onRandomTick(RandomTick f) {
        onRandomTick = f;
        return this;
    }

    public ScriptBlock onPlace(Placed f) {
        onPlace = f;
        return this;
    }

    public ScriptBlock onBreak(Broken f) {
        onBreak = f;
        return this;
    }

    /** 每 {@code interval} 刻调一次（按位置错开）。放下以后才开始；已经放着的改成要定时的要重新放。 */
    public ScriptBlock onTick(int interval, Ticker f) {
        tickInterval = Math.max(1, interval);
        onTick = f;
        return this;
    }

    /** 引擎用：定时的间隔（0 = 不定时）。 */
    public int tickInterval() {
        return onTick != null ? tickInterval : 0;
    }

    /** 这一格存的数据（不是脚本方块、或没声明 {@link #keepsData} / {@link #onTick} 时是 null）。改了以后调 {@link #save}。 */
    @Nullable
    public static CompoundTag data(Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof com.gaodynasty.gdynworld.internal.slot.content.SlotBlockEntity be ? be.data : null;
    }

    /** 数据改了：标脏存档，并同步给客户端（客户端脚本画的时候可以读）。 */
    public static void save(Level level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof com.gaodynasty.gdynworld.internal.slot.content.SlotBlockEntity be) {
            be.changed();
        }
    }

    // ---- 用 ----

    /** 这个方块（还没占到空位时是 null）。 */
    @Nullable
    public Block block() {
        return ContentSlots.blockOf(id);
    }

    public ItemStack stack(int count) {
        Block b = block();
        return b != null ? new ItemStack(b.asItem(), count) : ItemStack.EMPTY;
    }

    public boolean is(BlockState state) {
        return ContentSlots.idOf(state.getBlock()) instanceof String s && s.equals(id);
    }

    /** 按 ID 拿方块（别的脚本用）；没有是 null。 */
    @Nullable
    public static Block blockOf(String id) {
        return ContentSlots.blockOf(id);
    }

    /** 这个方块是哪个脚本方块（不是返回 null）。 */
    @Nullable
    public static String idOf(BlockState state) {
        return ContentSlots.idOf(state.getBlock());
    }

    /** 引擎用：该进哪个池子（0 实心、1 透明、2 无碰撞、3 自定义形状）。 */
    public int pool() {
        return noCollision ? 2 : !shape.isEmpty() ? 3 : !renderType.isEmpty() ? 1 : 0;
    }

    /** 引擎用。 */
    public ContentSpec spec() {
        return new ContentSpec(id, look, List.copyOf(textures), model, emissive, renderType, shader, shaderColor, facing, light, hardness, tool,
                needsTool, sound, List.copyOf(shape), onUse != null, DataComponentPatch.EMPTY,
                look == ContentSpec.GEO || !shader.isEmpty() || keepsData || onTick != null);
    }
}
