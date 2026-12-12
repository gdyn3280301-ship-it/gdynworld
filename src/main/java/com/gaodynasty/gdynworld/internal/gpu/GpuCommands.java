package com.gaodynasty.gdynworld.internal.gpu;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.nio.ByteBuffer;
import java.util.Locale;

/**
 * {@code /lordera gpu}：状态。{@code /lordera gpu test <份数> [迭代次数]}：同一个计算在显卡和 CPU 线程池上各跑一遍，比耗时和结果（OP）。
 * 用来亲眼看「传输开销 vs 并行收益」：份数少、迭代少时 CPU 赢，份数多、每份计算重时 GPU 赢。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class GpuCommands {
    private GpuCommands() {}

    @SubscribeEvent
    static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lordera").requires(s -> s.hasPermission(2))
                .then(Commands.literal("gpu")
                        .executes(ctx -> {
                            ctx.getSource().sendSuccess(() -> Component.translatable("message.gdynworld.gpu.status", Gpu.summary(), GpuSight.summary()), false);
                            return 1;
                        })
                        .then(Commands.literal("test")
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 16_000_000))
                                        .executes(ctx -> test(ctx, 64))
                                        .then(Commands.argument("iterations", IntegerArgumentType.integer(1, 4096))
                                                .executes(ctx -> test(ctx, IntegerArgumentType.getInteger(ctx, "iterations"))))))));
    }

    private static int test(CommandContext<CommandSourceStack> ctx, int iterations) {
        int n = IntegerArgumentType.getInteger(ctx, "count");
        CommandSourceStack source = ctx.getSource();
        ByteBuffer in = GpuJob.buffer(n * 4);
        for (int i = 0; i < n; i++) {
            in.putFloat(i * 4, (i % 1000) * 0.01F);
        }
        GpuJob job = new GpuJob("selftest", (n + 255) / 256, n, iterations).input(0, in).output(1, n * 4).cpu(j -> {
            ByteBuffer src = j.input(0), out = GpuJob.buffer(j.outputBytes(0));
            int count = j.param(0), it = j.param(1);
            Workers.parallelFor(count, i -> {
                float v = src.getFloat(i * 4);
                for (int k = 0; k < it; k++) {
                    v = (float) (Math.sin(v) * 0.999 + Math.cos(v * 0.5) * 0.5);
                }
                out.putFloat(i * 4, v);
            });
            return new ByteBuffer[] {out};
        });
        source.sendSuccess(() -> Component.translatable("message.gdynworld.gpu.started"), false);
        long t0 = System.nanoTime();
        Gpu.onGpu(job).thenAccept(gpuOut -> {
            long gpuNs = System.nanoTime() - t0;
            long t1 = System.nanoTime();
            Gpu.onCpu(job).thenAccept(cpuOut -> {
                long cpuNs = System.nanoTime() - t1;
                float err = 0;
                for (int i = 0; i < n; i++) {
                    err = Math.max(err, Math.abs(gpuOut[0].getFloat(i * 4) - cpuOut[0].getFloat(i * 4)));
                }
                float maxErr = err;
                Workers.onServer(() -> source.sendSuccess(() -> Component.translatable("message.gdynworld.gpu.test", n, iterations,
                        ms(gpuNs), ms(cpuNs), String.format(Locale.ROOT, "%.2e", maxErr), Gpu.summary()), false));
            });
        });
        return 1;
    }

    private static String ms(long ns) {
        return String.format(Locale.ROOT, "%.2f", ns / 1e6);
    }
}
