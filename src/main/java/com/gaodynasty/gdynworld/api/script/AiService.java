package com.gaodynasty.gdynworld.api.script;

import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * 极薄 AI 服务注册门面（SPI）：本体不内置任何 HTTP / 大模型逻辑，
 * 由「领主纪元-创造」或第三方 AI 附属通过 {@link #register} 提供具体实现。
 * 未安装 AI 提供方或未配置 Key 时，{@link #generate} 自动走 {@code onFallback} 兜底。
 */
public final class AiService {
    public record Request(String systemPrompt, String userPrompt, int maxTokens, double temperature) {
        public static Request of(String systemPrompt, String userPrompt) {
            return new Request(systemPrompt, userPrompt, 256, 0.7);
        }
    }

    public interface Provider {
        boolean available();

        void generate(Request request, Consumer<String> onSuccess, Runnable onFallback);
    }

    @Nullable
    private static volatile Provider provider;

    private AiService() {}

    public static void register(@Nullable Provider p) {
        provider = p;
    }

    public static void unregister(Provider p) {
        if (provider == p) {
            provider = null;
        }
    }

    public static boolean available() {
        Provider p = provider;
        return p != null && p.available();
    }

    /** 异步生成文本；不可用或失败时自动调用 {@code onFallback}。 */
    public static void generate(Request request, Consumer<String> onSuccess, @Nullable Runnable onFallback) {
        Provider p = provider;
        if (p == null || !p.available()) {
            if (onFallback != null) {
                onFallback.run();
            }
            return;
        }
        try {
            p.generate(request, onSuccess, onFallback != null ? onFallback : () -> {});
        } catch (Throwable t) {
            if (onFallback != null) {
                onFallback.run();
            }
        }
    }
}
