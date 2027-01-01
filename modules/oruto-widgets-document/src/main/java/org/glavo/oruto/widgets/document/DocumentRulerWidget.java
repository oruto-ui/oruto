package org.glavo.oruto.widgets.document;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TabStops;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Interactive horizontal margin, indent, and tab-stop ruler synchronized with {@link RichDocumentEditorController}.
@NotNullByDefault
public final class DocumentRulerWidget
        extends Control<DocumentRulerWidget, ControlBehavior<DocumentRulerWidget>> {
    /// Fixed logical height of the horizontal ruler bar.
    public static final float RULER_HEIGHT = 26f;
    /// Half-width tolerance for hitting indent handles and tab stop markers.
    private static final float HANDLE_HIT_RADIUS = 7f;
    /// Vertical pull-off threshold removing a dragged tab stop.
    private static final float TAB_REMOVE_PULL_Y = 24f;

    /// Active drag target kind.
    private enum DragKind {
        /// Top triangle adjusting {@code firstLineIndent}.
        FIRST_LINE_INDENT,
        /// Bottom triangle/bar adjusting {@code startIndent}.
        START_INDENT,
        /// Right triangle adjusting {@code endIndent}.
        END_INDENT,
        /// Repositioning (or removing) an explicit tab stop.
        TAB_STOP
    }

    /// Stateless interaction behavior forwarding pointer events.
    private static final ControlBehavior<DocumentRulerWidget> BEHAVIOR = new ControlBehavior<>() {
        @Override public void pointer(DocumentRulerWidget control, RoutedEventContext<PointerEvent> cx) {
            control.onRulerPointer(cx);
        }
    };

    /// Stateless skin delegating measurement and vector painting.
    private static final ControlSkin<DocumentRulerWidget> SKIN = new ControlSkin<>() {
        @Override public LayoutMetrics measure(DocumentRulerWidget control, LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 800f;
            var size = limits.constrain(new org.glavo.oruto.base.geometry.Size(w, RULER_HEIGHT));
            control.lastWidth = size.width();
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override public void paint(DocumentRulerWidget control, Canvas canvas, Rect bounds, float scale) {
            control.paintRuler(canvas, bounds);
        }
    };

    /// Bound editor controller.
    private final RichDocumentEditorController controller;
    /// Active measurement unit.
    private RulerUnit unit = RulerUnit.CENTIMETERS;
    /// Last measured ruler width in logical px.
    private float lastWidth = 800f;
    /// Active handle drag state.
    private @Nullable DragKind activeDrag;
    /// Index of the dragged tab stop inside {@code liveTabStops}.
    private int draggedTabIndex = -1;
    /// Captured baseline paragraph style before drag began.
    private @Nullable ParagraphStyle dragStartStyle;
    /// Live working paragraph style during drag.
    private @Nullable ParagraphStyle liveDragStyle;
    /// Hover cursor updated on pointer move.
    private CursorShape hoverCursor = CursorShape.DEFAULT;

    /// Creates a horizontal ruler bound to {@code controller}.
    public DocumentRulerWidget(RichDocumentEditorController controller) {
        super(BEHAVIOR, SKIN);
        this.controller = Objects.requireNonNull(controller, "controller");
        focusable(false);
    }

    /// Sets the displayed measurement unit.
    public DocumentRulerWidget unit(RulerUnit nextUnit) {
        checkMutation();
        this.unit = Objects.requireNonNull(nextUnit, "nextUnit");
        schedulePartialPaint();
        return this;
    }

    /// Returns the active measurement unit.
    public RulerUnit unit() { return unit; }

    @Override protected CursorShape pointerCursor(CursorShape fallback) {
        return hoverCursor;
    }

    @Override public SemanticRole semanticRole() {
        return SemanticRole.REGION;
    }

    @Override protected void onMount() {
        super.onMount();
        watchPaintChange(() -> {
            controller.activeParagraphStyle().get();
            controller.pageSetup().get();
            controller.zoom().get();
            controller.viewMode().get();
            return true;
        });
    }

    /// Computes horizontal pixel range of the printable track inside the ruler.
    private float[] trackGeometry(float rulerWidth) {
        var setup = controller.pageSetup().peek();
        float zoom = controller.zoom().peek();
        boolean paginated = controller.viewMode().peek() == RichDocumentViewMode.PAGINATED;
        float pageW = (paginated ? setup.pageWidthPx() : Math.min(rulerWidth - 64f, 816f)) * zoom;
        float pageX = Math.max(0f, (rulerWidth - pageW) * 0.5f);
        float marginL = paginated ? setup.marginLeftPx() * zoom : 0f;
        float marginR = paginated ? setup.marginRightPx() * zoom : 0f;
        float trackStart = pageX + marginL;
        float trackW = Math.max(40f, pageW - marginL - marginR);
        return new float[]{pageX, pageW, trackStart, trackW, zoom};
    }

    /// Returns the paragraph style currently reflected by handles (preferring live drag previews).
    private ParagraphStyle displayedStyle() {
        return liveDragStyle != null ? liveDragStyle : controller.activeParagraphStyle().peek();
    }

    /// Paints shaded margins, tick marks, indent triangles, and explicit tab stop markers.
    private void paintRuler(Canvas canvas, Rect bounds) {
        if (bounds.width() < 8f || bounds.height() < 8f) return;
        var theme = Theme.from(environment());
        canvas.fillRect(bounds, Brush.solid(theme.palette().surfaceSubtle()));
        float[] g = trackGeometry(bounds.width());
        float pageX = bounds.x() + g[0];
        float pageW = g[1];
        float trackStart = bounds.x() + g[2];
        float trackW = g[3];
        float zoom = g[4];

        // Light printable track contrasted against shaded margin bands.
        canvas.fillRect(new Rect(trackStart, bounds.y() + 3f, trackW, bounds.height() - 6f),
                Brush.solid(theme.palette().canvas()));

        // Unit ticks spanning the printable area.
        float stepPx = (unit.pixelsPerUnit() / unit.subdivisions()) * zoom;
        if (stepPx >= 6f) {
            int maxSteps = (int) Math.floor(trackW / stepPx);
            var tickColor = theme.palette().borderStrong();
            for (int i = 0; i <= maxSteps; i++) {
                boolean major = i % unit.subdivisions() == 0;
                float tx = trackStart + i * stepPx;
                float th = major ? 10f : 5f;
                canvas.fillRect(new Rect(tx, bounds.y() + bounds.height() - 3f - th, 1f, th),
                        Brush.solid(tickColor));
            }
        }

        // Bottom hairline divider.
        canvas.fillRect(new Rect(bounds.x(), bounds.maxY() - 1f, bounds.width(), 1f),
                Brush.solid(theme.palette().border()));

        var style = displayedStyle();
        float firstX = trackStart + (style.startIndent() + style.firstLineIndent()) * zoom;
        float startX = trackStart + style.startIndent() * zoom;
        float endX = trackStart + trackW - style.endIndent() * zoom;

        // Tab stop markers (L-shaped glyph along the bottom track edge).
        if (style.tabStops() != null) {
            var tabColor = theme.palette().accent();
            for (float pos : style.tabStops().positions()) {
                float sx = trackStart + pos * zoom;
                if (sx >= pageX && sx <= pageX + pageW) {
                    canvas.fillRect(new Rect(sx, bounds.y() + 12f, 2f, 9f), Brush.solid(tabColor));
                    canvas.fillRect(new Rect(sx, bounds.y() + 19f, 6f, 2f), Brush.solid(tabColor));
                }
            }
        }

        var handleBrush = Brush.solid(theme.palette().accent());
        drawDownTriangle(canvas, firstX, bounds.y() + 3f, 5.5f, handleBrush);
        drawUpTriangle(canvas, startX, bounds.maxY() - 3f, 5.5f, handleBrush);
        drawUpTriangle(canvas, endX, bounds.maxY() - 3f, 5.5f, handleBrush);
    }

    /// Returns true when this ruler or any ancestor widget is disabled.
    private boolean isEffectivelyDisabled() {
        for (@Nullable Widget w = this; w != null; w = w.parent()) {
            if (w.isDisabled()) return true;
        }
        return false;
    }

    /// Handles clicking to add tab stops and dragging indent/tab handles.
    private void onRulerPointer(RoutedEventContext<PointerEvent> cx) {
        if (isEffectivelyDisabled()) return;
        var ev = cx.event();
        float lx = cx.localX();
        float ly = cx.localY();
        float[] g = trackGeometry(lastWidth);
        float trackStart = g[2];
        float trackW = g[3];
        float zoom = g[4];
        float localLogicalX = (lx - trackStart) / Math.max(0.1f, zoom);
        float maxLogicalX = trackW / Math.max(0.1f, zoom);

        switch (ev.action()) {
            case MOVE -> {
                if (activeDrag != null) {
                    applyDrag(localLogicalX, maxLogicalX, ly);
                    cx.preventDefault();
                    return;
                }
                hoverCursor = hitTestHandle(lx, ly, g) != null ? CursorShape.RESIZE_EW : CursorShape.DEFAULT;
            }
            case DOWN -> {
                if (ev.button() > 1) return;
                var style = controller.activeParagraphStyle().peek();
                @Nullable var hit = hitTestHandle(lx, ly, g);
                if (hit != null) {
                    activeDrag = hit.kind();
                    draggedTabIndex = hit.tabIndex();
                    dragStartStyle = style;
                    liveDragStyle = style;
                } else if (lx >= trackStart && lx <= trackStart + trackW) {
                    // Clicking on the track adds a new tab stop at that horizontal position.
                    float snapped = Math.max(0f, Math.round(localLogicalX));
                    var updated = addTabStop(style.tabStops(), snapped);
                    controller.session().updateParagraphStyle(s -> s.withTabStops(updated));
                }
                cx.preventDefault();
            }
            case UP -> {
                if (activeDrag != null && liveDragStyle != null && dragStartStyle != null
                        && !liveDragStyle.equals(dragStartStyle)) {
                    var committed = liveDragStyle;
                    controller.session().updateParagraphStyle(_ -> committed);
                }
                activeDrag = null;
                draggedTabIndex = -1;
                dragStartStyle = null;
                liveDragStyle = null;
                schedulePartialPaint();
                cx.preventDefault();
            }
            case CANCEL -> {
                activeDrag = null;
                draggedTabIndex = -1;
                dragStartStyle = null;
                liveDragStyle = null;
                schedulePartialPaint();
            }
            default -> {}
        }
    }

    /// Updates live preview style while dragging an indent handle or tab stop.
    private void applyDrag(float logicalX, float maxLogicalX, float pointerY) {
        if (activeDrag == null || dragStartStyle == null) return;
        float clampedX = Math.clamp(logicalX, 0f, maxLogicalX);
        switch (activeDrag) {
            case FIRST_LINE_INDENT -> {
                float delta = clampedX - dragStartStyle.startIndent();
                liveDragStyle = dragStartStyle.withFirstLineIndent(Math.round(delta));
            }
            case START_INDENT -> liveDragStyle = dragStartStyle.withStartIndent(Math.round(clampedX));
            case END_INDENT -> liveDragStyle = dragStartStyle.withEndIndent(Math.max(0f, Math.round(maxLogicalX - clampedX)));
            case TAB_STOP -> {
                var baseStops = dragStartStyle.tabStops();
                if (baseStops != null && draggedTabIndex >= 0 && draggedTabIndex < baseStops.positions().size()) {
                    var next = new ArrayList<>(baseStops.positions());
                    if (Math.abs(pointerY - RULER_HEIGHT * 0.5f) > TAB_REMOVE_PULL_Y) {
                        next.remove(draggedTabIndex);
                    } else {
                        next.set(draggedTabIndex, Math.max(0f, Math.round(clampedX)));
                        Collections.sort(next);
                        dedupeSorted(next);
                    }
                    liveDragStyle = dragStartStyle.withTabStops(
                            next.isEmpty() ? null : new TabStops(baseStops.defaultInterval(), next));
                }
            }
        }
        markDirty(DirtyDomain.PAINT);
        schedulePartialPaint();
    }

    /// Hit result describing which ruler handle sits beneath a pointer.
    private record HandleHit(DragKind kind, int tabIndex) {}

    /// Tests ruler handles in priority order: first-line, start, end, then tab stops.
    private @Nullable HandleHit hitTestHandle(float x, float y, float[] g) {
        float trackStart = g[2];
        float trackW = g[3];
        float zoom = g[4];
        var style = displayedStyle();
        float firstX = trackStart + (style.startIndent() + style.firstLineIndent()) * zoom;
        float startX = trackStart + style.startIndent() * zoom;
        float endX = trackStart + trackW - style.endIndent() * zoom;
        if (y <= RULER_HEIGHT * 0.52f && Math.abs(x - firstX) <= HANDLE_HIT_RADIUS) {
            return new HandleHit(DragKind.FIRST_LINE_INDENT, -1);
        }
        if (y >= RULER_HEIGHT * 0.45f && Math.abs(x - startX) <= HANDLE_HIT_RADIUS) {
            return new HandleHit(DragKind.START_INDENT, -1);
        }
        if (y >= RULER_HEIGHT * 0.45f && Math.abs(x - endX) <= HANDLE_HIT_RADIUS) {
            return new HandleHit(DragKind.END_INDENT, -1);
        }
        if (style.tabStops() != null) {
            var positions = style.tabStops().positions();
            for (int i = 0; i < positions.size(); i++) {
                float sx = trackStart + positions.get(i) * zoom;
                if (Math.abs(x - sx) <= HANDLE_HIT_RADIUS) {
                    return new HandleHit(DragKind.TAB_STOP, i);
                }
            }
        }
        return null;
    }

    /// Adds a new tab stop position keeping positions strictly increasing.
    private static TabStops addTabStop(@Nullable TabStops existing, float pos) {
        var next = existing != null ? new ArrayList<>(existing.positions()) : new ArrayList<Float>();
        next.add(pos);
        Collections.sort(next);
        dedupeSorted(next);
        float interval = existing != null ? existing.defaultInterval() : 0f;
        return new TabStops(interval, next);
    }

    /// Removes near-duplicate positions from a sorted list to satisfy {@link TabStops} invariants.
    private static void dedupeSorted(List<Float> sorted) {
        for (int i = sorted.size() - 1; i > 0; i--) {
            if (sorted.get(i) - sorted.get(i - 1) <= 1f) {
                sorted.remove(i);
            }
        }
    }

    /// Draws a downward-pointing indent triangle anchored at its top center.
    private static void drawDownTriangle(Canvas canvas, float cx, float topY, float halfW, Brush brush) {
        var b = Path.builder();
        b.moveTo(cx - halfW, topY);
        b.lineTo(cx + halfW, topY);
        b.lineTo(cx, topY + halfW * 1.4f);
        b.closePath();
        canvas.fillPath(b.build(), org.glavo.oruto.scene.FillRule.NON_ZERO, brush);
    }

    /// Draws an upward-pointing indent triangle anchored at its bottom center.
    private static void drawUpTriangle(Canvas canvas, float cx, float bottomY, float halfW, Brush brush) {
        var b = Path.builder();
        b.moveTo(cx - halfW, bottomY);
        b.lineTo(cx + halfW, bottomY);
        b.lineTo(cx, bottomY - halfW * 1.4f);
        b.closePath();
        canvas.fillPath(b.build(), org.glavo.oruto.scene.FillRule.NON_ZERO, brush);
    }
}
