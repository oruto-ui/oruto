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
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.Material3TypeScale;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 snackbar using `inverseSurface` and `DeadlineScheduler` auto-dismiss (zero active tickers).
@NotNullByDefault
public final class M3SnackbarWidget extends Component implements UnderlayPainter {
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
    /// Whether `duration(...)` was explicitly configured by the caller.
    private boolean explicitDuration;
    /// Callback invoked when dismissed via timeout, close icon, or action.
    private @Nullable Runnable onDismiss;
    /// Scheduled deadline handle cleared on unmount or manual dismissal.
    private @Nullable DeadlineHandle timer;

    /// Creates a snackbar presenting [message].
    public M3SnackbarWidget(String message) {
        this.message = Objects.requireNonNull(message);
        semanticName(message);
        style(s -> s
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(Material3Tokens.from(environment()).shapes().extraSmall()))
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Material3Tokens.from(environment()).colors().inverseSurface())));
    }

    /// Creates a snackbar presenting [message].
    public static M3SnackbarWidget of(String message) { return new M3SnackbarWidget(message); }

    /// Adds an optional inverse-primary action button (persists indefinitely unless [duration] is set explicitly).
    public M3SnackbarWidget action(String label, Runnable handler) {
        checkBeforeMount();
        actionLabel = Objects.requireNonNull(label);
        actionHandler = Objects.requireNonNull(handler);
        return this;
    }

    /// Shows or hides the trailing close button.
    public M3SnackbarWidget dismissible(boolean enabled) {
        checkBeforeMount();
        dismissible = enabled;
        return this;
    }

    /// Sets the auto-dismiss duration (`Duration.ZERO` disables timeout).
    public M3SnackbarWidget duration(Duration value) {
        checkBeforeMount();
        duration = Objects.requireNonNull(value);
        explicitDuration = true;
        return this;
    }

    /// Registers a callback fired when the snackbar dismisses.
    public M3SnackbarWidget onDismiss(@Nullable Runnable handler) {
        checkMutation();
        onDismiss = handler;
        return this;
    }

    /// Exposes `STATUS` live-region semantic role.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.STATUS; }

    /// Floats snackbars above standard content and non-modal popovers, below modals.
    @Override
    public boolean isOverlay() { return true; }

    /// Places snackbars alongside tooltips and toasts above popovers.
    @Override
    public int overlayPriority() { return 1; }

    /// Casts both Material shadow layers behind the notification.
    @Override
    public void paintUnderlay(Canvas canvas, Rect bounds) {
        Material3Elevation.drawElevation(canvas, RoundedRect.of(bounds, presented(StyleKey.CORNER_RADII)),
                Material3Tokens.from(environment()).colors(), Material3Elevation.LEVEL_3, 1f);
    }

    /// Opts into `inverseSurface` elevation painting.
    @Override
    public boolean paintsDecoration() { return true; }

    /// Builds the snackbar row with asymmetric RTL-aware padding and arms its one-shot deadline if applicable.
    @Override
    protected Widget build(BuildContext cx) {
        Duration effectiveDuration = explicitDuration ? duration : (actionLabel != null ? Duration.ZERO : duration);
        if (!effectiveDuration.isZero() && !effectiveDuration.isNegative()) {
            var guard = mountGuard();
            var handle = cx.runtime().deadlines().scheduleAfter(cx.scope(), effectiveDuration, () -> {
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
        M3Typography.apply(text, Material3TypeScale::bodyMedium);
        text.style(s -> s.bind(StyleKey.FOREGROUND,
                () -> Material3Tokens.from(environment()).colors().inverseOnSurface()));

        @Nullable Widget actionBtn = null;
        if (actionLabel != null && actionHandler != null) {
            actionBtn = ActionButtonWidget.of(actionLabel, () -> {
                actionHandler.run();
                if (onDismiss != null) onDismiss.run();
            }).controlStyle(ControlStyle.QUIET).size(ControlSize.M);
            actionBtn.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(environment()).colors().inversePrimary()));
        }
        @Nullable Widget closeBtn = null;
        if (dismissible) {
            closeBtn = IconButtonWidget.of(StandardIcon.CLOSE, "Dismiss", () -> {
                if (onDismiss != null) onDismiss.run();
            }).size(ControlSize.M).controlStyle(ControlStyle.QUIET);
            closeBtn.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(environment()).colors().inverseOnSurface()));
        }
        return new SnackbarFrame(text, actionBtn, closeBtn);
    }

    /// Lays out message, optional action, and optional close button with MD3 `48`/`68dp` heights and asymmetric RTL padding.
    @NotNullByDefault
    private static final class SnackbarFrame extends ContainerWidget {
        /// Message text widget.
        private final Widget text;
        /// Optional action button.
        private final @Nullable Widget action;
        /// Optional close button.
        private final @Nullable Widget close;

        /// Stores the snackbar child slots in document order.
        SnackbarFrame(Widget text, @Nullable Widget action, @Nullable Widget close) {
            this.text = text;
            this.action = action;
            this.close = close;
            var slots = new java.util.ArrayList<Widget>();
            slots.add(text);
            if (action != null) slots.add(action);
            if (close != null) slots.add(close);
            children(slots.toArray(Widget[]::new));
        }

        /// Measures trailing controls first and allocates remaining width to the message with `16`/`8`/`4` padding.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float startPad = 16f;
            float endPad = close != null ? 4f : (action != null ? 8f : 16f);
            float leftPad = rtl ? endPad : startPad;
            float rightPad = rtl ? startPad : endPad;
            float maxInnerW = Float.isFinite(limits.maxWidth())
                    ? Math.max(0f, limits.maxWidth() - leftPad - rightPad)
                    : Float.POSITIVE_INFINITY;

            @Nullable LayoutMetrics cm = close == null ? null
                    : cx.layout(close, new BoxConstraints(0f, maxInnerW, 0f, limits.maxHeight()), false);
            float closeW = cm == null ? 0f : cm.width();
            float closeGap = cm == null ? 0f : 4f;
            float actionMaxW = Float.isFinite(maxInnerW)
                    ? Math.max(0f, maxInnerW - closeW - closeGap) : Float.POSITIVE_INFINITY;
            @Nullable LayoutMetrics am = action == null ? null
                    : cx.layout(action, new BoxConstraints(0f, actionMaxW, 0f, limits.maxHeight()), false);
            float actionW = am == null ? 0f : am.width();
            float actionGap = am == null ? 0f : 8f;
            float textMaxW = Float.isFinite(maxInnerW)
                    ? Math.max(0f, maxInnerW - actionW - actionGap - closeW - closeGap)
                    : Float.POSITIVE_INFINITY;
            var tm = cx.layout(text, new BoxConstraints(0f, textMaxW, 0f, limits.maxHeight()), false);

            float minH = tm.height() > 24f ? 68f : 48f;
            float contentH = Math.max(tm.height(), Math.max(am == null ? 0f : am.height(), cm == null ? 0f : cm.height()));
            float naturalW = leftPad + tm.width() + actionGap + actionW + closeGap + closeW + rightPad;
            var size = limits.constrain(new Size(naturalW, Math.max(minH, contentH + 8f)));
            float w = size.width();
            float h = size.height();

            if (rtl) {
                float x = leftPad;
                if (close != null && cm != null) {
                    cx.place(close, x, (h - cm.height()) / 2f);
                    x += cm.width() + closeGap;
                }
                if (action != null && am != null) {
                    cx.place(action, x, (h - am.height()) / 2f);
                }
                cx.place(text, w - rightPad - tm.width(), (h - tm.height()) / 2f);
            } else {
                cx.place(text, leftPad, (h - tm.height()) / 2f);
                float right = w - rightPad;
                if (close != null && cm != null) {
                    right -= cm.width();
                    cx.place(close, right, (h - cm.height()) / 2f);
                    right -= closeGap;
                }
                if (action != null && am != null) {
                    right -= am.width();
                    cx.place(action, right, (h - am.height()) / 2f);
                }
            }
            return LayoutMetrics.of(w, h);
        }
    }
}
