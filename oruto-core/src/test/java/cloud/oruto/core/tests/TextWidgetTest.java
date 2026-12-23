package cloud.oruto.core.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.component.ContainerWidget;
import cloud.oruto.core.component.ErrorBoundary;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.font.TableTag;
import cloud.oruto.text.TextAlign;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Paragraph bindings, inherited typography and projection invalidation.
@NotNullByDefault
final class TextWidgetTest {
    /// An unchanged binding has no layout cost. A changed value keeps the same mount.
    @Test
    void bindingAndLineLimit() {
        try (var ui = new UiRuntime()) {
            var source = Signal.ofInt(0);
            var label = TextWidget.bind(() -> source.get() < 2 ? "A\nB\nC" : "A")
                    .textAlign(TextAlign.CENTER).lineHeightMultiplier(1.5f).letterSpacing(1).maxLines(2);
            var context = Environment.empty().with(TextWidget.FONTS, TestFonts.chain())
                    .with(Environment.LOCALE, Locale.ENGLISH);
            ui.configureViewport(new Size(100, 80), 1, Color.WHITE);
            ui.mount(Row.create().children(label), context);
            ui.commitFrame(0);
            var id = label.mountId();
            long revision = label.contentRevision();
            var result = Objects.requireNonNull(label.lastLayoutResult());
            assertEquals(2, result.lines().size());
            assertEquals(TableTag.of("ENG "), result.positionedGlyphRuns().getFirst().style().language());
            source.inc();
            ui.commitFrame(1);
            assertSame(result, label.lastLayoutResult());
            assertEquals(revision, label.contentRevision());
            assertEquals(0, label.measureCount());
            source.inc();
            ui.commitFrame(2);
            assertEquals(1, Objects.requireNonNull(label.lastLayoutResult()).lines().size());
            assertEquals(revision + 1, label.contentRevision());
            assertEquals(id, label.mountId());
        }
    }

    /// An inherited font changes layout. An inherited color updates only the scene.
    @Test
    void inheritedStyleChanges() {
        try (var ui = new UiRuntime()) {
            var label = TextWidget.of("AB").fonts(TestFonts.chain());
            label.repaintBoundary(true);
            var group = new ContainerWidget().children(new ContainerWidget().children(label));
            group.style(s -> s.fontSize(10).foreground(Color.BLACK));
            ui.configureViewport(new Size(90, 40), 1, Color.WHITE);
            ui.mount(group);
            ui.commitFrame(0);
            float baseline = Objects.requireNonNull(label.lastLayoutResult()).firstBaseline();
            group.style(s -> s.fontSize(20).foreground(Color.BLACK));
            ui.commitFrame(1);
            assertTrue(Objects.requireNonNull(label.lastLayoutResult()).firstBaseline() > baseline);
            var before = ui.sceneProjector().lastNode(label);
            group.style(s -> s.fontSize(20).foreground(Color.WHITE));
            ui.commitFrame(2);
            assertEquals(0, label.measureCount());
            assertNotSame(before, ui.sceneProjector().lastNode(label));
            assertEquals(Color.WHITE, label.presented(StyleKey.FOREGROUND));
        }
    }

    /// A missing font chain during the first layout is a recoverable subtree error.
    @Test
    void missingFonts() {
        try (var ui = new UiRuntime()) {
            var label = TextWidget.of("A");
            var fallback = Box.create().style(s -> s.bg(Color.BLACK));
            ui.mount(new ErrorBoundary(label, ex -> fallback));
            ui.configureViewport(new Size(40, 30), 1, Color.WHITE);
            ui.commitFrame(0);
            assertFalse(label.isMounted());
            assertTrue(fallback.isMounted());
            assertEquals(new Rect(0, 0, 40, 30),
                    Objects.requireNonNull(fallback.layoutGeometry()).logicalBounds());
            assertTrue(Objects.requireNonNull(ui.lastScene()).fontDependencies().isEmpty());
        }
    }
}
