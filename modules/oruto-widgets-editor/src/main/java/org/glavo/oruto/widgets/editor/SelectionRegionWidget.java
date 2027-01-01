package org.glavo.oruto.widgets.editor;

import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.TextBlock;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.SolidBrush;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.text.CaretAffinity;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextPosition;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.glavo.oruto.theme.Theme;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Coordinates a directional selection across mounted, read-only paragraphs.
/// Nested regions own their own selection. Sensitive paragraphs are excluded.
@NotNullByDefault
public final class SelectionRegionWidget extends ContainerWidget implements OverlayPainter {
    /// Default pointer feedback for this control.
    private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.TEXT).build();

    /// Preserves cursor feedback when the application customizes other properties.
    @Override protected StyleSheet defaultStyle() { return DEFAULT_STYLE; }

    /// Stable endpoint across layout and scroll changes.
    @NotNullByDefault
    private record Stop(TextBlock text, int offset) {}

    /// Local geometry and visible text of one paragraph.
    @NotNullByDefault
    private record Paragraph(TextBlock text, TextLayoutResult layout, Rect bounds, Rect clip) {
        /// Restricts selection to rendered text when a line limit is present.
        int length() {
            return layout.lines().isEmpty() ? 0 : layout.lines().getLast().endUTF16();
        }

        /// Resolves an endpoint after the paragraph was edited or truncated.
        int clamp(int offset) {
            return Math.min(offset, length());
        }
    }

    /// Fixed selection endpoint.
    private @Nullable Stop anchor;
    /// Moving endpoint.
    private @Nullable Stop caret;
    /// Pointer that owns the current drag.
    private int pointer = -1;

    /// Creates a transparent layout wrapper.
    public SelectionRegionWidget(Widget... content) {
        children(content);
        focusable(true);
        onPointer(EventPhase.AT_TARGET, this::pointer);
        onPointer(EventPhase.BUBBLING, cx -> {
            if (cx.target() instanceof TextBlock && !cx.isDefaultPrevented()) pointer(cx);
        });
        onKey(EventPhase.AT_TARGET, this::key);
    }

    /// Observes palette switches while selected without forcing relayout.
    @Override
    protected void onMount() {
    super.onMount();
        watchPaint(() -> Theme.from(environment()));
    }

    /// Releases pointer capture when owned by this region.
    private void releaseCapture() {
        if (pointer == -1) return;
        int pid = pointer;
        pointer = -1;
        if (isMounted()) {
            var dispatcher = runtime().inputDispatcher();
            @Nullable var captured = dispatcher.capturedTarget(pid);
            if (captured != null && captured.widget() == this) {
                dispatcher.releasePointerCapture(pid);
            }
        }
    }

    /// Releases both mounted endpoints and any active pointer capture.
    @Override
    protected void onUnmount() {
        releaseCapture();
        anchor = caret = null;
    }

    /// Traverses the current layout, including nested viewport origins.
    private static void collect(Widget child, double dx, double dy, Rect clip, List<Paragraph> out) {
        if (child instanceof SelectionRegionWidget || child.isSensitive() || child.layoutGeometry() == null) return;
        var box = Objects.requireNonNull(child.layoutGeometry()).snappedLogicalBounds();
        double x = dx + box.x(), y = dy + box.y();
        var bounds = new Rect((float) x, (float) y, box.width(), box.height());
        if (child instanceof TextBlock text && text.isSelectable() && text.lastLayoutResult() != null) {
            out.add(new Paragraph(text, Objects.requireNonNull(text.lastLayoutResult()), bounds, clip));
        }
        if (child.isViewportClipBoundary()) {
            clip = clip.intersect(bounds);
            dx = x;
            dy = y;
            if (child instanceof ScrollViewWidget view) {
                dx -= view.scrollX();
                dy -= view.scrollY();
            } else if (child instanceof VirtualListWidget<?> list) dy -= list.localScrollOffset();
        } else if (child instanceof BoxWidget b && b.clipContent()) clip = clip.intersect(bounds);
        for (var nested : child.children()) collect(nested, dx, dy, clip, out);
    }

    /// Reading order for the current snapped layout.
    private List<Paragraph> paragraphs() {
        var out = new ArrayList<Paragraph>();
        if (isSensitive() || layoutGeometry() == null) return out;
        var b = Objects.requireNonNull(layoutGeometry()).snappedLogicalBounds();
        var clip = new Rect(0, 0, b.width(), b.height());
        for (var child : children()) collect(child, -b.x(), -b.y(), clip, out);
        Comparator<Paragraph> horizontal = Comparator.comparingDouble(p -> p.bounds.x());
        Comparator<Paragraph> vertical = Comparator.comparingDouble(p -> p.bounds.y());
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == org.glavo.oruto.text.TextDirection.RTL;
        out.sort(switch (environment().get(Environment.WRITING_MODE)) {
            case HORIZONTAL_TB -> vertical.thenComparing(rtl ? horizontal.reversed() : horizontal);
            case VERTICAL_LR -> horizontal.thenComparing(vertical);
            case VERTICAL_RL -> horizontal.reversed().thenComparing(vertical);
        });
        return out;
    }

    /// Resolves the live identity instead of relying on stale child indices.
    private static int find(List<Paragraph> items, @Nullable Stop stop) {
        if (stop != null) {
            for (int i = 0; i < items.size(); i++) if (items.get(i).text == stop.text) return i;
        }
        return -1;
    }

    /// Half-open segment inside one paragraph.
    @NotNullByDefault
    private record Segment(Paragraph paragraph, int start, int end) {}

    /// Resolves both forward and backward selection in reading order.
    private List<Segment> segments() {
        if (anchor == null || caret == null) return List.of();
        var items = paragraphs();
        int a = find(items, anchor), b = find(items, caret);
        if (a < 0 || b < 0) return List.of();
        boolean forward = a < b || a == b && anchor.offset <= caret.offset;
        int start = forward ? anchor.offset : caret.offset, end = forward ? caret.offset : anchor.offset;
        var out = new ArrayList<Segment>();
        for (int i = Math.min(a, b); i <= Math.max(a, b); i++) {
            var p = items.get(i);
            out.add(new Segment(p, i == Math.min(a, b) ? p.clamp(start) : 0,
                    i == Math.max(a, b) ? p.clamp(end) : p.length()));
        }
        return out;
    }

    /// Plain text with exactly one separator between selected paragraphs.
    public String selectedText() {
        var result = new StringJoiner("\n");
        for (var s : segments()) result.add(s.paragraph.text.copyText(s.start, s.end));
        return result.toString();
    }

    /// Visible selection fragments in region-local coordinates.
    public @Unmodifiable List<Rect> selectionRects() {
        var out = new ArrayList<Rect>();
        for (var s : segments()) {
            var p = s.paragraph;
            for (var r : p.layout.selectionRects(s.start, s.end)) {
                var local = new Rect(r.x() + p.bounds.x(), r.y() + p.bounds.y(), r.width(), r.height());
                var visible = local.intersect(p.clip);
                if (!visible.isEmpty()) out.add(visible);
            }
        }
        return List.copyOf(out);
    }

    /// Paints a translucent tint above paragraphs without obscuring glyphs or affecting hit testing.
    @Override
    public void paintOverlay(Canvas canvas, Rect localBounds) {
        if (anchor == null) return;
        var theme = Theme.from(environment());
        var accent = theme.palette().accent();
        float alpha = switch (theme.appearance()) {
            case LIGHT -> 0.24f;
            case DARK -> 0.32f;
            case HIGH_CONTRAST -> 0.40f;
        };
        var brush = new SolidBrush(org.glavo.oruto.base.color.Color.of(
                accent.space(), accent.c0(), accent.c1(), accent.c2(), alpha));
        for (var r : selectionRects()) canvas.fillRect(r, brush);
    }

    /// Chooses the nearest visible paragraph while dragging across gaps.
    private static @Nullable Stop hit(List<Paragraph> items, float x, float y, boolean dragging) {
        double best = Double.POSITIVE_INFINITY;
        @Nullable Stop stop = null;
        for (var p : items) {
            var r = p.bounds.intersect(p.clip);
            if (r.isEmpty() || !dragging && !r.contains(x, y)) continue;
            double distance = Math.hypot(x - Math.clamp(x, r.x(), r.maxX()), y - Math.clamp(y, r.y(), r.maxY()));
            if (distance >= best) continue;
            best = distance;
            var pos = p.layout.hitTest(x - p.bounds.x(), y - p.bounds.y());
            stop = new Stop(p.text, pos.utf16Offset());
        }
        return stop;
    }

    /// Captures only primary presses starting inside selectable text.
    private void pointer(RoutedEventContext<PointerEvent> cx) {
        var event = cx.event();
        if (event.button() > 1 && (event.action() == PointerAction.DOWN || event.action() == PointerAction.UP)) return;
        boolean down = event.action() == PointerAction.DOWN;
        if (down ? pointer != -1 : pointer != event.pointerId()) return;
        if (event.action() == PointerAction.CANCEL) {
            releaseCapture();
            return;
        }
        if (!down && event.action() != PointerAction.MOVE && event.action() != PointerAction.UP) return;
        @Nullable Stop stop = hit(paragraphs(), cx.localX(), cx.localY(), !down);
        if (down) {
            anchor = stop;
            if (stop != null) {
                runtime().focusManager().requestFocus(new FocusTarget(this, null), false);
                runtime().inputDispatcher().setPointerCapture(event.pointerId(), this, null);
                pointer = event.pointerId();
            }
        } else if (event.action() == PointerAction.UP) releaseCapture();
        if (stop != null || down) caret = stop;
        markDirty(DirtyDomain.PAINT);
    }

    /// Extends by a grapheme or projects the caret onto the adjacent visual line.
    private void extend(List<Paragraph> items, int delta, boolean line) {
        int i = find(items, caret);
        if (i < 0 || find(items, anchor) < 0) {
            i = 0;
            anchor = caret = new Stop(items.getFirst().text, 0);
        }
        var p = items.get(i);
        int at = p.clamp(Objects.requireNonNull(caret).offset);
        if (!line) {
            int next = delta < 0 ? p.layout.previousGraphemeOffset(at) : p.layout.nextGraphemeOffset(at);
            if (next == at && i + delta >= 0 && i + delta < items.size()) {
                p = items.get(i + delta);
                next = delta < 0 ? p.length() : 0;
            }
            caret = new Stop(p.text, next);
            return;
        }
        var metrics = p.layout.caretFor(new TextPosition(at, CaretAffinity.DOWNSTREAM));
        boolean vertical = p.layout.writingMode().isVertical();
        float inline = vertical ? p.bounds.y() + metrics.start().y() : p.bounds.x() + metrics.start().x();
        int row = metrics.lineIndex() + delta;
        if (row < 0 || row >= p.layout.lines().size()) {
            if (i + delta < 0 || i + delta >= items.size()) return;
            p = items.get(i + delta);
            row = delta > 0 ? 0 : p.layout.lines().size() - 1;
        }
        var bounds = p.layout.lines().get(row).bounds();
        boolean nextVertical = p.layout.writingMode().isVertical();
        float x = nextVertical ? bounds.centerX() : inline - p.bounds.x();
        float y = nextVertical ? inline - p.bounds.y() : bounds.centerY();
        caret = new Stop(p.text, p.layout.hitTest(x, y).utf16Offset());
    }

    /// Handles platform shortcuts without consuming unrelated keys.
    private void key(RoutedEventContext<KeyEvent> cx) {
        var e = cx.event();
        if (e.action() == KeyAction.UP) return;
        var key = e.physicalKey();
        int primary = PlatformEtiquette.from(environment()).primaryModifierMask();
        if ((e.modifiersMask() & primary) != 0 && key == PhysicalKey.C) {
            String selected = selectedText();
            if (!selected.isEmpty() && environment().containsLocal(Environment.CLIPBOARD)) {
                environment().get(Environment.CLIPBOARD).write(DataTransfer.ofText(selected));
            }
        } else {
            var items = paragraphs();
            if (items.isEmpty()) return;
            if ((e.modifiersMask() & primary) != 0 && key == PhysicalKey.A) {
                anchor = new Stop(items.getFirst().text, 0);
                caret = new Stop(items.getLast().text, items.getLast().length());
            } else if ((e.modifiersMask() & KeyEvent.SHIFT) != 0) {
                int i = Math.max(0, find(items, caret));
                var mode = items.get(i).layout.writingMode();
                switch (key) {
                    case LEFT, RIGHT -> {
                        int delta = key == PhysicalKey.LEFT ? -1 : 1;
                        if (mode == org.glavo.oruto.text.WritingMode.VERTICAL_RL
                                || (!mode.isVertical()
                                        && environment().get(Environment.TEXT_DIRECTION) == org.glavo.oruto.text.TextDirection.RTL)) {
                            delta = -delta;
                        }
                        extend(items, delta, mode.isVertical());
                    }
                    case UP, DOWN -> extend(items, key == PhysicalKey.UP ? -1 : 1, !mode.isVertical());
                    default -> { return; }
                }
            } else return;
            markDirty(DirtyDomain.PAINT);
        }
        cx.preventDefault();
        cx.stopPropagation();
    }
}
