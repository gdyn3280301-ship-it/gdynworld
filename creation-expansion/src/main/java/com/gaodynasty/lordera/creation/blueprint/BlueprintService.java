package com.gaodynasty.lordera.creation.blueprint;

import com.gaodynasty.gdynworld.internal.pack.Packs;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 蓝图持久化与脚本部署抽象层：彻底隔离 UI（{@code NpcBlueprintView}）与底层磁盘 / 网络同步实现。
 */
public interface BlueprintService {
    record DeployResult(BlueprintCodegen.Result generated, boolean localReloadTriggered, String summary) {}

    BlueprintGraph loadOrSample(String id);

    BlueprintGraph load(String id) throws IOException;

    String save(BlueprintGraph graph) throws IOException;

    DeployResult deploy(BlueprintGraph graph) throws IOException;

    /** 默认实现：蓝图存在本机 {@code gdynworld/blueprints/}，生成的脚本写进可写包 {@code local}，单人时文件监听会自动重载。 */
    static BlueprintService localDefault() {
        return new BlueprintService() {
            private Path bpFile(String id) {
                return FMLPaths.GAMEDIR.get().resolve("gdynworld").resolve("blueprints")
                        .resolve(BlueprintGraph.sanitizeId(id) + ".bp.json");
            }

            @Override
            public BlueprintGraph loadOrSample(String id) {
                String clean = BlueprintGraph.sanitizeId(id);
                Path file = bpFile(clean);
                if (Files.exists(file)) {
                    try {
                        return BlueprintGraph.load(file);
                    } catch (IOException ignored) {
                    }
                }
                return BlueprintGraph.sample(clean);
            }

            @Override
            public BlueprintGraph load(String id) throws IOException {
                Path file = bpFile(id);
                if (!Files.exists(file)) {
                    throw new IOException(BlueprintText.of("not_found", file.getFileName()).getString());
                }
                return BlueprintGraph.load(file);
            }

            @Override
            public String save(BlueprintGraph graph) throws IOException {
                graph.id = BlueprintGraph.sanitizeId(graph.id);
                Path file = bpFile(graph.id);
                graph.save(file);
                return file.getFileName().toString();
            }

            @Override
            public DeployResult deploy(BlueprintGraph graph) throws IOException {
                save(graph);
                BlueprintCodegen.Result res = BlueprintCodegen.generate(graph);
                Path scriptFile = Packs.writable("server_scripts").resolve(res.relativePath());
                Files.createDirectories(scriptFile.getParent());
                Files.writeString(scriptFile, res.source(), StandardCharsets.UTF_8);

                boolean singleplayer = Minecraft.getInstance().hasSingleplayerServer();
                String msg = singleplayer
                        ? BlueprintText.of("deployed", res.relativePath()).getString()
                        : BlueprintText.of("exported", res.relativePath()).getString();
                if (!res.warnings().isEmpty()) {
                    msg += " · " + res.warnings().get(0);
                }
                return new DeployResult(res, singleplayer, msg);
            }
        };
    }
}
