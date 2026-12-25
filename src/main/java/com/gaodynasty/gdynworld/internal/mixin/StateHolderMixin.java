package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.state.StateGrid;
import com.google.common.collect.Table;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import it.unimi.dsi.fastutil.objects.Reference2ObjectArrayMap;
import net.minecraft.world.level.block.state.StateHolder;
import net.minecraft.world.level.block.state.properties.Property;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Map;

/** 同一种方块的状态共用一份 {@link StateGrid}，不再各存一张表。装了 FerriteCore 时不用（它做的是同一件事）。 */
@Mixin(StateHolder.class)
public abstract class StateHolderMixin implements StateGrid.Cell {
    @Shadow @Final private Reference2ObjectArrayMap<Property<?>, Comparable<?>> values;
    @Unique private StateGrid gdynworld$grid;
    @Unique private int gdynworld$index;

    @Override
    public void gdynworld$place(StateGrid grid, int index) {
        gdynworld$grid = grid;
        gdynworld$index = index;
    }

    @WrapMethod(method = "populateNeighbours")
    private void gdynworld$share(Map<Map<Property<?>, Comparable<?>>, ?> all, Operation<Void> vanilla) {
        if (!StateGrid.place((StateHolder<?, ?>) (Object) this, all)) vanilla.call(all);
    }

    @Redirect(method = {"setValue", "trySetValue"}, at = @At(value = "INVOKE", target = "Lcom/google/common/collect/Table;get(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object gdynworld$other(Table<?, ?, ?> table, Object property, Object value) {
        return gdynworld$grid == null ? table.get(property, value) : gdynworld$grid.with(gdynworld$index, property, values.get(property), value);
    }
}
