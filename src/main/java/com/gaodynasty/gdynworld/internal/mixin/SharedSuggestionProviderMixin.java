package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.slot.SlotPool;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 隐藏原版命令补全（/give、/setblock、/effect、/attribute、/enchant、/playsound 等）里的内部空位占位 ID，
 * 避免数百个 {@code gdynworld:*_slot_N} 刷屏；正式发放脚本内容统一走 {@code /lordera give} / {@code /lordera effect}。
 */
@Mixin(SharedSuggestionProvider.class)
public interface SharedSuggestionProviderMixin {

    @Redirect(
            method = "filterResources(Ljava/lang/Iterable;Ljava/lang/String;Ljava/util/function/Function;Ljava/util/function/Consumer;)V",
            at = @At(value = "INVOKE", target = "Ljava/util/function/Consumer;accept(Ljava/lang/Object;)V")
    )
    private static <T> void gdynworld$hideSlotSuggestions(
            Consumer<T> consumer,
            T value,
            Iterable<T> resources,
            String input,
            Function<T, ResourceLocation> locationFunction,
            Consumer<T> origConsumer
    ) {
        ResourceLocation id = locationFunction.apply(value);
        if (id == null || !SlotPool.isSlotId(id)) {
            consumer.accept(value);
        }
    }

    @Redirect(
            method = "filterResources(Ljava/lang/Iterable;Ljava/lang/String;Ljava/lang/String;Ljava/util/function/Function;Ljava/util/function/Consumer;)V",
            at = @At(value = "INVOKE", target = "Ljava/lang/Iterable;forEach(Ljava/util/function/Consumer;)V")
    )
    private static <T> void gdynworld$hideSlotSuggestionsWithPrefix(
            Iterable<T> iterable,
            Consumer<? super T> consumer,
            Iterable<T> resources,
            String input,
            String prefix,
            Function<T, ResourceLocation> locationFunction,
            Consumer<T> origConsumer
    ) {
        for (T value : iterable) {
            ResourceLocation id = locationFunction.apply(value);
            if (id == null || !SlotPool.isSlotId(id)) {
                consumer.accept(value);
            }
        }
    }
}
