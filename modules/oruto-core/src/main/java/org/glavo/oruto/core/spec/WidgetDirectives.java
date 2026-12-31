package org.glavo.oruto.core.spec;

import java.time.Duration;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.WatchOptions;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.LongPressEvent;
import org.glavo.oruto.core.input.LongPressGestureRecognizer;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.layout.EffectiveViewport;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Standard reusable zero-wrapper {@link WidgetDirective} implementations.
@NotNullByDefault
public final class WidgetDirectives {
    /// Utility holder.
    private WidgetDirectives() {}

    /// Requests focus after commit on initial activation using {@link FocusOrigin#PROGRAMMATIC}.
    public static WidgetDirective autoFocus() {
        return autoFocus(FocusOrigin.PROGRAMMATIC, false);
    }

    /// Requests focus after commit using {@code origin}, optionally re-focusing on reactivation.
    public static WidgetDirective autoFocus(FocusOrigin origin, boolean onReactivate) {
        Objects.requireNonNull(origin, "origin");
        return widget -> {
            boolean[] focusedOnce = new boolean[1];
            widget.whenActive(_ -> {
                if (!onReactivate && focusedOnce[0]) return;
                focusedOnce[0] = true;
                requestFocusAfterCommit(widget, origin);
            });
        };
    }

    /// Requests focus after commit whenever {@code enabled} is {@code true} while active.
    public static WidgetDirective autoFocus(ReadableBooleanSignal enabled, FocusOrigin origin) {
        Objects.requireNonNull(enabled, "enabled");
        Objects.requireNonNull(origin, "origin");
        return widget -> widget.whenActive(activeScope ->
                activeScope.watch(enabled::get, (_, isEnabled) -> {
                    if (isEnabled) requestFocusAfterCommit(widget, origin);
                }, WatchOptions.IMMEDIATE));
    }

    /// Schedules a guarded post-commit focus request for {@code widget}.
    private static void requestFocusAfterCommit(Widget widget, FocusOrigin origin) {
        var guard = widget.mountGuard();
        widget.runtime().scheduleAfterCommit(() -> {
            if (guard.isAlive() && widget.isSubtreeActive()) {
                widget.runtime().focusManager().requestFocus(new FocusTarget(widget), origin);
            }
        });
    }

    /// Invokes {@code action} on unblocked pointer presses outside the widget subtree while active.
    public static WidgetDirective clickOutside(Runnable action) {
        Objects.requireNonNull(action, "action");
        return clickOutside(_ -> action.run());
    }

    /// Invokes {@code listener} on unblocked pointer presses outside the widget subtree while active.
    public static WidgetDirective clickOutside(Consumer<PointerEvent> listener) {
        Objects.requireNonNull(listener, "listener");
        return widget -> widget.whenActive(activeScope ->
                widget.runtime().onOutsidePointerPress(activeScope, widget, listener));
    }

    /// Invokes {@code action} on unblocked outside pointer presses only while {@code enabled} is {@code true}.
    public static WidgetDirective clickOutside(ReadableBooleanSignal enabled, Runnable action) {
        Objects.requireNonNull(enabled, "enabled");
        Objects.requireNonNull(action, "action");
        return widget -> widget.whenActive(activeScope ->
                widget.runtime().onOutsidePointerPress(activeScope, widget, _ -> {
                    if (enabled.peek()) action.run();
                }));
    }

    /// Attaches a {@link LongPressGestureRecognizer} inheriting platform delay from {@code Environment.INTERACTION_HINTS}.
    public static WidgetDirective longPress(Consumer<LongPressEvent> onLongPress) {
        Objects.requireNonNull(onLongPress, "onLongPress");
        return widget -> widget.addGestureRecognizer(
                LongPressGestureRecognizer.builder().onLongPressStart(onLongPress).build());
    }

    /// Attaches a {@link LongPressGestureRecognizer} using an explicit positive hold {@code duration}.
    public static WidgetDirective longPress(Duration duration, Consumer<LongPressEvent> onLongPress) {
        Objects.requireNonNull(duration, "duration");
        Objects.requireNonNull(onLongPress, "onLongPress");
        return widget -> widget.addGestureRecognizer(
                LongPressGestureRecognizer.builder().duration(duration).onLongPressStart(onLongPress).build());
    }

    /// Attaches a {@link LongPressGestureRecognizer} invoking {@code action} with platform default delay.
    public static WidgetDirective longPress(Runnable action) {
        Objects.requireNonNull(action, "action");
        return longPress(_ -> action.run());
    }

    /// Observes laid-out size changes additively via {@link Widget#effectiveViewportSignal()}.
    public static WidgetDirective observeSize(Consumer<Size> onSizeChanged) {
        Objects.requireNonNull(onSizeChanged, "onSizeChanged");
        return widget -> {
            var signal = widget.effectiveViewportSignal();
            widget.whenActive(activeScope -> {
                @Nullable Size[] last = new Size[1];
                activeScope.watch(() -> {
                    Rect lb = signal.get().localBounds();
                    return new Size(lb.width(), lb.height());
                }, (_, next) -> {
                    if (last[0] != null && sizeApproxEquals(last[0], next)) return;
                    last[0] = next;
                    onSizeChanged.accept(next);
                }, WatchOptions.IMMEDIATE);
            });
        };
    }

    /// Observes effective-viewport changes additively via {@link Widget#effectiveViewportSignal()}.
    public static WidgetDirective observeViewport(Consumer<EffectiveViewport> onViewportChanged) {
        Objects.requireNonNull(onViewportChanged, "onViewportChanged");
        return widget -> {
            var signal = widget.effectiveViewportSignal();
            widget.whenActive(activeScope -> {
                @Nullable EffectiveViewport[] last = new EffectiveViewport[1];
                activeScope.watch(signal, (_, next) -> {
                    if (last[0] != null && last[0].approximatelyEquals(next)) return;
                    last[0] = next;
                    onViewportChanged.accept(next);
                }, WatchOptions.IMMEDIATE);
            });
        };
    }

    /// Compares two sizes using a {@code 1e-2} logical pixel tolerance to suppress float jitter.
    private static boolean sizeApproxEquals(Size a, Size b) {
        return Math.abs(a.width() - b.width()) <= 1e-2f
                && Math.abs(a.height() - b.height()) <= 1e-2f;
    }
}
