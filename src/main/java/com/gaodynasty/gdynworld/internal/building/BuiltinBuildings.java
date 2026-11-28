package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Buildings that ship with the mod. Their blueprints are defined in code and loaded into the vanilla
 * structure template manager on server start (in memory, not written to disk), so they behave exactly
 * like player-saved blueprints. The type is (re)registered each start so changes here take effect.
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class BuiltinBuildings {
    public static final ResourceLocation BASIC_ENERGY_STATION =
            ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "basic_energy_station");
    private static final ResourceLocation BASIC_ENERGY_STATION_STRUCTURE =
            ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "builtin/basic_energy_station");

    private BuiltinBuildings() {}

    @SubscribeEvent
    static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        Map<BlockPos, BlockState> blocks = basicEnergyStation();
        Vec3i size = register(server, BASIC_ENERGY_STATION_STRUCTURE, blocks);
        BuildingTypes.get(server).put(new BuildingType(BASIC_ENERGY_STATION, "Basic Energy Station",
                BASIC_ENERGY_STATION_STRUCTURE, BuildingCategory.CONSTRUCTIBLE, size, 0, 9));
        Map<BlockPos, BlockState> hut = basicHut();
        Vec3i hutSize = register(server, BASIC_HUT_STRUCTURE, hut);
        BuildingTypes.get(server).put(new BuildingType(BASIC_HUT, "Basic Hut",
                BASIC_HUT_STRUCTURE, BuildingCategory.CONSTRUCTIBLE, hutSize, 2, 9, 0)); // a hut claims only its own chunk
        BuildingSync.sendTypes(server);
    }

    public static final ResourceLocation BASIC_HUT =
            ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "basic_hut");
    private static final ResourceLocation BASIC_HUT_STRUCTURE =
            ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "builtin/basic_hut");

    /**
     * Basic hut, 5×7×5, all wood (houses 2, 9 storage slots):
     * <pre>
     * y0    oak plank floor, log corners
     * y1-3  log corner posts, plank walls, an oak door in the front (north) wall,
     *       glass windows on the other three sides, a crafting table and a wall torch inside
     * y4    spruce stair eaves all round, plank ceiling
     * y5    inner ring of stairs, y6 a slab on top (a small hip roof)
     * </pre>
     */
    private static Map<BlockPos, BlockState> basicHut() {
        Map<BlockPos, BlockState> m = new LinkedHashMap<>();
        BlockState log = Blocks.OAK_LOG.defaultBlockState();
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        BlockState glass = Blocks.GLASS.defaultBlockState();
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                boolean edgeX = x == 0 || x == 4, edgeZ = z == 0 || z == 4;
                m.put(new BlockPos(x, 0, z), edgeX && edgeZ ? log : planks);
                for (int y = 1; y <= 3; y++) {
                    if (edgeX && edgeZ) {
                        m.put(new BlockPos(x, y, z), log);
                    } else if (edgeX || edgeZ) {
                        m.put(new BlockPos(x, y, z), planks);
                    }
                }
            }
        }
        // Door (front = north side, z = 0), opening into the hut.
        BlockState door = Blocks.OAK_DOOR.defaultBlockState()
                .setValue(net.minecraft.world.level.block.DoorBlock.FACING, Direction.SOUTH);
        m.put(new BlockPos(2, 1, 0), door.setValue(net.minecraft.world.level.block.DoorBlock.HALF,
                net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER));
        m.put(new BlockPos(2, 2, 0), door.setValue(net.minecraft.world.level.block.DoorBlock.HALF,
                net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
        // Windows.
        m.put(new BlockPos(0, 2, 2), glass);
        m.put(new BlockPos(4, 2, 2), glass);
        m.put(new BlockPos(2, 2, 4), glass);
        // Inside.
        m.put(new BlockPos(1, 1, 3), Blocks.CRAFTING_TABLE.defaultBlockState());
        m.put(new BlockPos(2, 2, 3), Blocks.WALL_TORCH.defaultBlockState()
                .setValue(net.minecraft.world.level.block.WallTorchBlock.FACING, Direction.NORTH));
        // Roof: eaves of stairs facing up toward the middle, planks inside, then a smaller ring and a cap.
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                Direction toward = roofFacing(x, z, 0, 4);
                m.put(new BlockPos(x, 4, z), toward != null ? stairs(toward) : planks);
            }
        }
        for (int x = 1; x <= 3; x++) {
            for (int z = 1; z <= 3; z++) {
                Direction toward = roofFacing(x, z, 1, 3);
                m.put(new BlockPos(x, 5, z), toward != null ? stairs(toward) : planks);
            }
        }
        m.put(new BlockPos(2, 6, 2), Blocks.SPRUCE_SLAB.defaultBlockState());
        return m;
    }

    /** For a cell on the ring [lo, hi]: the direction toward the inside (stairs rise that way); null inside. */
    @org.jetbrains.annotations.Nullable
    private static Direction roofFacing(int x, int z, int lo, int hi) {
        if (z == lo) {
            return Direction.SOUTH;
        }
        if (z == hi) {
            return Direction.NORTH;
        }
        if (x == lo) {
            return Direction.EAST;
        }
        if (x == hi) {
            return Direction.WEST;
        }
        return null;
    }

    private static BlockState stairs(Direction facing) {
        return Blocks.SPRUCE_STAIRS.defaultBlockState().setValue(net.minecraft.world.level.block.StairBlock.FACING, facing);
    }

    /**
     * Basic energy station, 5×7×5:
     * <pre>
     * y0  5×5 iron base, deepslate corner stones
     * y1-2  3×3 redstone core; iron-bar posts on the corners; redstone lamps (lit by the core) mid-side
     * y3  3×3 iron cap with polished deepslate corners of the ring as slabs
     * y4-5  iron chimney, y6 lightning rod
     * </pre>
     */
    private static Map<BlockPos, BlockState> basicEnergyStation() {
        Map<BlockPos, BlockState> m = new LinkedHashMap<>();
        BlockState iron = Blocks.IRON_BLOCK.defaultBlockState();
        BlockState corner = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
        BlockState core = Blocks.REDSTONE_BLOCK.defaultBlockState();
        BlockState bars = Blocks.IRON_BARS.defaultBlockState();
        BlockState lamp = Blocks.REDSTONE_LAMP.defaultBlockState().setValue(RedstoneLampBlock.LIT, true);
        BlockState slab = Blocks.POLISHED_DEEPSLATE_SLAB.defaultBlockState();
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                boolean edgeX = x == 0 || x == 4, edgeZ = z == 0 || z == 4;
                m.put(new BlockPos(x, 0, z), edgeX && edgeZ ? corner : iron);
            }
        }
        for (int y = 1; y <= 2; y++) {
            for (int x = 1; x <= 3; x++) {
                for (int z = 1; z <= 3; z++) {
                    m.put(new BlockPos(x, y, z), core);
                }
            }
            for (int[] c : new int[][] {{0, 0}, {0, 4}, {4, 0}, {4, 4}}) {
                m.put(new BlockPos(c[0], y, c[1]), bars);
            }
            for (int[] s : new int[][] {{2, 0}, {0, 2}, {4, 2}, {2, 4}}) {
                m.put(new BlockPos(s[0], y, s[1]), lamp);
            }
        }
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                boolean inner = x >= 1 && x <= 3 && z >= 1 && z <= 3;
                boolean corner4 = (x == 0 || x == 4) && (z == 0 || z == 4);
                if (inner) {
                    m.put(new BlockPos(x, 3, z), iron);
                } else if (corner4) {
                    m.put(new BlockPos(x, 3, z), slab);
                }
            }
        }
        m.put(new BlockPos(2, 4, 2), iron);
        m.put(new BlockPos(2, 5, 2), iron);
        m.put(new BlockPos(2, 6, 2), Blocks.LIGHTNING_ROD.defaultBlockState());
        return m;
    }

    /** Loads the blocks as a vanilla structure template (vanilla .nbt layout); returns its size. */
    private static Vec3i register(MinecraftServer server, ResourceLocation id, Map<BlockPos, BlockState> blocks) {
        int sx = 0, sy = 0, sz = 0;
        List<BlockState> palette = new ArrayList<>();
        ListTag blockList = new ListTag();
        for (Map.Entry<BlockPos, BlockState> e : blocks.entrySet()) {
            BlockPos p = e.getKey();
            sx = Math.max(sx, p.getX() + 1);
            sy = Math.max(sy, p.getY() + 1);
            sz = Math.max(sz, p.getZ() + 1);
            int index = palette.indexOf(e.getValue());
            if (index < 0) {
                index = palette.size();
                palette.add(e.getValue());
            }
            CompoundTag b = new CompoundTag();
            b.put("pos", intList(p.getX(), p.getY(), p.getZ()));
            b.putInt("state", index);
            blockList.add(b);
        }
        ListTag paletteTag = new ListTag();
        palette.forEach(s -> paletteTag.add(NbtUtils.writeBlockState(s)));
        CompoundTag tag = new CompoundTag();
        tag.put("size", intList(sx, sy, sz));
        tag.put("palette", paletteTag);
        tag.put("blocks", blockList);
        tag.put("entities", new ListTag());
        tag.putInt("DataVersion", SharedConstants.getCurrentVersion().getDataVersion().getVersion());
        StructureTemplate template = server.getStructureManager().getOrCreate(id);
        template.load(BuiltInRegistries.BLOCK.asLookup(), tag);
        return new Vec3i(sx, sy, sz);
    }

    private static ListTag intList(int... values) {
        ListTag list = new ListTag();
        for (int v : values) {
            list.add(IntTag.valueOf(v));
        }
        return list;
    }
}
