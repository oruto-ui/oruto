package org.glavo.oruto.core.dnd;

import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.scene.Canvas;
import java.util.Objects;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Visual preview rendered in the non-hit-testable top overlay pass during an active drag.
@NotNullByDefault
public final class DragPreview {
    /// Representation mode for the floating preview.
    public enum Kind {
        /// Compact elevated pill badge painted directly onto the overlay canvas.
        LABEL,
        /// Caller-supplied pure-vector drawing callback with fixed logical size.
        CUSTOM,
        /// Lightweight fallback preview sourced from a widget's accessible name.
        WIDGET,
        /// Frozen vector subtree snapshot captured from a mounted widget when the drag begins.
        SNAPSHOT
    }

    /// Preview mode.
    private final Kind kind;
    /// Pill label text when {@link #kind()} is {@link Kind#LABEL} or {@link Kind#WIDGET}.
    private final @Nullable String text;
    /// Logical extent of a custom preview.
    private final Size size;
    /// Offset from the preview's top-left corner to the pointer position.
    private final Point hotspot;
    /// Vector painter invoked when {@link #kind()} is {@link Kind#CUSTOM}.
    private final @Nullable BiConsumer<Canvas, Rect> painter;
    /// Optional widget reference supplied to {@link #widget(Widget, Point)}.
    private final @Nullable Widget previewWidget;

    /// Constructs a preview descriptor.
    private DragPreview(Kind kind, @Nullable String text, Size size, Point hotspot,
                        @Nullable BiConsumer<Canvas, Rect> painter, @Nullable Widget previewWidget) {
        this.kind = kind;
        this.text = text;
        this.size = size;
        this.hotspot = hotspot;
        this.painter = painter;
        this.previewWidget = previewWidget;
    }

    /// Creates a themed pill preview displaying the given label next to the pointer.
    public static DragPreview label(String text) {
        Objects.requireNonNull(text, "text");
        return new DragPreview(Kind.LABEL, text, new Size(0, 0), new Point(-12f, -12f), null, null);
    }

    /// Creates a pure-vector custom preview painted at {@code (pointer - hotspot)}.
    public static DragPreview custom(Size size, Point hotspot, BiConsumer<Canvas, Rect> painter) {
        Objects.requireNonNull(size, "size");
        Objects.requireNonNull(hotspot, "hotspot");
        Objects.requireNonNull(painter, "painter");
        return new DragPreview(Kind.CUSTOM, null, size, hotspot, painter, null);
    }

    /// Creates a preview associated with the given widget, falling back to a compact badge
    /// derived from its semantic name so the main layout tree stays undisturbed during dragging.
    public static DragPreview widget(Widget previewWidget, Point hotspot) {
        Objects.requireNonNull(previewWidget, "previewWidget");
        Objects.requireNonNull(hotspot, "hotspot");
        @Nullable String name = previewWidget.semanticName();
        return new DragPreview(Kind.WIDGET, name != null && !name.isBlank() ? name : "Item",
                new Size(0, 0), hotspot, null, previewWidget);
    }

    /// Creates a preview capturing a frozen immutable vector snapshot of {@code previewWidget}
    /// when the drag starts (falling back to a label badge if unmounted or uncommitted).
    public static DragPreview snapshot(Widget previewWidget, Point hotspot) {
        Objects.requireNonNull(previewWidget, "previewWidget");
        Objects.requireNonNull(hotspot, "hotspot");
        @Nullable String name = previewWidget.semanticName();
        return new DragPreview(Kind.SNAPSHOT, name != null && !name.isBlank() ? name : "Item",
                new Size(0, 0), hotspot, null, previewWidget);
    }

    /// Returns the preview representation mode.
    public Kind kind() {
        return kind;
    }

    /// Returns the badge label text when present.
    public @Nullable String labelText() {
        return text;
    }

    /// Returns the logical size for custom previews.
    public Size size() {
        return size;
    }

    /// Returns the pointer anchor offset within the preview.
    public Point hotspot() {
        return hotspot;
    }

    /// Returns the custom painter callback when present.
    public @Nullable BiConsumer<Canvas, Rect> painter() {
        return painter;
    }

    /// Returns the optional widget reference supplied to {@link #widget(Widget, Point)}.
    public @Nullable Widget previewWidget() {
        return previewWidget;
    }
}
