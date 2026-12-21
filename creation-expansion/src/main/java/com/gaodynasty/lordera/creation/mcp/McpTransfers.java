package com.gaodynasty.lordera.creation.mcp;

import com.gaodynasty.lordera.creation.sync.OpSyncClient;
import com.gaodynasty.lordera.creation.sync.OpSyncSandbox.Receipt;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;

import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/** One session owns its receipts. An HTTP wait ending never implies an upload failed. */
final class McpTransfers {
    private record Job(String id, long started, CompletableFuture<Receipt> result) {}
    private final LinkedHashMap<String, Job> jobs = new LinkedHashMap<>();

    String call(String tool, JsonObject args, AtomicBoolean active) throws Exception {
        int wait = McpFiles.number(args, "waitMs", 250, 0, 5000);
        if (tool.equals("lordera_sync_result")) return poll(McpFiles.string(args,"job"),wait);
        Supplier<CompletableFuture<Receipt>> starter = switch(tool) {
            case "lordera_sync_push" -> {
                String pack = McpFiles.string(args,"pack");
                boolean delete = McpFiles.optionalBoolean(args,"delete",false);
                yield () -> OpSyncClient.uploadPack(pack, delete);
            }
            case "lordera_sync_pull" -> {
                String prefix = McpFiles.optionalString(args,"prefix","");
                boolean force = McpFiles.optionalBoolean(args,"force",false);
                yield () -> OpSyncClient.pullAsync(force, prefix);
            }
            case "lordera_sync_rollback" -> {
                int rev = McpFiles.number(args,"revision",-1,0,Integer.MAX_VALUE);
                if (rev < 0) throw new IllegalArgumentException();
                yield () -> OpSyncClient.rollbackAsync(rev);
            }
            default -> throw new McpTools.Failure("tool");
        };
        var mc = Minecraft.getInstance();
        var connection = mc.getConnection();
        var result = new CompletableFuture<Receipt>();
        String id = register(result);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        var queued = new AtomicBoolean(true);
        CompletableFuture.delayedExecutor(5,TimeUnit.SECONDS).execute(() -> {
            if (queued.compareAndSet(true,false)) result.complete(failure("queue_timeout"));
        });
        mc.execute(() -> {
            if (!queued.compareAndSet(true,false)) return;
            try {
                if (!active.get() || System.nanoTime() > deadline) result.complete(failure("stopped"));
                else if (mc.player == null || mc.level == null || connection == null || connection != mc.getConnection())
                    result.complete(failure("offline"));
                else if (!mc.player.hasPermissions(2)) result.complete(failure("permission"));
                else starter.get().whenComplete((receipt, error) ->
                        result.complete(error == null ? receipt : failure("failed")));
            } catch (RuntimeException e) { result.complete(failure("failed")); }
        });
        return poll(id,wait);
    }

    private static Receipt failure(String code) { return new Receipt(false,-1,code,java.util.List.of()); }

    synchronized String register(CompletableFuture<Receipt> result) {
        if (jobs.size() >= 32) {
            var it = jobs.values().iterator();
            while (it.hasNext() && jobs.size() >= 32) if (it.next().result.isDone()) it.remove();
            if (jobs.size() >= 32) throw new McpTools.Failure("busy");
        }
        String id = UUID.randomUUID().toString();
        jobs.put(id,new Job(id,System.nanoTime(),result));
        return id;
    }

    String poll(String id, int wait) throws Exception {
        Job job;
        synchronized (this) { job = jobs.get(id); }
        if (job == null) throw new McpTools.Failure("unknown_job");
        var out = new JsonObject();
        out.addProperty("job",id);
        try {
            var receipt = job.result.get(wait,TimeUnit.MILLISECONDS);
            out.addProperty("done",true);
            out.addProperty("ok",receipt.ok());
            out.addProperty("revision",receipt.revision());
            out.addProperty("code",receipt.code());
            out.add("errors",McpConfig.JSON.toJsonTree(receipt.errors()));
        } catch (TimeoutException waiting) {
            out.addProperty("done",false);
            out.addProperty("next","lordera_sync_result");
        }
        out.addProperty("elapsedMs",TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-job.started));
        return out.toString();
    }
}
