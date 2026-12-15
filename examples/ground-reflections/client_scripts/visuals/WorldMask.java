package visuals;

import com.gaodynasty.gdynworld.api.script.Shaders;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;

/** Local selection volume. Own one per texture ID. Tick and close on the client thread. */
public final class WorldMask implements AutoCloseable {
    @FunctionalInterface public interface Selector {
        /** The cursor is reused. Do not store or mutate it. */
        boolean test(ClientLevel world, BlockPos cursor, BlockState state);
    }

    private static final int SIDE = 32, HEIGHT = 16;
    private final ResourceLocation id;
    private final Selector selector;
    private final DynamicTexture texture;
    private boolean requested;
    private ClientLevel lastWorld;
    private BlockPos center;
    private long sampled;

    public WorldMask(ResourceLocation id, Selector selector) {
        if (!id.getPath().endsWith(".png") || id.getNamespace().equals("server"))
            throw new IllegalArgumentException(id.toString());
        this.id = id;
        this.selector = java.util.Objects.requireNonNull(selector);
        texture = new DynamicTexture(SIDE, SIDE * HEIGHT + 1, true) {
            @Override public int getId() {
                requested = true;
                return super.getId();
            }
        };
        texture.upload();
        Minecraft.getInstance().getTextureManager().register(id, texture);
        requested = false;
    }

    public Shaders.Look bind(Shaders.Look look) {
        return look.texture("CellSampler", id.toString()).uniform("UseCells", 1);
    }

    public void tick() {
        if (!requested) return;
        requested = false;
        var mc = Minecraft.getInstance();
        var world = mc.level;
        if (world == null) return;
        BlockPos eye = BlockPos.containing(mc.gameRenderer.getMainCamera().getPosition());
        long now = world.getGameTime();
        if (lastWorld == world && center != null && eye.distManhattan(center) < 4
                && now >= sampled && now - sampled < 4) return;
        var image = texture.getPixels();
        if (image == null) return;
        BlockPos origin = eye.offset(-SIDE / 2, -HEIGHT / 2, -SIDE / 2);
        // NativeImage stores ABGR. Row zero contains the low bytes of the world origin.
        image.setPixelRGBA(0, 0, 0xff000000 | (origin.getX() & 255)
                | ((origin.getY() & 255) << 8) | ((origin.getZ() & 255) << 16));
        var cursor = new BlockPos.MutableBlockPos();
        for (int z = 0; z < SIDE; z++) for (int x = 0; x < SIDE; x++) {
            cursor.setWithOffset(origin, x, 0, z);
            var chunk = world.getChunkSource().getChunk(cursor.getX() >> 4, cursor.getZ() >> 4,
                    net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false);
            for (int y = 0; y < HEIGHT; y++) {
                cursor.setY(origin.getY() + y);
                boolean match = chunk != null && !world.isOutsideBuildHeight(cursor)
                        && selector.test(world, cursor, chunk.getBlockState(cursor));
                image.setPixelRGBA(x, 1 + y * SIDE + z, match ? -1 : 0);
            }
        }
        texture.upload();
        requested = false;
        sampled = now;
        center = eye;
        lastWorld = world;
    }

    @Override public void close() {
        Minecraft.getInstance().getTextureManager().release(id);
        lastWorld = null;
    }
}
