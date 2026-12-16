package visuals;

import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;

import com.gaodynasty.gdynworld.api.script.ScriptFluid;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import java.util.LinkedHashMap;
import java.util.Optional;

/** Client thread only. The last override wins until its owner removes it. */
public final class GroundReflections extends ClientScript {
    public record Settings(float ground, float metal, float distance, float minUp) {
        public Settings {
            if (!(ground >= 0 && ground <= 1 && metal >= 0 && metal <= 1
                    && distance >= 1 && distance <= 10 && minUp >= 0 && minUp <= 1))
                throw new IllegalArgumentException("ground, metal, minUp: [0,1], distance: [1,10]");
        }
    }

    public static final Settings DEFAULT = new Settings(1, 1, 10, .94f);
    private record Layer(Settings settings, WorldMask.Selector selector) {}
    private static final Layer BASE = new Layer(DEFAULT, null);
    private static final LinkedHashMap<String, Layer> overrides = new LinkedHashMap<>();
    private static GroundReflections active;
    private long handle;
    private Layer applied;
    // Owned only by a filtered layer. It is not an always-bound client component.
    private Optional<WorldMask> mask = Optional.empty();

    private static Layer layer() {
        return overrides.isEmpty() ? BASE : overrides.lastEntry().getValue();
    }

    public static Settings current() {
        return layer().settings();
    }

    public static void set(String owner, Settings value) {
        set(owner, value, null);
    }

    /** Restrict this layer to one fluid, including flowing variants. Unknown IDs match nothing. */
    public static void onlyFluid(String owner, String fluidId, Settings value) {
        var key = ResourceLocation.parse(fluidId);
        var vanilla = BuiltInRegistries.FLUID.getOptional(key).orElse(null);
        set(owner, value, (world, pos, state) -> {
            var fluid = state.getFluidState();
            // A waterlogged fence is not a free liquid surface.
            if (fluid.isEmpty() || !state.is(fluid.createLegacyBlock().getBlock())) return false;
            var type = fluid.getType();
            String logical = ScriptFluid.idOf(type);
            return logical != null ? logical.equals(key.toString()) : vanilla != null && type.isSame(vanilla);
        });
    }

    public static void set(String owner, Settings value, WorldMask.Selector selector) {
        if (owner == null || owner.isBlank() || value == null) throw new IllegalArgumentException();
        overrides.putLast(owner, new Layer(value, selector));
        if (active != null) active.refresh();
    }

    public static void remove(String owner) {
        if (overrides.remove(owner) != null && active != null) active.refresh();
    }

    @Override public void init() {
        active = this;
        refresh();
    }

    private void release() {
        if (handle != 0) ClientShaders.stop(handle);
        handle = 0;
        mask.ifPresent(WorldMask::close);
        mask = Optional.empty();
        applied = null;
    }

    private void refresh() {
        Layer layer = layer();
        if (layer.equals(applied)) return;
        release();
        Settings next = layer.settings();
        boolean filtered = layer.selector() != null;
        if (next.ground() == 0 && (filtered || next.metal() == 0)) return;
        var look = Shaders.screen().loop().uniform("WorldPost", 1)
                .uniform("MaterialInput", 1).uniform("RequiresReflections", 1)
                .param(0, next.ground()).param(1, filtered ? 0 : next.metal())
                .param(2, next.distance()).param(3, next.minUp());
        if (filtered) {
            var cells = new WorldMask(ResourceLocation.parse("visuals:reflection_cells.png"), layer.selector());
            mask = Optional.of(cells);
            cells.bind(look);
        } else look.uniform("UseCells", 0);
        handle = ClientShaders.screen("server:reflections", look);
        applied = layer;
    }

    @Override public void tick() {
        mask.ifPresent(WorldMask::tick);
    }

    @Override public void close() {
        active = null;
        release();
    }
}
