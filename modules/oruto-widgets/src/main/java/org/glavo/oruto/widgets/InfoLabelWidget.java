package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Concise form or section label paired with a trailing {@link StandardIcon#INFO} button opening
/// either a plain {@link TooltipWidget} or a rich {@link PopoverWidget} help explanation.
@NotNullByDefault
public final class InfoLabelWidget extends Component {
    /// Visible label text.
    private final String label;
    /// Plain help tooltip text when {@link #richHelp} is null.
    private @Nullable String helpText;
    /// Optional rich popover help content.
    private @Nullable WidgetSource richHelp;
    /// Open state for rich help popover.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Preferred placement for rich popover help.
    private PopoverPlacement placement = PopoverPlacement.BOTTOM_START;
    /// Whether the label uses bold caption styling suitable for form headings.
    private boolean strong;

    private InfoLabelWidget(String label) {
        this.label = Objects.requireNonNull(label, "label");
        semanticName(label);
    }

    /// Creates an info label with plain tooltip explanation text.
    public static InfoLabelWidget of(String label, String helpText) {
        var widget = new InfoLabelWidget(label);
        widget.helpText = Objects.requireNonNull(helpText, "helpText");
        return widget;
    }

    /// Creates an info label with rich popover help content.
    public static InfoLabelWidget ofContent(String label, WidgetSource helpContent) {
        var widget = new InfoLabelWidget(label);
        widget.richHelp = Objects.requireNonNull(helpContent, "helpContent");
        return widget;
    }

    /// Sets popover placement for rich help content.
    public InfoLabelWidget placement(PopoverPlacement value) {
        checkBeforeMount();
        placement = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Uses stronger semibold styling suited for form field headers.
    public InfoLabelWidget strong(boolean value) {
        checkBeforeMount();
        strong = value;
        return this;
    }

    /// Opens the rich help popover if configured.
    public void openHelp() {
        if (richHelp != null) open.set(true);
    }

    /// Closes the rich help popover if open.
    public void closeHelp() {
        if (open.peek()) open.set(false);
    }

    /// Returns whether the rich help popover is currently open.
    public boolean isHelpOpen() {
        return open.peek();
    }

    /// Returns the label text.
    public String label() {
        return label;
    }

    /// Returns the plain tooltip help text, if any.
    public @Nullable String helpText() {
        return helpText;
    }

    @Override
    protected Widget build(BuildContext cx) {
        Widget caption;
        if (cx.environment().containsLocal(TextWidget.FONTS)
                || cx.environment().get(Environment.FONT_MANAGER) != null) {
            var text = TextWidget.of(label).maxLines(1);
            text.style(s -> s.fontWeight(strong ? 600f : 400f)
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(text.environment()).palette().textPrimary()));
            caption = text;
        } else {
            caption = BoxWidget.create().size(Math.max(12f, label.length() * 6f), 16f);
        }

        String accName = "Info: " + label;
        Widget helpControl;
        if (richHelp != null) {
            var content = richHelp;
            var iconBtn = IconButtonWidget.of(StandardIcon.INFO, accName, () -> open.set(!open.peek()))
                    .controlStyle(ControlStyle.QUIET)
                    .size(ControlSize.S);
            helpControl = PopoverWidget.controlled(iconBtn, open, open::set, content::materialize)
                    .placement(placement)
                    .offset(6f)
                    .padding(12f, 10f);
        } else {
            String tip = Objects.requireNonNullElse(helpText, "");
            var iconBtn = IconButtonWidget.of(StandardIcon.INFO, accName, () -> {})
                    .controlStyle(ControlStyle.QUIET)
                    .size(ControlSize.S);
            helpControl = TooltipWidget.of(iconBtn, tip).placement(TooltipPlacement.TOP);
        }
        return RowWidget.create()
                .gap(4f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(caption, helpControl);
    }
}
