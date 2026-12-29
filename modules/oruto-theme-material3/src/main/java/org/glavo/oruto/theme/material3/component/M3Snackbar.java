package org.glavo.oruto.theme.material3.component;

import java.time.Duration;
import java.util.Objects;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexItem;
import org.glavo.oruto.core.widgets.Row;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.IconButton;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.glavo.oruto.widgets.theme.ControlStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 snackbar using `inverseSurface` and `DeadlineScheduler` auto-dismiss (zero active tickers).
@NotNullByDefault
public final class M3Snackbar extends Component implements UnderlayPainter {
    /// Display message.
    private final String message;
    /// Optional action label.
    private @Nullable String actionLabel;
    /// Optional action handler.
    private @Nullable Runnable actionHandler;
    /// Whether to show a trailing dismiss icon.
    private boolean dismissible;
    /// Auto-dismiss duration, or `Duration.ZERO` for manual dismissal only.
    private Duration duration = Duration.ofSeconds(4);
    /// Callback invoked when dismissed via timeout, close icon, or action.
    private @Nullable Runnable onDismiss;
    /// Scheduled deadline handle cleared on unmount or manual dismissal.
    private @Nullable DeadlineHandle timer;

    /// Creates a snackbar presenting [message].
    public M3Snackbar(String message) {
        this.message = Objects.requireNonNull(message);
        semanticName(message);
        style(s -> s
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(Material3Tokens.from(environment()).shapes().extraSmall()))
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Material3Tokens.from(environment()).colors().inverseSurface())));
    }

    /// Creates a snackbar presenting [message].
    public static M3Snackbar of(String message) { return new M3Snackbar(message); }

    /// Adds an optional inverse-primary action button.
    public M3Snackbar action(String label, Runnable handler) {
        actionLabel = Objects.requireNonNull(label);
        actionHandler = Objects.requireNonNull(handler);
        return this;
    }

    /// Shows or hides the trailing close button.
    public M3Snackbar dismissible(boolean enabled) {
        dismissible = enabled;
        return this;
    }

    /// Sets the auto-dismiss duration (`Duration.ZERO` disables timeout).
    public M3Snackbar duration(Duration value) {
        duration = Objects.requireNonNull(value);
        return this;
    }

    /// Registers a callback fired when the snackbar dismisses.
    public M3Snackbar onDismiss(@Nullable Runnable handler) {
        onDismiss = handler;
        return this;
    }

    /// Exposes `STATUS` live-region semantic role.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.STATUS; }

    /// Casts both Material shadow layers behind the notification.
    @Override public void paintUnderlay(Canvas canvas, Rect bounds) {
        Material3Elevation.drawElevation(canvas, RoundedRect.of(bounds, presented(StyleKey.CORNER_RADII)),
                Material3Tokens.from(environment()).colors(), 3, 1f);
    }

    /// Opts into `inverseSurface` elevation painting.
    @Override
    public boolean paintsDecoration() { return true; }

    /// Builds the snackbar row and arms its one-shot auto-dismiss deadline for this mount.
    @Override
    protected Widget build(BuildContext cx) {
        if (!duration.isZero() && !duration.isNegative()) {
            var guard = mountGuard();
            var handle = cx.runtime().deadlines().scheduleAfter(cx.scope(), duration, () -> {
                timer = null;
                if (guard.isAlive() && onDismiss != null) {
                    onDismiss.run();
                }
            });
            timer = handle;
            cx.scope().onDispose(() -> {
                if (timer != null) {
                    timer.cancel();
                    timer = null;
                }
            });
        }
        var text = TextWidget.of(message).maxLines(2);
        text.style(s -> s.fontSize(14f).bind(StyleKey.FOREGROUND,
                () -> Material3Tokens.from(environment()).colors().inverseOnSurface()));
        FlexItem.grow(1f).applyTo(text);

        var row = Row.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER);
        var slots = new java.util.ArrayList<Widget>();
        slots.add(text);
        if (actionLabel != null && actionHandler != null) {
            var btn = ActionButton.of(actionLabel, () -> {
                actionHandler.run();
                if (onDismiss != null) onDismiss.run();
            }).controlStyle(ControlStyle.QUIET).size(ControlSize.S);
            btn.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(environment()).colors().inversePrimary()));
            slots.add(btn);
        }
        if (dismissible) {
            var close = IconButton.of(StandardIcon.CLOSE, "Dismiss", () -> {
                if (onDismiss != null) onDismiss.run();
            }).size(ControlSize.S).controlStyle(ControlStyle.QUIET);
            slots.add(close);
        }
        var box = Box.create().style(s -> s.paddingInline(16f).paddingBlock(12f));
        row.children(slots.toArray(Widget[]::new));
        box.children(row);
        var minHeight = new MinHeightFrame(48f);
        minHeight.children(box);
        return minHeight;
    }

    /// Enforces a minimum snackbar height around the padded row.
    @NotNullByDefault
    private static final class MinHeightFrame extends ContainerWidget {
        /// Minimum logical height (`48dp`).
        private final float minHeight;

        /// Creates a frame enforcing [minHeight].
        MinHeightFrame(float minHeight) {
            this.minHeight = minHeight;
        }

        /// Measures the sole child with a raised lower height bound.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float floor = Math.min(minHeight, limits.maxHeight());
            var innerLimits = new BoxConstraints(limits.minWidth(), limits.maxWidth(),
                    Math.max(limits.minHeight(), floor), limits.maxHeight());
            if (children().isEmpty()) {
                var size = innerLimits.constrain(new Size(0f, floor));
                return LayoutMetrics.of(size.width(), size.height());
            }
            var child = children().getFirst();
            var m = cx.layout(child, innerLimits, false);
            cx.place(child, 0f, 0f);
            var size = limits.constrain(new Size(m.width(), Math.max(m.height(), floor)));
            return LayoutMetrics.of(size.width(), size.height());
        }
    }
}
