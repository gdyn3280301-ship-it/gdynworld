package com.gaodynasty.gdynworld.internal.slot.content;

import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.List;

/**
 * 方块空位：外观、硬度、亮度、声音、形状按绑定的 {@link ContentSpec}（两端都有），行为交给脚本的 {@link ScriptBlock}（服务端）。
 * 都带一个水平朝向（声明了 {@code facing} 才按玩家朝向放，否则一直朝北）和状态号 {@link #STAGE}（0～15，
 * 每个状态的外观、亮度、形状、信号按 {@link ContentSpec#stage}）。
 */
public final class SlotBlock extends Block implements net.minecraft.world.level.block.EntityBlock {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final net.minecraft.world.level.block.state.properties.IntegerProperty STAGE =
            net.minecraft.world.level.block.state.properties.IntegerProperty.create("stage", 0, ContentSpec.MAX_STAGES - 1);

    public final ContentSlots.BlockPool pool;
    public final int index;
    @Nullable public String boundId;
    @Nullable public ContentSpec spec;
    /** 按状态、朝向（北、南、西、东的 2D 序号）算好的形状；状态超出的用第 0 个。 */
    private VoxelShape[][] shapes = {{Shapes.block(), Shapes.block(), Shapes.block(), Shapes.block()}};
    private SoundType sound = SoundType.STONE;

    SlotBlock(ContentSlots.BlockPool pool, int index, Properties properties) {
        super(properties);
        this.pool = pool;
        this.index = index;
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(STAGE, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, STAGE);
    }

    /** 这个状态的描述（没绑定返回 null）。 */
    @Nullable
    public ContentSpec spec(BlockState state) {
        ContentSpec s = spec;
        return s == null ? null : s.stage(state.getValue(STAGE));
    }

    private volatile BlockHull[] hulls;

    public BlockHull hull(BlockState state) {
        BlockHull[] current = hulls;
        return current == null ? null : current[state.getValue(FACING).get2DDataValue()];
    }

    void bind(@Nullable String id, @Nullable ContentSpec spec) {
        BlockHull[] built = null;
        if (spec != null && !spec.hull().isEmpty()) {
            built = new BlockHull[4];
            var north = BlockHull.create(spec.hull(), Direction.NORTH);
            for (Direction d : Direction.Plane.HORIZONTAL)
                built[d.get2DDataValue()] = !spec.facing() || d==Direction.NORTH ? north : BlockHull.create(spec.hull(),d);
        }
        hulls = built;
        this.boundId = id;
        this.spec = spec;
        this.sound = spec != null ? ContentSlots.sound(spec.sound()) : SoundType.STONE;
        int count = spec == null ? 1 : Math.max(1, spec.stages().size());
        VoxelShape[][] all = new VoxelShape[count][4];
        for (int i = 0; i < count; i++) {
            ContentSpec st = spec == null ? null : spec.stage(i);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                all[i][d.get2DDataValue()] = st == null || st.shape().isEmpty() ? Shapes.block() : rotated(st.shape(), d);
            }
        }
        shapes = all;
    }

    /** 盒子（按朝北写的）转到这个朝向。 */
    private static VoxelShape rotated(List<float[]> boxes, Direction d) {
        VoxelShape out = Shapes.empty();
        for (float[] b : boxes) {
            double x1 = b[0], z1 = b[2], x2 = b[3], z2 = b[5];
            double[] r = switch (d) {
                case SOUTH -> new double[] {16 - x2, 16 - z2, 16 - x1, 16 - z1};
                case WEST -> new double[] {z1, 16 - x2, z2, 16 - x1};
                case EAST -> new double[] {16 - z2, x1, 16 - z1, x2};
                default -> new double[] {x1, z1, x2, z2};
            };
            out = Shapes.or(out, Block.box(r[0], b[1], r[1], r[2], b[4], r[3]));
        }
        return out.optimize();
    }

    @Override
    @Nullable
    public net.minecraft.world.level.block.entity.BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return spec != null && spec.entity() ? new SlotBlockEntity(pos, state) : null;
    }

    @Override
    @Nullable
    @SuppressWarnings("unchecked")
    public <T extends net.minecraft.world.level.block.entity.BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(
            Level level, BlockState state, net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
        if (level.isClientSide || type != ContentSlots.BLOCK_ENTITY.get()) {
            return null;
        }
        ScriptBlock h = handle();
        if (h == null || h.tickInterval() == 0) {
            return null;
        }
        int interval = h.tickInterval();
        return (net.minecraft.world.level.block.entity.BlockEntityTicker<T>) (net.minecraft.world.level.block.entity.BlockEntityTicker<SlotBlockEntity>)
                (lvl, pos, st, be) -> {
                    ScriptBlock cur = handle();
                    if (cur == null || cur.onTick == null || (lvl.getGameTime() + pos.hashCode()) % interval != 0) {
                        return;
                    }
                    try {
                        cur.onTick.tick(st, (ServerLevel) lvl, pos, be.data);
                    } catch (Throwable t) {
                        LOGGER.error("Script block {} onTick failed; disabled", boundId, t);
                        cur.onTick = null;
                    }
                };
    }

    @Override
    protected net.minecraft.world.level.block.RenderShape getRenderShape(BlockState state) {
        ContentSpec s = spec(state);
        return s != null && s.look() == ContentSpec.GEO ? net.minecraft.world.level.block.RenderShape.ENTITYBLOCK_ANIMATED
                : net.minecraft.world.level.block.RenderShape.MODEL;
    }

    @Nullable
    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (!level.isClientSide && !moved && !state.is(next.getBlock()) && level.getBlockEntity(pos) instanceof SlotBlockEntity be)
            be.dropInventory(level,pos);
        super.onRemove(state,level,pos,next,moved);
    }

    private ScriptBlock handle() {
        return boundId != null ? ContentSlots.blockHandle(boundId) : null;
    }

    @Override
    public net.minecraft.network.chat.MutableComponent getName() {
        return SlotItem.name(boundId, "block").copy();
    }

    // ---- 形状、朝向 ----

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return spec != null && spec.facing() ? defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite()) : defaultBlockState();
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (pool != ContentSlots.BlockPool.SHAPED) {
            return Shapes.block();
        }
        BlockHull hull = hull(state);
        if (hull != null) return hull.shape;
        if (spec != null && spec.carved() && level.getBlockEntity(pos) instanceof SlotBlockEntity be) {
            var grid = be.grid();
            if (grid != null) return grid.count==0 ? Shapes.block() : grid.shape();
        }
        VoxelShape[][] s = shapes;
        int stage = state.getValue(STAGE);
        return s[stage < s.length ? stage : 0][state.getValue(FACING).get2DDataValue()];
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (pool == ContentSlots.BlockPool.GHOST) return Shapes.empty();
        if (spec!=null && spec.carved() && level.getBlockEntity(pos) instanceof SlotBlockEntity be) {
            var grid=be.grid();
            if(grid!=null) return grid.shape();
        }
        return getShape(state,level,pos,context);
    }

    // ---- 可以随时改的性质 ----

    @Override
    public int getLightEmission(BlockState state, BlockGetter level, BlockPos pos) {
        ContentSpec s = spec(state);
        return s != null ? s.light() : 0;
    }

    // ---- 红石 ----

    @Override
    protected boolean isSignalSource(BlockState state) {
        ContentSpec s = spec(state);
        return s != null && s.signal() > 0;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        ContentSpec s = spec(state);
        return s != null ? s.signal() : 0;
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor, BlockPos from, boolean moving) {
        super.neighborChanged(state, level, pos, neighbor, from, moving);
        ScriptBlock h = handle();
        if (h != null && h.onNeighbor != null && !level.isClientSide) {
            try {
                h.onNeighbor.changed(state, level, pos, level.getBestNeighborSignal(pos));
            } catch (Throwable t) {
                LOGGER.error("Script block {} failed in onNeighbor", boundId, t);
            }
        }
    }

    @Override
    public SoundType getSoundType(BlockState state, LevelReader level, BlockPos pos, @Nullable Entity entity) {
        return sound;
    }

    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        float hardness = spec != null ? spec.hardness() : 1.5F;
        if (hardness < 0) {
            return 0;
        }
        boolean ok = canHarvestBlock(state, level, pos, player);
        return player.getDigSpeed(state, pos) / Math.max(hardness, 0.0001F) / (ok ? 30 : 100);
    }

    @Override
    public boolean canHarvestBlock(BlockState state, BlockGetter level, BlockPos pos, Player player) {
        return spec == null || !spec.needsTool() || player.getMainHandItem().isCorrectToolForDrops(state);
    }

    @Override
    public float getExplosionResistance(BlockState state, BlockGetter level, BlockPos pos, Explosion explosion) {
        float h = spec != null ? spec.hardness() : 1.5F;
        return h < 0 ? 3_600_000 : Math.max(h, 0) * 3;
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        ScriptBlock h = handle();
        if (h != null && h.drops != null) {
            try {
                return h.drops.drops(state);
            } catch (Throwable t) {
                LOGGER.error("Script block {} failed in drops", boundId, t);
            }
        }
        return boundId != null ? List.of(new ItemStack(asItem())) : List.of();
    }

    // ---- 行为 ----

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) {
            return spec != null && spec.hasUse() ? InteractionResult.SUCCESS : InteractionResult.PASS;
        }
        ScriptBlock h = handle();
        if (h != null && h.onUse != null) {
            try {
                return h.onUse.use(state, level, pos, player, hit);
            } catch (Throwable t) {
                LOGGER.error("Script block {} failed in onUse", boundId, t);
                return InteractionResult.FAIL;
            }
        }
        return InteractionResult.PASS;
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        ScriptBlock h = handle();
        if (h != null && h.onInside != null && !level.isClientSide) {
            try {
                h.onInside.touch(state, level, pos, entity);
            } catch (Throwable t) {
                LOGGER.error("Script block {} failed in onInside", boundId, t);
            }
        }
    }

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        ScriptBlock h = handle();
        if (h != null && h.onStep != null && !level.isClientSide) {
            try {
                h.onStep.touch(state, level, pos, entity);
            } catch (Throwable t) {
                LOGGER.error("Script block {} failed in onStep", boundId, t);
            }
        }
    }

    @Override
    protected boolean isRandomlyTicking(BlockState state) {
        ScriptBlock h = handle();
        return h != null && h.onRandomTick != null;
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        ScriptBlock h = handle();
        if (h != null && h.onRandomTick != null) {
            try {
                h.onRandomTick.tick(state, level, pos, random);
            } catch (Throwable t) {
                LOGGER.error("Script block {} failed in onRandomTick", boundId, t);
            }
        }
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        ScriptBlock h = handle();
        if (h != null && h.onPlace != null && !level.isClientSide && !old.is(this)) {
            try {
                h.onPlace.placed(state, level, pos);
            } catch (Throwable t) {
                LOGGER.error("Script block {} failed in onPlace", boundId, t);
            }
        }
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        ScriptBlock h = handle();
        if (h != null && h.onBreak != null && !level.isClientSide) {
            try {
                h.onBreak.broken(state, level, pos, player);
            } catch (Throwable t) {
                LOGGER.error("Script block {} failed in onBreak", boundId, t);
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }
}
