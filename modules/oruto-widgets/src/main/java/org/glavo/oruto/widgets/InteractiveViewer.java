package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link InteractiveViewerWidget}.
@NotNullByDefault
public final class InteractiveViewer extends AbstractWidgetSpec<InteractiveViewer> {
    /// Content specification displayed inside the zoomable/pannable viewport.
    private final WidgetSpec content;
    /// Optional external controller owning scale and translation state.
    private final @Nullable InteractiveViewerController controller;
    /// Minimum allowed zoom factor.
    private final float minScale;
    /// Maximum allowed zoom factor.
    private final float maxScale;
    /// Whether pointer drag panning is enabled.
    private final boolean panEnabled;
    /// Whether pinch/scale zooming is enabled.
    private final boolean scaleEnabled;
    /// Mouse-wheel zoom modifier policy.
    private final WheelZoomMode wheelZoomMode;
    /// Double-tap zoom toggle factor (`<= 0` disables double-tap toggle).
    private final float doubleTapZoomScale;
    /// Optional overscroll boundary margin around content.
    private final Insets boundaryMargin;
    /// Whether content receives viewport bounds or unbounded space.
    private final boolean constrained;

    /// Full immutable constructor.
    private InteractiveViewer(
            WidgetModifiers modifiers,
            WidgetSpec content,
            @Nullable InteractiveViewerController controller,
            float minScale,
            float maxScale,
            boolean panEnabled,
            boolean scaleEnabled,
            WheelZoomMode wheelZoomMode,
            float doubleTapZoomScale,
            Insets boundaryMargin,
            boolean constrained
    ) {
        super(modifiers);
        this.content = Objects.requireNonNull(content, "content");
        this.controller = controller;
        this.minScale = minScale;
        this.maxScale = maxScale;
        this.panEnabled = panEnabled;
        this.scaleEnabled = scaleEnabled;
        this.wheelZoomMode = Objects.requireNonNull(wheelZoomMode, "wheelZoomMode");
        this.doubleTapZoomScale = doubleTapZoomScale;
        this.boundaryMargin = Objects.requireNonNull(boundaryMargin, "boundaryMargin");
        this.constrained = constrained;
    }

    /// Creates an interactive viewer wrapping {@code content}.
    public static InteractiveViewer of(WidgetSpec content) {
        return new InteractiveViewer(WidgetModifiers.EMPTY, content, null,
                0.5f, 4.0f, true, true, WheelZoomMode.CTRL_WHEEL, 2.0f, Insets.ZERO, true);
    }

    @Override
    protected InteractiveViewer withModifiers(WidgetModifiers next) {
        return new InteractiveViewer(next, content, controller, minScale, maxScale,
                panEnabled, scaleEnabled, wheelZoomMode, doubleTapZoomScale, boundaryMargin, constrained);
    }

    /// Returns a copy attaching an external {@link InteractiveViewerController}.
    public InteractiveViewer controller(@Nullable InteractiveViewerController value) {
        return new InteractiveViewer(modifiers, content, value, minScale, maxScale,
                panEnabled, scaleEnabled, wheelZoomMode, doubleTapZoomScale, boundaryMargin, constrained);
    }

    /// Returns a copy setting the minimum zoom scale.
    public InteractiveViewer minScale(float value) {
        return new InteractiveViewer(modifiers, content, controller, value, maxScale,
                panEnabled, scaleEnabled, wheelZoomMode, doubleTapZoomScale, boundaryMargin, constrained);
    }

    /// Returns a copy setting the maximum zoom scale.
    public InteractiveViewer maxScale(float value) {
        return new InteractiveViewer(modifiers, content, controller, minScale, value,
                panEnabled, scaleEnabled, wheelZoomMode, doubleTapZoomScale, boundaryMargin, constrained);
    }

    /// Returns a copy enabling or disabling drag panning.
    public InteractiveViewer panEnabled(boolean enabled) {
        return new InteractiveViewer(modifiers, content, controller, minScale, maxScale,
                enabled, scaleEnabled, wheelZoomMode, doubleTapZoomScale, boundaryMargin, constrained);
    }

    /// Returns a copy enabling or disabling pinch/scale zooming.
    public InteractiveViewer scaleEnabled(boolean enabled) {
        return new InteractiveViewer(modifiers, content, controller, minScale, maxScale,
                panEnabled, enabled, wheelZoomMode, doubleTapZoomScale, boundaryMargin, constrained);
    }

    /// Returns a copy setting the mouse-wheel zoom policy.
    public InteractiveViewer wheelZoomMode(WheelZoomMode mode) {
        return new InteractiveViewer(modifiers, content, controller, minScale, maxScale,
                panEnabled, scaleEnabled, Objects.requireNonNull(mode, "mode"),
                doubleTapZoomScale, boundaryMargin, constrained);
    }

    /// Returns a copy configuring double-tap zoom toggle scale (`<= 0` disables double-tap).
    public InteractiveViewer doubleTapZoomScale(float value) {
        return new InteractiveViewer(modifiers, content, controller, minScale, maxScale,
                panEnabled, scaleEnabled, wheelZoomMode, value, boundaryMargin, constrained);
    }

    /// Returns a copy configuring boundary overscroll margin.
    public InteractiveViewer boundaryMargin(Insets margin) {
        return new InteractiveViewer(modifiers, content, controller, minScale, maxScale,
                panEnabled, scaleEnabled, wheelZoomMode, doubleTapZoomScale,
                Objects.requireNonNull(margin, "margin"), constrained);
    }

    /// Returns a copy toggling whether content receives viewport bounds or unbounded space.
    public InteractiveViewer constrained(boolean value) {
        return new InteractiveViewer(modifiers, content, controller, minScale, maxScale,
                panEnabled, scaleEnabled, wheelZoomMode, doubleTapZoomScale, boundaryMargin, value);
    }

    @Override
    protected Widget createWidget() {
        var viewer = InteractiveViewerWidget.of(content);
        if (controller != null) viewer.controller(controller);
        return viewer
                .minScale(minScale)
                .maxScale(maxScale)
                .panEnabled(panEnabled)
                .scaleEnabled(scaleEnabled)
                .wheelZoomMode(wheelZoomMode)
                .doubleTapZoomScale(doubleTapZoomScale)
                .boundaryMargin(boundaryMargin)
                .constrained(constrained);
    }
}
