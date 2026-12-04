package custom;

import com.gaodynasty.gdynworld.api.script.Bar;
import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.registry.GdynTags;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;

/** 供电时每 200 刻往下推进一层，采出方块的掉落物进入料桶。 */
public class QuarryExtraction extends BuildingScript {
    private static final BlockPos SHAFT = new BlockPos(4, 0, 4);
    private static final BlockPos BARREL = new BlockPos(1, 1, 4);
    private static final String DEPTH = "gdynworld:quarry_depth";
    private static final int MAX_DEPTH = 48;

    private record Cell(BlockPos pos, BlockState state, List<ItemStack> drops) {}

    @Update(interval = 200)
    public void mine(BuildingInstance building) {
        ServerLevel level = building.level();
        int depth = (int) Math.min(MAX_DEPTH, building.customStock(DEPTH));
        if (level == null || depth >= MAX_DEPTH || !building.functional() || building.demolishing()
                || !MiningPower.available(level, building)) {
            return;
        }
        var storage = building.storage();
        if (storage.getSlots() == 0) {
            return;
        }
        var preview = new ItemStackHandler(storage.getSlots());
        for (int slot = 0; slot < storage.getSlots(); slot++) {
            preview.setStackInSlot(slot, storage.getStackInSlot(slot).copy());
        }
        BlockPos center = building.origin().offset(SHAFT.rotate(building.rotation())).below(depth + 1);
        if (level.isOutsideBuildHeight(center)) {
            return;
        }
        BlockPos min = center.offset(-1, 0, -1);
        BlockPos max = center.offset(1, 0, 1);
        BoundingBox layerBounds = BoundingBox.fromCorners(min, max);
        var manager = BuildingManager.get(level);
        if (manager.all().stream().anyMatch(other -> other.bounds().intersects(layerBounds))) {
            return;
        }
        List<Cell> layer = new ArrayList<>(9);
        var pick = new ItemStack(Items.DIAMOND_PICKAXE);
        for (BlockPos candidate : BlockPos.betweenClosed(min, max)) {
            BlockPos pos = candidate.immutable();
            if (!level.isLoaded(pos) || !level.getWorldBorder().isWithinBounds(pos)) {
                return;
            }
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            if (!state.is(GdynTags.NPC_DIGGABLE) || state.hasBlockEntity() || !state.getFluidState().isEmpty()
                    || state.getDestroySpeed(level, pos) < 0.0F) {
                return;
            }
            for (Direction direction : Direction.values()) {
                BlockPos neighbor = pos.relative(direction);
                if (!level.isLoaded(neighbor) || !level.getFluidState(neighbor).isEmpty()) {
                    return;
                }
            }
            List<ItemStack> drops = Block.getDrops(state, level, pos, null, null, pick);
            for (ItemStack drop : drops) {
                if (!Gdyn.Items.put(preview, drop.copy()).isEmpty()) {
                    return;
                }
            }
            layer.add(new Cell(pos, state, drops));
        }
        BlockPos barrel = building.origin().offset(BARREL.rotate(building.rotation()));
        for (Cell cell : layer) {
            if (level.getBlockState(cell.pos()) != cell.state() || !level.destroyBlock(cell.pos(), false)) {
                return;
            }
            for (ItemStack drop : cell.drops()) {
                ItemStack leftover = Gdyn.Items.put(storage, drop);
                if (!leftover.isEmpty()) {
                    Block.popResource(level, barrel.above(), leftover);
                }
            }
        }
        building.setCustomStock(DEPTH, depth + 1L);
        manager.setDirty();
    }

    @Override
    public List<Bar> bars(BuildingInstance building) {
        boolean powered = building.level() != null && MiningPower.available(building.level(), building);
        return List.of(Bar.of("bar.gdynworld.quarry.depth", building.customStock(DEPTH), MAX_DEPTH, 0xFF8B9AAC),
                Bar.of(powered ? "bar.gdynworld.mining.powered" : "bar.gdynworld.mining.no_power", 1,
                        powered ? 0xFF68CA80 : 0xFFCF6E57),
                Bar.stock(building, "bar.gdynworld.mining.cobblestone", Res.item(Items.COBBLESTONE), 64, 0xFF979EAC, 0xFFC0C7CD));
    }
}
