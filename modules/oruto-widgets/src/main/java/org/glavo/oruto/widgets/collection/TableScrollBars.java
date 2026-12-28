package org.glavo.oruto.widgets.collection;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.widgets.ScrollBarPolicy;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.widgets.theme.ThemePalette;
import org.jetbrains.annotations.NotNullByDefault;

/// Manages dual-axis overlay scrollbar visibility, geometry, painting, and drag/paging input.
@NotNullByDefault
final class TableScrollBars {
    /// Thickness of the interactive scrollbar hit track.
    private static final float SCROLLBAR_HIT_WIDTH = 10f;

    /// Vertical scrollbar visibility policy.
    private ScrollBarPolicy vScrollPolicy = ScrollBarPolicy.AUTO;
    /// Horizontal scrollbar visibility policy.
    private ScrollBarPolicy hScrollPolicy = ScrollBarPolicy.AUTO;
    /// Active scrollbar drag axis: 0 none, 1 vertical, 2 horizontal.
    private int scrollDragAxis;
    /// Pointer capturing a scrollbar thumb drag.
    private int scrollDragPointer = -1;
    /// Grab offset along the active scrollbar thumb.
    private float scrollDragGrab;
    /// Hovered scrollbar axis: 0 none, 1 vertical, 2 horizontal.
    private int scrollHoverAxis;

    /// Callback seeking the table viewport to {@code (x, y)}.
    @FunctionalInterface
    @NotNullByDefault
    interface Scroller {
        /// Scrolls the owning table to the supplied offsets.
        void scrollTo(double x, double y);
    }

    /// Sets vertical overlay scrollbar visibility.
    void verticalPolicy(ScrollBarPolicy policy, Runnable cancelIfNeeded, Runnable repaint) {
        vScrollPolicy = Objects.requireNonNull(policy);
        if (vScrollPolicy == ScrollBarPolicy.NEVER && scrollDragAxis == 1) cancelIfNeeded.run();
        repaint.run();
    }

    /// Sets horizontal overlay scrollbar visibility.
    void horizontalPolicy(ScrollBarPolicy policy, Runnable cancelIfNeeded, Runnable repaint) {
        hScrollPolicy = Objects.requireNonNull(policy);
        if (hScrollPolicy == ScrollBarPolicy.NEVER && scrollDragAxis == 2) cancelIfNeeded.run();
        repaint.run();
    }

    /// Whether {@code pointerId} currently holds a scrollbar thumb drag.
    boolean isDraggingPointer(int pointerId) { return scrollDragPointer == pointerId; }

    /// Computes vertical scrollbar visibility.
    boolean showVertical(double contentH, float body, float viewportWidth) {
        return switch (vScrollPolicy) {
            case NEVER -> false;
            case ALWAYS -> body > 0 && viewportWidth > SCROLLBAR_HIT_WIDTH;
            case AUTO -> contentH > body + 0.5d && body > 0 && viewportWidth > SCROLLBAR_HIT_WIDTH;
        };
    }

    /// Computes horizontal scrollbar visibility across the center zone.
    boolean showHorizontal(float centerWidth, float centerViewportWidth, float body) {
        return switch (hScrollPolicy) {
            case NEVER -> false;
            case ALWAYS -> centerViewportWidth > SCROLLBAR_HIT_WIDTH && body > SCROLLBAR_HIT_WIDTH;
            case AUTO -> centerWidth > centerViewportWidth + 0.5d
                    && centerViewportWidth > SCROLLBAR_HIT_WIDTH && body > SCROLLBAR_HIT_WIDTH;
        };
    }

    /// Tests whether a viewport coordinate hits a scrollbar track (1 vertical, 2 horizontal, 0 none).
    private int hitAxis(float vx, float vy, float height, float body, float viewportWidth,
                        float leftWidth, float centerViewportWidth, float centerWidth, double contentH) {
        boolean showV = showVertical(contentH, body, viewportWidth);
        boolean showH = showHorizontal(centerWidth, centerViewportWidth, body);
        float hReserve = showH ? SCROLLBAR_HIT_WIDTH : 0f;
        float vReserve = showV ? SCROLLBAR_HIT_WIDTH : 0f;
        if (showV && vx >= viewportWidth - SCROLLBAR_HIT_WIDTH && vx <= viewportWidth
                && vy >= height && vy <= height + body - hReserve) {
            return 1;
        }
        if (showH && vx >= leftWidth && vx <= leftWidth + centerViewportWidth - vReserve
                && vy >= height + body - SCROLLBAR_HIT_WIDTH && vy <= height + body) {
            return 2;
        }
        return 0;
    }

    /// Handles pointer press, drag, release, and hover on overlay scrollbar tracks.
    boolean handlePointer(VirtualTable<?> table, PointerEvent e, float vx, float vy, float height, float body,
                          float viewportWidth, float leftWidth, float centerViewportWidth, float centerWidth,
                          double contentH, double x, double y, double maxScrollX, Scroller scroller,
                          Runnable repaint) {
        int id = e.pointerId();
        boolean showV = showVertical(contentH, body, viewportWidth);
        boolean showH = showHorizontal(centerWidth, centerViewportWidth, body);
        float hReserve = showH ? SCROLLBAR_HIT_WIDTH : 0f;
        float vReserve = showV ? SCROLLBAR_HIT_WIDTH : 0f;
        if (scrollDragAxis == 0) {
            int hit = e.action() == PointerAction.LEAVE || e.action() == PointerAction.CANCEL ? 0
                    : hitAxis(vx, vy, height, body, viewportWidth, leftWidth, centerViewportWidth, centerWidth, contentH);
            if (scrollHoverAxis != hit) {
                scrollHoverAxis = hit;
                table.markDirty(DirtyDomain.PAINT);
            }
            if (hit == 0 || e.action() != PointerAction.DOWN || e.button() > 1) return false;
            if (hit == 1) {
                double maxOffset = Math.max(0d, contentH - body);
                if (maxOffset <= 0d) return false;
                float trackH = Math.max(1f, body - hReserve);
                float thumbH = Math.clamp((float) (trackH * (body / contentH)), Math.min(24f, trackH), trackH);
                float thumbY = height + (float) ((y / maxOffset) * Math.max(0f, trackH - thumbH));
                float grab = vy - thumbY;
                if (grab < 0f || grab > thumbH) {
                    scroller.scrollTo(x, Math.clamp(y + (grab < 0f ? -body * 0.9d : body * 0.9d), 0d, maxOffset));
                } else {
                    scrollDragAxis = 1;
                    scrollDragPointer = id;
                    scrollDragGrab = grab;
                    table.runtime().inputDispatcher().setPointerCapture(id, table, null);
                }
            } else {
                if (maxScrollX <= 0d) return false;
                float trackW = Math.max(1f, centerViewportWidth - vReserve);
                float thumbW = Math.clamp(trackW * (centerViewportWidth / centerWidth), Math.min(24f, trackW), trackW);
                float thumbX = leftWidth + (float) ((x / maxScrollX) * Math.max(0f, trackW - thumbW));
                float grab = vx - thumbX;
                if (grab < 0f || grab > thumbW) {
                    scroller.scrollTo(Math.clamp(x + (grab < 0f ? -centerViewportWidth * 0.9d
                            : centerViewportWidth * 0.9d), 0d, maxScrollX), y);
                } else {
                    scrollDragAxis = 2;
                    scrollDragPointer = id;
                    scrollDragGrab = grab;
                    table.runtime().inputDispatcher().setPointerCapture(id, table, null);
                }
            }
            table.markDirty(DirtyDomain.PAINT);
            return true;
        }
        if (id != scrollDragPointer) return false;
        if (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL) {
            table.runtime().inputDispatcher().releasePointerCapture(id);
            cancelDrag(repaint);
            return true;
        }
        if (e.action() == PointerAction.MOVE) {
            if (scrollDragAxis == 1) {
                double maxOffset = Math.max(0d, contentH - body);
                float trackH = Math.max(1f, body - hReserve);
                float thumbH = Math.clamp((float) (trackH * (body / contentH)), Math.min(24f, trackH), trackH);
                float travel = Math.max(1f, trackH - thumbH);
                scroller.scrollTo(x, maxOffset * Math.clamp((vy - height - scrollDragGrab) / travel, 0d, 1d));
            } else {
                float trackW = Math.max(1f, centerViewportWidth - vReserve);
                float thumbW = Math.clamp(trackW * (centerViewportWidth / centerWidth), Math.min(24f, trackW), trackW);
                float travel = Math.max(1f, trackW - thumbW);
                scroller.scrollTo(maxScrollX * Math.clamp((vx - leftWidth - scrollDragGrab) / travel, 0d, 1d), y);
            }
            return true;
        }
        return false;
    }

    /// Ends an active scrollbar drag gesture.
    void cancelDrag(Runnable repaint) {
        scrollDragAxis = 0;
        scrollDragPointer = -1;
        scrollDragGrab = 0f;
        repaint.run();
    }

    /// Clears transient hover and drag state on unmount.
    void resetOnUnmount() {
        scrollDragAxis = 0;
        scrollDragPointer = -1;
        scrollHoverAxis = 0;
    }

    /// Paints both overlay scrollbars when visible.
    void paint(Canvas canvas, Rect bounds, float height, float body, float leftWidth,
               float centerViewportWidth, float centerWidth, double contentH,
               double x, double y, double maxScrollX, ThemePalette palette) {
        boolean showV = showVertical(contentH, body, bounds.width());
        boolean showH = showHorizontal(centerWidth, centerViewportWidth, body);
        float hReserve = showH ? SCROLLBAR_HIT_WIDTH : 0f;
        float vReserve = showV ? SCROLLBAR_HIT_WIDTH : 0f;
        if (showV) {
            double maxOffset = Math.max(0d, contentH - body);
            float trackH = Math.max(1f, body - hReserve);
            float thumbH = maxOffset <= 0 ? trackH
                    : Math.clamp((float) (trackH * (body / contentH)), Math.min(24f, trackH), trackH);
            float thumbY = height + (maxOffset <= 0 ? 0f : (float) ((y / maxOffset) * Math.max(0f, trackH - thumbH)));
            boolean hot = scrollHoverAxis == 1 || scrollDragAxis == 1;
            if (hot) {
                canvas.fillRect(new Rect(bounds.width() - SCROLLBAR_HIT_WIDTH, height, SCROLLBAR_HIT_WIDTH, trackH),
                        Brush.solid(palette.surfaceSubtle()));
            }
            float wBar = hot ? 7f : 4f;
            canvas.fillRoundedRect(RoundedRect.of(bounds.width() - wBar - 2f, thumbY, wBar, thumbH, wBar * 0.5f),
                    Brush.solid(hot ? palette.textSecondary() : palette.borderStrong()));
        }
        if (showH) {
            float trackW = Math.max(1f, centerViewportWidth - vReserve);
            float thumbW = maxScrollX <= 0 ? trackW
                    : Math.clamp(trackW * (centerViewportWidth / centerWidth), Math.min(24f, trackW), trackW);
            float thumbX = leftWidth + (maxScrollX <= 0 ? 0f : (float) ((x / maxScrollX) * Math.max(0f, trackW - thumbW)));
            boolean hot = scrollHoverAxis == 2 || scrollDragAxis == 2;
            if (hot) {
                canvas.fillRect(new Rect(leftWidth, bounds.height() - SCROLLBAR_HIT_WIDTH, trackW, SCROLLBAR_HIT_WIDTH),
                        Brush.solid(palette.surfaceSubtle()));
            }
            float hBar = hot ? 7f : 4f;
            canvas.fillRoundedRect(RoundedRect.of(thumbX, bounds.height() - hBar - 2f, thumbW, hBar, hBar * 0.5f),
                    Brush.solid(hot ? palette.textSecondary() : palette.borderStrong()));
        }
    }
}
