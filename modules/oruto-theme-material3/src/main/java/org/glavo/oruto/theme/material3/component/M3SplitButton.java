package org.glavo.oruto.theme.material3.component;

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
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.SplitButton;
import org.glavo.oruto.widgets.SplitButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Thin Material Design 3 Expressive preset factory delegating to {@link SplitButton} and {@link SplitButtonWidget}.
@NotNullByDefault
public final class M3SplitButton extends AbstractWidgetSpec<M3SplitButton> {
    /// Primary segment label.
    private final String label;
    /// Primary action callback.
    private final Runnable onPrimaryAction;
    /// Dropdown menu items.
    private final @Unmodifiable List<MenuItem> menuItems;
    /// Optional custom dropdown menu content spec.
    private final @Nullable Supplier<WidgetSpec> customMenuContent;
    /// Optional controlled menu open signal.
    private final @Nullable ReadableBooleanSignal expanded;
    /// Optional controlled menu open state handler.
    private final @Nullable Consumer<Boolean> onExpandedChange;
    /// Visual emphasis variant.
    private final M3SplitButtonVariant variant;
    /// M3 Expressive size tier.
    private final M3SplitButtonSize buttonSize;
    /// Optional leading icon glyph.
    private final @Nullable StandardIcon leadingIcon;
    /// Accessible name for the trailing dropdown trigger.
    private final String trailingName;

    private M3SplitButton(WidgetModifiers modifiers, String label, Runnable onPrimaryAction,
                          @Unmodifiable List<MenuItem> menuItems,
                          @Nullable Supplier<WidgetSpec> customMenuContent,
                          @Nullable ReadableBooleanSignal expanded,
                          @Nullable Consumer<Boolean> onExpandedChange,
                          M3SplitButtonVariant variant, M3SplitButtonSize buttonSize,
                          @Nullable StandardIcon leadingIcon, String trailingName) {
        super(modifiers);
        this.label = Objects.requireNonNull(label, "label");
        this.onPrimaryAction = Objects.requireNonNull(onPrimaryAction, "onPrimaryAction");
        this.menuItems = menuItems;
        this.customMenuContent = customMenuContent;
        this.expanded = expanded;
        this.onExpandedChange = onExpandedChange;
        this.variant = Objects.requireNonNull(variant, "variant");
        this.buttonSize = Objects.requireNonNull(buttonSize, "buttonSize");
        this.leadingIcon = leadingIcon;
        this.trailingName = Objects.requireNonNull(trailingName, "trailingName");
    }

    /// Creates a filled medium split button spec.
    public static M3SplitButton of(String label, Runnable onPrimaryAction, List<MenuItem> menuItems) {
        return new M3SplitButton(WidgetModifiers.EMPTY, label, onPrimaryAction,
                List.copyOf(Objects.requireNonNull(menuItems, "menuItems")), null, null, null,
                M3SplitButtonVariant.FILLED, M3SplitButtonSize.MEDIUM, null, "More options");
    }

    /// Creates a filled medium split button spec with a leading icon.
    public static M3SplitButton of(StandardIcon icon, String label, Runnable onPrimaryAction,
                                   List<MenuItem> menuItems) {
        return of(label, onPrimaryAction, menuItems).leadingIcon(Objects.requireNonNull(icon, "icon"));
    }

    /// Creates a split button spec with externally controlled dropdown state.
    public static M3SplitButton controlled(ReadableBooleanSignal expanded, Consumer<Boolean> onExpandedChange,
                                           String label, Runnable onPrimaryAction, List<MenuItem> menuItems) {
        return new M3SplitButton(WidgetModifiers.EMPTY, label, onPrimaryAction,
                List.copyOf(Objects.requireNonNull(menuItems, "menuItems")), null,
                Objects.requireNonNull(expanded, "expanded"),
                Objects.requireNonNull(onExpandedChange, "onExpandedChange"),
                M3SplitButtonVariant.FILLED, M3SplitButtonSize.MEDIUM, null, "More options");
    }

    /// Returns a copy selecting the visual emphasis variant.
    public M3SplitButton variant(M3SplitButtonVariant value) {
        return new M3SplitButton(modifiers, label, onPrimaryAction, menuItems, customMenuContent,
                expanded, onExpandedChange, Objects.requireNonNull(value, "value"), buttonSize, leadingIcon, trailingName);
    }

    /// Returns a copy selecting the M3 Expressive size tier.
    public M3SplitButton size(M3SplitButtonSize value) {
        return new M3SplitButton(modifiers, label, onPrimaryAction, menuItems, customMenuContent,
                expanded, onExpandedChange, variant, Objects.requireNonNull(value, "value"), leadingIcon, trailingName);
    }

    /// Returns a copy setting the optional leading icon glyph.
    public M3SplitButton leadingIcon(@Nullable StandardIcon icon) {
        return new M3SplitButton(modifiers, label, onPrimaryAction, menuItems, customMenuContent,
                expanded, onExpandedChange, variant, buttonSize, icon, trailingName);
    }

    /// Returns a copy supplying custom dropdown content.
    public M3SplitButton menuContent(@Nullable Supplier<WidgetSpec> content) {
        return new M3SplitButton(modifiers, label, onPrimaryAction, menuItems, content,
                expanded, onExpandedChange, variant, buttonSize, leadingIcon, trailingName);
    }

    /// Returns a copy setting the trailing dropdown segment's accessible name.
    public M3SplitButton trailingAccessibleName(String name) {
        return new M3SplitButton(modifiers, label, onPrimaryAction, menuItems, customMenuContent,
                expanded, onExpandedChange, variant, buttonSize, leadingIcon, Objects.requireNonNull(name, "name"));
    }

    @Override
    protected M3SplitButton withModifiers(WidgetModifiers next) {
        return new M3SplitButton(next, label, onPrimaryAction, menuItems, customMenuContent,
                expanded, onExpandedChange, variant, buttonSize, leadingIcon, trailingName);
    }

    @Override
    protected Widget createWidget() {
        SplitButton spec = expanded != null && onExpandedChange != null
                ? SplitButton.controlled(expanded, onExpandedChange, label, onPrimaryAction, menuItems)
                : SplitButton.of(label, onPrimaryAction, menuItems);
        switch (variant) {
            case FILLED -> spec = spec.variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL);
            case TONAL -> spec = spec.variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.FILL);
            case ELEVATED -> spec = spec.variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.FILL).elevated(true);
            case OUTLINED -> spec = spec.variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.OUTLINE);
        }
        ControlSize mappedSize = switch (buttonSize) {
            case EXTRA_SMALL, SMALL -> ControlSize.S;
            case MEDIUM -> ControlSize.M;
            case LARGE -> ControlSize.L;
            case EXTRA_LARGE -> ControlSize.XL;
        };
        spec = spec.size(mappedSize)
                .segmentMetrics(new SplitButtonWidget.SegmentMetrics(
                        buttonSize.height, buttonSize.outerPadding, buttonSize.innerRadius,
                        buttonSize.iconSize, buttonSize.fontSize))
                .leadingIcon(leadingIcon)
                .trailingAccessibleName(trailingName);
        if (customMenuContent != null) {
            spec = spec.menuContent(customMenuContent);
        }
        return spec.materialize();
    }
}
