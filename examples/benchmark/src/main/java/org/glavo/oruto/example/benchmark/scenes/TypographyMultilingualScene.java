package org.glavo.oruto.example.benchmark.scenes;

import java.util.ArrayList;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Text;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Dense scrolling multilingual document exercising paragraph shaping and glyph-atlas turnover.
@NotNullByDefault
public final class TypographyMultilingualScene implements BenchmarkScene {
    /// Total paragraphs rendered inside the scrolling document.
    private static final int PARAGRAPH_COUNT = 36;

    /// Sample lines mixing Latin, Simplified Chinese, Japanese, Arabic RTL, and symbol/emoji runs.
    private static final String[] SAMPLES = {
            "Oruto renders pure-Java typography across Latin, CJK, and RTL scripts with fractional positioning (0123456789).",
            "中文排版测试：在没有外部原生依赖的情况下，纯 Java 引擎直接完成字体解析、字形整形与亚像素抗锯齿。",
            "日本語テスト：複雑な漢字とかな混じりの文章を滑らかにスクロールしながら描画します。",
            "اختبار النص العربي: يدعم أوروتو التخطيط من اليمين إلى اليسار مع تشكيل الحروف الكامل.",
            "Symbols & Emoji fallback: ★ ☆ ✓ ✗ → ← ↔ ⚡ ★ 0x5EED_0131 · ΔFPS +12.4% · P95 4.20 ms."
    };

    private @Nullable ScrollController scrollController;

    @Override public String id() { return "typography_multilingual"; }
    @Override public String title() { return "Multilingual Typography Scroll"; }
    @Override public String category() { return "Text"; }
    @Override public float weight() { return 1.25f; }
    @Override public String description() { return "Scrolling document mixing Latin, CJK, Arabic RTL, varied weights, and symbols"; }

    @Override
    public WidgetSpec build(BenchmarkSceneContext cx) {
        var controller = new ScrollController();
        scrollController = controller;
        var rows = new ArrayList<WidgetSpec>(PARAGRAPH_COUNT);
        for (int i = 0; i < PARAGRAPH_COUNT; i++) {
            int variant = i % SAMPLES.length;
            float fontSize = 13f + (i % 4) * 2.5f;
            int color = (i % 2 == 0) ? 0xFFE2E8F0 : 0xFF93C5FD;
            var label = Text.of("[" + (i + 1) + "] " + SAMPLES[variant])
                    .fontSize(fontSize)
                    .color(Color.argb8(color));
            rows.add(Box.of(label).padding(12f, 6f));
        }
        return Box.of(
                ScrollView.vertical(controller, Flex.column(rows.toArray(WidgetSpec[]::new)).gap(4f))
        ).background(Color.argb8(0xFF0F172A));
    }

    @Override
    public void step(int frameIndex, long simTimeNanos) {
        @Nullable var controller = scrollController;
        if (controller != null && controller.isAttached()) {
            float target = (frameIndex * 11f) % 900f;
            controller.jumpTo(target);
        }
    }

    @Override
    public void reset() {
        scrollController = null;
    }
}
