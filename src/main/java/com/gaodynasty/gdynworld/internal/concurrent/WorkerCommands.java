package com.gaodynasty.gdynworld.internal.concurrent;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** {@code /lordera workers}（OP）：线程池和各项后台计算的计数，性能采样用。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class WorkerCommands {
    private WorkerCommands() {}

    @SubscribeEvent
    static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lordera").requires(s -> s.hasPermission(2))
                .then(Commands.literal("workers").executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.translatable("message.gdynworld.workers",
                            Workers.stats(), com.gaodynasty.gdynworld.internal.npc.ai.path.PathStats.summary(),
                            com.gaodynasty.gdynworld.internal.npc.NpcPush.lastCount(),
                            String.format(java.util.Locale.ROOT, "%.3f", com.gaodynasty.gdynworld.internal.npc.NpcPush.lastNanos() / 1e6)), false);
                    return 1;
                })));
    }
}
