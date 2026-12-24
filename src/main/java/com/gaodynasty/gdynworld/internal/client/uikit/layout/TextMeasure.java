package com.gaodynasty.gdynworld.internal.client.uikit.layout;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 纯 Java 文字测量接口 + LRU 缓存（按文字、字号、最大宽度缓存）。
 * 离线单元测试使用定宽模拟实现；客户端运行期注入原版 Font 或矢量字体实现。
 */
public interface TextMeasure {
    record Size(float width, float height) {}

    Size measure(String text, int fontSize, float maxWidth);

    /** 带缓存的包装器，避免布局时重复测量相同字符串。 */
    static TextMeasure cached(TextMeasure delegate, int capacity) {
        return new Cached(delegate, capacity);
    }

    /** 离线测试用的确定性等宽测量器（每字符 {@code charWidth} 像素，行高 {@code lineHeight}）。 */
    static TextMeasure monospace(float charWidth, float lineHeight) {
        return (text, fontSize, maxWidth) -> {
            if (text == null || text.isEmpty()) return new Size(0f, lineHeight);
            float rawW = text.length() * charWidth;
            if (maxWidth <= 0f || Float.isInfinite(maxWidth) || rawW <= maxWidth) {
                return new Size(rawW, lineHeight);
            }
            int perLine = Math.max(1, (int) Math.floor(maxWidth / charWidth));
            int lines = (text.length() + perLine - 1) / perLine;
            return new Size(Math.min(rawW, perLine * charWidth), lines * lineHeight);
        };
    }

    final class Cached implements TextMeasure {
        private record Key(String text, int fontSize, int maxWidthTenths) {}
        private final TextMeasure delegate;
        private final Map<Key, Size> cache;

        Cached(TextMeasure delegate, int capacity) {
            this.delegate = delegate;
            this.cache = new LinkedHashMap<>(Math.min(capacity, 256), 0.75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<Key, Size> eldest) {
                    return size() > capacity;
                }
            };
        }

        @Override
        public Size measure(String text, int fontSize, float maxWidth) {
            int q = Float.isInfinite(maxWidth) || maxWidth <= 0f ? -1 : Math.round(maxWidth * 10f);
            Key k = new Key(text == null ? "" : text, fontSize, q);
            Size hit = cache.get(k);
            if (hit != null) return hit;
            Size s = delegate.measure(text, fontSize, maxWidth);
            cache.put(k, s);
            return s;
        }
    }
}
