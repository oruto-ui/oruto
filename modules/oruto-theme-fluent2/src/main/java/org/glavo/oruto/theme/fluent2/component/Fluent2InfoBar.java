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
        if (action == null) {
            var tone = switch (severity) {
                case INFORMATIONAL -> org.glavo.oruto.widgets.Tone.INFORMATIVE;
                case SUCCESS -> org.glavo.oruto.widgets.Tone.POSITIVE;
                case WARNING -> org.glavo.oruto.widgets.Tone.WARNING;
                case ERROR -> org.glavo.oruto.widgets.Tone.NEGATIVE;
            };
            var alert = org.glavo.oruto.widgets.InlineAlertWidget.of(tone, title, message);
            if (actionLabel != null && onAction != null) alert.action(actionLabel, onAction);
            if (onDismiss != null) alert.dismissible(onDismiss);
            alert.semanticName(title.isEmpty() ? message : title + ": " + message);
            return alert;
        }
        var rowChildren = new ArrayList<Widget>();
        rowChildren.add(new SeverityBadge(severity));

        var copyChildren = new ArrayList<Widget>();
        if (!title.isEmpty()) {
            copyChildren.add(Fluent2Text.of(title, Fluent2TypeScale.BODY_STRONG).wrap(true).materialize());
        }
        if (!message.isEmpty()) {
            copyChildren.add(Fluent2Text.of(message, Fluent2TypeScale.BODY).wrap(true).materialize());
        }
        var copy = FlexWidget.create(FlexDirection.BLOCK).gap(2f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(copyChildren.toArray(Widget[]::new));
        rowChildren.add(FlexLayoutData.grow(1f).applyTo(copy));

        if (action != null) {
            rowChildren.add(action.materialize());
        } else if (actionLabel != null && onAction != null) {
            rowChildren.add(ActionButtonWidget.of(actionLabel, onAction).size(ControlSize.S));
        }
        if (onDismiss != null) {
            rowChildren.add(IconButtonWidget.of(StandardIcon.CLOSE, "Dismiss", onDismiss)
                    .controlStyle(ControlStyle.QUIET).size(ControlSize.S));
        }

        var row = FlexWidget.create(FlexDirection.INLINE)
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(rowChildren.toArray(Widget[]::new));

        var banner = BoxWidget.create().child(row);
        banner.semanticRole(severity == Severity.ERROR || severity == Severity.WARNING
                ? SemanticRole.ALERT : SemanticRole.STATUS);
        banner.semanticName(title.isEmpty() ? message : title + ": " + message);
        banner.style(s -> {
            s.paddingInline(14f).paddingBlock(12f).rounded(6f).borderWidth(1f);
            s.bind(StyleKey.BACKGROUND, () -> {
                var p = Theme.from(banner.environment()).palette();
                var tint = accentColor(severity, p);
                return Brush.solid(p.surface().lerpOklab(tint, 0.12f));
            });
            s.bind(StyleKey.BORDER_COLOR, () -> {
                var p = Theme.from(banner.environment()).palette();
                var tint = accentColor(severity, p);
                return Color.of(tint.space(), tint.c0(), tint.c1(), tint.c2(), 0.35f);
            });
        });
        return banner;
    }

    private static Color accentColor(Severity severity, ThemePalette p) {
        return switch (severity) {
            case INFORMATIONAL -> p.informative();
            case SUCCESS -> p.positive();
            case WARNING -> p.notice();
            case ERROR -> p.negative();
        };
    }

    /// Filled circular semantic severity glyph (`18dp`).
    @NotNullByDefault
    private static final class SeverityBadge extends Control<SeverityBadge, ControlBehavior<SeverityBadge>> {
        SeverityBadge(Severity severity) {
            super(new ControlBehavior<>() {}, new Skin(severity));
            focusable(false);
        }

        @NotNullByDefault
        private static final class Skin implements ControlSkin<SeverityBadge> {
            private final Severity severity;

            Skin(Severity severity) {
                this.severity = severity;
            }

            @Override
            public LayoutMetrics measure(SeverityBadge c, LayoutContext cx, BoxConstraints limits) {
                var s = limits.constrain(new Size(18f, 18f));
                return LayoutMetrics.of(s.width(), s.height());
            }

            @Override
            public void paint(SeverityBadge c, Canvas canvas, Rect box, float scale) {
                if (box.isEmpty()) return;
                var p = Theme.from(c.environment()).palette();
                Color fill = accentColor(severity, p);
                Color ink = ThemeContrast.pickOnColor(fill);
                float r = Math.min(box.width(), box.height()) * 0.5f;
                canvas.fillCircle(box.centerX(), box.centerY(), r, Brush.solid(fill));
                StandardIcon glyph = switch (severity) {
                    case INFORMATIONAL -> StandardIcon.INFO;
                    case SUCCESS -> StandardIcon.CHECK;
                    case WARNING -> StandardIcon.WARNING;
                    case ERROR -> StandardIcon.CLOSE;
                };
                VectorIcons.paint(canvas, glyph, box.inset(4f, 4f), ink, 1.6f);
            }
        }
    }
}
