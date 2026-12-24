package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.script.ScriptImports;
import net.minecraft.server.MinecraftServer;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 服务端批量导入脚本和素材。调用方负责授权（玩家发起的先用 {@link #denied} 查：OP 都能改，其余只能改自己是所有者的包），
 * 应在服务端主线程调用。
 */
public final class ScriptImport {
    private ScriptImport() {}

    public enum Root { SCRIPTS, CLIENT_SCRIPTS, SHADERS, ASSETS, LANG, VFX }

    /**
     * {@code path} 是「包ID/包里这一种子目录下的相对路径」，比如 {@code local/custom/Foo.java}、{@code mypack/zh_cn.json}（语言）。
     * 包必须是已经有的文件夹形式的包（zip 包只读），{@code local} 没有会自动建。content 为 null 时删除文件。
     */
    public record Entry(Root root, String path, @Nullable byte[] content) {}

    public record Result(boolean ok, List<String> errors) {
        public Result {
            errors = List.copyOf(errors);
        }
    }

    /** 这个玩家改不了的包（每个文件路径的第一段是包 ID）。空 = 这一批都能导入。OP（二级）什么都能改。 */
    public static java.util.Set<String> denied(net.minecraft.server.level.ServerPlayer player, List<Entry> entries) {
        java.util.Set<String> out = new java.util.TreeSet<>();
        if (player.hasPermissions(2)) return out;
        for (Entry e : entries) {
            String path = e.path().replace('\\', '/');
            int slash = path.indexOf('/');
            String pack = slash <= 0 ? path : path.substring(0, slash);
            if (!com.gaodynasty.gdynworld.internal.pack.Packs.mayEdit(player, pack)) out.add(pack);
        }
        return out;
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
