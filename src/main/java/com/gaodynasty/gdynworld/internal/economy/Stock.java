package com.gaodynasty.gdynworld.internal.economy;

import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingStorage;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 通用库存：按资源类型读 / 放 / 取。建筑的物品、液体、电都在它蓝图位置上的真实方块里（玩家、漏斗、管道动的也是这些），
 * 自定义资源存在建筑自己身上。状态值和服务不是库存（{@link Res#isStock()} 为 false），这里一律是 0。
 */
public final class Stock {
    private Stock() {}

    public static long amount(ServerLevel level, BuildingInstance b, Res res) {
        return switch (res.kind()) {
            case ITEM -> itemCount(BuildingStorage.of(level, b), res.asItem());
            case FLUID -> {
                long n = 0;
                Fluid f = res.asFluid();
                for (IFluidHandler h : BuildingStorage.fluids(level, b)) {
                    for (int i = 0; i < h.getTanks(); i++) {
                        FluidStack s = h.getFluidInTank(i);
                        if (!s.isEmpty() && s.getFluid() == f) {
                            n += s.getAmount();
                        }
                    }
                }
                yield n;
            }
            case ENERGY -> {
                long n = 0;
                for (var e : BuildingStorage.energy(level, b)) {
                    n += e.getEnergyStored();
                }
                yield n;
            }
            case CUSTOM -> b.customStock(res.id());
            default -> 0;
        };
    }

    /** 放进去最多 {@code amount}，返回放进去了多少。真放了就通知调度（这座建筑的供需要重算）。 */
    public static long insert(ServerLevel level, BuildingInstance b, Res res, long amount, boolean simulate) {
        long n = insert0(level, b, res, amount, simulate);
        if (!simulate && n > 0) {
            Logistics.touch(b);
        }
        return n;
    }

    private static long insert0(ServerLevel level, BuildingInstance b, Res res, long amount, boolean simulate) {
        if (amount <= 0) {
            return 0;
        }
        return switch (res.kind()) {
            case ITEM -> {
                Item item = res.asItem();
                if (item == null) {
                    yield 0;
                }
                yield insertItems(BuildingStorage.of(level, b), item, amount, simulate);
            }
            case FLUID -> {
                long left = amount;
                for (IFluidHandler h : BuildingStorage.fluids(level, b)) {
                    if (left <= 0) {
                        break;
                    }
                    left -= h.fill(new FluidStack(res.asFluid(), (int) Math.min(left, Integer.MAX_VALUE)),
                            simulate ? IFluidHandler.FluidAction.SIMULATE : IFluidHandler.FluidAction.EXECUTE);
                }
                yield amount - left;
            }
            case ENERGY -> {
                long left = amount;
                for (var e : BuildingStorage.energy(level, b)) {
                    if (left <= 0) {
                        break;
                    }
                    left -= e.receiveEnergy((int) Math.min(left, Integer.MAX_VALUE), simulate);
                }
                yield amount - left;
            }
            case CUSTOM -> {
                if (!simulate) {
                    b.setCustomStock(res.id(), b.customStock(res.id()) + amount);
                }
                yield amount;
            }
            default -> 0;
        };
    }

    /** 取出最多 {@code amount}，返回取出了多少（物品要拿到手里用 {@link #takeItems}）。 */
    public static long extract(ServerLevel level, BuildingInstance b, Res res, long amount, boolean simulate) {
        long n = extract0(level, b, res, amount, simulate);
        if (!simulate && n > 0) {
            Logistics.touch(b);
        }
        return n;
    }

    private static long extract0(ServerLevel level, BuildingInstance b, Res res, long amount, boolean simulate) {
        if (amount <= 0) {
            return 0;
        }
        return switch (res.kind()) {
            case ITEM -> {
                ItemStack got = takeItems(BuildingStorage.of(level, b), res.asItem(), (int) Math.min(amount, Integer.MAX_VALUE), simulate);
                yield got.getCount();
            }
            case FLUID -> {
                long left = amount;
                for (IFluidHandler h : BuildingStorage.fluids(level, b)) {
                    if (left <= 0) {
                        break;
                    }
                    left -= h.drain(new FluidStack(res.asFluid(), (int) Math.min(left, Integer.MAX_VALUE)),
                            simulate ? IFluidHandler.FluidAction.SIMULATE : IFluidHandler.FluidAction.EXECUTE).getAmount();
                }
                yield amount - left;
            }
            case ENERGY -> {
                long left = amount;
                for (var e : BuildingStorage.energy(level, b)) {
                    if (left <= 0) {
                        break;
                    }
                    left -= e.extractEnergy((int) Math.min(left, Integer.MAX_VALUE), simulate);
                }
                yield amount - left;
            }
            case CUSTOM -> {
                long have = b.customStock(res.id());
                long take = Math.min(have, amount);
                if (!simulate) {
                    b.setCustomStock(res.id(), have - take);
                }
                yield take;
            }
            default -> 0;
        };
    }

    /**
     * 拿走 {@code inputs} 以后，{@code outputs} 能不能一起全放下（几样东西共用空格、罐子，不能一样一样单独试）。
     * 不是库存的资源不算。
     */
    public static boolean fits(ServerLevel level, BuildingInstance b, Map<Res, Long> inputs, Map<Res, Long> outputs) {
        Shelf items = null;
        Tanks fluids = null;
        for (var e : outputs.entrySet()) {
            Res res = e.getKey();
            long n = e.getValue();
            switch (res.kind()) {
                case ITEM -> {
                    if (items == null) {
                        items = new Shelf(BuildingStorage.of(level, b));
                        for (var in : inputs.entrySet()) {
                            if (in.getKey().kind() == res.kind()) {
                                takeItems(items, in.getKey().asItem(), (int) Math.min(in.getValue(), Integer.MAX_VALUE), false);
                            }
                        }
                    }
                    if (res.asItem() == null || insertItems(items, res.asItem(), n, false) < n) {
                        return false;
                    }
                }
                case FLUID -> {
                    if (fluids == null) {
                        fluids = new Tanks(BuildingStorage.fluids(level, b));
                        for (var in : inputs.entrySet()) {
                            if (in.getKey().kind() == res.kind()) {
                                fluids.add(in.getKey().asFluid(), -in.getValue());
                            }
                        }
                    }
                    if (fluids.add(res.asFluid(), n) != n) {
                        return false;
                    }
                }
                case ENERGY -> {
                    if (insert0(level, b, res, n, true) < n) {   // 只有一种电，单独试就够
                        return false;
                    }
                }
                default -> {}
            }
        }
        return true;
    }

    /** 物品栏的一份草稿：格子上限、能不能放照原来的，改了不影响真的。 */
    private static final class Shelf extends ItemStackHandler {
        private final IItemHandler real;

        Shelf(IItemHandler real) {
            super(real.getSlots());
            this.real = real;
            for (int i = 0; i < real.getSlots(); i++) {
                stacks.set(i, real.getStackInSlot(i).copy());
            }
        }

        @Override
        public int getSlotLimit(int slot) {
            return real.getSlotLimit(slot);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return real.isItemValid(slot, stack);
        }
    }

    /** 罐子的一份草稿。 */
    private static final class Tanks {
        private record Tank(IFluidHandler of, int index) {}

        private final List<Tank> tanks = new ArrayList<>();
        private final List<FluidStack> held = new ArrayList<>();

        Tanks(List<IFluidHandler> handlers) {
            for (IFluidHandler h : handlers) {
                for (int i = 0; i < h.getTanks(); i++) {
                    tanks.add(new Tank(h, i));
                    held.add(h.getFluidInTank(i).copy());
                }
            }
        }

        /** 加进去（负数是抽出来），返回实际加了多少。 */
        long add(Fluid fluid, long amount) {
            long left = amount;
            for (int i = 0; i < tanks.size() && left != 0; i++) {
                Tank t = tanks.get(i);
                FluidStack has = held.get(i);
                boolean same = !has.isEmpty() && has.getFluid() == fluid;
                if (left < 0 ? !same : !same && !(has.isEmpty() && t.of.isFluidValid(t.index, new FluidStack(fluid, 1)))) {
                    continue;
                }
                long before = same ? has.getAmount() : 0;
                long after = Math.clamp(before + left, 0, Math.max(before, t.of.getTankCapacity(t.index)));
                held.set(i, after == 0 ? FluidStack.EMPTY : new FluidStack(fluid, (int) after));
                left -= after - before;
            }
            return amount - left;
        }
    }

    // ---- 物品栏工具 ----

    public static long itemCount(IItemHandler inv, Item item) {
        long n = 0;
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack s = inv.getStackInSlot(i);
            if (!s.isEmpty() && s.is(item)) {
                n += s.getCount();
            }
        }
        return n;
    }

    public static long insertItems(IItemHandler inv, Item item, long amount, boolean simulate) {
        long left = amount;
        while (left > 0) {
            int batch = (int) Math.min(left, item.getDefaultMaxStackSize());
            ItemStack rest = ItemHandlerHelper.insertItemStacked(inv, new ItemStack(item, batch), simulate);
            int put = batch - rest.getCount();
            left -= put;
            if (put < batch) {
                break;
            }
        }
        return amount - left;
    }

    /** 从物品栏取出最多 {@code amount} 个，返回拿到的（可能超过一组，数量就是总数）。 */
    public static ItemStack takeItems(IItemHandler inv, Item item, int amount, boolean simulate) {
        if (item == null) {
            return ItemStack.EMPTY;
        }
        int got = 0;
        for (int i = 0; i < inv.getSlots() && got < amount; i++) {
            if (inv.getStackInSlot(i).is(item)) {
                got += inv.extractItem(i, amount - got, simulate).getCount();
            }
        }
        return got > 0 ? new ItemStack(item, got) : ItemStack.EMPTY;
    }
}
