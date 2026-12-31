package org.glavo.oruto.core.widgets;

import java.time.Duration;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.core.component.SuspenseWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for a {@link SuspenseWidget} async coordination boundary.
@NotNullByDefault
public final class Suspense extends AbstractWidgetSpec<Suspense> {
    /// Default anti-flash delay before showing fallback UI.
    private static final Duration ANTI_FLASH_DELAY = Duration.ofMillis(120);
    /// Default anti-flash minimum display duration once fallback UI appears.
    private static final Duration ANTI_FLASH_MIN_DURATION = Duration.ofMillis(250);

    /// Protected content specification.
    private final WidgetSpec child;
    /// Optional fallback factory; {@code null} uses automatic {@code RedactionReasons.PLACEHOLDER}.
    private final @Nullable Supplier<? extends WidgetSpec> fallback;
    /// Delay before entering fallback or placeholder display.
    private final Duration fallbackDelay;
    /// Minimum duration a shown fallback remains visible after resources settle.
    private final Duration minFallbackDuration;
    /// Whether descendant focus restores after fallback reveal.
    private final boolean restoreFocus;
    /// Optional callback notified post-commit when effective suspended state changes.
    private final @Nullable Consumer<Boolean> onSuspendedChange;

    /// Full immutable constructor.
    private Suspense(
            WidgetModifiers modifiers,
            WidgetSpec child,
            @Nullable Supplier<? extends WidgetSpec> fallback,
            Duration fallbackDelay,
            Duration minFallbackDuration,
            boolean restoreFocus,
            @Nullable Consumer<Boolean> onSuspendedChange
    ) {
        super(modifiers);
        this.child = Objects.requireNonNull(child, "child");
        this.fallback = fallback;
        this.fallbackDelay = Objects.requireNonNull(fallbackDelay, "fallbackDelay");
        this.minFallbackDuration = Objects.requireNonNull(minFallbackDuration, "minFallbackDuration");
        if (fallbackDelay.isNegative()) {
            throw new IllegalArgumentException("fallbackDelay must not be negative: " + fallbackDelay);
        }
        if (minFallbackDuration.isNegative()) {
            throw new IllegalArgumentException("minFallbackDuration must not be negative: " + minFallbackDuration);
        }
        this.restoreFocus = restoreFocus;
        this.onSuspendedChange = onSuspendedChange;
    }

    /// Creates a boundary that automatically applies {@code RedactionReasons.PLACEHOLDER} while suspended.
    public static Suspense placeholder(WidgetSpec child) {
        return new Suspense(WidgetModifiers.EMPTY, child, null,
                Duration.ZERO, Duration.ZERO, true, null);
    }

    /// Creates a boundary that hibernates {@code child} and displays {@code fallback} while suspended.
    public static Suspense of(WidgetSpec child, WidgetSpec fallback) {
        Objects.requireNonNull(fallback, "fallback");
        return of(child, () -> fallback);
    }

    /// Creates a boundary that hibernates {@code child} and lazily builds {@code fallback} while suspended.
    public static Suspense of(WidgetSpec child, Supplier<? extends WidgetSpec> fallback) {
        return new Suspense(WidgetModifiers.EMPTY, child, Objects.requireNonNull(fallback, "fallback"),
                Duration.ZERO, Duration.ZERO, true, null);
    }

    /// Returns a copy delaying fallback or placeholder display by {@code delay}.
    public Suspense fallbackDelay(Duration delay) {
        return new Suspense(modifiers, child, fallback, delay, minFallbackDuration, restoreFocus, onSuspendedChange);
    }

    /// Returns a copy holding a shown fallback for at least {@code duration}.
    public Suspense minFallbackDuration(Duration duration) {
        return new Suspense(modifiers, child, fallback, fallbackDelay, duration, restoreFocus, onSuspendedChange);
    }

    /// Applies the standard anti-flash timing preset ({@code 120ms} delay, {@code 250ms} minimum duration).
    public Suspense antiFlash() {
        return new Suspense(modifiers, child, fallback, ANTI_FLASH_DELAY, ANTI_FLASH_MIN_DURATION,
                restoreFocus, onSuspendedChange);
    }

    /// Returns a copy configuring whether focus restores after fallback reveal.
    public Suspense restoreFocus(boolean enabled) {
        return new Suspense(modifiers, child, fallback, fallbackDelay, minFallbackDuration, enabled, onSuspendedChange);
    }

    /// Returns a copy attaching a listener notified post-commit when effective suspended state changes.
    public Suspense onSuspendedChange(@Nullable Consumer<Boolean> listener) {
        return new Suspense(modifiers, child, fallback, fallbackDelay, minFallbackDuration, restoreFocus, listener);
    }

    @Override
    protected Suspense withModifiers(WidgetModifiers next) {
        return new Suspense(next, child, fallback, fallbackDelay, minFallbackDuration, restoreFocus, onSuspendedChange);
    }

    @Override
    protected Widget createWidget() {
        SuspenseWidget widget = fallback == null
                ? SuspenseWidget.placeholder(child)
                : SuspenseWidget.of(child, fallback);
        if (!fallbackDelay.isZero()) widget.fallbackDelay(fallbackDelay);
        if (!minFallbackDuration.isZero()) widget.minFallbackDuration(minFallbackDuration);
        if (!restoreFocus) widget.restoreFocusOnReveal(false);
        if (onSuspendedChange != null) widget.onSuspendedChange(onSuspendedChange);
        return widget;
    }
}
