package org.glavo.oruto.widgets;
import org.glavo.oruto.core.toast.ToastController;
import org.glavo.oruto.core.toast.ToastEntry;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.*;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.*;
import java.util.Objects;

/// Non-modal overlay. Only visible cards consume their countdown.
@NotNullByDefault
public final class ToastHostWidget extends ContainerWidget {
    /// Notification queue inherited by the hosted application.
    public static final EnvironmentKey<@Nullable ToastController> CONTROLLER = EnvironmentKey.of(() -> null);
    /// Queue shared by the cards.
    private final ToastController controller;
    /// Application subtree with the queue in its environment.
    private final Widget body;
    /// Stable keyed slots in arrival order.
    private final Widget stack;
    /// Configures the stack anchor before mounting.
    private ToastPosition position = ToastPosition.BOTTOM_END;
    /// Maximum number of simultaneous countdowns and sticky cards.
    private int limit = 4;

    /// Keeps queued notifications outside the layout until promoted.
    private ToastHostWidget(ToastController controller, Widget child) {
        this.controller = controller;
        body = new EnvironmentProvider(Environment.empty().with(CONTROLLER, controller), child);
        stack = KeyedEachWidget.of(controller.activeToasts(), ToastEntry::id, (value, index) ->
                ShowWidget.when(() -> index.get() < limit, () -> new Slot(value.peek(), index)));
        children(body, stack);
    }

    /// Hosts notifications above the supplied application subtree.
    public static ToastHostWidget of(ToastController controller, Widget child) { return new ToastHostWidget(controller, child); }
    /// Configures the stack anchor before mounting.
    public ToastHostWidget position(ToastPosition value) { checkBeforeMount(); position = Objects.requireNonNull(value); return this; }
    /// Sets a positive visible limit before mounting.
    public ToastHostWidget maxVisible(int count) {
        checkBeforeMount();
        if (count < 1) throw new IllegalArgumentException("Expected a positive count");
        limit = count;
        return this;
    }

    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var result = cx.layout(body, limits, cx.parentUsesBaseline());
        cx.place(body, 0, 0);
        cx.layout(stack, BoxConstraints.tightFor(result.width(), result.height()), false);
        cx.place(stack, 0, 0);
        return result;
    }

    /// Delegates intrinsic sizing to the hosted application body.
    @Override public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return cx.intrinsic(body);
    }

    @NotNullByDefault
    private final class Slot extends ContainerWidget {
        /// Current FIFO position.
        private final ReadableIntSignal index;
        /// Visible notification.
        private final Card card;

        /// Positions a card without blocking the surrounding viewport.
        Slot(ToastEntry entry, ReadableIntSignal index) {
            this.index = index;
            card = new Card(entry);
            children(card);
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        }

        @Override public boolean isOverlay() { return true; }
        @Override public int overlayPriority() { return 1; }
        @Override protected void onMount() {
    super.onMount(); watchLayout(index::get); }
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = limits.maxWidth(), h = limits.maxHeight();
            boolean vertical = environment().get(Environment.WRITING_MODE).isVertical();
            var limit = vertical ? new Size(52, Math.max(0, h - 24)) : new Size(Math.max(0, w - 24), 52);
            var metrics = cx.layout(card, BoxConstraints.loose(limit), false);
            boolean center = position == ToastPosition.TOP_CENTER || position == ToastPosition.BOTTOM_CENTER;
            boolean top = position == ToastPosition.TOP_CENTER || position == ToastPosition.TOP_END;
            float inset = 12 + 60 * index.peek();
            if (vertical) {
                boolean left = top == (environment().get(Environment.WRITING_MODE) == org.glavo.oruto.text.WritingMode.VERTICAL_LR);
                cx.place(card, left ? inset : w - inset - metrics.width(),
                        center ? (h - metrics.height()) / 2 : Math.max(0, h - metrics.height() - 12));
            } else {
                boolean rtl = environment().get(Environment.TEXT_DIRECTION) == org.glavo.oruto.text.TextDirection.RTL;
                float x = center ? (w - metrics.width()) / 2
                        : rtl ? 12 : Math.max(0, w - metrics.width() - 12);
                cx.place(card, x, top ? inset : h - inset - metrics.height());
            }
            return LayoutMetrics.of(w, h);
        }
    }

    @NotNullByDefault
    private final class Card extends ContainerWidget implements HoverBoundary {
        /// Notification and dismissal identity.
        private final ToastEntry entry;
        /// Active auto-dismiss alarm, or null when paused or sticky.
        private @Nullable DeadlineHandle dismissAlarm;
        /// Unpaused lifetime in nanoseconds at the last transition.
        private long remainingNanos;
        /// Monotonic timestamp when the current active interval began.
        private long armedAtNanos;
        /// Whether the pointer is over this card.
        private boolean hover;
        /// Whether a descendant owns focus.
        private boolean focus;

        /// Builds the message and optional commands.
        Card(ToastEntry entry) {
            this.entry = entry;
            var request = entry.request();
            semanticName(request.message());
            var parts = new java.util.ArrayList<Widget>();
            var icon = switch (request.tone()) {
                case POSITIVE -> StandardIcon.SUCCESS;
                case WARNING -> StandardIcon.WARNING;
                case NEGATIVE -> StandardIcon.ERROR;
                default -> StandardIcon.INFO;
            };
            hitTestPolicy(HitTestPolicy.OPAQUE);
            parts.add(IconWidget.of(icon).size(18).style(s -> s.bind(StyleKey.FOREGROUND, () -> {
                var palette = Theme.from(environment()).palette();
                return switch (request.tone()) {
                    case WARNING -> palette.notice();
                    case POSITIVE -> palette.positive();
                    case NEGATIVE -> palette.negative();
                    case INFORMATIVE -> palette.informative();
                    default -> palette.textPrimary();
                };
            })));
            parts.add(new Component() {
                @Override protected Widget build(BuildContext cx) {
                    if (!cx.environment().containsLocal(TextWidget.FONTS) && cx.environment().get(Environment.FONT_MANAGER) == null)
                        return BoxWidget.create().size(request.message().length() * 8, 20);
                    return TextWidget.of(request.message()).maxLines(1).overflow(org.glavo.oruto.text.TextOverflow.ELLIPSIS)
                            .style(s -> s.bind(StyleKey.FOREGROUND, () -> Theme.from(environment()).palette().textPrimary()));
                }
            });
            if (request.onAction() != null) parts.add(ActionButtonWidget.of(Objects.requireNonNull(request.actionLabel()), () -> {
                controller.dismiss(entry.id());
                Objects.requireNonNull(request.onAction()).run();
            }));
            if (request.dismissible()) parts.add(ActionButtonWidget.of("×", () -> controller.dismiss(entry.id())).controlStyle(ControlStyle.QUIET));
            children(BoxWidget.create().child(FlexWidget.create(FlexDirection.INLINE).gap(8).crossAxisAlignment(CrossAxisAlignment.CENTER).children(parts.toArray(Widget[]::new)))
                    .style(s -> s.rounded(8).paddingInline(6).paddingBlock(4)
                            .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surfaceElevated()))));
            onFocusIn(e -> pause(hover, true));
            onFocusOut(e -> { if (isMounted()) pause(hover, false); });
        }

        @Override public SemanticRole semanticRole() {
            return switch (entry.request().tone()) {
                case NEGATIVE, WARNING -> SemanticRole.ALERT;
                default -> SemanticRole.STATUS;
            };
        }

        @Override protected void onMount() {
    super.onMount();
            remainingNanos = entry.request().durationMillis() * 1_000_000L;
            if (remainingNanos > 0) arm();
        }

        @Override protected void onUnmount() {
            cancelAlarm();
            hover = focus = false;
            super.onUnmount();
        }

        @Override public void onHoverWithin(boolean inside) { pause(inside, focus); }

        /// Cancels the active dismissal alarm if scheduled.
        private void cancelAlarm() {
            if (dismissAlarm != null) {
                dismissAlarm.cancel();
                dismissAlarm = null;
            }
        }

        /// Schedules a single deadline for the remaining unpaused lifetime.
        private void arm() {
            cancelAlarm();
            if (remainingNanos <= 0 || hover || focus || !isMounted()) return;
            long now = runtime().deadlines().nowNanos();
            armedAtNanos = now;
            long due = DeadlineScheduler.deadlineAfter(now, java.time.Duration.ofNanos(remainingNanos));
            var guard = mountGuard();
            dismissAlarm = runtime().deadlines().scheduleAt(mountScope(), due, () -> {
                dismissAlarm = null;
                remainingNanos = 0;
                if (guard.isAlive()) controller.dismiss(entry.id());
            });
        }

        /// Freezes elapsed time while either interaction remains active.
        private void pause(boolean hovered, boolean focused) {
            if (dismissAlarm != null) {
                long now = runtime().deadlines().nowNanos();
                remainingNanos = Math.max(1L, remainingNanos - Math.max(0L, now - armedAtNanos));
                cancelAlarm();
            }
            hover = hovered;
            focus = focused;
            if (remainingNanos > 0 && !hover && !focus && isMounted()) {
                arm();
            }
        }
    }
}
