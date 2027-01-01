package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.adorner.AdornerGeometry;
import org.glavo.oruto.core.adorner.AdornerHandle;
import org.glavo.oruto.core.adorner.AdornerHostController;
import org.glavo.oruto.core.adorner.AdornerVisibility;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.focus.FocusPolicy;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reusable 8-way interactive resize handle overlay built on {@link ThumbWidget} and {@code AdornerHost}.
@NotNullByDefault
public final class SelectionHandlesAdorner {
    /// Default handle side length in logical pixels.
    public static final float DEFAULT_HANDLE_SIZE = 8f;

    /// Cardinal or diagonal resize handle position.
    @NotNullByDefault
    public enum HandleEdge {
        /// North (top center) edge.
        N(0.5f, 0f, CursorShape.RESIZE_NS),
        /// North-east (top right) corner.
        NE(1f, 0f, CursorShape.RESIZE_NESW),
        /// East (right center) edge.
        E(1f, 0.5f, CursorShape.RESIZE_EW),
        /// South-east (bottom right) corner.
        SE(1f, 1f, CursorShape.RESIZE_NWSE),
        /// South (bottom center) edge.
        S(0.5f, 1f, CursorShape.RESIZE_NS),
        /// South-west (bottom left) corner.
        SW(0f, 1f, CursorShape.RESIZE_NESW),
        /// West (left center) edge.
        W(0f, 0.5f, CursorShape.RESIZE_EW),
        /// North-west (top left) corner.
        NW(0f, 0f, CursorShape.RESIZE_NWSE);

        /// Normalized horizontal anchor inside the adorned rectangle (`0`, `0.5`, `1`).
        private final float anchorX;
        /// Normalized vertical anchor inside the adorned rectangle (`0`, `0.5`, `1`).
        private final float anchorY;
        /// Directional resize cursor displayed over this handle.
        private final CursorShape cursor;

        /// Defines anchor fractions and cursor shape.
        HandleEdge(float anchorX, float anchorY, CursorShape cursor) {
            this.anchorX = anchorX;
            this.anchorY = anchorY;
            this.cursor = cursor;
        }

        /// Horizontal anchor fraction (`0`, `0.5`, or `1`).
        public float anchorX() {
            return anchorX;
        }

        /// Vertical anchor fraction (`0`, `0.5`, or `1`).
        public float anchorY() {
            return anchorY;
        }

        /// Cursor displayed while hovering or dragging this handle.
        public CursorShape cursor() {
            return cursor;
        }
    }

    /// Resize displacement emitted by one of the 8 {@link ThumbWidget} handles.
    @NotNullByDefault
    public record ResizeDelta(
            HandleEdge edge,
            float deltaX,
            float deltaY,
            float totalDeltaX,
            float totalDeltaY,
            boolean cancelled
    ) {
        /// Validates non-null edge and finite displacements.
        public ResizeDelta {
            Objects.requireNonNull(edge, "edge");
            if (!Float.isFinite(deltaX) || !Float.isFinite(deltaY)
                    || !Float.isFinite(totalDeltaX) || !Float.isFinite(totalDeltaY)) {
                throw new IllegalArgumentException("Resize deltas must be finite");
            }
        }
    }

    /// Passthrough container placing 8 {@link ThumbWidget} handles around the target's world bounds.
    @NotNullByDefault
    private static final class HandlesOverlay extends ContainerWidget implements UnderlayPainter {
        /// Target geometry feed.
        private final ReadableSignal<AdornerGeometry> geometry;
        /// Logical side length of each handle thumb.
        private final float handleSize;

        /// Creates the 8-handle overlay bound to {@code geometry}.
        HandlesOverlay(ReadableSignal<AdornerGeometry> geometry,
                       float handleSize,
                       @Nullable Runnable onResizeStart,
                       Consumer<ResizeDelta> onResize,
                       @Nullable Consumer<ResizeDelta> onResizeEnd) {
            this.geometry = geometry;
            this.handleSize = handleSize;
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
            var edges = HandleEdge.values();
            var handles = new Widget[edges.length];
            for (int i = 0; i < edges.length; i++) {
                HandleEdge edge = edges[i];
                var thumb = ThumbWidget.create()
                        .size(handleSize, handleSize)
                        .cursor(edge.cursor())
                        .onDragStart(onResizeStart)
                        .onDragDelta(d -> onResize.accept(new ResizeDelta(
                                edge, d.deltaX(), d.deltaY(), d.totalDeltaX(), d.totalDeltaY(), d.cancelled())))
                        .onDragEnd(d -> {
                            var delta = new ResizeDelta(
                                    edge, d.deltaX(), d.deltaY(), d.totalDeltaX(), d.totalDeltaY(), d.cancelled());
                            if (onResizeEnd != null) onResizeEnd.accept(delta);
                            else if (d.cancelled()) onResize.accept(delta);
                        });
                thumb.focusPolicy(FocusPolicy.KEYBOARD_ONLY);
                thumb.style(s -> s.bind(StyleKey.BACKGROUND,
                                () -> Brush.solid(Theme.from(thumb.environment()).palette().surface()))
                        .bind(StyleKey.BORDER_COLOR,
                                () -> Theme.from(thumb.environment()).palette().accent())
                        .borderWidth(1.5f));
                handles[i] = thumb;
            }
            children(handles);
        }

        @Override
        public void paintUnderlay(Canvas canvas, Rect area) {
            if (area.isEmpty()) return;
            var accent = Theme.from(environment()).palette().accent();
            canvas.strokeRoundedRect(org.glavo.oruto.base.geometry.RoundedRect.of(area,
                    org.glavo.oruto.base.geometry.CornerRadii.ZERO), 1f, Brush.solid(accent));
        }

        @Override
        protected void onMount() {
    super.onMount();
            watchLayout(geometry::get);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            Rect wb = geometry.peek().visualWorldBounds();
            float w = wb.width();
            float h = wb.height();
            float half = handleSize * 0.5f;
            var tight = BoxConstraints.tight(new Size(handleSize, handleSize));
            var list = children();
            var edges = HandleEdge.values();
            for (int i = 0; i < edges.length; i++) {
                var child = list.get(i);
                HandleEdge edge = edges[i];
                cx.layout(child, tight, false);
                cx.place(child, w * edge.anchorX() - half, h * edge.anchorY() - half);
            }
            return LayoutMetrics.of(w, h);
        }
    }

    /// Utility class only.
    private SelectionHandlesAdorner() {}

    /// Builds an interactive adorner factory using {@link #DEFAULT_HANDLE_SIZE}.
    public static Function<ReadableSignal<AdornerGeometry>, WidgetSource> handles(Consumer<ResizeDelta> onResize) {
        return handles(DEFAULT_HANDLE_SIZE, null, onResize, null);
    }

    /// Builds an interactive adorner factory with custom handle size and lifecycle callbacks.
    public static Function<ReadableSignal<AdornerGeometry>, WidgetSource> handles(
            float handleSize,
            @Nullable Runnable onResizeStart,
            Consumer<ResizeDelta> onResize,
            @Nullable Consumer<ResizeDelta> onResizeEnd
    ) {
        if (!Float.isFinite(handleSize) || handleSize <= 0f) {
            throw new IllegalArgumentException("handleSize must be positive and finite");
        }
        Objects.requireNonNull(onResize, "onResize");
        return geometry -> new HandlesOverlay(geometry, handleSize, onResizeStart, onResize, onResizeEnd);
    }

    /// Convenience helper attaching 8-way resize handles directly to {@code target} on {@code host}.
    public static AdornerHandle attach(AdornerHostController host, Widget target, Consumer<ResizeDelta> onResize) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(target, "target");
        return host.attachWidget(target, null, AdornerVisibility.WHEN_TARGET_VISIBLE, handles(onResize));
    }
}
