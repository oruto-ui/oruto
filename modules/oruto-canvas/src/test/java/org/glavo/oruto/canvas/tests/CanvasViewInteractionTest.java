package org.glavo.oruto.canvas.tests;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.canvas.CanvasCamera;
import org.glavo.oruto.canvas.CanvasItem;
import org.glavo.oruto.canvas.CanvasMinimapWidget;
import org.glavo.oruto.canvas.CanvasPaintContext;
import org.glavo.oruto.canvas.CanvasScene;
import org.glavo.oruto.canvas.CanvasViewWidget;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests cursor-anchored zoom, LOD, ignoreTransform hit invariance, marquee selection, multi-drag, and CanvasMinimap.
@NotNullByDefault
final class CanvasViewInteractionTest {
    /// Verifies zoomAt keeps the scene coordinate under the anchor viewport point invariant.
    @Test void cursorAnchoredZoomIsInvariant() {
        var scene = new CanvasScene();
        var view = new CanvasViewWidget(scene);
        try (var app = HeadlessTestPlatform.create(new Size(800, 600), 1f, Color.WHITE)) {
            app.mount(view);
            app.commit();
            var anchor = new Point(200f, 150f);
            var vp = view.currentViewportSize();
            var before = view.camera().screenToScene(anchor, vp);
            view.zoomAt(anchor, 2.0f);
            var after = view.camera().screenToScene(anchor, vp);
            assertEquals(before.x(), after.x(), 1e-3f);
            assertEquals(before.y(), after.y(), 1e-3f);
        }
    }

    /// Verifies levelOfDetail propagates zoom * scaleFactor and ignoreTransform handles stay zoom-invariant.
    @Test void levelOfDetailAndIgnoreTransformHandle() {
        var seenLod = new AtomicReference<Float>(0f);
        var scene = new CanvasScene();
        var lodItem = new CanvasItem("lod", new Rect(0, 0, 100, 100)) {
            @Override public void paint(Canvas canvas, CanvasPaintContext context) {
                seenLod.set(context.levelOfDetail());
            }
        };
        var handle = new CanvasItem.HandleCanvasItem("h1", 0f, 0f, 10f, Color.srgb8(255, 0, 0, 255));
        scene.addItem(lodItem);
        scene.addItem(handle);

        var view = new CanvasViewWidget(scene);
        try (var app = HeadlessTestPlatform.create(new Size(400, 300), 2f, Color.WHITE)) {
            app.mount(view);
            app.commit();
            view.setCamera(new CanvasCamera(0, 0, 0.25f));
            app.commit();
            try (var px = app.renderPixels(SceneRenderResources.EMPTY)) {
                assertTrue(px.segment().byteSize() > 0);
                assertEquals(0.5f, seenLod.get(), 1e-3f);
            }

            // Handle stays 10 logical viewport pixels radius even at zoom 0.25 (40 scene units) or zoom 4.0 (2.5 scene units).
            assertSame(handle, scene.hitTest(new Point(25f, 0f), 0.25f, 1f));
            assertNotSame(handle, scene.hitTest(new Point(4f, 0f), 4.0f, 1f));
        }
    }

    /// Verifies marquee selection, multi-item drag callback, and CanvasMinimap panning.
    @Test void marqueeDragAndMinimapSync() {
        var scene = new CanvasScene();
        var a = new CanvasItem.RectCanvasItem("a", 20f, 20f, 40f, 40f, Color.srgb8(50, 100, 200, 255), null);
        var b = new CanvasItem.RectCanvasItem("b", 80f, 20f, 40f, 40f, Color.srgb8(200, 100, 50, 255), null);
        var c = new CanvasItem.RectCanvasItem("c", 300f, 200f, 40f, 40f, Color.srgb8(50, 200, 100, 255), null);
        scene.addItem(a);
        scene.addItem(b);
        scene.addItem(c);

        var movedRef = new AtomicReference<Map<String, Point>>();
        var view = new CanvasViewWidget(scene).onItemsMoved((oldPos, newPos) -> movedRef.set(newPos));
        view.fixedSize(420f, 400f);
        var minimap = new CanvasMinimapWidget(view);
        minimap.fixedSize(180f, 400f);

        try (var app = HeadlessTestPlatform.create(new Size(600, 400), 1f, Color.WHITE)) {
            app.mount(RowWidget.create().children(view, minimap));
            app.commit();
            view.setCamera(new CanvasCamera(100, 50, 1f));
            app.commit();

            var viewBounds = app.runtime().lastHitTestSnapshot().entry(view, null).worldBounds();
            // Marquee across a & b inside view.
            var start = view.camera().sceneToScreen(new Point(0, 0), view.currentViewportSize());
            var end = view.camera().sceneToScreen(new Point(140, 80), view.currentViewportSize());
            sendPointer(app, PointerAction.DOWN, viewBounds.x() + start.x(), viewBounds.y() + start.y(), 1, 1);
            sendPointer(app, PointerAction.MOVE, viewBounds.x() + end.x(), viewBounds.y() + end.y(), 1, 1);
            sendPointer(app, PointerAction.UP, viewBounds.x() + end.x(), viewBounds.y() + end.y(), 1, 0);
            assertEquals(Set.of("a", "b"), scene.selectedIdsSignal().peek());

            // Drag selected items via item a by (+50, +30).
            var dragStart = view.camera().sceneToScreen(new Point(40, 40), view.currentViewportSize());
            sendPointer(app, PointerAction.DOWN, viewBounds.x() + dragStart.x(), viewBounds.y() + dragStart.y(), 1, 1);
            sendPointer(app, PointerAction.MOVE, viewBounds.x() + dragStart.x() + 50f, viewBounds.y() + dragStart.y() + 30f, 1, 1);
            sendPointer(app, PointerAction.UP, viewBounds.x() + dragStart.x() + 50f, viewBounds.y() + dragStart.y() + 30f, 1, 0);

            assertEquals(new Point(70f, 50f), a.position());
            assertEquals(new Point(130f, 50f), b.position());
            assertEquals(new Point(300f, 200f), c.position());
            assertNotNull(movedRef.get());
            assertEquals(Set.of("a", "b"), movedRef.get().keySet());

            // Clicking inside minimap updates main view camera cleanly.
            var beforeCenter = view.camera().centerX();
            var miniBounds = app.runtime().lastHitTestSnapshot().entry(minimap, null).worldBounds();
            sendPointer(app, PointerAction.DOWN, miniBounds.maxX() - 10f, miniBounds.centerY(), 1, 1);
            sendPointer(app, PointerAction.UP, miniBounds.maxX() - 10f, miniBounds.centerY(), 1, 0);
            assertNotEquals(beforeCenter, view.camera().centerX());

            try (var pixels = app.renderPixels(SceneRenderResources.EMPTY)) {
                assertTrue(pixels.segment().byteSize() > 0);
            }
        }
    }

    /// Dispatches a mouse pointer event against the committed snapshot.
    private static void sendPointer(HeadlessTestPlatform app, PointerAction action, float x, float y, int button, int mask) {
        var hits = app.runtime().lastHitTestSnapshot();
        app.runtime().inputDispatcher().dispatch(new PointerEvent(
                1, PointerKind.MOUSE, StylusTool.NONE, action, x, y,
                action == PointerAction.DOWN ? 1f : 0f, 0f, 0f, false, button, mask, 0,
                1_000_000L, hits.surfaceGeneration(), hits.commitVersion()));
    }
}
