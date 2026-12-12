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
