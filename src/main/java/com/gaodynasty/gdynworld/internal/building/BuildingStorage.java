package com.gaodynasty.gdynworld.internal.building;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.util.ArrayList;
import java.util.List;

/**
 * 建筑仓储由现有容器组成。只有蓝图指定的容器位置上仍放着正确方块时才计入，玩家另外摆的箱子不计入。仓储通过 NeoForge 的物品处理能力实时访问容器，因此玩家、漏斗和 NPC 操作的是同一批物品。
 */
public final class BuildingStorage {
    // Keep only the blueprint's container cells. Live block states and capabilities are never cached.
    record Layout(net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate template,
                  List<Cell> cells) {}
    private record Cell(BlockPos pos, BlockState expected) {}

    private BuildingStorage() {}

    /** 建筑物容器作为一个处理器 (如果没有，则空，或者它们已经消失/卸载). */
    public static IItemHandlerModifiable of(ServerLevel level, BuildingInstance building) {
        List<IItemHandler> parts = new ArrayList<>();
        for (Cell cell : positions(level, building)) {
            BlockPos pos = cell.pos;
            if (!level.isLoaded(pos)) continue;
            BlockState want = cell.expected;
            if (want == null || !Dyeables.matches(level.getBlockState(pos), want)) {
                continue; // 而不是 蓝图所载的容器
            }
            IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
            if (handler != null) {
                parts.add(handler);
            }
        }
        return new Combined(parts);
    }

    /** 蓝图位置上、方块对得上的那些格子（物品、液体、电的仓储都从这里找）。 */
    private static List<BlockPos> valid(ServerLevel level, BuildingInstance building) {
        List<BlockPos> out = new ArrayList<>();
        for (Cell cell : positions(level, building)) {
            BlockPos pos = cell.pos;
            if (!level.isLoaded(pos)) continue;
            BlockState want = cell.expected;
            if (want != null && Dyeables.matches(level.getBlockState(pos), want)) {
                out.add(pos);
            }
        }
        return out;
    }

    /** 建筑的液体仓储：蓝图位置上能装液体的方块（NeoForge 液体接口，比如别的模组的储罐）。 */
    public static List<net.neoforged.neoforge.fluids.capability.IFluidHandler> fluids(ServerLevel level, BuildingInstance building) {
        List<net.neoforged.neoforge.fluids.capability.IFluidHandler> out = new ArrayList<>();
        for (BlockPos pos : valid(level, building)) {
            var h = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, null);
            if (h != null) {
                out.add(h);
            }
        }
        return out;
    }

    /** 建筑的电仓储：蓝图位置上能存电的方块（NeoForge 能量接口，FE）。 */
    public static List<net.neoforged.neoforge.energy.IEnergyStorage> energy(ServerLevel level, BuildingInstance building) {
        List<net.neoforged.neoforge.energy.IEnergyStorage> out = new ArrayList<>();
        for (BlockPos pos : valid(level, building)) {
            var h = level.getCapability(Capabilities.EnergyStorage.BLOCK, pos, null);
            if (h != null) {
                out.add(h);
            }
        }
        return out;
    }

    /** 这类 蓝图是否包含任何容器。 */
    public static boolean hasContainers(ServerLevel level, BuildingInstance building) {
        return !positions(level, building).isEmpty();
    }

    private static List<Cell> positions(ServerLevel level, BuildingInstance building) {
        BuildingType type = BuildingTypes.get(level.getServer()).get(building.typeId());
        var template = type == null ? null : Blueprints.get(level, type.structure());
        if (template == null) {
            building.storageLayout = null;
            return List.of();
        }
        Layout layout = building.storageLayout;
        if (layout == null || layout.template != template) {
            List<Cell> cells = new ArrayList<>();
            BlueprintCells.placed(BlueprintCells.of(template), building.origin(), building.rotation()).forEach((pos, state) -> {
                if (state.hasBlockEntity()) cells.add(new Cell(pos.immutable(), state));
            });
            building.storageLayout = layout = new Layout(template, List.copyOf(cells));
        }
        return layout.cells;
    }

    /** 一个多个处理器，一个一个。 */
    private static final class Combined implements IItemHandlerModifiable {
        private final List<IItemHandler> parts;
        private final int[] starts;
        private final int size;

        Combined(List<IItemHandler> parts) {
            this.parts = parts;
            this.starts = new int[parts.size()];
            int total = 0;
            for (int i = 0; i < parts.size(); i++) {
                starts[i] = total;
                total += parts.get(i).getSlots();
            }
            this.size = total;
        }

        private int part(int slot) {
            for (int i = parts.size() - 1; i >= 0; i--) {
                if (slot >= starts[i]) {
                    return i;
                }
            }
            return 0;
        }

        @Override
        public int getSlots() {
            return size;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            int p = part(slot);
            return slot < size ? parts.get(p).getStackInSlot(slot - starts[p]) : ItemStack.EMPTY;
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            int p = part(slot);
            return slot < size ? parts.get(p).insertItem(slot - starts[p], stack, simulate) : stack;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            int p = part(slot);
            return slot < size ? parts.get(p).extractItem(slot - starts[p], amount, simulate) : ItemStack.EMPTY;
        }

        @Override
        public int getSlotLimit(int slot) {
            int p = part(slot);
            return slot < size ? parts.get(p).getSlotLimit(slot - starts[p]) : 0;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            int p = part(slot);
            return slot < size && parts.get(p).isItemValid(slot - starts[p], stack);
        }

        @Override
        public void setStackInSlot(int slot, ItemStack stack) {
            if (slot >= size) {
                return;
            }
            int p = part(slot);
            int local = slot - starts[p];
            IItemHandler h = parts.get(p);
            if (h instanceof IItemHandlerModifiable m) {
                m.setStackInSlot(local, stack);
            } else {
                h.extractItem(local, Integer.MAX_VALUE, false);
                h.insertItem(local, stack, false);
            }
        }
    }

    static Rotation rot(BuildingInstance b) {
        return b.rotation();
    }
}
