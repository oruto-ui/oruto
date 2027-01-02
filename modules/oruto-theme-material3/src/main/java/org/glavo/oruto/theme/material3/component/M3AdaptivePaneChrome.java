package org.glavo.oruto.theme.material3.component;

import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared Material 3 Adaptive pane container framing and `4x48dp` pill drag handle painter
/// used by {@link M3ListDetailScaffoldWidget} and {@link M3SupportingPaneScaffoldWidget}.
@NotNullByDefault
final class M3AdaptivePaneChrome {
    /// Default MD3 Expanded dual-pane breakpoint in logical dp.
    static final float DEFAULT_BREAKPOINT = 840f;
    /// Default list/supporting pane width in logical dp.
    static final float DEFAULT_PANE_WIDTH = 360f;
    /// Minimum clamped pane width in logical dp.
    static final float MIN_PANE_WIDTH = 300f;
    /// Maximum clamped pane width in logical dp.
    static final float MAX_PANE_WIDTH = 412f;
    /// Gutter between dual panes when non-resizable.
    static final float FIXED_GUTTER = 24f;
    /// Gutter between dual panes when resizable (includes `8dp` split grab zone + `4dp` per side).
    static final float RESIZABLE_GUTTER = 16f;
    /// Dual-pane container corner radius in logical dp.
    static final float PANE_CORNER_RADIUS = 16f;
    /// Drag handle pill width in logical dp.
    static final float HANDLE_WIDTH = 4f;
    /// Drag handle pill height in logical dp.
    static final float HANDLE_HEIGHT = 48f;
    /// Width of the underlying `SplitPaneWidget` divider grabber.
    static final float SPLIT_GRAB_WIDTH = 8f;

    /// Utility namespace only.
    private M3AdaptivePaneChrome() {}

    /// Framed pane container switching between `16dp` rounded surface in dual-pane mode and edge-to-edge `0dp` in compact mode.
    @NotNullByDefault
    static final class PaneFrame extends ContainerWidget {
        /// Whether this pane represents the secondary/detail surface (`surfaceContainerLowest` vs `surface`).
        private final boolean lowestSurface;
        /// Live dual-pane signal.
        private final ReadableBooleanSignal dualPane;
        /// Side padding facing the divider gutter when in dual-pane mode (`0` when compact).
        private final float startGutter;
        /// Side padding facing the trailing edge when in dual-pane mode (`0` when compact).
        private final float endGutter;
        /// Wrapped child content widget.
        private final Widget content;

        PaneFrame(Widget content, boolean lowestSurface, ReadableBooleanSignal dualPane,
                  float startGutter, float endGutter) {
            this.content = org.glavo.oruto.core.widgets.BoxWidget.create().clipContent(true).child(content);
            this.lowestSurface = lowestSurface;
            this.dualPane = dualPane;
            this.startGutter = startGutter;
            this.endGutter = endGutter;
            children(this.content);
            style(s -> s
                    .bind(StyleKey.CORNER_RADII, () -> dualPane.get()
                            ? CornerRadii.all(PANE_CORNER_RADIUS) : CornerRadii.ZERO)
                    .bind(StyleKey.BACKGROUND, () -> {
                        var colors = Material3Tokens.from(environment()).colors();
                        return Brush.solid(lowestSurface ? colors.surfaceContainerLowest() : colors.surface());
                    }));
        }

        @Override
        protected void onMount() {
            super.onMount();
            watchLayout(dualPane::get);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : limits.minWidth();
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : limits.minHeight();
            boolean dual = dualPane.peek();
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float left = dual ? (rtl ? endGutter : startGutter) : 0f;
            float right = dual ? (rtl ? startGutter : endGutter) : 0f;
            float innerW = Math.max(0f, w - left - right);
            cx.layout(content, BoxConstraints.tightFor(innerW, h), false);
            cx.place(content, left, 0f);
            return LayoutMetrics.of(w, h);
        }
    }

    /// Overlay wrapper drawing the MD3 `4x48dp` pill drag handle centered in the resizable split gutter.
    @NotNullByDefault
    static final class HandleOverlay extends ContainerWidget implements OverlayPainter {
        /// Wrapped split/list-detail/inspector layout widget.
        private final Widget child;
        /// Live dual-pane signal indicating when the drag handle is active.
        private final ReadableBooleanSignal showHandle;
        /// Whether the split is resizable (enables pill handle rendering and hover/drag tracking).
        private final boolean resizable;
        /// Function resolving the current handle center X coordinate in local coordinates, or `Float.NaN` if unavailable.
        private final HandleCenterResolver centerResolver;
        /// Whether the pointer is currently hovering the handle hit lane.
        private boolean hovered;
        /// Whether a pointer drag started inside the handle hit lane.
        private boolean dragging;
        /// Last computed handle bounds in local coordinates for hit checks and tests.
        private Rect lastHandleRect = Rect.EMPTY;

        /// Resolves the horizontal center of the split gutter in local coordinates.
        @FunctionalInterface
        @NotNullByDefault
        interface HandleCenterResolver {
            /// Returns the local center X of the divider gutter, or {@code Float.NaN} when absent.
            float resolve(HandleOverlay owner, Rect bounds);
        }

        HandleOverlay(Widget child, ReadableBooleanSignal showHandle, boolean resizable,
                      HandleCenterResolver centerResolver) {
            this.child = child;
            this.showHandle = showHandle;
            this.resizable = resizable;
            this.centerResolver = centerResolver;
            children(child);
            style(s -> s.bind(StyleKey.BACKGROUND,
                    () -> Brush.solid(Material3Tokens.from(environment()).colors().surfaceContainer())));
            if (resizable) {
                onPointer(EventPhase.CAPTURING, cx -> {
                    if (!showHandle.peek()) return;
                    var e = cx.event();
                    Rect bounds = layoutGeometry() == null ? Rect.EMPTY : layoutGeometry().snappedLogicalBounds();
                    float center = centerResolver.resolve(this, new Rect(0f, 0f, bounds.width(), bounds.height()));
                    boolean inside = Float.isFinite(center)
                            && Math.abs(cx.localX() - center) <= RESIZABLE_GUTTER * 0.5f;
                    switch (e.action()) {
                        case MOVE, ENTER -> {
                            if (hovered != inside) {
                                hovered = inside;
                                markDirty(DirtyDomain.PAINT);
                            }
                        }
                        case LEAVE -> {
                            if (hovered) {
                                hovered = false;
                                markDirty(DirtyDomain.PAINT);
                            }
                        }
                        case DOWN -> {
                            if (inside && e.button() <= 1 && !dragging) {
                                dragging = true;
                                markDirty(DirtyDomain.PAINT);
                            }
                        }
                        case UP, CANCEL -> {
                            if (dragging) {
                                dragging = false;
                                markDirty(DirtyDomain.PAINT);
                            }
                        }
                        default -> {}
                    }
                });
            }
        }

        /// Returns the last painted `4x48dp` handle pill bounds in local coordinates.
        Rect handleRect() {
            return lastHandleRect;
        }

        /// Reports whether the pill handle is currently highlighted by hover or drag.
        boolean isHandleEngaged() {
            return hovered || dragging;
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : limits.minWidth();
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : limits.minHeight();
            var m = cx.layout(child, BoxConstraints.tightFor(w, h), false);
            cx.place(child, 0f, 0f);
            return LayoutMetrics.of(m.width(), m.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (!resizable || !showHandle.peek() || bounds.isEmpty()) {
                lastHandleRect = Rect.EMPTY;
                return;
            }
            float centerX = centerResolver.resolve(this, bounds);
            if (!Float.isFinite(centerX)) {
                lastHandleRect = Rect.EMPTY;
                return;
            }
            var colors = Material3Tokens.from(environment()).colors();
            // Cover the underlying 1px SplitPaneWidget divider line cleanly with the backdrop gutter.
            var gutter = new Rect(centerX - RESIZABLE_GUTTER * 0.5f, bounds.y(), RESIZABLE_GUTTER, bounds.height());
            canvas.fillRect(gutter, Brush.solid(colors.surfaceContainer()));
            var pill = new Rect(
                    centerX - HANDLE_WIDTH * 0.5f,
                    bounds.centerY() - HANDLE_HEIGHT * 0.5f,
                    HANDLE_WIDTH,
                    HANDLE_HEIGHT);
            lastHandleRect = pill;
            var pillColor = (hovered || dragging) ? colors.primary() : colors.outline();
            canvas.fillRoundedRect(RoundedRect.of(pill, CornerRadii.all(HANDLE_WIDTH * 0.5f)),
                    Brush.solid(pillColor));
        }
    }

    /// Recursively finds the first mounted {@link org.glavo.oruto.widgets.SplitPaneWidget} descendant.
    private static @Nullable org.glavo.oruto.widgets.SplitPaneWidget findSplitPane(Widget root) {
        if (root instanceof org.glavo.oruto.widgets.SplitPaneWidget split) return split;
        for (var child : root.children()) {
            @Nullable var found = findSplitPane(child);
            if (found != null) return found;
        }
        return null;
    }

    /// Computes the horizontal center X of the first divider inside a descendant {@code SplitPaneWidget},
    /// returning {@code Float.NaN} when no split divider is active.
    static float resolveSplitDividerCenterX(HandleOverlay owner, Rect bounds) {
        @Nullable var split = findSplitPane(owner);
        if (split == null || split.children().size() < 3) return Float.NaN;
        var divider = split.children().get(1);
        var dg = divider.layoutGeometry();
        var og = owner.layoutGeometry();
        if (dg == null || og == null) return Float.NaN;
        Rect db = dg.snappedLogicalBounds();
        Rect ob = og.snappedLogicalBounds();
        return db.centerX() - ob.x() + bounds.x();
    }
}
