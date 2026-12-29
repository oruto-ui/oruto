package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Switch;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Column;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.Row;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.theme.ControlStyle;
import org.glavo.oruto.widgets.theme.ControlVariant;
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
        return Switch.of(Signal.computed(open::get), visible -> visible ? buildOverlay() : Box.create());
    }

    /// Constructs the modal scrim and focus-trapped MD3 dialog card.
    private Widget buildOverlay() {
        var panel = new DialogPanel(title, icon, body, confirmLabel, cancelLabel,
                () -> {
                    if (onConfirm != null) onConfirm.run();
                    onDismiss.run();
                }, onDismiss);
        panel.focusScope(FocusScopeConfig.trap());
        panel.onKey(EventPhase.BUBBLING, cx -> {
            if (cx.event().action() == KeyAction.DOWN && cx.event().physicalKey() == PhysicalKey.ESCAPE) {
                cx.preventDefault();
                onDismiss.run();
            }
        });

        var scrim = Box.create();
        scrim.hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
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
                var s = lcx.layout(scrim, limits, false);
                lcx.place(scrim, 0f, 0f);
                float maxW = Math.min(560f, Math.max(280f, s.width() - 48f));
                float maxH = Math.max(120f, s.height() - 48f);
                var pm = lcx.layout(panel, new org.glavo.oruto.core.layout.BoxConstraints(
                        Math.min(280f, maxW), maxW, 0f, maxH), false);
                lcx.place(panel, (s.width() - pm.width()) / 2f, (s.height() - pm.height()) / 2f);
                return s;
            }
        };
        wrapper.children(scrim, panel);
        return wrapper;
    }

    /// Rounded `28dp` elevated MD3 dialog container.
    @NotNullByDefault
    private static final class DialogPanel extends Component {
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
            style(s -> s
                    .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(Material3Tokens.from(environment()).shapes().extraLarge()))
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Material3Tokens.from(environment()).colors().surfaceContainerHigh()))
                    .bind(StyleKey.SHADOW, () -> Material3Elevation.shadow(
                            Material3Tokens.from(environment()).colors(), Material3Elevation.LEVEL_3)));
        }

        /// Exposes `DIALOG` role on the inner focus-trapped surface.
        @Override
        public SemanticRole semanticRole() { return SemanticRole.DIALOG; }

        /// Opts into `surfaceContainerHigh` painting.
        @Override
        public boolean paintsDecoration() { return true; }

        /// Builds headline, supporting body, and right-aligned action buttons.
        @Override
        protected Widget build(BuildContext cx) {
            var tokens = Material3Tokens.from(environment());
            var col = Column.create().gap(16f).crossAxisAlignment(
                    icon != null ? CrossAxisAlignment.CENTER : CrossAxisAlignment.STRETCH);
            if (icon != null) {
                col.children(icon);
            }
            var head = TextWidget.of(title);
            head.style(s -> s.fontSize(tokens.typography().headlineSmall().fontSize())
                    .fontWeight(tokens.typography().headlineSmall().fontWeight())
                    .bind(StyleKey.FOREGROUND, () -> Material3Tokens.from(environment()).colors().onSurface()));
            col.children(head, body);

            var actions = Row.create().gap(8f).mainAxisAlignment(MainAxisAlignment.END);
            if (cancelLabel != null && !cancelLabel.isEmpty()) {
                actions.children(ActionButton.of(cancelLabel, cancel).controlStyle(ControlStyle.QUIET));
            }
            actions.children(ActionButton.of(confirmLabel, confirm)
                    .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL));
            col.children(actions);

            var padded = Box.create().style(s -> s.paddingInline(24f).paddingBlock(24f));
            padded.children(col);
            return padded;
        }
    }
}
