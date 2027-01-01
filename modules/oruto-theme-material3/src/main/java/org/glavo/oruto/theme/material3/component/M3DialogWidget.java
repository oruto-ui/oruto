package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.Material3TypeScale;
import org.glavo.oruto.widgets.DialogWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 modal dialog composing {@link DialogWidget} for focus restoration,
/// modal barriers, Escape dismissal, close vetoing, and platform action ordering.
@NotNullByDefault
public final class M3DialogWidget extends Component {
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
    /// Semantic role for the confirmation action.
    private ActionRole confirmRole = ActionRole.PRIMARY;
    /// Confirm callback invoked before dismissal.
    private @Nullable Runnable onConfirm;
    /// Optional close veto callback forwarded to {@link DialogWidget}.
    private BooleanSupplier allowClose = () -> true;
    /// Composed core dialog handling focus trap, restoration, barrier, and etiquette.
    private @Nullable DialogWidget delegate;

    /// Constructs a controlled MD3 modal dialog.
    public M3DialogWidget(String title, Widget body, ReadableBooleanSignal open, Runnable onDismiss) {
        this.title = Objects.requireNonNull(title, "title");
        this.body = Objects.requireNonNull(body, "body");
        this.open = Objects.requireNonNull(open, "open");
        this.onDismiss = Objects.requireNonNull(onDismiss, "onDismiss");
        semanticName(title);
    }

    /// Creates a controlled MD3 dialog bound to {@code open}.
    public static M3DialogWidget controlled(String title, Widget body, ReadableBooleanSignal open, Runnable onDismiss) {
        return new M3DialogWidget(title, body, open, onDismiss);
    }

    /// Sets an optional centered icon rendered above the body content.
    public M3DialogWidget icon(@Nullable Widget widget) {
        checkBeforeMount();
        icon = widget;
        return this;
    }

    /// Configures confirm and optional cancel button labels.
    public M3DialogWidget actions(String confirm, @Nullable String cancel) {
        checkBeforeMount();
        confirmLabel = Objects.requireNonNull(confirm, "confirm");
        cancelLabel = cancel;
        return this;
    }

    /// Configures the confirmation button semantic role.
    public M3DialogWidget confirmRole(ActionRole role) {
        checkBeforeMount();
        confirmRole = Objects.requireNonNull(role, "role");
        return this;
    }

    /// Registers a callback executed when the user confirms.
    public M3DialogWidget onConfirm(@Nullable Runnable handler) {
        checkMutation();
        onConfirm = handler;
        if (delegate != null) delegate.onConfirm(handler == null ? () -> {} : handler);
        return this;
    }

    /// Registers a dismissal veto callback forwarded to {@link DialogWidget#onCloseRequest}.
    public M3DialogWidget onCloseRequest(BooleanSupplier allow) {
        checkMutation();
        allowClose = Objects.requireNonNull(allow, "allow");
        if (delegate != null) delegate.onCloseRequest(allow);
        return this;
    }

    /// Requests dismissal through the underlying {@link DialogWidget} veto contract.
    public boolean close() {
        checkMutation();
        return delegate != null && delegate.close();
    }

    /// Exposes `DIALOG` overlay semantics.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.DIALOG; }

    /// Marks the dialog modal while open.
    @Override
    public int semanticFlags(@Nullable PartId part) {
        return open.peek() ? SemanticFlag.MODAL.mask() : 0;
    }

    /// Identifies this widget as a modal overlay when open.
    @Override
    public boolean isOverlay() { return open.peek(); }

    /// Builds the composed {@link DialogWidget} applying MD3 typography and icon tinting.
    @Override
    protected Widget build(BuildContext cx) {
        watchPaint(open::get);
        Widget content = body;
        if (content instanceof TextWidget textBody) {
            M3Typography.apply(textBody, Material3TypeScale::bodyMedium);
        }
        if (icon != null) {
            var iconWidget = icon;
            iconWidget.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(environment()).colors().secondary()));
            content = ColumnWidget.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(new org.glavo.oruto.widgets.ContentSlotWidget(iconWidget),
                            new org.glavo.oruto.widgets.ContentSlotWidget(content));
        }
        var dialog = DialogWidget.controlled(open, next -> {
            if (!next) onDismiss.run();
        }, title, content);
        dialog.actions(confirmLabel, cancelLabel);
        dialog.surfaceCornerRadius(Material3Tokens.from(environment()).shapes().extraLarge());
        dialog.confirmRole(confirmRole);
        dialog.onCloseRequest(allowClose);
        if (onConfirm != null) dialog.onConfirm(onConfirm);
        delegate = dialog;
        return dialog;
    }
}
