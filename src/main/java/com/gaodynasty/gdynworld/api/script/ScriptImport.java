package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.script.ScriptImports;
import net.minecraft.server.MinecraftServer;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** 服务端批量导入脚本和素材。调用方负责授权，应在服务端主线程调用。 */
public final class ScriptImport {
    private ScriptImport() {}

    public enum Root { SCRIPTS, CLIENT_SCRIPTS, SHADERS, ASSETS, LANG }

    /** 相对路径。content 为 null 时删除文件。 */
    public record Entry(Root root, String path, @Nullable byte[] content) {}

    public record Result(boolean ok, List<String> errors) {
        public Result {
            errors = List.copyOf(errors);
        }
    }

    /** Compile on a worker, then invoke the normal checked import on the server thread. */
    public static void prepare(MinecraftServer server,List<Entry> entries,Runnable commit) {
        ScriptImports.prepare(server,entries,commit);
    }

    public static Result apply(MinecraftServer server, List<Entry> entries) {
        return ScriptImports.apply(server, entries);
    }

    /** 文件和试编通过后、分发前持久化提交点。抛出异常会触发回滚。 */
    @FunctionalInterface
    public interface Commit { void persist() throws java.io.IOException; }

    public static Result apply(MinecraftServer server, List<Entry> entries, Commit commit) {
        return ScriptImports.apply(server, entries, java.util.Objects.requireNonNull(commit));
    }
}
