package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link RadialMenuWidget} (2..8 sector annular pie menu).
@NotNullByDefault
public final class RadialMenu extends AbstractWidgetSpec<RadialMenu> {
    /// Optional imperative controller driving open state, anchor, and hold-release completion.
    private final @Nullable RadialMenuController controller;
    /// External visibility signal used in controlled mode.
    private final @Nullable ReadableBooleanSignal controlledOpen;
    /// Dismissal callback invoked in controlled mode.
    private final @Nullable Runnable onDismiss;
    /// Static anchor point used in controlled mode.
    private final @Nullable Point anchor;
    /// Root sector items (2..8 entries).
    private final @Unmodifiable List<RadialMenuItem> items;
    /// Center cancel dead-zone radius in logical pixels.
    private final float innerRadius;
    /// Outer annular sector radius in logical pixels.
    private final float outerRadius;
    /// Center angle of item index 0 in degrees ({@code -90} = 12 o'clock / North).
    private final float startAngleDegrees;
    /// Angular gap between adjacent sectors in degrees.
    private final float sectorGapDegrees;
    /// Whether to paint a subtle rotating center pointer arrow toward the active sector.
    private final boolean showDirectionArrow;
    /// Trigger mode used in controlled mode.
    private final RadialMenuTriggerMode triggerMode;
    /// Safe viewport edge margin applied when clamping the pie center.
    private final float viewportMargin;

    /// Full immutable constructor.
    private RadialMenu(
            WidgetModifiers modifiers,
            @Nullable RadialMenuController controller,
            @Nullable ReadableBooleanSignal controlledOpen,
            @Nullable Runnable onDismiss,
            @Nullable Point anchor,
            @Unmodifiable List<RadialMenuItem> items,
            float innerRadius,
            float outerRadius,
            float startAngleDegrees,
            float sectorGapDegrees,
            boolean showDirectionArrow,
            RadialMenuTriggerMode triggerMode,
            float viewportMargin
    ) {
        super(modifiers);
        this.controller = controller;
        this.controlledOpen = controlledOpen;
        this.onDismiss = onDismiss;
        this.anchor = anchor;
        this.items = items;
        this.innerRadius = innerRadius;
        this.outerRadius = outerRadius;
        this.startAngleDegrees = startAngleDegrees;
        this.sectorGapDegrees = sectorGapDegrees;
        this.showDirectionArrow = showDirectionArrow;
        this.triggerMode = triggerMode;
        this.viewportMargin = viewportMargin;
    }

    /// Creates a radial menu bound to {@code controller}.
    public static RadialMenu of(RadialMenuController controller, List<RadialMenuItem> items) {
        Objects.requireNonNull(controller, "controller");
        List<RadialMenuItem> copy = RadialMenuWidget.validateItems(items);
        return new RadialMenu(WidgetModifiers.EMPTY, controller, null, null, null, copy,
                RadialMenuWidget.DEFAULT_INNER_RADIUS, RadialMenuWidget.DEFAULT_OUTER_RADIUS,
                RadialMenuWidget.DEFAULT_START_ANGLE_DEGREES, RadialMenuWidget.DEFAULT_SECTOR_GAP_DEGREES,
                true, RadialMenuTriggerMode.CLICK, RadialMenuWidget.DEFAULT_VIEWPORT_MARGIN);
    }

    /// Creates a controlled radial menu driven by {@code open}, {@code onDismiss}, and {@code anchor}.
    public static RadialMenu controlled(ReadableBooleanSignal open, Runnable onDismiss, Point anchor,
                                        List<RadialMenuItem> items) {
        Objects.requireNonNull(open, "open");
        Objects.requireNonNull(onDismiss, "onDismiss");
        Objects.requireNonNull(anchor, "anchor");
        List<RadialMenuItem> copy = RadialMenuWidget.validateItems(items);
        return new RadialMenu(WidgetModifiers.EMPTY, null, open, onDismiss, anchor, copy,
                RadialMenuWidget.DEFAULT_INNER_RADIUS, RadialMenuWidget.DEFAULT_OUTER_RADIUS,
                RadialMenuWidget.DEFAULT_START_ANGLE_DEGREES, RadialMenuWidget.DEFAULT_SECTOR_GAP_DEGREES,
                true, RadialMenuTriggerMode.CLICK, RadialMenuWidget.DEFAULT_VIEWPORT_MARGIN);
    }

    @Override
    protected RadialMenu withModifiers(WidgetModifiers next) {
        return new RadialMenu(next, controller, controlledOpen, onDismiss, anchor, items,
                innerRadius, outerRadius, startAngleDegrees, sectorGapDegrees, showDirectionArrow,
                triggerMode, viewportMargin);
    }

    /// Returns a copy setting the center dead-zone radius in logical pixels (default {@code 28}).
    public RadialMenu innerRadius(float radius) {
        RadialMenuWidget.validateRadii(radius, outerRadius);
        return new RadialMenu(modifiers, controller, controlledOpen, onDismiss, anchor, items,
                radius, outerRadius, startAngleDegrees, sectorGapDegrees, showDirectionArrow,
                triggerMode, viewportMargin);
    }

    /// Returns a copy setting the outer sector radius in logical pixels (default {@code 108}).
    public RadialMenu outerRadius(float radius) {
        RadialMenuWidget.validateRadii(innerRadius, radius);
        return new RadialMenu(modifiers, controller, controlledOpen, onDismiss, anchor, items,
                innerRadius, radius, startAngleDegrees, sectorGapDegrees, showDirectionArrow,
                triggerMode, viewportMargin);
    }

    /// Returns a copy setting item 0's center angle in degrees (default {@code -90} for 12 o'clock).
    public RadialMenu startAngleDegrees(float degrees) {
        if (!Float.isFinite(degrees)) throw new IllegalArgumentException("startAngleDegrees must be finite");
        return new RadialMenu(modifiers, controller, controlledOpen, onDismiss, anchor, items,
                innerRadius, outerRadius, degrees, sectorGapDegrees, showDirectionArrow,
                triggerMode, viewportMargin);
    }

    /// Returns a copy setting the angular gap between adjacent sectors in degrees (default {@code 3}).
    public RadialMenu sectorGapDegrees(float degrees) {
        if (!Float.isFinite(degrees) || degrees < 0f || degrees >= 45f) {
            throw new IllegalArgumentException("sectorGapDegrees must be in [0, 45)");
        }
        return new RadialMenu(modifiers, controller, controlledOpen, onDismiss, anchor, items,
                innerRadius, outerRadius, startAngleDegrees, degrees, showDirectionArrow,
                triggerMode, viewportMargin);
    }

    /// Returns a copy toggling the center directional indicator arrow.
    public RadialMenu showDirectionArrow(boolean enabled) {
        return new RadialMenu(modifiers, controller, controlledOpen, onDismiss, anchor, items,
                innerRadius, outerRadius, startAngleDegrees, sectorGapDegrees, enabled,
                triggerMode, viewportMargin);
    }

    /// Returns a copy setting the trigger mode used in controlled mode.
    public RadialMenu triggerMode(RadialMenuTriggerMode mode) {
        Objects.requireNonNull(mode, "mode");
        return new RadialMenu(modifiers, controller, controlledOpen, onDismiss, anchor, items,
                innerRadius, outerRadius, startAngleDegrees, sectorGapDegrees, showDirectionArrow,
                mode, viewportMargin);
    }

    /// Returns a copy setting the safe viewport margin used when clamping the menu center.
    public RadialMenu viewportMargin(float margin) {
        if (!Float.isFinite(margin) || margin < 0f) {
            throw new IllegalArgumentException("viewportMargin must be finite and >= 0");
        }
        return new RadialMenu(modifiers, controller, controlledOpen, onDismiss, anchor, items,
                innerRadius, outerRadius, startAngleDegrees, sectorGapDegrees, showDirectionArrow,
                triggerMode, margin);
    }

    @Override
    protected Widget createWidget() {
        RadialMenuWidget widget = controller != null
                ? RadialMenuWidget.of(controller, items)
                : RadialMenuWidget.controlled(
                        Objects.requireNonNull(controlledOpen),
                        Objects.requireNonNull(onDismiss),
                        Objects.requireNonNull(anchor),
                        items);
        widget.innerRadius(innerRadius)
                .outerRadius(outerRadius)
                .startAngleDegrees(startAngleDegrees)
                .sectorGapDegrees(sectorGapDegrees)
                .showDirectionArrow(showDirectionArrow)
                .triggerMode(triggerMode)
                .viewportMargin(viewportMargin);
        return widget;
    }
}
