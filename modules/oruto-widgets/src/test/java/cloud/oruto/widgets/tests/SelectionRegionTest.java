package cloud.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Point;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.input.KeyEvent;
import cloud.oruto.core.input.PhysicalKey;
import cloud.oruto.core.input.PointerKind;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.spi.clipboard.ClipboardCapability;
import cloud.oruto.spi.clipboard.DataTransfer;
import cloud.oruto.test.HeadlessTestPlatform;
import cloud.oruto.text.CaretAffinity;
import cloud.oruto.text.TextPosition;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.editor.SelectionRegion;
import cloud.oruto.widgets.theme.PlatformEtiquette;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Selection operates on real layout stops rather than assumed font widths.
@NotNullByDefault
final class SelectionRegionTest {
    /// Private clipboard with no host side effects.
    @NotNullByDefault
    private static final class Clipboard implements ClipboardCapability {
        /// Latest copy.
        private DataTransfer data = DataTransfer.empty();

        /// Retains one transfer.
        public void write(DataTransfer value) { data = value; }

        /// Completes on the test thread.
        public CompletableFuture<DataTransfer> readAsync() { return CompletableFuture.completedFuture(data); }

        /// Tests the current payload.
        public boolean hasFormat(String type) { return data.hasMime(type); }
    }

    /// Center of a rendered caret.
    private static Point at(TextWidget text, int offset) {
        var bounds = Objects.requireNonNull(text.layoutGeometry()).snappedLogicalBounds();
        var layout = Objects.requireNonNull(text.lastLayoutResult());
        var caret = layout.caretFor(new TextPosition(offset, CaretAffinity.DOWNSTREAM));
        return new Point(bounds.x() + caret.start().x(), bounds.y() + caret.start().y() + 4);
    }

    /// Direction, intermediate decorations and primary-modifier shortcuts.
    @Test void crossNodeDrag() {
        var clipboard = new Clipboard();
        var env = Environment.empty().with(Environment.CLIPBOARD, clipboard)
                .with(PlatformEtiquette.KEY, PlatformEtiquette.MACOS).with(TextWidget.FONTS, TestFonts.chain());
        try (var host = HeadlessTestPlatform.create(new Size(360, 240), 1, Color.WHITE)) {
            var first = TextWidget.of("abcdef");
            var last = TextWidget.of("uvwxyz");
            var region = new SelectionRegion(Column.create().gap(4).children(first, ActionButton.of("Skip"),
                    TextWidget.of("badge").selectable(false), TextWidget.of("middle"), last));
            host.mount(region, env);
            var a = at(first, 2);
            var b = at(last, 3);
            host.drag(a.x(), a.y(), b.x(), b.y(), 5, PointerKind.MOUSE);
            assertEquals("cdef\nmiddle\nuvw", region.selectedText());
            assertEquals(3, region.selectionRects().size());
            host.pressKey(PhysicalKey.C, KeyEvent.META, null);
            assertEquals(region.selectedText(), clipboard.data.getText());
            host.drag(b.x(), b.y(), a.x(), a.y(), 4, PointerKind.MOUSE);
            assertEquals("cdef\nmiddle\nuvw", region.selectedText());
            host.pressKey(PhysicalKey.A, KeyEvent.META, null);
            assertEquals("abcdef\nmiddle\nuvwxyz", region.selectedText());
            host.click(a.x(), a.y());
            host.pressKey(PhysicalKey.DOWN, KeyEvent.SHIFT, null);
            assertEquals("cdef\nmi", region.selectedText());
            host.pressKey(PhysicalKey.UP, KeyEvent.SHIFT, null);
            assertEquals("", region.selectedText());
            host.pressKey(PhysicalKey.LEFT, KeyEvent.SHIFT, null);
            assertEquals("b", region.selectedText());
            var alphas = new java.util.ArrayList<Float>();
            region.paintOverlay(new cloud.oruto.scene.Canvas() {
                @Override public void withTransform(cloud.oruto.base.geometry.Affine t, java.util.function.Consumer<cloud.oruto.scene.Canvas> b) {}
                @Override public void withClip(cloud.oruto.base.geometry.Rect r, java.util.function.Consumer<cloud.oruto.scene.Canvas> b) {}
                @Override public void withClip(cloud.oruto.base.geometry.RoundedRect r, java.util.function.Consumer<cloud.oruto.scene.Canvas> b) {}
                @Override public void withClip(cloud.oruto.scene.Path p, cloud.oruto.scene.FillRule f, java.util.function.Consumer<cloud.oruto.scene.Canvas> b) {}
                @Override public void withLayer(cloud.oruto.scene.LayerSpec s, java.util.function.Consumer<cloud.oruto.scene.Canvas> b) {}
                @Override public void fillRect(cloud.oruto.base.geometry.Rect r, cloud.oruto.scene.Brush brush) {
                    if (brush instanceof cloud.oruto.scene.SolidBrush s) alphas.add(s.color().alpha());
                }
                @Override public void fillRoundedRect(cloud.oruto.base.geometry.RoundedRect r, cloud.oruto.scene.Brush brush) {}
                @Override public void strokeRoundedRect(cloud.oruto.base.geometry.RoundedRect r, float w, cloud.oruto.scene.Brush brush) {}
                @Override public void drawTriangleMesh(cloud.oruto.scene.TriangleMesh m) {}
                @Override public void drawOpticalGlass(cloud.oruto.base.geometry.RoundedRect r, cloud.oruto.scene.OpticalGlassSpec s) {}
                @Override public void drawShadow(cloud.oruto.base.geometry.RoundedRect r, cloud.oruto.scene.Shadow s) {}
                @Override public void fillPath(cloud.oruto.scene.Path p, cloud.oruto.scene.FillRule f, cloud.oruto.scene.Brush b) {}
                @Override public void strokePath(cloud.oruto.scene.Path p, cloud.oruto.scene.Stroke s, cloud.oruto.scene.Brush b) {}
                @Override public void drawImage(cloud.oruto.base.resource.ImageResourceId id, cloud.oruto.base.geometry.Rect d, @org.jetbrains.annotations.Nullable cloud.oruto.base.geometry.Rect s, cloud.oruto.scene.ImageSampling sm, float o) {}
                @Override public void drawGlyphRun(cloud.oruto.base.resource.GlyphRun run, float x, float y, cloud.oruto.scene.Brush b) {}
                @Override public void drawDisplayList(cloud.oruto.scene.DisplayList child) {}
                @Override public void drawExternalSurface(cloud.oruto.base.resource.ExternalSurfaceId id, long rev, cloud.oruto.base.geometry.Rect d, cloud.oruto.scene.ImageSampling sm, float o) {}
            }, new cloud.oruto.base.geometry.Rect(0, 0, 360, 240));
            assertFalse(alphas.isEmpty());
            assertTrue(alphas.stream().allMatch(alpha -> alpha > 0f && alpha < 0.6f), "Expected translucent selection tint: " + alphas);
        }
    }
}
