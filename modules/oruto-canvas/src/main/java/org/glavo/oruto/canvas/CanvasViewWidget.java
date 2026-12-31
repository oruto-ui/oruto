package org.glavo.oruto.canvas;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Multi-viewport interactive 2D canvas observing a shared {@link CanvasScene}.
@NotNullByDefault
public final class CanvasViewWidget extends Widget implements UnderlayPainter, OverlayPainter {
    /// Callback notified after an interactive multi-item drag completes.
    @NotNullByDefault
    @FunctionalInterface
    public interface ItemsMovedListener {
        /// Receives old and new scene positions keyed by item ID.
        void onItemsMoved(Map<String, Point> oldPositions, Map<String, Point> newPositions);
    }

    /// Observed retained scene.
    private final CanvasScene scene;
    /// Reactive camera state.
    private final Signal<CanvasCamera> camera = Signal.of(CanvasCamera.IDENTITY);
    /// Reusable culling buffer to avoid per-frame list allocation.
    private final List<CanvasItem> visibleBuffer = new ArrayList<>(64);
    /// Background grid spacing in scene units (`0` disables grid).
    private float gridSpacing;
    /// Snap dragged positions to {@link #gridSpacing}.
    private boolean snapToGrid;
    /// Optional undo/telemetry callback fired on drag completion.
    private @Nullable ItemsMovedListener itemsMovedListener;
    /// Scene listener wired during mount.
    private final Runnable sceneListener = () -> markDirty(DirtyDomain.PAINT);

    /// Active interaction tracking.
    private enum DragMode { NONE, PAN, MARQUEE, MOVE_ITEMS }
    private DragMode dragMode = DragMode.NONE;
    private Point dragStartScreen = Point.ZERO;
    private Point dragLastScreen = Point.ZERO;
    private @Nullable Rect marqueeRect;
    private final Map<String, Point> dragStartPositions = new HashMap<>();

    /// Creates a canvas view observing {@code scene}.
    public CanvasViewWidget(CanvasScene scene) {
        this.scene = Objects.requireNonNull(scene, "scene");
        onPointer(EventPhase.AT_TARGET, this::handlePointer);
    }

    /// Returns the observed {@link CanvasScene}.
    public CanvasScene scene() { return scene; }

    /// Returns the reactive camera signal.
    public ReadableSignal<CanvasCamera> cameraSignal() { return camera; }

    /// Returns the current camera snapshot.
    public CanvasCamera camera() { return camera.peek(); }

    /// Updates the camera and requests a repaint.
    public void setCamera(CanvasCamera next) {
        checkMutation();
        camera.set(Objects.requireNonNull(next, "next"));
        if (isMounted()) markDirty(DirtyDomain.PAINT);
    }

    /// Configures grid spacing (`0` disables grid).
    public CanvasViewWidget gridSpacing(float spacing) {
        checkMutation();
        gridSpacing = Math.max(0f, spacing);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Enables or disables snapping dragged items to {@link #gridSpacing}.
    public CanvasViewWidget snapToGrid(boolean enabled) {
        checkMutation();
        snapToGrid = enabled;
        return this;
    }

    /// Installs a listener notified when interactive item drags finish.
    public CanvasViewWidget onItemsMoved(@Nullable ItemsMovedListener listener) {
        checkMutation();
        itemsMovedListener = listener;
        return this;
    }

    /// Zooms by {@code factor} keeping {@code viewportPoint} anchored to the same scene coordinate.
    public void zoomAt(Point viewportPoint, float factor) {
        setCamera(camera.peek().zoomAt(viewportPoint, factor, currentViewportSize()));
    }

    /// Pans the camera by a screen-space pixel delta.
    public void panBy(float dxScreen, float dyScreen) {
        var cur = camera.peek();
        setCamera(new CanvasCamera(cur.centerX() - dxScreen / cur.zoom(),
                cur.centerY() - dyScreen / cur.zoom(), cur.zoom()));
    }

    /// Centers and fits the camera around the scene's total bounds.
    public void fitToScene(float paddingDp) {
        fitToRect(scene.totalBounds(), paddingDp);
    }

    /// Centers and fits the camera around {@code sceneRect}.
    public void fitToRect(Rect sceneRect, float paddingDp) {
        if (sceneRect.isEmpty()) return;
        var vp = currentViewportSize();
        float availW = Math.max(1f, vp.width() - paddingDp * 2f);
        float availH = Math.max(1f, vp.height() - paddingDp * 2f);
        float zoom = Math.min(availW / Math.max(1f, sceneRect.width()), availH / Math.max(1f, sceneRect.height()));
        setCamera(new CanvasCamera(sceneRect.centerX(), sceneRect.centerY(), zoom));
    }

    /// Returns the last committed viewport size (or a sensible fallback before first layout).
    public Size currentViewportSize() {
        var geo = layoutGeometry();
        if (geo != null && !geo.snappedLogicalBounds().isEmpty()) {
            return new Size(geo.snappedLogicalBounds().width(), geo.snappedLogicalBounds().height());
        }
        return new Size(800f, 600f);
    }

    @Override protected void onMount() {
        super.onMount();
        scene.addViewportListener(sceneListener);
    }

    @Override protected void onUnmount() {
        scene.removeViewportListener(sceneListener);
        super.onUnmount();
    }

    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        float w = Float.isFinite(constraints.maxWidth()) ? constraints.maxWidth() : Math.max(constraints.minWidth(), 400f);
        float h = Float.isFinite(constraints.maxHeight()) ? constraints.maxHeight() : Math.max(constraints.minHeight(), 300f);
        return LayoutMetrics.of(w, h);
    }

    /// Handles cursor-anchored wheel zoom, middle-drag panning, selection, marquee, and multi-item drag.
    private void handlePointer(RoutedEventContext<PointerEvent> cx) {
        var event = cx.event();
        var action = event.action();
        var geo = layoutGeometry();
        float originX = geo == null ? 0f : geo.snappedLogicalBounds().x();
        float originY = geo == null ? 0f : geo.snappedLogicalBounds().y();
        var local = new Point(event.x() - originX, event.y() - originY);
        var vp = currentViewportSize();
        var cam = camera.peek();

        if (action == PointerAction.SCROLL && event.scrollDeltaY() != 0f) {
            float factor = event.scrollDeltaY() > 0f ? 1.15f : (1f / 1.15f);
            zoomAt(local, factor);
            cx.preventDefault();
            return;
        }
        if (action == PointerAction.DOWN) {
            dragStartScreen = local;
            dragLastScreen = local;
            if (event.button() == 2) {
                dragMode = DragMode.PAN;
                cx.preventDefault();
                return;
            }
            var scenePoint = cam.screenToScene(local, vp);
            float scale = environment().get(org.glavo.oruto.core.environment.Environment.RENDER_SCALE);
            @Nullable var hit = scene.hitTest(scenePoint, cam.zoom(), scale);
            boolean shift = (event.modifiersMask() & KeyEvent.SHIFT) != 0;
            if (hit != null && hit.isSelectable()) {
                if (shift) {
                    scene.toggleSelection(hit.id());
                } else if (!scene.selectedIdsSignal().peek().contains(hit.id())) {
                    scene.select(hit.id());
                }
                if (hit.isMovable()) {
                    dragMode = DragMode.MOVE_ITEMS;
                    dragStartPositions.clear();
                    for (String id : scene.selectedIdsSignal().peek()) {
                        var item = scene.item(id);
                        if (item != null && item.isMovable()) {
                            dragStartPositions.put(id, item.position());
                        }
                    }
                }
            } else {
                if (!shift) scene.clearSelection();
                dragMode = DragMode.MARQUEE;
                marqueeRect = new Rect(local.x(), local.y(), 0f, 0f);
            }
            cx.preventDefault();
            return;
        }
        if (action == PointerAction.MOVE && dragMode != DragMode.NONE) {
            if (dragMode == DragMode.PAN) {
                panBy(local.x() - dragLastScreen.x(), local.y() - dragLastScreen.y());
            } else if (dragMode == DragMode.MARQUEE) {
                float x = Math.min(dragStartScreen.x(), local.x());
                float y = Math.min(dragStartScreen.y(), local.y());
                marqueeRect = new Rect(x, y, Math.abs(local.x() - dragStartScreen.x()),
                        Math.abs(local.y() - dragStartScreen.y()));
                markDirty(DirtyDomain.PAINT);
            } else if (dragMode == DragMode.MOVE_ITEMS) {
                float dx = (local.x() - dragStartScreen.x()) / cam.zoom();
                float dy = (local.y() - dragStartScreen.y()) / cam.zoom();
                scene.beginBatch();
                try {
                    for (var entry : dragStartPositions.entrySet()) {
                        var item = scene.item(entry.getKey());
                        if (item == null) continue;
                        float nx = entry.getValue().x() + dx;
                        float ny = entry.getValue().y() + dy;
                        if (snapToGrid && gridSpacing > 0f) {
                            nx = Math.round(nx / gridSpacing) * gridSpacing;
                            ny = Math.round(ny / gridSpacing) * gridSpacing;
                        }
                        item.setPosition(nx, ny);
                    }
                } finally {
                    scene.endBatch();
                }
            }
            dragLastScreen = local;
            cx.preventDefault();
            return;
        }
        if ((action == PointerAction.UP || action == PointerAction.CANCEL) && dragMode != DragMode.NONE) {
            if (dragMode == DragMode.MARQUEE && marqueeRect != null) {
                var a = cam.screenToScene(new Point(marqueeRect.x(), marqueeRect.y()), vp);
                var b = cam.screenToScene(new Point(marqueeRect.maxX(), marqueeRect.maxY()), vp);
                var sceneBox = new Rect(Math.min(a.x(), b.x()), Math.min(a.y(), b.y()),
                        Math.abs(b.x() - a.x()), Math.abs(b.y() - a.y()));
                var hits = new ArrayList<CanvasItem>();
                scene.queryVisible(sceneBox, cam.zoom(), hits);
                var ids = new ArrayList<String>(hits.size());
                for (var item : hits) {
                    if (item.isVisible() && item.isSelectable()) ids.add(item.id());
                }
                scene.selectAll(ids);
                marqueeRect = null;
                markDirty(DirtyDomain.PAINT);
            } else if (dragMode == DragMode.MOVE_ITEMS && itemsMovedListener != null && !dragStartPositions.isEmpty()) {
                var newPositions = new HashMap<String, Point>(dragStartPositions.size());
                for (String id : dragStartPositions.keySet()) {
                    var item = scene.item(id);
                    if (item != null) newPositions.put(id, item.position());
                }
                itemsMovedListener.onItemsMoved(Map.copyOf(dragStartPositions), Map.copyOf(newPositions));
                dragStartPositions.clear();
            }
            dragMode = DragMode.NONE;
            cx.preventDefault();
        }
    }

    @Override public void paintUnderlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        var vp = new Size(bounds.width(), bounds.height());
        var cam = camera.peek();
        var visibleScene = cam.visibleSceneRect(vp);
        float scale = isMounted() ? runtime().lastScene() != null
                ? runtime().lastScene().scaleFactor()
                : environment().get(org.glavo.oruto.core.environment.Environment.RENDER_SCALE) : 1f;
        float lod = cam.zoom() * scale;
        var selected = scene.selectedIdsSignal().peek();

        canvas.withClip(bounds, clip -> {
            // Optional adaptive background grid.
            if (gridSpacing > 0f && gridSpacing * cam.zoom() >= 6f) {
                var gridBrush = Brush.solid(Color.srgb8(128, 128, 128, 40));
                float startX = (float) Math.floor(visibleScene.x() / gridSpacing) * gridSpacing;
                float startY = (float) Math.floor(visibleScene.y() / gridSpacing) * gridSpacing;
                for (float gx = startX; gx <= visibleScene.maxX(); gx += gridSpacing) {
                    var p = cam.sceneToScreen(new Point(gx, 0f), vp);
                    clip.fillRect(new Rect(bounds.x() + p.x(), bounds.y(), 1f, bounds.height()), gridBrush);
                }
                for (float gy = startY; gy <= visibleScene.maxY(); gy += gridSpacing) {
                    var p = cam.sceneToScreen(new Point(0f, gy), vp);
                    clip.fillRect(new Rect(bounds.x(), bounds.y() + p.y(), bounds.width(), 1f), gridBrush);
                }
            }

            scene.queryVisible(visibleScene, cam.zoom(), visibleBuffer);
            visibleBuffer.sort(CanvasScene.PAINT_ORDER);

            float tx = bounds.x() + vp.width() * 0.5f - (float) (cam.centerX() * cam.zoom());
            float ty = bounds.y() + vp.height() * 0.5f - (float) (cam.centerY() * cam.zoom());
            var cameraAffine = new Affine(cam.zoom(), 0f, tx, 0f, cam.zoom(), ty);

            for (int i = 0; i < visibleBuffer.size(); i++) {
                var item = visibleBuffer.get(i);
                if (!item.isVisible()) continue;
                var ctx = new CanvasPaintContext(cam.zoom(), lod, visibleScene, selected.contains(item.id()), false);
                if (item.ignoreTransform()) {
                    var screenPos = cam.sceneToScreen(item.position(), vp);
                    clip.withTransform(Affine.translate(bounds.x() + screenPos.x(), bounds.y() + screenPos.y()),
                            c -> item.paint(c, ctx));
                } else {
                    var local = cameraAffine
                            .multiply(Affine.translate(item.position().x(), item.position().y()))
                            .multiply(Affine.scale(item.scaleX(), item.scaleY()));
                    clip.withTransform(local, c -> item.paint(c, ctx));
                }
            }
        });
    }

    @Override public void paintOverlay(Canvas canvas, Rect bounds) {
        var marquee = marqueeRect;
        if (marquee == null || marquee.isEmpty()) return;
        var r = new Rect(bounds.x() + marquee.x(), bounds.y() + marquee.y(), marquee.width(), marquee.height());
        canvas.fillRect(r, Brush.solid(Color.srgb8(37, 99, 235, 36)));
        canvas.strokeRoundedRect(
                org.glavo.oruto.base.geometry.RoundedRect.of(r, org.glavo.oruto.base.geometry.CornerRadii.ZERO),
                1f, Brush.solid(Color.srgb8(37, 99, 235, 220)));
    }
}
