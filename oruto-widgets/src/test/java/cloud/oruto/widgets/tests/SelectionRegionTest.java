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
        }
    }
}
