package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link InlineAlertWidget}.
@NotNullByDefault
public final class InlineAlert extends AbstractWidgetSpec<InlineAlert> {
    /// Semantic severity tone.
    private final Tone tone;
    /// Alert heading text.
    private final String title;
    /// Optional body message.
    private final @Nullable String message;
    /// Whether an explicit icon override was specified.
    private final boolean hasIconOverride;
    /// Optional icon override (may be null to suppress default tone icon).
    private final @Nullable StandardIcon icon;
    /// Optional action button label.
    private final @Nullable String actionLabel;
    /// Optional action button click handler.
    private final @Nullable Runnable actionCallback;
    /// Optional dismissal callback.
    private final @Nullable Runnable onDismiss;

    /// Full immutable constructor.
    private InlineAlert(WidgetModifiers modifiers, Tone tone, String title, @Nullable String message,
                        boolean hasIconOverride, @Nullable StandardIcon icon,
                        @Nullable String actionLabel, @Nullable Runnable actionCallback,
                        @Nullable Runnable onDismiss) {
        super(modifiers);
        this.tone = Objects.requireNonNull(tone, "tone");
        this.title = Objects.requireNonNull(title, "title");
        this.message = message;
        this.hasIconOverride = hasIconOverride;
        this.icon = icon;
        this.actionLabel = actionLabel;
        this.actionCallback = actionCallback;
        this.onDismiss = onDismiss;
    }

    /// Creates an inline alert with {@code tone} and {@code title}.
    public static InlineAlert of(Tone tone, String title) {
        return new InlineAlert(WidgetModifiers.EMPTY, tone, title, null, false, null, null, null, null);
    }

    /// Creates an inline alert with {@code tone}, {@code title}, and {@code message}.
    public static InlineAlert of(Tone tone, String title, String message) {
        return new InlineAlert(WidgetModifiers.EMPTY, tone, title, Objects.requireNonNull(message, "message"),
                false, null, null, null, null);
    }

    /// Returns a copy overriding or hiding ({@code null}) the leading icon.
    public InlineAlert icon(@Nullable StandardIcon value) {
        return new InlineAlert(modifiers, tone, title, message, true, value, actionLabel, actionCallback, onDismiss);
    }

    /// Returns a copy adding an inline action button.
    public InlineAlert action(String label, Runnable onClick) {
        return new InlineAlert(modifiers, tone, title, message, hasIconOverride, icon,
                Objects.requireNonNull(label, "label"), Objects.requireNonNull(onClick, "onClick"), onDismiss);
    }

    /// Returns a copy adding a dismiss close button.
    public InlineAlert dismissible(Runnable onDismiss) {
        return new InlineAlert(modifiers, tone, title, message, hasIconOverride, icon,
                actionLabel, actionCallback, Objects.requireNonNull(onDismiss, "onDismiss"));
    }

    @Override
    protected InlineAlert withModifiers(WidgetModifiers next) {
        return new InlineAlert(next, tone, title, message, hasIconOverride, icon, actionLabel, actionCallback, onDismiss);
    }

    @Override
    protected Widget createWidget() {
        var alert = message != null ? InlineAlertWidget.of(tone, title, message) : InlineAlertWidget.of(tone, title);
        if (hasIconOverride) alert.icon(icon);
        if (actionLabel != null) alert.action(actionLabel, Objects.requireNonNull(actionCallback));
        if (onDismiss != null) alert.dismissible(onDismiss);
        return alert;
    }
}
