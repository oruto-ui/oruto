package org.glavo.oruto.example.chat;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.spi.surface.WindowPlacementCapability;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Always-on-top draggable and zoomable floating screenshot pin window.
@NotNullByDefault
final class PinStage extends Widget implements OverlayPainter {
    /// Owning pin window surface.
    private final WindowSurface window;
    /// Pinned image resource identifier.
    private final ImageResourceId imageId;
    /// Original image dimensions.
    private final int imgW, imgH;
    /// Copies this image to the clipboard.
    private final Runnable copyAction;
    /// Closes this pin window.
    private final Runnable closeAction;
    /// Current zoom scale factor clamped between 0.5 and 2.5.
    private float zoom = 1f;
    /// Whether the pointer is moving the pin window.
    private boolean dragging;
    /// Window-local coordinates at drag start.
    private float dragStartX, dragStartY;
    /// Window bounds sampled at drag start.
    private Rect startBounds = Rect.EMPTY;
    /// Compact footer button hit rectangles updated during paint.
    private Rect copyRect = Rect.EMPTY, closeRect = Rect.EMPTY;

    /// Configures the floating pin stage.
    PinStage(WindowSurface window, ImageResourceId imageId, int imgW, int imgH,
             Runnable copyAction, Runnable closeAction) {
        this.window = window;
        this.imageId = imageId;
        this.imgW = imgW;
        this.imgH = imgH;
        this.copyAction = copyAction;
        this.closeAction = closeAction;
        focusable(true);
        style(s -> s.cursor(CursorShape.GRAB));
        onPointer(EventPhase.AT_TARGET, this::onPointerEvent);
        onKey(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == KeyAction.DOWN && cx.event().physicalKey() == PhysicalKey.ESCAPE) {
                closeAction.run();
                cx.preventDefault();
            }
        });
    }

    /// Fills the pin window.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var size = limits.constrain(window.metrics().logicalSize());
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Supports drag-anywhere moving, wheel zooming, and copy/close action clicks.
    private void onPointerEvent(RoutedEventContext<PointerEvent> cx) {
        var e = cx.event();
        @Nullable var placement = window.queryCapability(WindowPlacementCapability.class);
        if (e.action() == PointerAction.SCROLL && placement != null) {
            float factor = e.scrollDeltaY() < 0 ? 1.1f : 0.9f;
            float nextZoom = Math.clamp(zoom * factor, 0.5f, 2.5f);
            if (nextZoom != zoom) {
                zoom = nextZoom;
                var bounds = placement.screenBounds();
                placement.setScreenBounds(new Rect(bounds.x(), bounds.y(),
                        Math.max(140f, Math.round(imgW * nextZoom)),
                        Math.max(110f, Math.round(imgH * nextZoom))));
            }
            cx.preventDefault();
        } else if (e.action() == PointerAction.DOWN) {
            if (copyRect.contains(e.x(), e.y())) {
                copyAction.run();
                return;
            }
            if (closeRect.contains(e.x(), e.y())) {
                closeAction.run();
                return;
            }
            if (placement != null) {
                dragging = true;
                dragStartX = e.x();
                dragStartY = e.y();
                startBounds = placement.screenBounds();
            }
        } else if (e.action() == PointerAction.MOVE && dragging && placement != null) {
            // Rebase against current bounds because e.x()/e.y() are relative to the moving window.
            var cur = placement.screenBounds();
            placement.setScreenBounds(new Rect(
                    cur.x() + (e.x() - dragStartX),
                    cur.y() + (e.y() - dragStartY),
                    cur.width(), cur.height()));
        } else if (e.action() == PointerAction.UP) {
            dragging = false;
        }
    }

    /// Draws the pinned image, subtle frame border, and compact bottom action pill.
    @Override
    public void paintOverlay(Canvas canvas, Rect area) {
        canvas.drawImage(imageId, area, null, ImageSampling.LINEAR, 1f);
        canvas.strokeRoundedRect(RoundedRect.of(0.5f, 0.5f, area.width() - 1f, area.height() - 1f, 0f),
                1.5f, Brush.solid(Color.argb8(0xff3b82f6)));
        float pw = 74f;
        float ph = 30f;
        float px = area.width() - pw - 8f;
        float py = area.height() - ph - 8f;
        var pill = RoundedRect.of(px, py, pw, ph, 8f);
        canvas.fillRoundedRect(pill, Brush.solid(Color.argb8(0xd8111827)));
        copyRect = new Rect(px + 6f, py + 3f, 28f, 24f);
        closeRect = new Rect(px + 40f, py + 3f, 28f, 24f);
        ChatIcons.paint(canvas, ChatIcons.Icon.COPY, copyRect.inset(5f, 4f), Color.WHITE, 1.5f);
        ChatIcons.paint(canvas, ChatIcons.Icon.CLOSE, closeRect.inset(5f, 4f), Color.WHITE, 1.5f);
    }
}
