package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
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
        BuildingTypes.get(server).put(new BuildingType(BASIC_ENERGY_STATION, "基础能源站",
                BASIC_ENERGY_STATION_STRUCTURE, BuildingCategory.CONSTRUCTIBLE, size));
        BuildingSync.sendTypes(server);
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
