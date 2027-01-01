package org.glavo.oruto.theme.fluent2.component;

import java.util.ArrayList;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeContrast;
import org.glavo.oruto.theme.ThemePalette;
import org.glavo.oruto.theme.fluent2.Fluent2TypeScale;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// WinUI 3 inline status banner with semantic severity badge, title, message, optional action, and dismiss button.
@NotNullByDefault
public final class Fluent2InfoBar extends AbstractWidgetSpec<Fluent2InfoBar> {
    /// Semantic severity levels matching WinUI 3 {@code InfoBarSeverity}.
    @NotNullByDefault
    public enum Severity {
        /// Neutral informational notice.
        INFORMATIONAL,
        /// Confirmation or success feedback.
        SUCCESS,
        /// Caution or non-blocking warning.
        WARNING,
        /// Error or blocking problem.
        ERROR
    }

    private final Severity severity;
    private final String title;
    private final String message;
    private final @Nullable WidgetSpec action;
    private final @Nullable String actionLabel;
    private final @Nullable Runnable onAction;
    private final @Nullable Runnable onDismiss;

    private Fluent2InfoBar(WidgetModifiers modifiers, Severity severity, String title, String message,
                           @Nullable WidgetSpec action, @Nullable String actionLabel,
                           @Nullable Runnable onAction, @Nullable Runnable onDismiss) {
        super(modifiers);
        this.severity = Objects.requireNonNull(severity, "severity");
        this.title = Objects.requireNonNull(title, "title");
        this.message = Objects.requireNonNull(message, "message");
        this.action = action;
        this.actionLabel = actionLabel;
        this.onAction = onAction;
        this.onDismiss = onDismiss;
    }

    /// Creates a Fluent 2 InfoBar banner.
    public static Fluent2InfoBar of(Severity severity, String title, String message) {
        return new Fluent2InfoBar(WidgetModifiers.EMPTY, severity, title, message, null, null, null, null);
    }

    /// Returns a copy attaching an arbitrary trailing action widget spec.
    public Fluent2InfoBar action(WidgetSpec spec) {
        return new Fluent2InfoBar(modifiers, severity, title, message,
                Objects.requireNonNull(spec, "spec"), null, null, onDismiss);
    }

    /// Returns a copy attaching an inline action button.
    public Fluent2InfoBar action(String label, Runnable callback) {
        return new Fluent2InfoBar(modifiers, severity, title, message, null,
                Objects.requireNonNull(label, "label"), Objects.requireNonNull(callback, "callback"), onDismiss);
    }

    /// Returns a copy displaying a dismiss close icon button.
    public Fluent2InfoBar onDismiss(Runnable callback) {
        return new Fluent2InfoBar(modifiers, severity, title, message, action, actionLabel, onAction,
                Objects.requireNonNull(callback, "callback"));
    }

    @Override
    protected Fluent2InfoBar withModifiers(WidgetModifiers next) {
        return new Fluent2InfoBar(next, severity, title, message, action, actionLabel, onAction, onDismiss);
    }

    @Override
    protected Widget createWidget() {
        var tone = switch (severity) {
            case INFORMATIONAL -> org.glavo.oruto.widgets.Tone.INFORMATIVE;
            case SUCCESS -> org.glavo.oruto.widgets.Tone.POSITIVE;
            case WARNING -> org.glavo.oruto.widgets.Tone.WARNING;
            case ERROR -> org.glavo.oruto.widgets.Tone.NEGATIVE;
        };
        var alert = org.glavo.oruto.widgets.InlineAlertWidget.of(tone, title, message);
        if (action != null) alert.action(action.materialize());
        else if (actionLabel != null && onAction != null) alert.action(actionLabel, onAction);
        if (onDismiss != null) alert.dismissible(onDismiss);
        alert.semanticName(title.isEmpty() ? message : title + ": " + message);
        return alert;
    }
}
