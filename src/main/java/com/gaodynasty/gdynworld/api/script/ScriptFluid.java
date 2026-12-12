package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.fluid.FluidSlots;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.jetbrains.annotations.Nullable;

/** 声明在脚本静态字段中的原版流体。源与流动状态、流体方块和桶共用同一个空位。 */
public final class ScriptFluid implements AdditionalSlots.Definition {
    public static final String WATER_STILL = "minecraft:block/water_still";
    public static final String WATER_FLOW = "minecraft:block/water_flow";
    public static final int WATER_COLOR = 0xFF3F76E4;

    @FunctionalInterface
    public interface Touch {
        void touch(Level level, BlockPos pos, FluidState state, Entity entity);
    }

    @FunctionalInterface
    public interface Ticker {
        void tick(ServerLevel level, BlockPos pos, FluidState state);
    }

    private final String id;
    private int color = WATER_COLOR;
    @Nullable private Integer fog;
    private String still = WATER_STILL;
    private String flowing = WATER_FLOW;
    private int light;
    private int viscosity = 1000;
    private int density = 1000;
    private int tickRate = 5;
    private int flowDistance = 8;
    private boolean infinite;
    private boolean flammable;
    private int temperature = 300;
    private int interval;
    @Nullable private Touch touch;
    @Nullable private Ticker ticker;

    private ScriptFluid(String id) {
        this.id = AdditionalSlots.requireId(id);
        if (ResourceLocation.parse(id).getPath().isEmpty()) throw new IllegalArgumentException("Empty fluid path: " + id);
    }

    public static ScriptFluid define(String id) { return new ScriptFluid(id); }

    public ScriptFluid color(int argb) {
        color = withAlpha(argb);
        return this;
    }

    public ScriptFluid textures(String still, String flowing) {
        ResourceLocation.parse(still);
        ResourceLocation.parse(flowing);
        this.still = still;
        this.flowing = flowing;
        return this;
    }

    public ScriptFluid fogColor(int rgb) { fog = rgb & 0xFFFFFF; return this; }
    public ScriptFluid light(int level) { light = net.minecraft.util.Mth.clamp(level, 0, 15); return this; }
    public ScriptFluid viscosity(int v) { viscosity = Math.max(0, v); return this; }
    public ScriptFluid density(int d) { density = d; return this; }
    public ScriptFluid tickRate(int ticks) { tickRate = net.minecraft.util.Mth.clamp(ticks, 1, 100); return this; }
    public ScriptFluid flowDistance(int blocks) { flowDistance = net.minecraft.util.Mth.clamp(blocks, 1, 8); return this; }
    public ScriptFluid infinite(boolean canConvertToSource) { infinite = canConvertToSource; return this; }
    public ScriptFluid temperature(int kelvin) { temperature = Math.max(0, kelvin); return this; }

    /** 允许原版火焰在暴露的流体表面存留。是否点燃由脚本决定。 */
    public ScriptFluid flammable(boolean value) { flammable = value; return this; }

    public ScriptFluid onInside(Touch f) {
        touch = java.util.Objects.requireNonNull(f);
        return this;
    }

    /** 使用原版方块定时队列，仅在加载且可执行方块刻的区块中运行。 */
    public ScriptFluid onTick(int interval, Ticker f) {
        this.interval = Math.max(1, interval);
        ticker = java.util.Objects.requireNonNull(f);
        return this;
    }

    public int tickerInterval() { return interval; }
    @Nullable public Touch touchCallback() { return touch; }
    @Nullable public Ticker tickCallback() { return ticker; }

    @Nullable public Fluid source() { return fluidOf(id); }
    @Nullable public Fluid flowing() { return FluidSlots.flowingOf(id); }
    @Nullable public LiquidBlock block() { return blockOf(id); }
    @Nullable public Item bucket() { return bucketOf(id); }

    public ItemStack bucketStack() {
        Item bucket = bucket();
        return bucket == null ? ItemStack.EMPTY : new ItemStack(bucket);
    }

    public boolean is(FluidState state) {
        Fluid source = source();
        return source != null && state.getType().isSame(source);
    }

    @Nullable public static Fluid fluidOf(String id) { return FluidSlots.sourceOf(id); }
    @Nullable public static Item bucketOf(String id) { return FluidSlots.bucketOf(id); }
    @Nullable public static LiquidBlock blockOf(String id) { return FluidSlots.blockOf(id); }
    @Nullable public static String idOf(Fluid fluid) { return FluidSlots.idOf(fluid); }

    public static int withAlpha(int argb) { return (argb >>> 24) == 0 ? argb | 0xFF000000 : argb; }

    @Override public String id() { return id; }
    @Override public AdditionalSlots.Kind kind() { return AdditionalSlots.Kind.FLUID; }

    @Override
    public CompoundTag encode(MinecraftServer server) {
        var tag = new CompoundTag();
        tag.putInt("color", color);
        tag.putInt("fog", fog == null ? color & 0xFFFFFF : fog);
        tag.putString("still", still);
        tag.putString("flowing", flowing);
        tag.putInt("light", light);
        tag.putInt("viscosity", viscosity);
        tag.putInt("density", density);
        tag.putInt("tickRate", tickRate);
        tag.putInt("distance", flowDistance);
        tag.putBoolean("infinite", infinite);
        tag.putBoolean("flammable", flammable);
        tag.putInt("temperature", temperature);
        return tag;
    }
}
