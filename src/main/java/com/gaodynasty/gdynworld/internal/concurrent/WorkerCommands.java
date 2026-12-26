package com.gaodynasty.gdynworld.internal.concurrent;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Coroutines;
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
                .then(Commands.literal("coroutines").executes(ctx -> {
                    var active = Coroutines.active();
                    ctx.getSource().sendSuccess(() -> Component.translatable(
                            "message.gdynworld.coroutines", active.size()), false);
                    active.stream().sorted(java.util.Comparator.comparingLong(Coroutines.Info::ticks).reversed())
                            .limit(20).forEach(t -> ctx.getSource().sendSuccess(() -> Component.translatable(
                                    "message.gdynworld.coroutine_info", t.source() + (t.key() == null ? "" : " [" + t.key() + "]"),
                                    t.status().name(), t.waiting(), t.ticks(), t.children(), t.resumes(),
                                    String.format(java.util.Locale.ROOT, "%.3f", t.runNanos() / 1e6),
                                    String.join(" ← ", t.stack())), false));
                    return active.size();
                }))
                .then(Commands.literal("workers").executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.translatable("message.gdynworld.workers",
                            Workers.stats(), com.gaodynasty.gdynworld.internal.npc.ai.path.PathStats.summary(),
                            com.gaodynasty.gdynworld.internal.npc.NpcPush.lastCount(),
                            String.format(java.util.Locale.ROOT, "%.3f", com.gaodynasty.gdynworld.internal.npc.NpcPush.lastNanos() / 1e6)), false);
                    return 1;
                })));
    }
}
