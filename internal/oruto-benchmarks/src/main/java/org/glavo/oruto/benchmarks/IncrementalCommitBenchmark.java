package org.glavo.oruto.benchmarks;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.text.FontEntry;
import org.glavo.oruto.text.FontFallbackChain;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.openjdk.jmh.annotations.*;
import org.openjdk.jmh.infra.Blackhole;

/// Single-leaf commits on a retained tree with ten thousand leaves.
@NotNullByDefault
@State(Scope.Thread)
public class IncrementalCommitBenchmark {
    /// Writer owned by this worker.
    private final UIRuntime ui = new UIRuntime();
    /// Local fill binding.
    private final Signal<Color> color = Signal.of(Color.BLACK);
    /// Fixed-slot text binding.
    private final Signal<String> text = Signal.of("A");
    /// Monotonic frame timestamp.
    private long frame;

    /// Mounts a 100 by 100 grid and primes the retained caches.
    @Setup
    public void setup() throws IOException {
        try (var input = Objects.requireNonNull(getClass().getResourceAsStream("/slice.ttf"))) {
            var face = FontFace.parse(MemorySegment.ofArray(input.readAllBytes()));
            var label = TextWidget.bind(text::get).fonts(FontFallbackChain.of(new FontEntry(new FontResourceId(1), face)));
            var fixed = BoxWidget.create().child(label).fixedSize(200, 40);
            var button = Button.of("").style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(color.get())));
            ui.configureViewport(new Size(1280, 720), 1, Color.WHITE);
            ui.mount(grid(4, 0, button, fixed));
            ui.commitFrame(++frame);
        }
    }

    /// Alternates horizontal and vertical groups of ten.
    private static Widget grid(int level, int index, Widget button, Widget fixed) {
        if (level == 0) {
            if (index == 0) return fixed;
            return (index == 9999 ? button : Button.of("")).fixedSize(12, 7);
        }
        var children = new Widget[10];
        for (int i = 0; i < children.length; i++) {
            int offset = i * (level > 2 ? 10 : 1);
            children[i] = StackWidget.offset(grid(level - 1, index * 10 + i, button, fixed),
                    level % 2 == 0 ? offset * 12 : 0, level % 2 == 1 ? offset * 7 : 0);
        }
        return StackWidget.create().children(children);
    }

    /// Publishes one paint-only mutation.
    @Benchmark
    public void changeSingleButtonColor10k(Blackhole bh) {
        color.set(color.get() == Color.BLACK ? Color.WHITE : Color.BLACK);
        commit(bh);
    }

    /// Reflows one paragraph inside a fixed slot.
    @Benchmark
    public void changeFixedContainerText10k(Blackhole bh) {
        text.set(text.get().equals("A") ? "AB" : "A");
        commit(bh);
    }

    /// Keeps both publication products observable.
    private void commit(Blackhole bh) {
        ui.commitFrame(++frame);
        bh.consume(ui.lastScene());
        bh.consume(ui.lastCommitMetrics());
    }

    /// Releases worker-local bindings.
    @TearDown
    public void close() {
        ui.close();
    }
}
