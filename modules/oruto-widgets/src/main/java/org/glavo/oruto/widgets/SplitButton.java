package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link SplitButtonWidget}.
@NotNullByDefault
public final class SplitButton extends AbstractWidgetSpec<SplitButton> {
    /// Primary segment label or accessible name when using custom content.
    private final String label;
    /// Primary action callback.
    private final Runnable onPrimaryAction;
    /// Dropdown menu items.
    private final @Unmodifiable List<MenuItem> menuItems;
    /// Optional custom anchored flyout spec supplier.
    private final @Nullable Supplier<WidgetSpec> menuContent;
    /// Optional controlled dropdown expanded state signal.
    private final @Nullable ReadableBooleanSignal expandedSignal;
    /// Optional controlled dropdown expanded change listener.
    private final @Nullable Consumer<Boolean> onExpandedChange;
    /// Optional toggleable primary state signal.
    private final @Nullable ReadableBooleanSignal checkedSignal;
    /// Optional toggleable primary state change callback.
    private final @Nullable Consumer<Boolean> onCheckedChange;
    /// Optional custom primary content spec.
    private final @Nullable WidgetSpec content;
    /// Optional color intent.
    private final @Nullable ControlVariant variant;
    /// Optional surface treatment.
    private final @Nullable ControlStyle controlStyle;
    /// Optional elevated surface flag.
    private final boolean elevated;
    /// Optional explicit segment metrics overriding {@link ControlSize} defaults.
    private final @Nullable SplitButtonWidget.SegmentMetrics segmentMetrics;
    /// Optional control size.
    private final @Nullable ControlSize size;
    /// Optional leading icon.
    private final @Nullable StandardIcon leadingIcon;
    /// Accessible name for the trailing dropdown trigger segment.
    private final String trailingAccessibleName;

    /// Full immutable constructor.
    private SplitButton(
            WidgetModifiers modifiers,
            String label,
            Runnable onPrimaryAction,
            List<MenuItem> menuItems,
            @Nullable Supplier<WidgetSpec> menuContent,
            @Nullable ReadableBooleanSignal expandedSignal,
            @Nullable Consumer<Boolean> onExpandedChange,
            @Nullable ReadableBooleanSignal checkedSignal,
            @Nullable Consumer<Boolean> onCheckedChange,
            @Nullable WidgetSpec content,
            @Nullable ControlVariant variant,
            @Nullable ControlStyle controlStyle,
            boolean elevated,
            @Nullable SplitButtonWidget.SegmentMetrics segmentMetrics,
            @Nullable ControlSize size,
            @Nullable StandardIcon leadingIcon,
            String trailingAccessibleName
    ) {
        super(modifiers);
        this.label = label;
        this.onPrimaryAction = onPrimaryAction;
        this.menuItems = List.copyOf(menuItems);
        this.menuContent = menuContent;
        this.expandedSignal = expandedSignal;
        this.onExpandedChange = onExpandedChange;
        this.checkedSignal = checkedSignal;
        this.onCheckedChange = onCheckedChange;
        this.content = content;
        this.variant = variant;
        this.controlStyle = controlStyle;
        this.elevated = elevated;
        this.segmentMetrics = segmentMetrics;
        this.size = size;
        this.leadingIcon = leadingIcon;
        this.trailingAccessibleName = trailingAccessibleName;
    }

    /// Creates an uncontrolled split button spec with menu items.
    public static SplitButton of(String label, Runnable onPrimaryAction, List<MenuItem> menuItems) {
        return new SplitButton(WidgetModifiers.EMPTY,
                Objects.requireNonNull(label, "label"),
                Objects.requireNonNull(onPrimaryAction, "onPrimaryAction"),
                Objects.requireNonNull(menuItems, "menuItems"),
                null, null, null, null, null, null, null, null, false, null, null, null, "More options");
    }

    /// Creates an uncontrolled split button spec with a custom anchored flyout supplier.
    public static SplitButton of(String label, Runnable onPrimaryAction, Supplier<WidgetSpec> menuContent) {
        return new SplitButton(WidgetModifiers.EMPTY,
                Objects.requireNonNull(label, "label"),
                Objects.requireNonNull(onPrimaryAction, "onPrimaryAction"),
                List.of(),
                Objects.requireNonNull(menuContent, "menuContent"),
                null, null, null, null, null, null, null, false, null, null, null, "More options");
    }

    /// Creates a split button spec with controlled dropdown expanded state.
    public static SplitButton controlled(
            ReadableBooleanSignal expanded,
            Consumer<Boolean> onExpandedChange,
            String label,
            Runnable onPrimaryAction,
            List<MenuItem> menuItems
    ) {
        return new SplitButton(WidgetModifiers.EMPTY,
                Objects.requireNonNull(label, "label"),
                Objects.requireNonNull(onPrimaryAction, "onPrimaryAction"),
                Objects.requireNonNull(menuItems, "menuItems"),
                null,
                Objects.requireNonNull(expanded, "expanded"),
                Objects.requireNonNull(onExpandedChange, "onExpandedChange"),
                null, null, null, null, null, false, null, null, null, "More options");
    }

    @Override
    protected SplitButton withModifiers(WidgetModifiers next) {
        return new SplitButton(next, label, onPrimaryAction, menuItems, menuContent, expandedSignal, onExpandedChange,
                checkedSignal, onCheckedChange, content, variant, controlStyle, elevated, segmentMetrics,
                size, leadingIcon, trailingAccessibleName);
    }

    /// Enables toggleable primary-segment behavior (`ToggleSplitButton`).
    public SplitButton checked(ReadableBooleanSignal checked, Consumer<Boolean> onChange) {
        return new SplitButton(modifiers, label, onPrimaryAction, menuItems, menuContent, expandedSignal,
                onExpandedChange, Objects.requireNonNull(checked, "checked"),
                Objects.requireNonNull(onChange, "onChange"),
                content, variant, controlStyle, elevated, segmentMetrics, size, leadingIcon, trailingAccessibleName);
    }

    /// Returns a copy replacing the custom flyout content supplier.
    public SplitButton menuContent(@Nullable Supplier<WidgetSpec> supplier) {
        return new SplitButton(modifiers, label, onPrimaryAction, menuItems, supplier, expandedSignal,
                onExpandedChange, checkedSignal, onCheckedChange, content, variant, controlStyle, elevated, segmentMetrics,
                size, leadingIcon, trailingAccessibleName);
    }

    /// Returns a copy attaching custom non-interactive content inside the primary segment.
    public SplitButton content(@Nullable WidgetSpec widget) {
        return new SplitButton(modifiers, label, onPrimaryAction, menuItems, menuContent, expandedSignal,
                onExpandedChange, checkedSignal, onCheckedChange, widget, variant, controlStyle, elevated, segmentMetrics,
                size, leadingIcon, trailingAccessibleName);
    }

    /// Returns a copy setting color intent.
    public SplitButton variant(ControlVariant variant) {
        return new SplitButton(modifiers, label, onPrimaryAction, menuItems, menuContent, expandedSignal,
                onExpandedChange, checkedSignal, onCheckedChange, content,
                Objects.requireNonNull(variant, "variant"), controlStyle, elevated, segmentMetrics,
                size, leadingIcon, trailingAccessibleName);
    }

    /// Returns a copy setting surface treatment.
    public SplitButton controlStyle(ControlStyle style) {
        return new SplitButton(modifiers, label, onPrimaryAction, menuItems, menuContent, expandedSignal,
                onExpandedChange, checkedSignal, onCheckedChange, content, variant,
                Objects.requireNonNull(style, "style"), elevated, segmentMetrics, size, leadingIcon, trailingAccessibleName);
    }

    /// Returns a copy enabling or disabling elevated surface styling.
    public SplitButton elevated(boolean value) {
        return new SplitButton(modifiers, label, onPrimaryAction, menuItems, menuContent, expandedSignal,
                onExpandedChange, checkedSignal, onCheckedChange, content, variant, controlStyle,
                value, segmentMetrics, size, leadingIcon, trailingAccessibleName);
    }

    /// Returns a copy setting explicit segment metrics overriding {@link ControlSize} defaults.
    public SplitButton segmentMetrics(@Nullable SplitButtonWidget.SegmentMetrics metrics) {
        return new SplitButton(modifiers, label, onPrimaryAction, menuItems, menuContent, expandedSignal,
                onExpandedChange, checkedSignal, onCheckedChange, content, variant, controlStyle,
                elevated, metrics, size, leadingIcon, trailingAccessibleName);
    }

    /// Returns a copy setting density-relative size tier.
    public SplitButton size(ControlSize size) {
        return new SplitButton(modifiers, label, onPrimaryAction, menuItems, menuContent, expandedSignal,
                onExpandedChange, checkedSignal, onCheckedChange, content, variant, controlStyle,
                elevated, segmentMetrics, Objects.requireNonNull(size, "size"), leadingIcon, trailingAccessibleName);
    }

    /// Returns a copy setting optional leading icon.
    public SplitButton leadingIcon(@Nullable StandardIcon icon) {
        return new SplitButton(modifiers, label, onPrimaryAction, menuItems, menuContent, expandedSignal,
                onExpandedChange, checkedSignal, onCheckedChange, content, variant, controlStyle,
                elevated, segmentMetrics, size, icon, trailingAccessibleName);
    }

    /// Returns a copy setting the trailing trigger's accessible name.
    public SplitButton trailingAccessibleName(String name) {
        return new SplitButton(modifiers, label, onPrimaryAction, menuItems, menuContent, expandedSignal,
                onExpandedChange, checkedSignal, onCheckedChange, content, variant, controlStyle,
                elevated, segmentMetrics, size, leadingIcon, Objects.requireNonNull(name, "name"));
    }

    @Override
    protected Widget createWidget() {
        SplitButtonWidget widget = expandedSignal != null
                ? SplitButtonWidget.controlled(expandedSignal, Objects.requireNonNull(onExpandedChange),
                        label, onPrimaryAction, menuItems)
                : SplitButtonWidget.of(label, onPrimaryAction, menuItems);
        if (menuContent != null) {
            var supplier = menuContent;
            widget.customMenuContent(supplier::get);
        }
        if (checkedSignal != null && onCheckedChange != null) {
            widget.checked(checkedSignal, onCheckedChange);
        }
        if (content != null) widget.content(content.materialize());
        if (variant != null) widget.variant(variant);
        if (controlStyle != null) widget.controlStyle(controlStyle);
        if (elevated) widget.elevated(true);
        if (segmentMetrics != null) widget.segmentMetrics(segmentMetrics);
        if (size != null) widget.size(size);
        if (leadingIcon != null) widget.leadingIcon(leadingIcon);
        widget.trailingAccessibleName(trailingAccessibleName);
        return widget;
    }
}
