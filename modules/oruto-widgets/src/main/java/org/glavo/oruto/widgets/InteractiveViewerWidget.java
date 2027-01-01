package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.input.ScaleGestureRecognizer;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Generic zoom-and-pan viewport applying top-left {@link StyleKey#TRANSFORM_ORIGIN} transforms
/// inside a clipping container so descendant controls remain accurately hit-testable at any zoom/pan.
@NotNullByDefault
public final class InteractiveViewerWidget extends ContainerWidget {
    /// Keyboard pan increment in logical dp per arrow press.
    private static final float KEY_PAN_STEP = 40f;
    /// Keyboard zoom step multiplier.
    private static final float KEY_ZOOM_FACTOR = 1.25f;
    /// Maximum inter-tap interval for double-tap zoom toggle (350 ms).
    private static final long DOUBLE_TAP_NANOS = 350_000_000L;

    /// Clipping viewport box.
    private final BoxWidget viewport;
    /// Transform-carrying inner box wrapping {@link #content}.
    private final BoxWidget transformBox;
    /// Interactive child content.
    private final Widget content;
    /// Controller owning reactive scale and translation state.
    private InteractiveViewerController controller;
    /// Whether drag panning is enabled.
    private boolean panEnabled = true;
    /// Whether pinch/scale zooming is enabled.
    private boolean scaleEnabled = true;
    /// Mouse-wheel zoom policy.
    private WheelZoomMode wheelZoomMode = WheelZoomMode.CTRL_WHEEL;
    /// Double-tap zoom toggle scale (`<= 0` disables double-tap toggle).
    private float doubleTapZoomScale = 2.0f;
    /// Whether content receives viewport bounds or unbounded layout constraints.
    private boolean constrained = true;
    /// Last double-tap candidate state.
    private float downX, downY;
    private long lastTapNanos;
    private float lastTapX, lastTapY;
    /// Tracked viewport size for keyboard focal centering.
    private float viewportWidth, viewportHeight;

    /// Creates an interactive viewer wrapping {@code content}.
    private InteractiveViewerWidget(WidgetSource content) {
        this.content = Objects.requireNonNull(content, "content").materialize();
        this.controller = new InteractiveViewerController();
        this.viewport = BoxWidget.create().clipContent(true);
        this.transformBox = BoxWidget.create();
        this.transformBox.children(this.content);
        this.viewport.children(new ContentHost(this));
        super.children(this.viewport);
        focusable(true);
        hitTestPolicy(HitTestPolicy.OPAQUE);

        bindTransformStyle();
        installHandlers();
    }

    /// Creates an interactive viewer wrapping {@code content}.
    public static InteractiveViewerWidget of(WidgetSource content) {
        return new InteractiveViewerWidget(content);
    }

    private void bindTransformStyle() {
        transformBox.style(s -> s
                .set(StyleKey.TRANSFORM_ORIGIN, new Point(0f, 0f))
                .bind(StyleKey.TRANSLATE_X, () -> controller.translationX().get())
                .bind(StyleKey.TRANSLATE_Y, () -> controller.translationY().get())
                .bind(StyleKey.SCALE_X, () -> controller.scale().get())
                .bind(StyleKey.SCALE_Y, () -> controller.scale().get()));
    }

    private void installHandlers() {
        addGestureRecognizer(ScaleGestureRecognizer.builder()
                .minPointers(1)
                .canStart(start -> panEnabled || (scaleEnabled && start.pointerCount() >= 2))
                .onStart(_ -> controller.stopAnimations())
                .onUpdate(update -> {
                    if (scaleEnabled && update.pointerCount() >= 2 && update.scaleDelta() != 1f) {
                        var lp = localPoint(update.focalPointX(), update.focalPointY());
                        controller.zoomTo(controller.peekScale() * update.scaleDelta(), lp.x(), lp.y(), false);
                    }
                    if (panEnabled && (update.focalDeltaX() != 0f || update.focalDeltaY() != 0f)) {
                        controller.panBy(update.focalDeltaX(), update.focalDeltaY());
                    }
                })
                .onEnd(end -> {
                    if (!end.cancelled() && panEnabled
                            && (Math.abs(end.focalVelocityX()) > 50f || Math.abs(end.focalVelocityY()) > 50f)) {
                        controller.fling(end.focalVelocityX(), end.focalVelocityY());
                    }
                })
                .build());

        onPointer(EventPhase.AT_TARGET, this::handlePointer);
        onPointer(EventPhase.BUBBLING, this::handlePointer);
        onKey(EventPhase.AT_TARGET, this::handleKey);
        onKey(EventPhase.BUBBLING, this::handleKey);
    }

    private Point localPoint(float surfaceX, float surfaceY) {
        var snap = runtime().lastHitTestSnapshot();
        @Nullable Point local = snap == null ? null : snap.visualLocalPoint(this, null, surfaceX, surfaceY, null);
        return local != null ? local : new Point(surfaceX, surfaceY);
    }

    private void handlePointer(RoutedEventContext<PointerEvent> cx) {
        var e = cx.event();
        if (e.action() == PointerAction.SCROLL) {
            if (!scaleEnabled || wheelZoomMode == WheelZoomMode.DISABLED) return;
            boolean ctrlHeld = (e.modifiersMask() & (KeyEvent.CTRL | KeyEvent.META)) != 0;
            if (wheelZoomMode == WheelZoomMode.CTRL_WHEEL && !ctrlHeld) return;
            float dy = e.scrollDeltaY();
            if (dy == 0f) return;
            // Positive wheel delta zooms out, negative (scroll up) zooms in.
            float factor = (float) Math.pow(1.1, -dy);
            var lp = localPoint(e.x(), e.y());
            controller.zoomTo(controller.peekScale() * factor, lp.x(), lp.y(), false);
            cx.preventDefault();
            return;
        }
        if (e.action() == PointerAction.DOWN) {
            downX = e.x();
            downY = e.y();
            return;
        }
        if (e.action() == PointerAction.UP && scaleEnabled && doubleTapZoomScale > 0f) {
            if (Math.hypot(e.x() - downX, e.y() - downY) > 8f) return;
            long now = e.timestampNanos();
            if (lastTapNanos > 0L
                    && now - lastTapNanos <= DOUBLE_TAP_NANOS
                    && Math.hypot(e.x() - lastTapX, e.y() - lastTapY) <= 16f) {
                lastTapNanos = 0L;
                var lp = localPoint(e.x(), e.y());
                float target = Math.abs(controller.peekScale() - 1f) < 0.05f ? doubleTapZoomScale : 1f;
                controller.zoomTo(target, lp.x(), lp.y(), true);
                cx.preventDefault();
            } else {
                lastTapNanos = now;
                lastTapX = e.x();
                lastTapY = e.y();
            }
        }
    }

    private void handleKey(RoutedEventContext<KeyEvent> cx) {
        var e = cx.event();
        if (e.action() != KeyAction.DOWN && e.action() != KeyAction.REPEAT) return;
        float cxPt = viewportWidth * 0.5f;
        float cyPt = viewportHeight * 0.5f;
        switch (e.physicalKey()) {
            case EQUAL, NUMPAD_ADD -> {
                if (!scaleEnabled) return;
                controller.zoomTo(controller.peekScale() * KEY_ZOOM_FACTOR, cxPt, cyPt, false);
                cx.preventDefault();
            }
            case MINUS, NUMPAD_SUBTRACT -> {
                if (!scaleEnabled) return;
                controller.zoomTo(controller.peekScale() / KEY_ZOOM_FACTOR, cxPt, cyPt, false);
                cx.preventDefault();
            }
            case DIGIT_0, NUMPAD_0 -> {
                controller.reset(false);
                cx.preventDefault();
            }
            case LEFT -> {
                if (!panEnabled) return;
                controller.panBy(KEY_PAN_STEP, 0f);
                cx.preventDefault();
            }
            case RIGHT -> {
                if (!panEnabled) return;
                controller.panBy(-KEY_PAN_STEP, 0f);
                cx.preventDefault();
            }
            case UP -> {
                if (!panEnabled) return;
                controller.panBy(0f, KEY_PAN_STEP);
                cx.preventDefault();
            }
            case DOWN -> {
                if (!panEnabled) return;
                controller.panBy(0f, -KEY_PAN_STEP);
                cx.preventDefault();
            }
            default -> {}
        }
    }

    /// Replaces the controller before mount.
    public InteractiveViewerWidget controller(InteractiveViewerController value) {
        checkBeforeMount();
        controller = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Sets minimum zoom scale.
    public InteractiveViewerWidget minScale(float value) {
        checkMutation();
        controller.setScaleBounds(value, Math.max(value, controller.maxScale()));
        return this;
    }

    /// Sets maximum zoom scale.
    public InteractiveViewerWidget maxScale(float value) {
        checkMutation();
        controller.setScaleBounds(Math.min(controller.minScale(), value), value);
        return this;
    }

    /// Enables or disables drag panning.
    public InteractiveViewerWidget panEnabled(boolean enabled) {
        checkMutation();
        panEnabled = enabled;
        return this;
    }

    /// Enables or disables pinch/wheel/keyboard scaling.
    public InteractiveViewerWidget scaleEnabled(boolean enabled) {
        checkMutation();
        scaleEnabled = enabled;
        return this;
    }

    /// Sets the mouse-wheel zoom policy.
    public InteractiveViewerWidget wheelZoomMode(WheelZoomMode mode) {
        checkMutation();
        wheelZoomMode = Objects.requireNonNull(mode, "mode");
        return this;
    }

    /// Sets double-tap zoom toggle scale (`<= 0` disables double-tap toggle).
    public InteractiveViewerWidget doubleTapZoomScale(float value) {
        checkMutation();
        if (!Float.isFinite(value)) throw new IllegalArgumentException("doubleTapZoomScale must be finite");
        doubleTapZoomScale = value;
        return this;
    }

    /// Sets boundary overscroll margin around scaled content edges.
    public InteractiveViewerWidget boundaryMargin(Insets margin) {
        checkMutation();
        controller.setBoundaryMargin(margin);
        return this;
    }

    /// Configures whether content receives viewport bounds or unbounded constraints.
    public InteractiveViewerWidget constrained(boolean value) {
        checkMutation();
        if (constrained != value) {
            constrained = value;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Returns the active controller.
    public InteractiveViewerController controller() {
        return controller;
    }

    /// Returns the wrapped content widget.
    public Widget content() {
        return content;
    }

    @Override
    protected void onMount() {
        super.onMount();
        controller.attach(this);
    }

    @Override
    protected void onUnmount() {
        controller.detach(this);
        super.onUnmount();
    }

    /// Inner layout host providing either viewport-bounded or unbounded constraints to {@link #transformBox}.
    @NotNullByDefault
    private static final class ContentHost extends ContainerWidget {
        private final InteractiveViewerWidget owner;

        ContentHost(InteractiveViewerWidget owner) {
            this.owner = owner;
            super.children(owner.transformBox);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var childLimits = owner.constrained ? limits : BoxConstraints.unbounded();
            var tm = cx.layout(owner.transformBox, childLimits, false);
            cx.place(owner.transformBox, 0f, 0f);
            float vw = Math.clamp(tm.width(), limits.minWidth(), limits.maxWidth());
            float vh = Math.clamp(tm.height(), limits.minHeight(), limits.maxHeight());
            owner.viewportWidth = vw;
            owner.viewportHeight = vh;
            owner.controller.updateGeometry(vw, vh, tm.width(), tm.height());
            return LayoutMetrics.of(vw, vh);
        }
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var vm = cx.layout(viewport, limits, false);
        cx.place(viewport, 0f, 0f);
        return vm;
    }
}
