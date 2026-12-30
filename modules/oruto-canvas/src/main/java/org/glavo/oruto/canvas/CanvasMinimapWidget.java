package org.glavo.oruto.canvas;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.jetbrains.annotations.NotNullByDefault;

/// Interactive overview minimap synchronized with a target {@link CanvasViewWidget} sharing the same {@link CanvasScene}.
@NotNullByDefault
public final class CanvasMinimapWidget extends Widget implements UnderlayPainter {
    /// Target main view whose camera this minimap tracks and pans.
    private final CanvasViewWidget target;
    /// Reusable buffer for overview item bounds.
    private final List<CanvasItem> buffer = new ArrayList<>(64);
    /// Invalidates minimap when the shared scene changes.
    private final Runnable sceneListener = () -> markDirty(DirtyDomain.PAINT);
    /// Whether the user is actively dragging inside the minimap.
    private boolean dragging;

    /// Creates a minimap mirroring {@code target}.
    public CanvasMinimapWidget(CanvasViewWidget target) {
        this.target = Objects.requireNonNull(target, "target");
        onPointer(EventPhase.AT_TARGET, this::handlePointer);
    }

    @Override protected void onMount() {
        super.onMount();
        target.scene().addViewportListener(sceneListener);
    }

    @Override protected void onUnmount() {
        target.scene().removeViewportListener(sceneListener);
        super.onUnmount();
    }

    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        float w = Float.isFinite(constraints.maxWidth()) ? Math.min(constraints.maxWidth(), 180f) : 160f;
        float h = Float.isFinite(constraints.maxHeight()) ? Math.min(constraints.maxHeight(), 120f) : 100f;
        var size = constraints.constrain(new org.glavo.oruto.base.geometry.Size(w, h));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Computes a camera fitting the union of the scene bounds and the main viewport.
    private CanvasCamera overviewCamera(Rect bounds) {
        var total = target.scene().totalBounds();
        var vpRect = target.camera().visibleSceneRect(target.currentViewportSize());
        Rect fit = total.isEmpty() ? vpRect : new Rect(
                Math.min(total.x(), vpRect.x()),
                Math.min(total.y(), vpRect.y()),
                Math.max(total.maxX(), vpRect.maxX()) - Math.min(total.x(), vpRect.x()),
                Math.max(total.maxY(), vpRect.maxY()) - Math.min(total.y(), vpRect.y()));
        float zoom = Math.min(
                Math.max(1f, bounds.width() - 8f) / Math.max(1f, fit.width()),
                Math.max(1f, bounds.height() - 8f) / Math.max(1f, fit.height()));
        return new CanvasCamera(fit.centerX(), fit.centerY(), zoom);
    }

    /// Moves the main view camera to the clicked or dragged scene point.
    private void handlePointer(RoutedEventContext<PointerEvent> cx) {
        var event = cx.event();
        if (event.action() == PointerAction.DOWN) {
            dragging = true;
            panTo(event);
            cx.preventDefault();
        } else if (event.action() == PointerAction.MOVE && dragging) {
            panTo(event);
            cx.preventDefault();
        } else if (event.action() == PointerAction.UP || event.action() == PointerAction.CANCEL) {
            dragging = false;
        }
    }

    /// Converts a minimap pointer coordinate into a main-view camera center update.
    private void panTo(PointerEvent event) {
        var geo = layoutGeometry();
        if (geo == null || geo.snappedLogicalBounds().isEmpty()) return;
        var bounds = geo.snappedLogicalBounds();
        var overview = overviewCamera(bounds);
        var local = new Point(event.x() - bounds.x(), event.y() - bounds.y());
        var scenePt = overview.screenToScene(local, new org.glavo.oruto.base.geometry.Size(bounds.width(), bounds.height()));
        target.setCamera(new CanvasCamera(scenePt.x(), scenePt.y(), target.camera().zoom()));
    }

    @Override public void paintUnderlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        canvas.fillRect(bounds, Brush.solid(Color.srgb8(24, 24, 28, 220)));
        var overview = overviewCamera(bounds);
        var miniSize = new org.glavo.oruto.base.geometry.Size(bounds.width(), bounds.height());
        var visible = overview.visibleSceneRect(miniSize);
        target.scene().queryVisible(visible, overview.zoom(), buffer);
        var itemBrush = Brush.solid(Color.srgb8(160, 174, 192, 180));
        canvas.withClip(bounds, clip -> {
            for (int i = 0; i < buffer.size(); i++) {
                var item = buffer.get(i);
                if (!item.isVisible() || item.ignoreTransform()) continue;
                var wb = item.worldBounds();
                var tl = overview.sceneToScreen(new Point(wb.x(), wb.y()), miniSize);
                var w = Math.max(1f, wb.width() * overview.zoom());
                var h = Math.max(1f, wb.height() * overview.zoom());
                clip.fillRect(new Rect(bounds.x() + tl.x(), bounds.y() + tl.y(), w, h), itemBrush);
            }
            var mainRect = target.camera().visibleSceneRect(target.currentViewportSize());
            var tl = overview.sceneToScreen(new Point(mainRect.x(), mainRect.y()), miniSize);
            var indicator = new Rect(bounds.x() + tl.x(), bounds.y() + tl.y(),
                    Math.max(4f, mainRect.width() * overview.zoom()),
                    Math.max(4f, mainRect.height() * overview.zoom()));
            clip.strokeRoundedRect(RoundedRect.of(indicator, CornerRadii.ZERO), 1.5f,
                    Brush.solid(Color.srgb8(59, 130, 246, 255)));
        });
    }
}
