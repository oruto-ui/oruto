package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.Material3TypeScale;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 basic modal dialog (`28dp` corners, `surfaceContainerHigh`, focus trap, and Escape dismissal).
@NotNullByDefault
public final class M3Dialog extends Component {
    /// Dialog headline title.
    private final String title;
    /// Dialog body content widget.
    private final Widget body;
    /// Controlled open signal.
    private final ReadableBooleanSignal open;
    /// Callback invoked on dismissal request.
    private final Runnable onDismiss;
    /// Optional centered top icon.
    private @Nullable Widget icon;
    /// Confirm button label.
    private String confirmLabel = "OK";
    /// Optional cancel button label.
    private @Nullable String cancelLabel = "Cancel";
    /// Confirm callback invoked before dismissal.
    private @Nullable Runnable onConfirm;

    /// Constructs a controlled MD3 modal dialog.
    public M3Dialog(String title, Widget body, ReadableBooleanSignal open, Runnable onDismiss) {
        this.title = Objects.requireNonNull(title);
        this.body = Objects.requireNonNull(body);
        this.open = Objects.requireNonNull(open);
        this.onDismiss = Objects.requireNonNull(onDismiss);
        semanticName(title);
    }

    /// Creates a controlled MD3 dialog bound to [open].
    public static M3Dialog controlled(String title, Widget body, ReadableBooleanSignal open, Runnable onDismiss) {
        return new M3Dialog(title, body, open, onDismiss);
    }

    /// Sets an optional centered icon rendered above the headline.
    public M3Dialog icon(@Nullable Widget widget) { icon = widget; return this; }

    /// Configures confirm and optional cancel button labels.
    public M3Dialog actions(String confirm, @Nullable String cancel) {
        confirmLabel = Objects.requireNonNull(confirm);
        cancelLabel = cancel;
        return this;
    }

    /// Registers a callback executed when the user clicks confirm.
    public M3Dialog onConfirm(@Nullable Runnable handler) { onConfirm = handler; return this; }

    /// Exposes `DIALOG` overlay semantics while open.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.DIALOG; }

    /// Marks the dialog modal while open.
    @Override
    public int semanticFlags(@Nullable org.glavo.oruto.core.control.PartId part) {
        return open.peek() ? SemanticFlag.MODAL.mask() : 0;
    }

    /// Identifies this widget as a modal overlay when open.
    @Override
    public boolean isOverlay() { return open.peek(); }

    /// Builds the scrim barrier and centered `28dp` dialog panel while open.
    @Override
    protected Widget build(BuildContext cx) {
        watchPaint(open::get);
        return SwitchWidget.of(Signal.computed(open::get), visible -> visible ? buildOverlay() : BoxWidget.create());
    }

    /// Constructs the modal scrim and focus-trapped MD3 dialog card.
    private Widget buildOverlay() {
        @Nullable Widget iconSlot = null;
        if (icon != null) {
            icon.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(environment()).colors().secondary()));
            iconSlot = new M3Slot(icon);
        }
        if (body instanceof TextWidget textBody) {
            M3Typography.apply(textBody, Material3TypeScale::bodyMedium);
        }
        var panel = new DialogPanel(title, iconSlot, new M3Slot(body), confirmLabel, cancelLabel,
                () -> {
                    if (onConfirm != null) onConfirm.run();
                    onDismiss.run();
                }, onDismiss);
        panel.focusScope(FocusScopeConfig.trap());
        panel.hitTestPolicy(HitTestPolicy.OPAQUE);
        panel.onKey(EventPhase.BUBBLING, cx -> {
            if (cx.event().action() == KeyAction.DOWN && cx.event().physicalKey() == PhysicalKey.ESCAPE) {
                cx.preventDefault();
                onDismiss.run();
            }
        });

        var scrim = BoxWidget.create();
        scrim.hitTestPolicy(HitTestPolicy.OPAQUE);
        scrim.style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(
                M3StateLayer.overlayColor(Material3Tokens.from(environment()).colors().scrim(), 0.32f))));
        scrim.onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.DOWN) {
                onDismiss.run();
                cx.stopPropagation();
            }
        });

        var wrapper = new ContainerWidget() {
            @Override
            public org.glavo.oruto.core.layout.LayoutMetrics measure(
                    org.glavo.oruto.core.layout.LayoutContext lcx,
                    org.glavo.oruto.core.layout.BoxConstraints limits) {
                float width = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : limits.minWidth();
                float height = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : limits.minHeight();
                var s = lcx.layout(scrim, new org.glavo.oruto.core.layout.BoxConstraints(width, width, height, height), false);
                lcx.place(scrim, 0f, 0f);
                float maxW = Math.min(560f, Math.max(0f, s.width() - 48f));
                float maxH = Math.max(120f, s.height() - 48f);
                var pm = lcx.layout(panel, new org.glavo.oruto.core.layout.BoxConstraints(
                        Math.min(280f, maxW), maxW, 0f, maxH), false);
                lcx.place(panel, (s.width() - pm.width()) / 2f, (s.height() - pm.height()) / 2f);
                return s;
            }
        };
        wrapper.hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
        wrapper.children(scrim, panel);
        return wrapper;
    }

    /// Rounded `28dp` elevated MD3 dialog container.
    @NotNullByDefault
    private static final class DialogPanel extends Component implements UnderlayPainter {
        /// Dialog headline.
        private final String title;
        /// Optional header icon.
        private final @Nullable Widget icon;
        /// Body widget.
        private final Widget body;
        /// Confirm label.
        private final String confirmLabel;
        /// Optional cancel label.
        private final @Nullable String cancelLabel;
        /// Confirm callback.
        private final Runnable confirm;
        /// Cancel callback.
        private final Runnable cancel;

        /// Stores panel slots and callbacks.
        DialogPanel(String title, @Nullable Widget icon, Widget body,
                    String confirmLabel, @Nullable String cancelLabel,
                    Runnable confirm, Runnable cancel) {
            this.title = title;
            this.icon = icon;
            this.body = body;
            this.confirmLabel = confirmLabel;
            this.cancelLabel = cancelLabel;
            this.confirm = confirm;
            this.cancel = cancel;
            semanticName(title);
            entrance.snap(0f);
            style(s -> s
                    .bind(StyleKey.OPACITY, () -> Math.clamp(progress(), 0f, 1f))
                    .bind(StyleKey.SCALE_X, () -> .94f + .06f * progress())
                    .bind(StyleKey.SCALE_Y, () -> .94f + .06f * progress())
                    .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(Material3Tokens.from(environment()).shapes().extraLarge()))
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Material3Tokens.from(environment()).colors().surfaceContainerHigh())));
        }

        /// Exposes `DIALOG` role on the inner focus-trapped surface.
        @Override
        public SemanticRole semanticRole() { return SemanticRole.DIALOG; }

        /// Entrance progress shared by opacity and centered scale.
        private final SpringDriver entrance = Material3MotionScheme.springDriver();

        /// Opens from a slightly reduced scale.
        private float progress() {
            return entrance.bind(this, 1f, Material3Tokens.from(environment()).motion().defaultSpatial());
        }

        /// Paints the shadow outside the panel, below its surface and children.
        @Override public void paintUnderlay(Canvas canvas, Rect bounds) {
            Material3Elevation.drawElevation(canvas, RoundedRect.of(bounds, presented(StyleKey.CORNER_RADII)),
                    Material3Tokens.from(environment()).colors(), 3, 1f);
        }

        /// Opts into `surfaceContainerHigh` painting.
        @Override
        public boolean paintsDecoration() { return true; }

        /// Builds optional centered icon, headline, start-aligned body, and right-aligned text actions.
        @Override
        protected Widget build(BuildContext cx) {
            var col = ColumnWidget.create().gap(0f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
            var head = TextWidget.of(title);
            M3Typography.apply(head, Material3TypeScale::headlineSmall);
            head.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(environment()).colors().onSurface()));
            if (icon != null) {
                head.textAlign(TextAlign.CENTER);
            }
            body.style(s -> s
                    .bind(StyleKey.FONT_SIZE, () -> Material3Tokens.from(environment())
                            .typography().bodyMedium().fontSize())
                    .bind(StyleKey.FONT_WEIGHT, () -> (float) Material3Tokens.from(environment())
                            .typography().bodyMedium().fontWeight())
                    .bind(StyleKey.FOREGROUND, () -> Material3Tokens.from(environment())
                            .colors().onSurfaceVariant()));

            var actions = RowWidget.create().gap(8f).mainAxisAlignment(MainAxisAlignment.END);
            var accept = ActionButtonWidget.of(confirmLabel, confirm)
                    .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.QUIET);
            if (cancelLabel != null && !cancelLabel.isEmpty()) {
                actions.children(
                        ActionButtonWidget.of(cancelLabel, cancel)
                                .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.QUIET),
                        accept);
            } else {
                actions.children(accept);
            }
            if (icon != null) {
                var iconRow = RowWidget.create().mainAxisAlignment(MainAxisAlignment.CENTER)
                        .children(BoxWidget.create().size(24f, 24f).child(icon));
                col.children(iconRow, BoxWidget.create().height(16f),
                        head, BoxWidget.create().height(16f),
                        body, BoxWidget.create().height(24f),
                        actions);
            } else {
                col.children(head, BoxWidget.create().height(16f),
                        body, BoxWidget.create().height(24f),
                        actions);
            }

            var padded = BoxWidget.create().style(s -> s.paddingInline(24f).paddingBlock(24f));
            padded.children(col);
            return padded;
        }
    }
}
