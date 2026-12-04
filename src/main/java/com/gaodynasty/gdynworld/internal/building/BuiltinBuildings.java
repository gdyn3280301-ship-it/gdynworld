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
 * 它们的蓝图在服务器启动时被定义为代码，并在服务器启动时加载到 原版结构模板管理器中 (在内存中，而不是写入磁盘中),因此它们表现就像玩家保存的 蓝图一样。每次启动时，类型都会 (重新) 注册，
 * 因此在这里的变化生效。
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
                BASIC_ENERGY_STATION_STRUCTURE, BuildingCategory.CONSTRUCTIBLE, size, 0, 0));
        Map<BlockPos, BlockState> hut = basicHut();
        Vec3i hutSize = register(server, BASIC_HUT_STRUCTURE, hut);
        BuildingTypes.get(server).put(new BuildingType(BASIC_HUT, "Basic Hut",
                BASIC_HUT_STRUCTURE, BuildingCategory.CONSTRUCTIBLE, hutSize, 2, 0, 0)); // 一个小屋只要求自己的 区块
        Vec3i warehouseSize = register(server, WAREHOUSE_STRUCTURE, warehouse());
        BuildingTypes.get(server).put(new BuildingType(WAREHOUSE, "Warehouse",
                WAREHOUSE_STRUCTURE, BuildingCategory.CONSTRUCTIBLE, warehouseSize, 0, 0, 1));
        BuildingSync.sendTypes(server);
    }

    public static final ResourceLocation WAREHOUSE = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "warehouse");
    private static final ResourceLocation WAREHOUSE_STRUCTURE = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "builtin/warehouse");

    /**
     * 仓库，7×5×7:石床，木柱，板墙，前面有宽的门口 (北),内部有六个存储箱 (存储箱),一层天花板。
     */
    private static Map<BlockPos, BlockState> warehouse() {
        Map<BlockPos, BlockState> m = new LinkedHashMap<>();
        BlockState floor = Blocks.STONE_BRICKS.defaultBlockState();
        BlockState log = Blocks.SPRUCE_LOG.defaultBlockState();
        BlockState planks = Blocks.SPRUCE_PLANKS.defaultBlockState();
        BlockState crate = com.gaodynasty.gdynworld.internal.registry.GdynBlocks.STORAGE_CRATE.get().defaultBlockState();
        for (int x = 0; x < 7; x++) {
            for (int z = 0; z < 7; z++) {
                m.put(new BlockPos(x, 0, z), floor);
                boolean edgeX = x == 0 || x == 6, edgeZ = z == 0 || z == 6;
                for (int y = 1; y <= 3; y++) {
                    boolean doorway = z == 0 && x >= 2 && x <= 4 && y <= 2;
                    if (edgeX && edgeZ) {
                        m.put(new BlockPos(x, y, z), log);
                    } else if ((edgeX || edgeZ) && !doorway) {
                        m.put(new BlockPos(x, y, z), planks);
                    }
                }
                m.put(new BlockPos(x, 4, z), Blocks.SPRUCE_SLAB.defaultBlockState());
            }
        }
        for (int[] c : new int[][] {{1, 5}, {2, 5}, {4, 5}, {5, 5}, {1, 3}, {5, 3}}) {
            m.put(new BlockPos(c[0], 1, c[1]), crate);
        }
        return m;
    }

    public static final ResourceLocation BASIC_HUT =
            ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "basic_hut");
    private static final ResourceLocation BASIC_HUT_STRUCTURE =
            ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "builtin/basic_hut");

    /**
     * 基本小屋，5×7×5,全部木材 (房屋2,9个存储槽):
     * <pre>
     * y0    橡木木板地面，四角用原木
     * y1–3  原木角柱与木板墙，正面（北侧）有一扇橡木门
     *       其余三面是玻璃窗，室内有工作台和墙上火把
     * y4    一圈云杉楼梯组成屋檐，天花板使用木板
     * y5    内圈楼梯，y6 用台阶封顶，形成小型四坡屋顶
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
        // 门 (前面=北侧，z=0),进入小屋。
        BlockState door = Blocks.OAK_DOOR.defaultBlockState()
                .setValue(net.minecraft.world.level.block.DoorBlock.FACING, Direction.SOUTH);
        m.put(new BlockPos(2, 1, 0), door.setValue(net.minecraft.world.level.block.DoorBlock.HALF,
                net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER));
        m.put(new BlockPos(2, 2, 0), door.setValue(net.minecraft.world.level.block.DoorBlock.HALF,
                net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
        // 窗户。
        m.put(new BlockPos(0, 2, 2), glass);
        m.put(new BlockPos(4, 2, 2), glass);
        m.put(new BlockPos(2, 2, 4), glass);
        // 在里面。
        m.put(new BlockPos(1, 1, 3), Blocks.CRAFTING_TABLE.defaultBlockState());
        m.put(new BlockPos(3, 1, 3), Blocks.CHEST.defaultBlockState()
                .setValue(net.minecraft.world.level.block.ChestBlock.FACING, Direction.NORTH)); // 屋子的仓库
        m.put(new BlockPos(2, 2, 3), Blocks.WALL_TORCH.defaultBlockState()
                .setValue(net.minecraft.world.level.block.WallTorchBlock.FACING, Direction.NORTH));
        // 屋顶：楼梯面向中方，内面有板块，然后有一个较小的戒指和帽子。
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

    /** 环上的格位 (lo,hi):向内方向 (楼梯朝着那个方向上升); null内面。 */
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
     * 基本能源站，5×7×5:
     * <pre>
     * y0    5×5 的铁块底座，四角使用深板岩
     * y1–2  3×3 的红石核心，四角是铁栏杆，每侧中间的红石灯由核心点亮
     * y3    3×3 的铁块顶盖，外圈角落使用磨制深板岩台阶
     * y4–5  铁块烟囱，y6 放置避雷针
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
        // 建筑仓储使用南侧原红石灯柱位置上的仓储箱。
        m.put(new BlockPos(2, 1, 4), com.gaodynasty.gdynworld.internal.registry.GdynBlocks.STORAGE_CRATE.get().defaultBlockState());
        return m;
    }

    /** 将方块加载为原版结构模板 (原版 .nbt布局);返回其尺寸。 */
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
