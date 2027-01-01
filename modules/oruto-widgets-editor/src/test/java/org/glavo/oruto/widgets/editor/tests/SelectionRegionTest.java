package org.glavo.oruto.widgets.editor.tests;

import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.CaretAffinity;
import org.glavo.oruto.text.TextPosition;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.editor.SelectionRegionWidget;
import org.glavo.oruto.theme.PlatformEtiquette;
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
            var region = new SelectionRegionWidget(ColumnWidget.create().gap(4).children(first, ActionButtonWidget.of("Skip"),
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
            region.paintOverlay(new org.glavo.oruto.scene.Canvas() {
                @Override public void withTransform(org.glavo.oruto.base.geometry.Affine t, java.util.function.Consumer<org.glavo.oruto.scene.Canvas> b) {}
                @Override public void withClip(org.glavo.oruto.base.geometry.Rect r, java.util.function.Consumer<org.glavo.oruto.scene.Canvas> b) {}
                @Override public void withClip(org.glavo.oruto.base.geometry.RoundedRect r, java.util.function.Consumer<org.glavo.oruto.scene.Canvas> b) {}
                @Override public void withClip(org.glavo.oruto.scene.Path p, org.glavo.oruto.scene.FillRule f, java.util.function.Consumer<org.glavo.oruto.scene.Canvas> b) {}
                @Override public void withLayer(org.glavo.oruto.scene.LayerSpec s, java.util.function.Consumer<org.glavo.oruto.scene.Canvas> b) {}
                @Override public void fillRect(org.glavo.oruto.base.geometry.Rect r, org.glavo.oruto.scene.Brush brush) {
                    if (brush instanceof org.glavo.oruto.scene.SolidBrush s) alphas.add(s.color().alpha());
                }
                @Override public void fillRoundedRect(org.glavo.oruto.base.geometry.RoundedRect r, org.glavo.oruto.scene.Brush brush) {}
                @Override public void strokeRoundedRect(org.glavo.oruto.base.geometry.RoundedRect r, float w, org.glavo.oruto.scene.Brush brush) {}
                @Override public void drawTriangleMesh(org.glavo.oruto.scene.TriangleMesh m) {}
                @Override public void drawOpticalGlass(org.glavo.oruto.base.geometry.RoundedRect r, org.glavo.oruto.scene.OpticalGlassSpec s) {}
                @Override public void drawShadow(org.glavo.oruto.base.geometry.RoundedRect r, org.glavo.oruto.scene.Shadow s) {}
                @Override public void fillPath(org.glavo.oruto.scene.Path p, org.glavo.oruto.scene.FillRule f, org.glavo.oruto.scene.Brush b) {}
                @Override public void strokePath(org.glavo.oruto.scene.Path p, org.glavo.oruto.scene.Stroke s, org.glavo.oruto.scene.Brush b) {}
                @Override public void drawImage(org.glavo.oruto.base.resource.ImageResourceId id, org.glavo.oruto.base.geometry.Rect d, @org.jetbrains.annotations.Nullable org.glavo.oruto.base.geometry.Rect s, org.glavo.oruto.scene.ImageSampling sm, float o) {}
                @Override public void drawGlyphRun(org.glavo.oruto.base.resource.GlyphRun run, float x, float y, org.glavo.oruto.scene.Brush b) {}
                @Override public void drawDisplayList(org.glavo.oruto.scene.DisplayList child) {}
                @Override public void drawExternalSurface(org.glavo.oruto.base.resource.ExternalSurfaceId id, long rev, org.glavo.oruto.base.geometry.Rect d, org.glavo.oruto.scene.ImageSampling sm, float o) {}
            }, new org.glavo.oruto.base.geometry.Rect(0, 0, 360, 240));
            assertFalse(alphas.isEmpty());
            assertTrue(alphas.stream().allMatch(alpha -> alpha > 0f && alpha < 0.6f), "Expected translucent selection tint: " + alphas);
        }
    }

    @Test
    void releasesPointerCaptureOnUp() {
        var text = TextWidget.of("Selectable copy text").selectable(true);
        var region = new SelectionRegionWidget(text);
        var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
        try (var h = HeadlessTestPlatform.create(new Size(320, 120), 1f, Color.WHITE)) {
            h.mount(region, env);
            var hits = h.runtime().lastHitTestSnapshot();
            assertNotNull(hits);
            var bounds = hits.entry(text, null).worldBounds();
            var dispatch = h.runtime().inputDispatcher();
            long gen = hits.surfaceGeneration();
            long ver = hits.commitVersion();
            dispatch.dispatch(new org.glavo.oruto.core.input.PointerEvent(1,
                    org.glavo.oruto.core.input.PointerKind.MOUSE, org.glavo.oruto.core.input.StylusTool.NONE,
                    org.glavo.oruto.core.input.PointerAction.DOWN,
                    bounds.x() + 4f, bounds.y() + 6f, 1f, 0f, 0f, false, 1, 1, 0, 1_000_000L, gen, ver));
            h.commit();
            assertNotNull(dispatch.capturedTarget(1), "DOWN inside selectable text must acquire capture");
            dispatch.dispatch(new org.glavo.oruto.core.input.PointerEvent(1,
                    org.glavo.oruto.core.input.PointerKind.MOUSE, org.glavo.oruto.core.input.StylusTool.NONE,
                    org.glavo.oruto.core.input.PointerAction.UP,
                    bounds.x() + 24f, bounds.y() + 6f, 0f, 0f, 0f, false, 1, 0, 0, 2_000_000L, gen, ver));
            h.commit();
            assertNull(dispatch.capturedTarget(1), "UP must release pointer capture");
        }
    }
}
