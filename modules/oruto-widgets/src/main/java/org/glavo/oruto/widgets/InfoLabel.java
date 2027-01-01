package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link InfoLabelWidget}.
@NotNullByDefault
public final class InfoLabel extends AbstractWidgetSpec<InfoLabel> {
    private final String label;
    private final @Nullable String helpText;
    private final @Nullable WidgetSpec richHelp;
    private final PopoverPlacement placement;
    private final boolean strong;

    private InfoLabel(WidgetModifiers modifiers, String label, @Nullable String helpText,
                      @Nullable WidgetSpec richHelp, PopoverPlacement placement, boolean strong) {
        super(modifiers);
        this.label = label;
        this.helpText = helpText;
        this.richHelp = richHelp;
        this.placement = placement;
        this.strong = strong;
    }

    /// Creates an info label spec displaying plain tooltip help.
    public static InfoLabel of(String label, String helpText) {
        return new InfoLabel(WidgetModifiers.EMPTY, Objects.requireNonNull(label, "label"),
                Objects.requireNonNull(helpText, "helpText"), null, PopoverPlacement.BOTTOM_START, false);
    }

    /// Creates an info label spec opening a rich help popover on click.
    public static InfoLabel ofContent(String label, WidgetSpec helpContent) {
        return new InfoLabel(WidgetModifiers.EMPTY, Objects.requireNonNull(label, "label"),
                null, Objects.requireNonNull(helpContent, "helpContent"), PopoverPlacement.BOTTOM_START, false);
    }

    @Override
    protected InfoLabel withModifiers(WidgetModifiers next) {
        return new InfoLabel(next, label, helpText, richHelp, placement, strong);
    }

    /// Returns a copy adjusting rich help popover placement.
    public InfoLabel placement(PopoverPlacement value) {
        return new InfoLabel(modifiers, label, helpText, richHelp, Objects.requireNonNull(value, "value"), strong);
    }

    /// Returns a copy toggling strong semibold heading weight.
    public InfoLabel strong(boolean value) {
        return new InfoLabel(modifiers, label, helpText, richHelp, placement, value);
    }

    @Override
    protected Widget createWidget() {
        InfoLabelWidget widget = richHelp != null
                ? InfoLabelWidget.ofContent(label, richHelp)
                : InfoLabelWidget.of(label, Objects.requireNonNullElse(helpText, ""));
        return widget.placement(placement).strong(strong);
    }
}
