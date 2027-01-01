package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link SwipeToDismissWidget}.
@NotNullByDefault
public final class SwipeToDismiss extends AbstractWidgetSpec<SwipeToDismiss> {
    /// Foreground content specification.
    private final WidgetSpec content;
    /// Permitted swipe directions.
    private final SwipeDirection directions;
    /// Optional start-edge background builder receiving reveal progress {@code [0, 1]}.
    private final @Nullable Function<ReadableFloatSignal, ? extends WidgetSpec> startBackground;
    /// Optional end-edge background builder receiving reveal progress {@code [0, 1]}.
    private final @Nullable Function<ReadableFloatSignal, ? extends WidgetSpec> endBackground;
    /// Positional dismiss threshold fraction in {@code (0, 1)}.
    private final float dismissThreshold;
    /// Optional confirmation veto predicate.
    private final @Nullable Predicate<SwipeDirection> confirmDismiss;
    /// Optional dismissal callback.
    private final @Nullable Consumer<SwipeDirection> onDismissed;
    /// Whether height collapses after confirmed dismissal.
    private final boolean collapseOnDismiss;
    /// Accessible custom action label for start-to-end swipe.
    private final @Nullable String startActionLabel;
    /// Accessible custom action label for end-to-start swipe.
    private final @Nullable String endActionLabel;

    /// Full immutable constructor.
    private SwipeToDismiss(
            WidgetModifiers modifiers,
            WidgetSpec content,
            SwipeDirection directions,
            @Nullable Function<ReadableFloatSignal, ? extends WidgetSpec> startBackground,
            @Nullable Function<ReadableFloatSignal, ? extends WidgetSpec> endBackground,
            float dismissThreshold,
            @Nullable Predicate<SwipeDirection> confirmDismiss,
            @Nullable Consumer<SwipeDirection> onDismissed,
            boolean collapseOnDismiss,
            @Nullable String startActionLabel,
            @Nullable String endActionLabel
    ) {
        super(modifiers);
        this.content = Objects.requireNonNull(content, "content");
        this.directions = Objects.requireNonNull(directions, "directions");
        this.startBackground = startBackground;
        this.endBackground = endBackground;
        this.dismissThreshold = dismissThreshold;
        this.confirmDismiss = confirmDismiss;
        this.onDismissed = onDismissed;
        this.collapseOnDismiss = collapseOnDismiss;
        this.startActionLabel = startActionLabel;
        this.endActionLabel = endActionLabel;
    }

    /// Creates a swipe-to-dismiss specification wrapping {@code content}.
    public static SwipeToDismiss of(WidgetSpec content) {
        return new SwipeToDismiss(WidgetModifiers.EMPTY, content, SwipeDirection.BOTH,
                null, null, 0.4f, null, null, true, null, null);
    }

    @Override
    protected SwipeToDismiss withModifiers(WidgetModifiers next) {
        return new SwipeToDismiss(next, content, directions, startBackground, endBackground,
                dismissThreshold, confirmDismiss, onDismissed, collapseOnDismiss, startActionLabel, endActionLabel);
    }

    /// Returns a copy configuring permitted swipe directions.
    public SwipeToDismiss directions(SwipeDirection value) {
        return new SwipeToDismiss(modifiers, content, Objects.requireNonNull(value, "value"),
                startBackground, endBackground, dismissThreshold, confirmDismiss, onDismissed,
                collapseOnDismiss, startActionLabel, endActionLabel);
    }

    /// Returns a copy installing a static start-edge reveal background.
    public SwipeToDismiss startBackground(@Nullable WidgetSpec background) {
        return startBackground(background == null ? null : _ -> background);
    }

    /// Returns a copy installing a reactive start-edge reveal background receiving progress {@code [0, 1]}.
    public SwipeToDismiss startBackground(@Nullable Function<ReadableFloatSignal, ? extends WidgetSpec> builder) {
        return new SwipeToDismiss(modifiers, content, directions, builder, endBackground,
                dismissThreshold, confirmDismiss, onDismissed, collapseOnDismiss, startActionLabel, endActionLabel);
    }

    /// Returns a copy installing a static end-edge reveal background.
    public SwipeToDismiss endBackground(@Nullable WidgetSpec background) {
        return endBackground(background == null ? null : _ -> background);
    }

    /// Returns a copy installing a reactive end-edge reveal background receiving progress {@code [0, 1]}.
    public SwipeToDismiss endBackground(@Nullable Function<ReadableFloatSignal, ? extends WidgetSpec> builder) {
        return new SwipeToDismiss(modifiers, content, directions, startBackground, builder,
                dismissThreshold, confirmDismiss, onDismissed, collapseOnDismiss, startActionLabel, endActionLabel);
    }

    /// Returns a copy setting the fractional travel threshold in {@code (0, 1)}.
    public SwipeToDismiss dismissThreshold(float fraction) {
        return new SwipeToDismiss(modifiers, content, directions, startBackground, endBackground,
                fraction, confirmDismiss, onDismissed, collapseOnDismiss, startActionLabel, endActionLabel);
    }

    /// Returns a copy supplying a dismissal veto predicate.
    public SwipeToDismiss confirmDismiss(@Nullable Predicate<SwipeDirection> predicate) {
        return new SwipeToDismiss(modifiers, content, directions, startBackground, endBackground,
                dismissThreshold, predicate, onDismissed, collapseOnDismiss, startActionLabel, endActionLabel);
    }

    /// Returns a copy supplying a dismissal callback.
    public SwipeToDismiss onDismissed(@Nullable Consumer<SwipeDirection> listener) {
        return new SwipeToDismiss(modifiers, content, directions, startBackground, endBackground,
                dismissThreshold, confirmDismiss, listener, collapseOnDismiss, startActionLabel, endActionLabel);
    }

    /// Returns a copy toggling animated height collapse after dismissal.
    public SwipeToDismiss collapseOnDismiss(boolean enabled) {
        return new SwipeToDismiss(modifiers, content, directions, startBackground, endBackground,
                dismissThreshold, confirmDismiss, onDismissed, enabled, startActionLabel, endActionLabel);
    }

    /// Returns a copy configuring the accessible custom action label for start-to-end swipe.
    public SwipeToDismiss startActionLabel(@Nullable String label) {
        return new SwipeToDismiss(modifiers, content, directions, startBackground, endBackground,
                dismissThreshold, confirmDismiss, onDismissed, collapseOnDismiss, label, endActionLabel);
    }

    /// Returns a copy configuring the accessible custom action label for end-to-start swipe.
    public SwipeToDismiss endActionLabel(@Nullable String label) {
        return new SwipeToDismiss(modifiers, content, directions, startBackground, endBackground,
                dismissThreshold, confirmDismiss, onDismissed, collapseOnDismiss, startActionLabel, label);
    }

    @Override
    protected Widget createWidget() {
        return SwipeToDismissWidget.of(content)
                .directions(directions)
                .startBackground(startBackground)
                .endBackground(endBackground)
                .dismissThreshold(dismissThreshold)
                .confirmDismiss(confirmDismiss)
                .onDismissed(onDismissed)
                .collapseOnDismiss(collapseOnDismiss)
                .startActionLabel(startActionLabel)
                .endActionLabel(endActionLabel);
    }
}
