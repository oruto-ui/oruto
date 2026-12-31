package org.glavo.oruto.example.gallery;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.toast.ToastRequest;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.RangeSlider;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.Wrap;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.Accordion;
import org.glavo.oruto.widgets.AccordionItem;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Autocomplete;
import org.glavo.oruto.widgets.AutocompleteOption;
import org.glavo.oruto.widgets.Avatar;
import org.glavo.oruto.widgets.AvatarGroup;
import org.glavo.oruto.widgets.AvatarShape;
import org.glavo.oruto.widgets.AvatarStatus;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.BadgeVariant;
import org.glavo.oruto.widgets.Breadcrumb;
import org.glavo.oruto.widgets.BreadcrumbItem;
import org.glavo.oruto.widgets.ButtonBar;
import org.glavo.oruto.widgets.ButtonBarItem;
import org.glavo.oruto.widgets.ButtonMatrix;
import org.glavo.oruto.widgets.ButtonMatrixCell;
import org.glavo.oruto.widgets.ButtonMatrixRow;
import org.glavo.oruto.widgets.ButtonMatrixSelectionMode;
import org.glavo.oruto.widgets.ButtonMatrixStyle;
import org.glavo.oruto.widgets.Calendar;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.Checkbox;
import org.glavo.oruto.widgets.ColorFormat;
import org.glavo.oruto.widgets.ColorPicker;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.CommandBar;
import org.glavo.oruto.widgets.CommandBarFlyout;
import org.glavo.oruto.widgets.CommandBarItem;
import org.glavo.oruto.widgets.CommandBarLabelPosition;
import org.glavo.oruto.widgets.ContextMenu;
import org.glavo.oruto.widgets.ControllerGlyph;
import org.glavo.oruto.widgets.DatePicker;
import org.glavo.oruto.widgets.DateRange;
import org.glavo.oruto.widgets.Dialog;
import org.glavo.oruto.widgets.DialogAction;
import org.glavo.oruto.widgets.Disclosure;
import org.glavo.oruto.widgets.Divider;
import org.glavo.oruto.widgets.Drawer;
import org.glavo.oruto.widgets.DrawerSide;
import org.glavo.oruto.widgets.EmptyState;
import org.glavo.oruto.widgets.FormField;
import org.glavo.oruto.widgets.GamepadPromptBar;
import org.glavo.oruto.widgets.IconButton;
import org.glavo.oruto.widgets.IconButtonShape;
import org.glavo.oruto.widgets.InlineAlert;
import org.glavo.oruto.widgets.InspectorPane;
import org.glavo.oruto.widgets.ListDetailPane;
import org.glavo.oruto.widgets.Menu;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.Modal;
import org.glavo.oruto.widgets.NavigationPath;
import org.glavo.oruto.widgets.NavigationStack;
import org.glavo.oruto.widgets.NumberField;
import org.glavo.oruto.widgets.NumericRollDirection;
import org.glavo.oruto.widgets.NumericText;
import org.glavo.oruto.widgets.PasswordField;
import org.glavo.oruto.widgets.Popover;
import org.glavo.oruto.widgets.PopoverPlacement;
import org.glavo.oruto.widgets.PresentationDetent;
import org.glavo.oruto.widgets.ProgressBar;
import org.glavo.oruto.widgets.RadioGroup;
import org.glavo.oruto.widgets.RadioOption;
import org.glavo.oruto.widgets.SearchField;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentSizing;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.Sheet;
import org.glavo.oruto.widgets.Skeleton;
import org.glavo.oruto.widgets.Slider;
import org.glavo.oruto.widgets.Spinner;
import org.glavo.oruto.widgets.SplitOrientation;
import org.glavo.oruto.widgets.SplitPane;
import org.glavo.oruto.widgets.SplitPaneItem;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.Tabs;
import org.glavo.oruto.widgets.Tag;
import org.glavo.oruto.widgets.TagGroup;
import org.glavo.oruto.widgets.TeachingTip;
import org.glavo.oruto.widgets.TeachingTipController;
import org.glavo.oruto.widgets.TextField;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.Tooltip;
import org.glavo.oruto.widgets.TooltipPlacement;
import org.glavo.oruto.widgets.TypedDialog;
import org.glavo.oruto.widgets.TypedDialogController;
import org.glavo.oruto.widgets.editor.TextArea;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.osk.OSKKeyboard;
import org.glavo.oruto.widgets.osk.OSKLayouts;
import org.glavo.oruto.example.gallery.WidgetCatalogRegistry.CatalogPreviewContext;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure subtree-theme-aware card and detail preview builders for all 54 universal Oruto controls.
@NotNullByDefault
final class WidgetCatalogPreviews {
    /// Sample routes used inside the embedded NavigationStack preview.
    private sealed interface DemoRoute {
        /// Detail screen pushed from the stack root.
        record Detail(String title, int depth) implements DemoRoute {}
    }

    /// Three-way choice emitted by the TypedDialog preview.
    private enum SaveChoice {
        /// Persist pending changes.
        SAVE,
        /// Discard pending changes.
        DISCARD
    }

    /// Utility container only.
    private WidgetCatalogPreviews() {}

    /// Creates a subtle theme-aware section heading reading from {@code Theme.from(widget.environment())}.
    static WidgetSpec caption(String text) {
        return () -> {
            var t = Text.of(text).fontSize(11f).fontWeight(700f).maxLines(1).materialize();
            t.style(s -> s.bind(StyleKey.FOREGROUND, () -> Theme.from(t.environment()).palette().textSecondary()));
            return t;
        };
    }

    /// Creates a primary-ink label reading from the enclosing {@code ThemeScope}.
    static WidgetSpec envText(String text, float size, float weight) {
        return () -> {
            var t = Text.of(text).fontSize(size).fontWeight(weight).materialize();
            t.style(s -> s.bind(StyleKey.FOREGROUND, () -> Theme.from(t.environment()).palette().textPrimary()));
            return t;
        };
    }

    /// Creates a reactive primary-ink label reading from the enclosing {@code ThemeScope}.
    static WidgetSpec envText(ReadableSignal<String> text, float size, float weight) {
        return () -> {
            var t = Text.of(text).fontSize(size).fontWeight(weight).materialize();
            t.style(s -> s.bind(StyleKey.FOREGROUND, () -> Theme.from(t.environment()).palette().textPrimary()));
            return t;
        };
    }

    /// Creates a secondary-ink description reading from the enclosing {@code ThemeScope}.
    static WidgetSpec mutedText(String text) {
        return () -> {
            var t = Text.of(text).fontSize(12f).fontWeight(400f).materialize();
            t.style(s -> s.bind(StyleKey.FOREGROUND, () -> Theme.from(t.environment()).palette().textSecondary()));
            return t;
        };
    }

    /// Creates a subtle bordered container reading surface and border colors from the enclosing {@code ThemeScope}.
    static WidgetSpec frame(WidgetSpec content) {
        return () -> {
            var box = Box.of(content).padding(12f, 10f).cornerRadius(8f)
                    .styleConfigurer(s -> s.borderWidth(1f)).materialize();
            box.style(s -> s
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(box.environment()).palette().surfaceSubtle()))
                    .bind(StyleKey.BORDER_COLOR, () -> Theme.from(box.environment()).palette().borderSubtle()));
            return box;
        };
    }

    /// Creates a vertical column with consistent preview spacing.
    static Flex col(WidgetSpec... children) {
        return Flex.block(children).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Creates a wrapping horizontal row for control variants.
    static Wrap wrapRow(WidgetSpec... children) {
        return Wrap.of(children).spacing(8f).runSpacing(8f).crossAxisAlignment(CrossAxisAlignment.CENTER);
    }

    /// Wraps {@code child} in {@link Environment#REDUCED_MOTION} when {@code animate} is {@code false}.
    static WidgetSpec motionGated(ReadableBooleanSignal animate, Supplier<WidgetSpec> child) {
        return Switch.of(Signal.computed(animate::get), active -> active
                ? child.get()
                : EnvironmentScope.with(Environment.REDUCED_MOTION, true, child.get()));
    }

    // =========================================================================
    // ACTIONS (7)
    // =========================================================================

    /// Card preview for ActionButton.
    static WidgetSpec actionButtonCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                ActionButton.of("Accent", () -> ctx.onEvent().accept("ActionButton: Accent"))
                        .variant(ControlVariant.ACCENT).disabled(ctx.disabled()),
                ActionButton.of("Primary", () -> ctx.onEvent().accept("ActionButton: Primary"))
                        .variant(ControlVariant.PRIMARY).disabled(ctx.disabled()),
                ActionButton.of("Outline", () -> ctx.onEvent().accept("ActionButton: Outline"))
                        .controlStyle(ControlStyle.OUTLINE).disabled(ctx.disabled()),
                ActionButton.of("Quiet", () -> ctx.onEvent().accept("ActionButton: Quiet"))
                        .controlStyle(ControlStyle.QUIET).disabled(ctx.disabled()));
    }

    /// Detail matrix for ActionButton across variants, styles, sizes, and icons.
    static WidgetSpec actionButtonDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Variants & Styles"),
                wrapRow(
                        ActionButton.of("Accent Fill", () -> ctx.onEvent().accept("Accent Fill"))
                                .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL).disabled(ctx.disabled()),
                        ActionButton.of("Primary Fill", () -> ctx.onEvent().accept("Primary Fill"))
                                .variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.FILL).disabled(ctx.disabled()),
                        ActionButton.of("Secondary Fill", () -> ctx.onEvent().accept("Secondary Fill"))
                                .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.FILL).disabled(ctx.disabled()),
                        ActionButton.of("Negative", () -> ctx.onEvent().accept("Negative"))
                                .variant(ControlVariant.NEGATIVE).controlStyle(ControlStyle.FILL).disabled(ctx.disabled()),
                        ActionButton.of("Outline", () -> ctx.onEvent().accept("Outline"))
                                .controlStyle(ControlStyle.OUTLINE).disabled(ctx.disabled()),
                        ActionButton.of("Quiet", () -> ctx.onEvent().accept("Quiet"))
                                .controlStyle(ControlStyle.QUIET).disabled(ctx.disabled())),
                caption("Sizes"),
                wrapRow(
                        ActionButton.of("Small", () -> ctx.onEvent().accept("Small"))
                                .size(ControlSize.S).variant(ControlVariant.ACCENT).disabled(ctx.disabled()),
                        ActionButton.of("Medium", () -> ctx.onEvent().accept("Medium"))
                                .size(ControlSize.M).variant(ControlVariant.ACCENT).disabled(ctx.disabled()),
                        ActionButton.of("Large", () -> ctx.onEvent().accept("Large"))
                                .size(ControlSize.L).variant(ControlVariant.ACCENT).disabled(ctx.disabled())),
                caption("Icons & Static Disabled"),
                wrapRow(
                        ActionButton.of("Add Item", () -> ctx.onEvent().accept("Add Item"))
                                .leadingIcon(StandardIcon.PLUS).variant(ControlVariant.PRIMARY).disabled(ctx.disabled()),
                        ActionButton.of("Disabled", () -> {}).variant(ControlVariant.ACCENT).disabled(true)));
    }

    /// Card preview for IconButton.
    static WidgetSpec iconButtonCard(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.ofBoolean(true);
        return wrapRow(
                IconButton.of(StandardIcon.PLUS, "Add", () -> ctx.onEvent().accept("IconButton: Add"))
                        .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL).shape(IconButtonShape.CIRCLE)
                        .disabled(ctx.disabled()),
                IconButton.of(StandardIcon.SEARCH, "Search", () -> ctx.onEvent().accept("IconButton: Search"))
                        .controlStyle(ControlStyle.OUTLINE).shape(IconButtonShape.ROUNDED).disabled(ctx.disabled()),
                IconButton.of(StandardIcon.CHECK, "Toggle", () -> {
                    boolean next = !selected.peek();
                    selected.set(next);
                    ctx.onEvent().accept("IconButton selected=" + next);
                }).selected(selected).controlStyle(ControlStyle.QUIET).disabled(ctx.disabled()));
    }

    /// Detail preview for IconButton shapes, variants, sizes, and badge counts.
    static WidgetSpec iconButtonDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.ofBoolean(false);
        return col(
                caption("Shapes & Styles"),
                wrapRow(
                        IconButton.of(StandardIcon.PLUS, "Circle fill", () -> ctx.onEvent().accept("Circle fill"))
                                .shape(IconButtonShape.CIRCLE).controlStyle(ControlStyle.FILL).variant(ControlVariant.ACCENT)
                                .disabled(ctx.disabled()),
                        IconButton.of(StandardIcon.PLUS, "Rounded fill", () -> ctx.onEvent().accept("Rounded fill"))
                                .shape(IconButtonShape.ROUNDED).controlStyle(ControlStyle.FILL).variant(ControlVariant.PRIMARY)
                                .disabled(ctx.disabled()),
                        IconButton.of(StandardIcon.INFO, "Outline badge", () -> ctx.onEvent().accept("Badge clicked"))
                                .shape(IconButtonShape.CIRCLE).controlStyle(ControlStyle.OUTLINE)
                                .badgeCount(Signal.ofInt(5), Tone.NEGATIVE).disabled(ctx.disabled()),
                        IconButton.of(StandardIcon.CHECK, "Selected toggle", () -> selected.set(!selected.peek()))
                                .selected(selected).controlStyle(ControlStyle.OUTLINE).disabled(ctx.disabled())),
                caption("Sizes (S / M / L)"),
                wrapRow(
                        IconButton.of(StandardIcon.SEARCH, "Small", () -> {})
                                .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).disabled(ctx.disabled()),
                        IconButton.of(StandardIcon.SEARCH, "Medium", () -> {})
                                .size(ControlSize.M).controlStyle(ControlStyle.OUTLINE).disabled(ctx.disabled()),
                        IconButton.of(StandardIcon.SEARCH, "Large", () -> {})
                                .size(ControlSize.L).controlStyle(ControlStyle.OUTLINE).disabled(ctx.disabled())));
    }

    /// Card preview for SegmentedControl.
    static WidgetSpec segmentedControlCard(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.of("week");
        return SegmentedControl.controlled(List.of(
                        SegmentOption.of("day", "Day"),
                        SegmentOption.of("week", "Week"),
                        SegmentOption.of("month", "Month")),
                selected, v -> {
                    selected.set(v);
                    ctx.onEvent().accept("SegmentedControl: " + v);
                }).disabled(ctx.disabled());
    }

    /// Detail preview for SegmentedControl sizing policies and sizes.
    static WidgetSpec segmentedControlDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var mode = Signal.of("auto");
        var options = List.of(
                SegmentOption.of("s", "Go"),
                SegmentOption.of("m", "Overview"),
                SegmentOption.of("l", "Configuration"));
        var val = Signal.of("m");
        return col(
                caption("Sizing: AUTO / EQUAL / PROPORTIONAL"),
                SegmentedControl.controlled(List.of(
                                SegmentOption.of("auto", "Auto"),
                                SegmentOption.of("equal", "Equal"),
                                SegmentOption.of("prop", "Proportional")),
                        mode, mode::set).size(ControlSize.S).disabled(ctx.disabled()),
                Switch.of(mode, s -> {
                    var sizing = switch (s) {
                        case "equal" -> SegmentSizing.EQUAL;
                        case "prop" -> SegmentSizing.PROPORTIONAL;
                        default -> SegmentSizing.AUTO;
                    };
                    return SegmentedControl.controlled(options, val, v -> {
                        val.set(v);
                        ctx.onEvent().accept("Segment (" + sizing + "): " + v);
                    }).sizing(sizing).fullWidth(true).disabled(ctx.disabled());
                }));
    }

    /// Card preview for ButtonMatrix.
    static WidgetSpec buttonMatrixCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ButtonMatrix.of(
                        ButtonMatrixRow.labels("1", "2", "3"),
                        ButtonMatrixRow.labels("4", "5", "6"))
                .style(ButtonMatrixStyle.CONNECTED)
                .size(ControlSize.S)
                .onActivate(id -> ctx.onEvent().accept("Matrix: " + id))
                .disabled(ctx.disabled());
    }

    /// Detail preview for ButtonMatrix separated, connected, and multi-select toggles.
    static WidgetSpec buttonMatrixDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var active = Signal.of(Set.of("b", "i"));
        return col(
                caption("Connected Multi-Select Formatting Strip"),
                ButtonMatrix.of(ButtonMatrixRow.of(
                                ButtonMatrixCell.of("b", "B").checkable(true),
                                ButtonMatrixCell.of("i", "I").checkable(true),
                                ButtonMatrixCell.of("u", "U").checkable(true),
                                ButtonMatrixCell.of("s", "S").checkable(true)))
                        .style(ButtonMatrixStyle.CONNECTED)
                        .selectionMode(ButtonMatrixSelectionMode.MULTIPLE)
                        .checkedIds(active, next -> {
                            active.set(next);
                            ctx.onEvent().accept("Matrix toggles: " + next);
                        })
                        .disabled(ctx.disabled()),
                caption("Separated Keypad"),
                ButtonMatrix.of(
                                ButtonMatrixRow.labels("7", "8", "9"),
                                ButtonMatrixRow.labels("4", "5", "6"),
                                ButtonMatrixRow.of(
                                        ButtonMatrixCell.of("0", "0").weight(2f),
                                        ButtonMatrixCell.of("eq", "=").variant(ControlVariant.ACCENT)))
                        .style(ButtonMatrixStyle.SEPARATED)
                        .gap(4f)
                        .onActivate(id -> ctx.onEvent().accept("Keypad: " + id))
                        .disabled(ctx.disabled()));
    }

    /// Card preview for ButtonBar.
    static WidgetSpec buttonBarCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ButtonBar.of(
                        ButtonBarItem.destructive("Delete", () -> ctx.onEvent().accept("Role: DESTRUCTIVE")),
                        ButtonBarItem.cancel("Cancel", () -> ctx.onEvent().accept("Role: CANCEL")),
                        ButtonBarItem.primary("Save", () -> ctx.onEvent().accept("Role: PRIMARY")))
                .disabled(ctx.disabled());
    }

    /// Detail preview for ButtonBar showing all ActionRole placements.
    static WidgetSpec buttonBarDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Platform-Ordered Action Roles"),
                frame(ButtonBar.of(
                                ButtonBarItem.help("Help", () -> ctx.onEvent().accept("Role: HELP")),
                                ButtonBarItem.destructive("Reset", () -> ctx.onEvent().accept("Role: DESTRUCTIVE")),
                                ButtonBarItem.secondary("Draft", () -> ctx.onEvent().accept("Role: SECONDARY")),
                                ButtonBarItem.cancel("Cancel", () -> ctx.onEvent().accept("Role: CANCEL")),
                                ButtonBarItem.apply("Apply", () -> ctx.onEvent().accept("Role: APPLY")),
                                ButtonBarItem.primary("OK", () -> ctx.onEvent().accept("Role: PRIMARY")))
                        .disabled(ctx.disabled())));
    }

    /// Card preview for CommandBar.
    static WidgetSpec commandBarCard(CatalogPreviewContext ctx, StudioMessages m) {
        return CommandBar.of(
                        CommandBarItem.of("New", StandardIcon.PLUS, () -> ctx.onEvent().accept("Command: New")),
                        CommandBarItem.of("Save", StandardIcon.CHECK, () -> ctx.onEvent().accept("Command: Save")),
                        CommandBarItem.of("Find", StandardIcon.SEARCH, () -> ctx.onEvent().accept("Command: Find"))
                                .withOverflowOrder(10))
                .disabled(ctx.disabled());
    }

    /// Detail preview for CommandBar label positions and secondary overflow menu.
    static WidgetSpec commandBarDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var pos = Signal.of(CommandBarLabelPosition.BESIDE);
        return col(
                caption("Label Position"),
                SegmentedControl.controlled(List.of(
                                SegmentOption.of(CommandBarLabelPosition.BESIDE, "Beside"),
                                SegmentOption.of(CommandBarLabelPosition.BOTTOM, "Bottom"),
                                SegmentOption.of(CommandBarLabelPosition.COLLAPSED, "Collapsed")),
                        pos, pos::set).size(ControlSize.S),
                Switch.of(pos, p -> frame(CommandBar.of(
                                CommandBarItem.of("Add", StandardIcon.PLUS, () -> ctx.onEvent().accept("Add")),
                                CommandBarItem.of("Commit", StandardIcon.CHECK, () -> ctx.onEvent().accept("Commit")),
                                CommandBarItem.separator(),
                                CommandBarItem.of("Search", StandardIcon.SEARCH, () -> ctx.onEvent().accept("Search")))
                        .secondaryCommands(
                                CommandBarItem.of("Delete", () -> ctx.onEvent().accept("Delete"))
                                        .withRole(ActionRole.DESTRUCTIVE))
                        .labelPosition(p)
                        .disabled(ctx.disabled()))));
    }

    /// Card preview for CommandBarFlyout.
    static WidgetSpec commandBarFlyoutCard(CatalogPreviewContext ctx, StudioMessages m) {
        return CommandBarFlyout.of(
                        CommandBarItem.of("Add", StandardIcon.PLUS, () -> ctx.onEvent().accept("Flyout: Add")),
                        CommandBarItem.of("Check", StandardIcon.CHECK, () -> ctx.onEvent().accept("Flyout: Check")))
                .secondaryCommands(CommandBarItem.of("More info", () -> ctx.onEvent().accept("Flyout: Info")))
                .disabled(ctx.disabled());
    }

    /// Detail preview for CommandBarFlyout.
    static WidgetSpec commandBarFlyoutDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Floating Mini-Toolbar with Expandable Secondary Commands"),
                frame(CommandBarFlyout.of(
                                CommandBarItem.of("New", StandardIcon.PLUS, () -> ctx.onEvent().accept("New")),
                                CommandBarItem.of("Done", StandardIcon.CHECK, () -> ctx.onEvent().accept("Done")),
                                CommandBarItem.of("Find", StandardIcon.SEARCH, () -> ctx.onEvent().accept("Find")))
                        .secondaryCommands(
                                CommandBarItem.of("Inspect", () -> ctx.onEvent().accept("Inspect")),
                                CommandBarItem.separator(),
                                CommandBarItem.of("Remove", () -> ctx.onEvent().accept("Remove"))
                                        .withRole(ActionRole.DESTRUCTIVE))
                        .disabled(ctx.disabled())));
    }

    // =========================================================================
    // INPUTS (9)
    // =========================================================================

    /// Card preview for TextField.
    static WidgetSpec textFieldCard(CatalogPreviewContext ctx, StudioMessages m) {
        var val = Signal.of("Oruto UI");
        return TextField.controlled(val, v -> {
            val.set(v);
            ctx.onEvent().accept("TextField: " + v);
        }).placeholder("Enter text…").clearable(true).disabled(ctx.disabled());
    }

    /// Detail preview for TextField sizes, icons, read-only, and invalid states.
    static WidgetSpec textFieldDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var val = Signal.of("Workspace");
        return col(
                caption("Standard / Icons / Validation / Read-Only"),
                TextField.controlled(val, val::set).leadingIcon(StandardIcon.SEARCH).clearable(true)
                        .placeholder("Search…").disabled(ctx.disabled()),
                TextField.of("Invalid value").invalid(true).trailingIcon(StandardIcon.INFO).disabled(ctx.disabled()),
                TextField.of("Read-only text").readOnly(true).disabled(ctx.disabled()),
                caption("Sizes (S / M / L)"),
                col(
                        TextField.of("Small").size(ControlSize.S).disabled(ctx.disabled()),
                        TextField.of("Medium").size(ControlSize.M).disabled(ctx.disabled()),
                        TextField.of("Large").size(ControlSize.L).disabled(ctx.disabled())));
    }

    /// Card preview for PasswordField.
    static WidgetSpec passwordFieldCard(CatalogPreviewContext ctx, StudioMessages m) {
        var secret = Signal.of("s3cr3t!");
        return PasswordField.controlled(secret, secret::set)
                .placeholder("Password…").disabled(ctx.disabled());
    }

    /// Detail preview for PasswordField.
    static WidgetSpec passwordFieldDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var secret = Signal.of("oruto-token-2027");
        return col(
                caption("Masked Input with Toggleable Reveal"),
                PasswordField.controlled(secret, v -> {
                    secret.set(v);
                    ctx.onEvent().accept("Password length=" + v.length());
                }).placeholder("Enter passphrase…").disabled(ctx.disabled()),
                caption("Invalid State"),
                PasswordField.of("weak").invalid(true).disabled(ctx.disabled()));
    }

    /// Card preview for NumberField.
    static WidgetSpec numberFieldCard(CatalogPreviewContext ctx, StudioMessages m) {
        var num = Signal.ofDouble(128.0);
        return NumberField.controlled(num, v -> {
            num.set(v);
            ctx.onEvent().accept("NumberField: " + v);
        }).range(0, 4096).step(16).suffix(" px").evaluateExpressions(true).disabled(ctx.disabled());
    }

    /// Detail preview for NumberField arithmetic expressions and adaptive step.
    static WidgetSpec numberFieldDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var width = Signal.ofDouble(1920.0);
        var opacity = Signal.ofDouble(85.0);
        return col(
                caption("Expression Evaluation (try typing 1920/2)"),
                NumberField.controlled(width, v -> {
                    width.set(v);
                    ctx.onEvent().accept("Width=" + v);
                }).range(1, 8192).step(10).adaptiveStep(true).evaluateExpressions(true)
                        .suffix(" px").disabled(ctx.disabled()),
                caption("Percentage with Fraction Digits"),
                NumberField.controlled(opacity, opacity::set)
                        .range(0, 100).step(0.5).fractionDigits(1, 2).suffix(" %").disabled(ctx.disabled()));
    }

    /// Card preview for SearchField.
    static WidgetSpec searchFieldCard(CatalogPreviewContext ctx, StudioMessages m) {
        var q = Signal.of("");
        return SearchField.controlled(q, v -> {
            q.set(v);
            ctx.onEvent().accept("Search: " + v);
        }).placeholder("Filter items…").disabled(ctx.disabled());
    }

    /// Detail preview for SearchField across sizes.
    static WidgetSpec searchFieldDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var q = Signal.of("ThemeScope");
        return col(
                SearchField.controlled(q, q::set).size(ControlSize.S).placeholder("Small search…").disabled(ctx.disabled()),
                SearchField.controlled(q, q::set).size(ControlSize.M).placeholder("Medium search…").disabled(ctx.disabled()),
                SearchField.controlled(q, q::set).size(ControlSize.L).placeholder("Large search…").disabled(ctx.disabled()));
    }

    /// Card preview for TextArea.
    static WidgetSpec textAreaCard(CatalogPreviewContext ctx, StudioMessages m) {
        var body = Signal.of("Multi-line editable text inside ThemeScope.");
        return TextArea.controlled(body, body::set)
                .rows(3).placeholder("Write notes…").disabled(ctx.disabled());
    }

    /// Detail preview for TextArea with character counter and auto-resize.
    static WidgetSpec textAreaDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var body = Signal.of("Oruto renders sharp vector text across horizontal, RTL, and vertical scripts.");
        return col(
                caption("Character Counter & Max Length"),
                TextArea.controlled(body, v -> {
                    body.set(v);
                    ctx.onEvent().accept("TextArea chars=" + v.length());
                }).rows(4).maxLength(200).showCharacterCount(true).disabled(ctx.disabled()),
                caption("Read-Only"),
                TextArea.of("Immutable preview text").rows(2).readOnly(true).disabled(ctx.disabled()));
    }

    /// Card preview for Autocomplete.
    static WidgetSpec autocompleteCard(CatalogPreviewContext ctx, StudioMessages m) {
        var items = List.of(
                AutocompleteOption.of("oruto", "Oruto Default"),
                AutocompleteOption.of("s2", "Spectrum 2"),
                AutocompleteOption.of("m3", "Material 3"),
                AutocompleteOption.of("f2", "Fluent 2"));
        return Autocomplete.of(items, "m3").disabled(ctx.disabled());
    }

    /// Detail preview for Autocomplete with grouped suggestions.
    static WidgetSpec autocompleteDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var items = List.of(
                AutocompleteOption.grouped("d3d11", "Direct3D 11", "Windows"),
                AutocompleteOption.grouped("metal", "Metal", "macOS"),
                AutocompleteOption.grouped("vulkan", "Vulkan", "Cross-Platform"),
                AutocompleteOption.grouped("webgpu", "WebGPU", "Web"),
                AutocompleteOption.grouped("cpu", "CPU Rasterizer", "Fallback"));
        var chosen = Signal.of((@Nullable String) "vulkan");
        return col(
                caption("Grouped Suggestions"),
                Autocomplete.controlled(items, chosen, next -> {
                    chosen.set(next);
                    ctx.onEvent().accept("Autocomplete: " + next);
                }).disabled(ctx.disabled()));
    }

    /// Card preview for ComboBox.
    static WidgetSpec comboBoxCard(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.of("Balanced");
        return ComboBox.controlled(List.of("Compact", "Balanced", "Spacious"), v -> v, selected, v -> {
            selected.set(v);
            ctx.onEvent().accept("ComboBox: " + v);
        }).disabled(ctx.disabled());
    }

    /// Detail preview for ComboBox sizes.
    static WidgetSpec comboBoxDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.of("Vulkan");
        var options = List.of("Direct3D 11", "Metal", "Vulkan", "OpenGL", "CPU");
        return col(
                ComboBox.controlled(options, v -> v, selected, selected::set).disabled(ctx.disabled()),
                ComboBox.controlled(options, v -> v, selected, selected::set).disabled(ctx.disabled()),
                ComboBox.controlled(options, v -> v, selected, selected::set).disabled(ctx.disabled()));
    }

    /// Card preview for FormField.
    static WidgetSpec formFieldCard(CatalogPreviewContext ctx, StudioMessages m) {
        return FormField.of("Workspace name", TextField.of("oruto-app").disabled(ctx.disabled()))
                .helperText("Visible in the window titlebar.")
                .required(true);
    }

    /// Detail preview for FormField helper and reactive error states.
    static WidgetSpec formFieldDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var showError = Signal.ofBoolean(false);
        return col(
                ToggleSwitch.controlled("Show validation error", showError, showError::set),
                FormField.of("Package ID", TextField.of("org.glavo.demo").invalid(showError).disabled(ctx.disabled()))
                        .required(true)
                        .description("Lowercase reverse-DNS identifier.")
                        .error(Signal.computed(() -> showError.get() ? "Package ID is already registered." : null)));
    }

    /// Card preview for OSKKeyboard.
    static WidgetSpec oskKeyboardCard(CatalogPreviewContext ctx, StudioMessages m) {
        return mutedText("Embedded QWERTY & Numeric virtual keyboard (open Detail to type).");
    }

    /// Detail preview for OSKKeyboard bound to a live local TextField.
    static WidgetSpec oskKeyboardDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var numeric = Signal.ofBoolean(false);
        return () -> {
            var targetRef = new @Nullable TextInputClient[1];
            WidgetSpec field = () -> {
                var widget = (TextFieldWidget) TextField.of("").placeholder("Tap keys below…")
                        .disabled(ctx.disabled()).materialize();
                targetRef[0] = widget.input();
                return widget;
            };
            var toggle = ToggleSwitch.controlled("Numeric layout", numeric, numeric::set);
            var keyboard = Switch.of(Signal.computed(numeric::get), isNum -> OSKKeyboard.of(() -> targetRef[0])
                    .layout(isNum ? OSKLayouts.numeric() : OSKLayouts.qwerty())
                    .onDismiss(() -> ctx.onEvent().accept("OSK dismiss pressed")));
            return col(field, toggle, frame(keyboard)).materialize();
        };
    }

    // =========================================================================
    // SELECTION (8)
    // =========================================================================

    /// Card preview for Checkbox.
    static WidgetSpec checkboxCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                Checkbox.of("Unchecked", CheckState.UNCHECKED).disabled(ctx.disabled()),
                Checkbox.of("Checked", CheckState.CHECKED).disabled(ctx.disabled()),
                Checkbox.of("Mixed", CheckState.INDETERMINATE).disabled(ctx.disabled()));
    }

    /// Detail preview for Checkbox tri-state interaction.
    static WidgetSpec checkboxDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var a = Signal.ofBoolean(true);
        var b = Signal.ofBoolean(false);
        var parent = Signal.computed(() -> a.get() && b.get() ? CheckState.CHECKED
                : !a.get() && !b.get() ? CheckState.UNCHECKED : CheckState.INDETERMINATE);
        return col(
                Checkbox.controlled("Select all", parent, next -> {
                    boolean checked = next == CheckState.CHECKED;
                    a.set(checked);
                    b.set(checked);
                    ctx.onEvent().accept("Select all=" + checked);
                }).disabled(ctx.disabled()),
                Checkbox.controlled("Hardware acceleration",
                        Signal.computed(() -> a.get() ? CheckState.CHECKED : CheckState.UNCHECKED),
                        next -> a.set(next == CheckState.CHECKED)).disabled(ctx.disabled()),
                Checkbox.controlled("Subpixel LCD text",
                        Signal.computed(() -> b.get() ? CheckState.CHECKED : CheckState.UNCHECKED),
                        next -> b.set(next == CheckState.CHECKED)).disabled(ctx.disabled()));
    }

    /// Card preview for RadioGroup.
    static WidgetSpec radioGroupCard(CatalogPreviewContext ctx, StudioMessages m) {
        return RadioGroup.of(List.of(
                        new RadioOption<>("a", "Standard"),
                        new RadioOption<>("b", "Expressive")), "a")
                .disabled(ctx.disabled());
    }

    /// Detail preview for RadioGroup.
    static WidgetSpec radioGroupDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var choice = Signal.of("auto");
        return col(
                caption("Vertical Radio Group"),
                RadioGroup.controlled(List.of(
                        new RadioOption<>("auto", "Automatic backend"),
                        new RadioOption<>("gpu", "GPU hardware pipeline"),
                        new RadioOption<>("cpu", "Software CPU rasterizer")), choice, v -> {
                    choice.set(v);
                    ctx.onEvent().accept("Radio: " + v);
                }).disabled(ctx.disabled()));
    }

    /// Card preview for ToggleSwitch.
    static WidgetSpec toggleSwitchCard(CatalogPreviewContext ctx, StudioMessages m) {
        var on = Signal.ofBoolean(true);
        var off = Signal.ofBoolean(false);
        return wrapRow(
                ToggleSwitch.controlled("On", on, v -> {
                    on.set(v);
                    ctx.onEvent().accept("Switch On=" + v);
                }).disabled(ctx.disabled()),
                ToggleSwitch.controlled("Off", off, off::set).disabled(ctx.disabled()));
    }

    /// Detail preview for ToggleSwitch sizes.
    static WidgetSpec toggleSwitchDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var state = Signal.ofBoolean(true);
        return col(
                ToggleSwitch.controlled("Default", state, state::set).disabled(ctx.disabled()),
                ToggleSwitch.of("Static on", true).disabled(ctx.disabled()),
                ToggleSwitch.of("Static disabled on", true).disabled(true));
    }

    /// Card preview for Slider.
    static WidgetSpec sliderCard(CatalogPreviewContext ctx, StudioMessages m) {
        var value = Signal.ofDouble(62.0);
        return col(
                Slider.controlled(0, 100, 1, value, v -> {
                    value.set(v);
                    ctx.onEvent().accept("Slider: " + Math.round(v));
                }).disabled(ctx.disabled()),
                envText(Signal.computed(() -> Math.round(value.get()) + "%"), 12f, 600f));
    }

    /// Detail preview for Slider with ticks and value bubble.
    static WidgetSpec sliderDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var continuous = Signal.ofDouble(45.0);
        var stepped = Signal.ofDouble(60.0);
        return col(
                caption("Continuous"),
                Slider.controlled(0, 100, 1, continuous, continuous::set).disabled(ctx.disabled()),
                caption("Stepped with Ticks & Value Bubble"),
                Slider.controlled(0, 100, 20, stepped, v -> {
                    stepped.set(v);
                    ctx.onEvent().accept("Stepped slider: " + Math.round(v));
                }).showTicks(true).showValueBubble(true).disabled(ctx.disabled()));
    }

    /// Card preview for RangeSlider.
    static WidgetSpec rangeSliderCard(CatalogPreviewContext ctx, StudioMessages m) {
        return RangeSlider.of(0, 100, 5, 25, 75).disabled(ctx.disabled());
    }

    /// Detail preview for RangeSlider with live interval readout.
    static WidgetSpec rangeSliderDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var range = Signal.of(new org.glavo.oruto.core.control.RangeSlider.Range(20, 80));
        return col(
                caption("Dual-Thumb Interval"),
                RangeSlider.controlled(0, 100, 5, range, next -> {
                    range.set(next);
                    ctx.onEvent().accept("Range: [" + Math.round(next.lower()) + ", " + Math.round(next.upper()) + "]");
                }).disabled(ctx.disabled()),
                envText(Signal.computed(() -> {
                    var r = range.get();
                    return "Selected interval: [" + Math.round(r.lower()) + ", " + Math.round(r.upper()) + "]";
                }), 12.5f, 500f));
    }

    /// Card preview for Calendar.
    static WidgetSpec calendarCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Calendar.of(LocalDate.of(2026, 12, 25)).showTodayButton(false).disabled(ctx.disabled());
    }

    /// Detail preview for single-date and range Calendar.
    static WidgetSpec calendarDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var date = Signal.of((@Nullable LocalDate) LocalDate.of(2026, 12, 25));
        var range = Signal.of((@Nullable DateRange) new DateRange(
                LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 18)));
        return col(
                caption("Single Date"),
                Calendar.controlled(date, d -> {
                    date.set(d);
                    ctx.onEvent().accept("Calendar: " + d);
                }).showTodayButton(true).disabled(ctx.disabled()),
                caption("Date Range"),
                Calendar.controlledRange(range, r -> {
                    range.set(r);
                    ctx.onEvent().accept("Calendar range: " + r);
                }).disabled(ctx.disabled()));
    }

    /// Card preview for DatePicker.
    static WidgetSpec datePickerCard(CatalogPreviewContext ctx, StudioMessages m) {
        return DatePicker.of(LocalDate.of(2026, 12, 25)).clearable(true).disabled(ctx.disabled());
    }

    /// Detail preview for DatePicker single and range triggers.
    static WidgetSpec datePickerDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var date = Signal.of((@Nullable LocalDate) LocalDate.of(2026, 12, 25));
        var range = Signal.of((@Nullable DateRange) new DateRange(
                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 27)));
        return col(
                caption("Single Date Picker"),
                DatePicker.controlled(date, d -> {
                    date.set(d);
                    ctx.onEvent().accept("DatePicker: " + d);
                }).clearable(true).disabled(ctx.disabled()),
                caption("Date Range Picker"),
                DatePicker.controlledRange(range, r -> {
                    range.set(r);
                    ctx.onEvent().accept("DateRangePicker: " + r);
                }).disabled(ctx.disabled()));
    }

    /// Card preview for ColorPicker.
    static WidgetSpec colorPickerCard(CatalogPreviewContext ctx, StudioMessages m) {
        var color = Signal.of(Color.argb8(0xFF3B82F6));
        return ColorPicker.controlled(color, c -> {
            color.set(c);
            ctx.onEvent().accept("Color: #" + String.format("%06X", c.toARGB8() & 0xFFFFFF));
        }).showAlpha(true).format(ColorFormat.OKLCH).disabled(ctx.disabled());
    }

    /// Detail preview for ColorPicker interactive panel.
    static WidgetSpec colorPickerDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var color = Signal.of(Color.argb8(0xFF6750A4));
        return col(
                caption("Interactive sRGB / OKLCH Picker Panel"),
                ColorPicker.controlledPanel(color, c -> {
                    color.set(c);
                    ctx.onEvent().accept("Color: #" + String.format("%06X", c.toARGB8() & 0xFFFFFF));
                }).showAlpha(true).format(ColorFormat.OKLCH).presets(GalleryState.M3_SEEDS).disabled(ctx.disabled()));
    }

    // =========================================================================
    // NAVIGATION (9)
    // =========================================================================

    /// Card preview for Tabs.
    static WidgetSpec tabsCard(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.of("general");
        return Tabs.controlled(List.of(
                TabItem.of("general", "General", mutedText("General settings content.")),
                TabItem.of("display", "Display", mutedText("Display scale and theme.")),
                TabItem.of("about", "About", mutedText("Oruto UI 1.0."))),
                selected, key -> {
                    selected.set(key);
                    ctx.onEvent().accept("Tab: " + key);
                });
    }

    /// Detail preview for Tabs.
    static WidgetSpec tabsDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.of("overview");
        return frame(Tabs.controlled(List.of(
                TabItem.of("overview", "Overview", Box.of(envText("Overview tab panel.", 13f, 400f)).padding(8f, 12f)),
                TabItem.closable("notes", "Notes", Box.of(envText("Closable tab body.", 13f, 400f)).padding(8f, 12f)),
                TabItem.of("metrics", "Metrics", Box.of(envText("Metrics tab body.", 13f, 400f)).padding(8f, 12f))),
                selected, key -> {
                    selected.set(key);
                    ctx.onEvent().accept("Tab: " + key);
                }));
    }

    /// Card preview for Breadcrumb.
    static WidgetSpec breadcrumbCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Breadcrumb.of(
                BreadcrumbItem.of("Home", () -> ctx.onEvent().accept("Breadcrumb: Home")),
                BreadcrumbItem.of("Catalog", () -> ctx.onEvent().accept("Breadcrumb: Catalog")),
                BreadcrumbItem.current("Button"));
    }

    /// Detail preview for Breadcrumb with overflow truncation.
    static WidgetSpec breadcrumbDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Full Path"),
                Breadcrumb.of(
                        BreadcrumbItem.of("Root", StandardIcon.INFO, () -> ctx.onEvent().accept("Root")),
                        BreadcrumbItem.of("Modules", () -> ctx.onEvent().accept("Modules")),
                        BreadcrumbItem.of("Widgets", () -> ctx.onEvent().accept("Widgets")),
                        BreadcrumbItem.current("Breadcrumb")),
                caption("Collapsed Overflow (maxVisible = 3)"),
                Breadcrumb.of(
                        BreadcrumbItem.of("Root", () -> ctx.onEvent().accept("Root")),
                        BreadcrumbItem.of("A", () -> ctx.onEvent().accept("A")),
                        BreadcrumbItem.of("B", () -> ctx.onEvent().accept("B")),
                        BreadcrumbItem.of("C", () -> ctx.onEvent().accept("C")),
                        BreadcrumbItem.current("Leaf")).maxVisible(3));
    }

    /// Card preview for Accordion.
    static WidgetSpec accordionCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Accordion.of(List.of(
                        AccordionItem.of("a", "Section A", mutedText("Expanded content inside Accordion.")),
                        AccordionItem.of("b", "Section B", mutedText("Collapsed secondary section."))))
                .initiallyExpanded("a");
    }

    /// Detail preview for Accordion with multi-expand support.
    static WidgetSpec accordionDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return Accordion.of(List.of(
                        AccordionItem.of("layout", "Layout", mutedText("Intrinsic measure and constraint rules.")),
                        AccordionItem.of("theme", "Theming", mutedText("Local ThemeScope isolation and skins.")),
                        AccordionItem.of("a11y", "Accessibility", mutedText("Keyboard navigation and semantics."))))
                .allowMultiple(true)
                .initiallyExpanded("layout", "theme");
    }

    /// Card preview for Disclosure.
    static WidgetSpec disclosureCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Disclosure.of("Advanced details", mutedText("Subtree-themed expandable content."))
                .initiallyExpanded(false);
    }

    /// Detail preview for Disclosure.
    static WidgetSpec disclosureDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var expanded = Signal.ofBoolean(true);
        return col(
                Disclosure.controlled(expanded, v -> {
                    expanded.set(v);
                    ctx.onEvent().accept("Disclosure expanded=" + v);
                }, "Diagnostics", () -> mutedText("Detailed diagnostics stay mounted when keepMounted is enabled."))
                        .keepMounted(true)
                        .trailing(Badge.of("Beta", Tone.INFORMATIVE)));
    }

    /// Card preview for Divider.
    static WidgetSpec dividerCard(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                Divider.horizontal(),
                Divider.horizontal().label("OR"),
                Divider.horizontal().inset(24f));
    }

    /// Detail preview for Divider orientations and labels.
    static WidgetSpec dividerDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Horizontal / Labeled / Inset"),
                Divider.horizontal(),
                Divider.horizontal().label("Section Break"),
                Divider.horizontal().inset(32f),
                caption("Vertical"),
                Box.of(Flex.inline(
                        envText("Left", 12.5f, 500f),
                        Divider.vertical(),
                        envText("Right", 12.5f, 500f)).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER))
                        .height(36f));
    }

    /// Card preview for SplitPane.
    static WidgetSpec splitPaneCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Box.of(SplitPane.horizontal(
                        frame(envText("Pane A", 12f, 500f)),
                        frame(envText("Pane B", 12f, 500f))).ratio(0.45f))
                .height(84f);
    }

    /// Detail preview for SplitPane horizontal and vertical.
    static WidgetSpec splitPaneDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Horizontal Draggable Split"),
                Box.of(SplitPane.of(SplitOrientation.HORIZONTAL, List.of(
                        SplitPaneItem.of(frame(envText("Left", 12.5f, 500f))).minExtent(80f),
                        SplitPaneItem.of(frame(envText("Right", 12.5f, 500f))).minExtent(80f)))).height(110f),
                caption("Vertical Draggable Split"),
                Box.of(SplitPane.vertical(
                        frame(envText("Top", 12.5f, 500f)),
                        frame(envText("Bottom", 12.5f, 500f)))).height(140f));
    }

    /// Card preview for ListDetailPane.
    static WidgetSpec listDetailPaneCard(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.of((@Nullable String) "Item 1");
        return Box.of(ListDetailPane.controlled(
                Signal.computedBoolean(() -> selected.get() != null),
                () -> selected.set(null),
                () -> frame(envText("List", 12f, 600f)),
                () -> frame(envText(Signal.computed(() -> "Detail: " + selected.get()), 12f, 400f)))
                .breakpoint(260f).listWidth(96f)).height(96f).clipContent(true);
    }

    /// Detail preview for ListDetailPane.
    static WidgetSpec listDetailPaneDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var items = List.of("Alpha", "Beta", "Gamma");
        var selected = Signal.of((@Nullable String) "Alpha");
        return Box.of(ListDetailPane.controlled(
                Signal.computedBoolean(() -> selected.get() != null),
                () -> selected.set(null),
                () -> frame(col(items.stream().<WidgetSpec>map(name ->
                        ActionButton.of(name, () -> {
                            selected.set(name);
                            ctx.onEvent().accept("Selected: " + name);
                        }).controlStyle(ControlStyle.QUIET)).toArray(WidgetSpec[]::new))),
                () -> frame(col(
                        envText(Signal.computed(() -> "Inspecting " + selected.get()), 14f, 600f),
                        mutedText("Select another item from the leading pane."))))
                .breakpoint(360f).listWidth(140f).resizable(true)).height(190f).clipContent(true);
    }

    /// Card preview for InspectorPane.
    static WidgetSpec inspectorPaneCard(CatalogPreviewContext ctx, StudioMessages m) {
        var open = Signal.ofBoolean(true);
        return Box.of(InspectorPane.controlled(open, open::set,
                () -> frame(envText("Canvas", 12f, 500f)),
                () -> frame(envText("Inspector", 12f, 500f)))
                .breakpoint(260f).inspectorWidth(100f)).height(96f).clipContent(true);
    }

    /// Detail preview for InspectorPane with toggle button.
    static WidgetSpec inspectorPaneDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var open = Signal.ofBoolean(true);
        return col(
                ActionButton.of("Toggle Inspector", () -> open.set(!open.peek())).controlStyle(ControlStyle.OUTLINE),
                Box.of(InspectorPane.controlled(open, open::set,
                        () -> frame(col(envText("Primary Workspace", 13.5f, 600f),
                                mutedText("Resizes cleanly when the inspector opens or collapses."))),
                        () -> frame(col(envText("Properties", 13f, 600f), mutedText("Theme-aware trailing pane."))))
                        .title("Properties").breakpoint(400f).inspectorWidth(180f).resizable(true))
                        .height(170f).clipContent(true));
    }

    /// Card preview for NavigationStack.
    static WidgetSpec navigationStackCard(CatalogPreviewContext ctx, StudioMessages m) {
        var path = NavigationPath.<DemoRoute>empty();
        return Box.of(NavigationStack.of(path,
                () -> frame(Flex.inline(
                        Flex.grow(1f, envText("Root", 12.5f, 600f)),
                        ActionButton.of("Push", () -> path.push(new DemoRoute.Detail("Page 2", 1)))
                                .size(ControlSize.S)).crossAxisAlignment(CrossAxisAlignment.CENTER)),
                route -> frame(Flex.inline(
                        Flex.grow(1f, envText(((DemoRoute.Detail) route).title(), 12.5f, 600f)),
                        ActionButton.of("Pop", path::pop).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE))
                        .crossAxisAlignment(CrossAxisAlignment.CENTER)))).height(76f).clipContent(true);
    }

    /// Detail preview for NavigationStack with push/pop/popToRoot.
    static WidgetSpec navigationStackDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var path = NavigationPath.<DemoRoute>empty();
        return Box.of(NavigationStack.of(path,
                () -> frame(col(
                        envText("Home Route", 14f, 600f),
                        mutedText("Push routes onto the type-safe navigation stack."),
                        ActionButton.of("Open Details", () -> {
                            path.push(new DemoRoute.Detail("Details", 1));
                            ctx.onEvent().accept("Push Details");
                        }))),
                route -> {
                    var detail = (DemoRoute.Detail) route;
                    return frame(col(
                            envText(detail.title() + " (depth " + detail.depth() + ")", 14f, 600f),
                            wrapRow(
                                    ActionButton.of("Push Next", () ->
                                            path.push(new DemoRoute.Detail("Level " + (detail.depth() + 1), detail.depth() + 1))),
                                    ActionButton.of("Pop", path::pop).controlStyle(ControlStyle.OUTLINE),
                                    ActionButton.of("Root", path::popToRoot).controlStyle(ControlStyle.QUIET))));
                })).height(150f).clipContent(true);
    }

    // =========================================================================
    // FEEDBACK (10)
    // =========================================================================

    /// Card preview for Badge.
    static WidgetSpec badgeCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                Badge.of("Neutral", Tone.NEUTRAL),
                Badge.of("Accent", Tone.ACCENT),
                Badge.of("Positive", Tone.POSITIVE),
                Badge.of("Warning", Tone.WARNING),
                Badge.of("Negative", Tone.NEGATIVE),
                Badge.count(42),
                Badge.dot(Tone.POSITIVE));
    }

    /// Detail preview for Badge across every Tone × BadgeVariant.
    static WidgetSpec badgeDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var rows = new java.util.ArrayList<WidgetSpec>();
        for (var variant : BadgeVariant.values()) {
            rows.add(caption(variant.name()));
            var items = new WidgetSpec[Tone.values().length];
            for (int i = 0; i < Tone.values().length; i++) {
                var tone = Tone.values()[i];
                items[i] = Badge.of(tone.name(), tone).variant(variant);
            }
            rows.add(wrapRow(items));
        }
        return col(rows.toArray(WidgetSpec[]::new));
    }

    /// Card preview for Tag / TagGroup.
    static WidgetSpec tagGroupCard(CatalogPreviewContext ctx, StudioMessages m) {
        var active = Signal.of(true);
        return TagGroup.of(
                Tag.of("Filter").selectable(active, active::set),
                Tag.of("Java 25", Tone.ACCENT),
                Tag.of("Removable").removable(() -> ctx.onEvent().accept("Tag removed")));
    }

    /// Detail preview for Tag / TagGroup with restore support.
    static WidgetSpec tagGroupDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var a = Signal.of(true);
        var b = Signal.of(false);
        var removed = Signal.ofBoolean(false);
        return col(
                TagGroup.of(
                        Tag.of("Desktop", Tone.ACCENT).selectable(a, a::set),
                        Tag.of("WebGPU", Tone.INFORMATIVE).selectable(b, b::set),
                        Tag.of("AOT Safe", Tone.POSITIVE).leadingIcon(StandardIcon.CHECK)),
                Switch.of(Signal.computed(removed::get), gone -> gone
                        ? ActionButton.of("Restore tag", () -> removed.set(false)).controlStyle(ControlStyle.QUIET)
                        : Tag.of("Removable chip").removable(() -> {
                            removed.set(true);
                            ctx.onEvent().accept("Removed tag");
                        })));
    }

    /// Card preview for Avatar and AvatarGroup.
    static WidgetSpec avatarCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                Avatar.of("Ada Lovelace").shape(AvatarShape.CIRCLE).status(AvatarStatus.ONLINE),
                Avatar.of("Grace Hopper").shape(AvatarShape.ROUNDED).status(AvatarStatus.BUSY),
                AvatarGroup.of(
                        Avatar.of("Linus"),
                        Avatar.of("Alan"),
                        Avatar.of("Barbara"),
                        Avatar.of("Ken")).maxVisible(3).size(30f));
    }

    /// Detail preview for Avatar shapes, statuses, and sizes.
    static WidgetSpec avatarDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Presence Statuses"),
                wrapRow(
                        Avatar.of("Online").status(AvatarStatus.ONLINE),
                        Avatar.of("Away").status(AvatarStatus.AWAY),
                        Avatar.of("Busy").status(AvatarStatus.BUSY),
                        Avatar.of("Offline").status(AvatarStatus.OFFLINE),
                        Avatar.of("Rounded").shape(AvatarShape.ROUNDED).status(AvatarStatus.ONLINE)),
                caption("Sizes & Group"),
                wrapRow(
                        Avatar.of("S").size(ControlSize.S),
                        Avatar.of("M").size(ControlSize.M),
                        Avatar.of("L").size(ControlSize.L),
                        AvatarGroup.of(
                                Avatar.of("Alice"),
                                Avatar.of("Bob"),
                                Avatar.of("Carol"),
                                Avatar.of("Dave"),
                                Avatar.of("Eve")).maxVisible(3)));
    }

    /// Card preview for ProgressBar.
    static WidgetSpec progressBarCard(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                ProgressBar.of(0.64f),
                motionGated(ctx.animate(), ProgressBar::indeterminate));
    }

    /// Detail preview for determinate and indeterminate ProgressBar.
    static WidgetSpec progressBarDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var value = Signal.ofDouble(55.0);
        return col(
                caption("Interactive Determinate Progress"),
                Slider.controlled(0, 100, 1, value, value::set).disabled(ctx.disabled()),
                ProgressBar.of(Signal.computedFloat(() -> (float) (value.get() / 100.0))),
                caption("Indeterminate (requires Animate toggle)"),
                motionGated(ctx.animate(), ProgressBar::indeterminate));
    }

    /// Card preview for Spinner.
    static WidgetSpec spinnerCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(motionGated(ctx.animate(), Spinner::create));
    }

    /// Detail preview for Spinner gated on Animate.
    static WidgetSpec spinnerDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                mutedText("Continuous rotation stays paused while Animate is off (zero idle cost)."),
                wrapRow(motionGated(ctx.animate(), Spinner::create)));
    }

    /// Card preview for InlineAlert.
    static WidgetSpec inlineAlertCard(CatalogPreviewContext ctx, StudioMessages m) {
        return InlineAlert.of(Tone.INFORMATIVE, "Heads up", "Preview adapts inside ThemeScope.");
    }

    /// Detail preview for InlineAlert across all tones.
    static WidgetSpec inlineAlertDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                InlineAlert.of(Tone.NEUTRAL, "Neutral", "Subtle informational message."),
                InlineAlert.of(Tone.ACCENT, "Accent", "Highlighted product update.")
                        .action("Learn more", () -> ctx.onEvent().accept("InlineAlert action")),
                InlineAlert.of(Tone.POSITIVE, "Success", "Changes saved cleanly."),
                InlineAlert.of(Tone.WARNING, "Warning", "Contrast may vary under custom accents."),
                InlineAlert.of(Tone.NEGATIVE, "Error", "Failed to save configuration.")
                        .dismissible(() -> ctx.onEvent().accept("InlineAlert dismissed")));
    }

    /// Card preview for Skeleton.
    static WidgetSpec skeletonCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Switch.of(Signal.computed(ctx.animate()::get), animated -> col(
                Skeleton.textLine(0.75f).animated(animated),
                Skeleton.rounded(180f, 16f, 6f).animated(animated)));
    }

    /// Detail preview for Skeleton shapes.
    static WidgetSpec skeletonDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return Switch.of(Signal.computed(ctx.animate()::get), animated -> col(
                Flex.inline(
                        Skeleton.circle(40f).animated(animated),
                        Flex.grow(1f, col(
                                Skeleton.textLine(0.6f).animated(animated),
                                Skeleton.textLine(0.9f).animated(animated))))
                        .gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER),
                Skeleton.rect(280f, 64f).animated(animated)));
    }

    /// Card preview for EmptyState.
    static WidgetSpec emptyStateCard(CatalogPreviewContext ctx, StudioMessages m) {
        return EmptyState.of("No results", "Try another search query.")
                .icon(StandardIcon.SEARCH).compact(true);
    }

    /// Detail preview for EmptyState with primary action.
    static WidgetSpec emptyStateDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return EmptyState.of("No documents yet", "Create a new document to populate this workspace.")
                .icon(StandardIcon.PLUS)
                .primaryAction(ActionButton.of("Create Document", () -> ctx.onEvent().accept("EmptyState CTA"))
                        .variant(ControlVariant.ACCENT));
    }

    /// Card preview for NumericText.
    static WidgetSpec numericTextCard(CatalogPreviewContext ctx, StudioMessages m) {
        var count = Signal.ofInt(1248);
        return Flex.inline(
                NumericText.of(count).fontSize(22f),
                ActionButton.of("+1", () -> {
                    count.inc();
                    ctx.onEvent().accept("Count=" + count.peek());
                }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE))
                .gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER);
    }

    /// Detail preview for NumericText roll directions.
    static WidgetSpec numericTextDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var count = Signal.ofInt(4200);
        return col(
                NumericText.of(count, v -> v + " ms").fontSize(28f).rollDirection(NumericRollDirection.AUTO),
                wrapRow(
                        ActionButton.of("-125", () -> count.set(count.peek() - 125)).controlStyle(ControlStyle.OUTLINE),
                        ActionButton.of("+125", () -> count.set(count.peek() + 125)).variant(ControlVariant.ACCENT),
                        ActionButton.of("+1000", () -> count.set(count.peek() + 1000)).controlStyle(ControlStyle.OUTLINE)));
    }

    /// Card preview for GamepadPromptBar & ControllerGlyph.
    static WidgetSpec gamepadPromptBarCard(CatalogPreviewContext ctx, StudioMessages m) {
        return GamepadPromptBar.of(List.of(
                GamepadHint.of(UINavigationAction.CONFIRM, "Select"),
                GamepadHint.of(UINavigationAction.CANCEL, "Back")))
                .autoHideWhenNotGamepad(false);
    }

    /// Detail preview for ControllerGlyph styles across Xbox, PlayStation, and Switch.
    static WidgetSpec gamepadPromptBarDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Controller Glyph Styles"),
                wrapRow(
                        ControllerGlyph.of(UINavigationAction.CONFIRM).styleOverride(ControllerGlyphStyle.XBOX).size(24f),
                        ControllerGlyph.of(UINavigationAction.CONFIRM).styleOverride(ControllerGlyphStyle.PLAYSTATION).size(24f),
                        ControllerGlyph.of(UINavigationAction.CONFIRM).styleOverride(ControllerGlyphStyle.NINTENDO).size(24f),
                        ControllerGlyph.of(UINavigationAction.CANCEL).styleOverride(ControllerGlyphStyle.XBOX).size(24f)),
                caption("Prompt Bar"),
                frame(GamepadPromptBar.of(List.of(
                        GamepadHint.of(UINavigationAction.CONFIRM, "Confirm"),
                        GamepadHint.of(UINavigationAction.CANCEL, "Cancel"),
                        GamepadHint.of(UINavigationAction.PAGE_NEXT, "Next")))
                        .autoHideWhenNotGamepad(false)));
    }

    // =========================================================================
    // OVERLAYS (11)
    // =========================================================================

    /// Card preview for Dialog launched in the active ThemeScope overlay host.
    static WidgetSpec dialogCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ActionButton.of("Open Dialog", () -> openScopedDialog(ctx, ActionRole.DESTRUCTIVE))
                .disabled(ctx.disabled());
    }

    /// Detail preview for Dialog roles.
    static WidgetSpec dialogDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                mutedText("Opens directly inside the preview ThemeScope overlay stack."),
                wrapRow(
                        ActionButton.of("Primary Dialog", () -> openScopedDialog(ctx, ActionRole.PRIMARY))
                                .variant(ControlVariant.ACCENT).disabled(ctx.disabled()),
                        ActionButton.of("Destructive Dialog", () -> openScopedDialog(ctx, ActionRole.DESTRUCTIVE))
                                .variant(ControlVariant.NEGATIVE).disabled(ctx.disabled())));
    }

    /// Helper mounting a confirmation dialog inside the active ThemeScope overlay stack.
    private static void openScopedDialog(CatalogPreviewContext ctx, ActionRole role) {
        var open = Signal.ofBoolean(true);
        ctx.openStageOverlay().accept(Dialog.controlled(open, v -> {
            open.set(v);
            if (!v) ctx.closeStageOverlay().run();
        }, role == ActionRole.DESTRUCTIVE ? "Delete draft?" : "Confirm action",
                mutedText("Inherited local ThemeScope styling applies to the scrim and dialog buttons."))
                .confirmRole(role)
                .actions(role == ActionRole.DESTRUCTIVE ? "Delete" : "Confirm", "Cancel")
                .onConfirm(() -> ctx.onEvent().accept("Dialog confirmed (" + role + ")")));
    }

    /// Card preview for TypedDialog.
    static WidgetSpec typedDialogCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ActionButton.of("Open TypedDialog", () -> openScopedTypedDialog(ctx)).disabled(ctx.disabled());
    }

    /// Detail preview for TypedDialog.
    static WidgetSpec typedDialogDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                mutedText("Resolves a strongly-typed enum result without nested event loops."),
                ActionButton.of("Launch Save Prompt", () -> openScopedTypedDialog(ctx))
                        .variant(ControlVariant.ACCENT).disabled(ctx.disabled()));
    }

    /// Helper mounting a 3-way typed dialog inside the stage overlay stack.
    private static void openScopedTypedDialog(CatalogPreviewContext ctx) {
        var controller = new TypedDialogController<SaveChoice>();
        controller.open().thenAccept(result -> {
            ctx.onEvent().accept("TypedDialog result: " + result.map(Enum::name).orElse("CANCEL"));
            ctx.closeStageOverlay().run();
        });
        ctx.openStageOverlay().accept(TypedDialog.of(controller, "Save changes?",
                mutedText("Choose how to handle unsaved modifications."),
                List.of(
                        DialogAction.of("Save", ActionRole.PRIMARY, SaveChoice.SAVE),
                        DialogAction.of("Don't Save", ActionRole.DESTRUCTIVE, SaveChoice.DISCARD),
                        DialogAction.cancel("Cancel"))));
    }

    /// Card preview for Modal.
    static WidgetSpec modalCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ActionButton.of("Open Modal", () -> openScopedModal(ctx, true)).disabled(ctx.disabled());
    }

    /// Detail preview for framed and unframed Modal.
    static WidgetSpec modalDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                ActionButton.of("Framed Modal", () -> openScopedModal(ctx, true)).disabled(ctx.disabled()),
                ActionButton.of("Unframed Modal", () -> openScopedModal(ctx, false))
                        .controlStyle(ControlStyle.OUTLINE).disabled(ctx.disabled()));
    }

    /// Helper mounting a modal inside the stage overlay stack.
    private static void openScopedModal(CatalogPreviewContext ctx, boolean framed) {
        var open = Signal.ofBoolean(true);
        ctx.openStageOverlay().accept(Modal.controlled(open, v -> {
            open.set(v);
            if (!v) ctx.closeStageOverlay().run();
        }, () -> Box.of(col(
                envText(framed ? "Framed Modal" : "Unframed Modal", 15f, 600f),
                mutedText("Press Escape or click Close to dismiss."),
                ActionButton.of("Close", () -> {
                    open.set(false);
                    ctx.closeStageOverlay().run();
                }))).padding(16f, 14f))
                .title(framed ? "Modal Preview" : "")
                .framed(framed)
                .maxWidth(360f));
    }

    /// Card preview for Drawer.
    static WidgetSpec drawerCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ActionButton.of("Open Drawer", () -> openScopedDrawer(ctx, DrawerSide.END)).disabled(ctx.disabled());
    }

    /// Detail preview for start/end Drawer.
    static WidgetSpec drawerDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                ActionButton.of("Start Drawer", () -> openScopedDrawer(ctx, DrawerSide.START)).disabled(ctx.disabled()),
                ActionButton.of("End Drawer", () -> openScopedDrawer(ctx, DrawerSide.END))
                        .controlStyle(ControlStyle.OUTLINE).disabled(ctx.disabled()));
    }

    /// Helper mounting a drawer inside the stage overlay stack.
    private static void openScopedDrawer(CatalogPreviewContext ctx, DrawerSide side) {
        var open = Signal.ofBoolean(true);
        ctx.openStageOverlay().accept(Drawer.controlled(open, v -> {
            open.set(v);
            if (!v) ctx.closeStageOverlay().run();
        }, side.name() + " Drawer", () -> Box.of(col(
                mutedText("Drawer anchored inside the local ThemeScope."),
                ActionButton.of("Close Drawer", () -> {
                    open.set(false);
                    ctx.closeStageOverlay().run();
                }))).padding(14f, 14f)).side(side).extent(260f));
    }

    /// Card preview for Sheet.
    static WidgetSpec sheetCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ActionButton.of("Open Sheet", () -> openScopedSheet(ctx)).disabled(ctx.disabled());
    }

    /// Detail preview for multi-detent Sheet.
    static WidgetSpec sheetDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                mutedText("Supports drag handle, spring detents, and Escape dismissal inside ThemeScope."),
                ActionButton.of("Present Multi-Detent Sheet", () -> openScopedSheet(ctx))
                        .variant(ControlVariant.ACCENT).disabled(ctx.disabled()));
    }

    /// Helper mounting a multi-detent sheet inside the stage overlay stack.
    private static void openScopedSheet(CatalogPreviewContext ctx) {
        var detent = Signal.of((@Nullable PresentationDetent) PresentationDetent.MEDIUM);
        ctx.openStageOverlay().accept(Sheet.controlled(detent, next -> {
            detent.set(next);
            if (next == null) ctx.closeStageOverlay().run();
        }, Box.of(col(
                envText("Presentation Sheet", 16f, 600f),
                mutedText("Drag the handle or switch detents."),
                ActionButton.of("Dismiss", () -> {
                    detent.set(null);
                    ctx.closeStageOverlay().run();
                }))).padding(18f, 16f))
                .detents(PresentationDetent.MEDIUM, PresentationDetent.LARGE));
    }

    /// Card preview for Popover.
    static WidgetSpec popoverCard(CatalogPreviewContext ctx, StudioMessages m) {
        var open = Signal.ofBoolean(false);
        return Popover.controlled(open, open::set,
                ActionButton.of("Popover", () -> open.set(!open.peek())).disabled(ctx.disabled()),
                () -> Box.of(col(
                        envText("Anchored Popover", 13f, 600f),
                        mutedText("Inherits local ThemeScope."))).padding(12f, 10f));
    }

    /// Detail preview for Popover placement.
    static WidgetSpec popoverDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var open = Signal.ofBoolean(false);
        return wrapRow(Popover.controlled(open, open::set,
                ActionButton.of("Toggle Popover", () -> open.set(!open.peek()))
                        .variant(ControlVariant.ACCENT).disabled(ctx.disabled()),
                () -> Box.of(col(
                        envText("Interactive Popover", 13.5f, 600f),
                        ToggleSwitch.of("Remember choice", true),
                        ActionButton.of("Done", () -> open.set(false)).size(ControlSize.S)))
                        .padding(14f, 12f)).placement(PopoverPlacement.BOTTOM_START));
    }

    /// Card preview for ContextMenu.
    static WidgetSpec contextMenuCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ContextMenu.of(
                frame(envText("Right-click me", 12.5f, 500f)),
                List.of(
                        MenuItem.of("Copy", () -> ctx.onEvent().accept("ContextMenu: Copy")),
                        MenuItem.separator(),
                        MenuItem.destructive("Delete", () -> ctx.onEvent().accept("ContextMenu: Delete"))));
    }

    /// Detail preview for ContextMenu with submenu and check item.
    static WidgetSpec contextMenuDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return ContextMenu.of(
                Box.of(frame(col(
                        envText("Context Menu Target Area", 13.5f, 600f),
                        mutedText("Right-click anywhere on this surface.")))).width(320f),
                List.of(
                        MenuItem.of("Open", () -> ctx.onEvent().accept("Open")),
                        MenuItem.checkbox("Pinned", true, () -> ctx.onEvent().accept("Toggle Pin")),
                        MenuItem.submenu("Share", List.of(
                                MenuItem.of("Copy Link", () -> ctx.onEvent().accept("Copy Link")),
                                MenuItem.of("Export PNG", () -> ctx.onEvent().accept("Export PNG")))),
                        MenuItem.separator(),
                        MenuItem.destructive("Delete", () -> ctx.onEvent().accept("Delete"))));
    }

    /// Card preview for Menu.
    static WidgetSpec menuCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Menu.of("Actions", List.of(
                MenuItem.of("Duplicate", () -> ctx.onEvent().accept("Menu: Duplicate")),
                MenuItem.checkbox("Auto-save", true, () -> ctx.onEvent().accept("Menu: Auto-save")),
                MenuItem.separator(),
                MenuItem.destructive("Remove", () -> ctx.onEvent().accept("Menu: Remove"))));
    }

    /// Detail preview for Menu.
    static WidgetSpec menuDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return Menu.of("Edit Options", List.of(
                MenuItem.of("Undo", () -> ctx.onEvent().accept("Undo")),
                MenuItem.of("Redo", () -> ctx.onEvent().accept("Redo")),
                MenuItem.separator(),
                MenuItem.checkbox("Word Wrap", true, () -> ctx.onEvent().accept("Word Wrap")),
                MenuItem.disabled("Disabled Item"),
                MenuItem.separator(),
                MenuItem.destructive("Clear All", () -> ctx.onEvent().accept("Clear All"))));
    }

    /// Card preview for Tooltip.
    static WidgetSpec tooltipCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Tooltip.of(ActionButton.of("Hover me", () -> {}).disabled(ctx.disabled()),
                "Tooltip follows local ThemeScope").shortcut("Ctrl+K");
    }

    /// Detail preview for Tooltip placements.
    static WidgetSpec tooltipDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                Tooltip.of(ActionButton.of("Top", () -> {}), "Placed above").placement(TooltipPlacement.TOP),
                Tooltip.of(ActionButton.of("Bottom", () -> {}), "Placed below").placement(TooltipPlacement.BOTTOM),
                Tooltip.of(ActionButton.of("Left", () -> {}), "Placed left").placement(TooltipPlacement.LEFT),
                Tooltip.of(ActionButton.of("Right", () -> {}), "Placed right").placement(TooltipPlacement.RIGHT));
    }

    /// Card preview for TeachingTip.
    static WidgetSpec teachingTipCard(CatalogPreviewContext ctx, StudioMessages m) {
        var controller = new TeachingTipController();
        return Flex.inline(
                ActionButton.of("Show Tip", controller::toggle).disabled(ctx.disabled()),
                TeachingTip.of(controller, "Local ThemeScope", "Tips inherit colors and skins.")
                        .icon(StandardIcon.INFO)
                        .closeButton("Got it"))
                .gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER);
    }

    /// Detail preview for TeachingTip with primary action and light dismiss.
    static WidgetSpec teachingTipDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var controller = new TeachingTipController();
        return col(
                ActionButton.of("Toggle TeachingTip", controller::toggle)
                        .variant(ControlVariant.ACCENT).disabled(ctx.disabled()),
                TeachingTip.of(controller, "Discover shortcuts", "Press Ctrl+K to jump straight to any control.")
                        .icon(StandardIcon.SEARCH)
                        .preferredPlacement(PopoverPlacement.BOTTOM_START)
                        .lightDismiss(true)
                        .actionButton("Try now", () -> {
                            ctx.onEvent().accept("TeachingTip action");
                            controller.close();
                        })
                        .closeButton("Close"));
    }

    /// Card preview for ToastHost triggers.
    static WidgetSpec toastCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                ActionButton.of("Info", () -> ctx.showToast().accept(ToastRequest.info("Info toast")))
                        .size(ControlSize.S).disabled(ctx.disabled()),
                ActionButton.of("Success", () -> ctx.showToast().accept(ToastRequest.success("Saved!")))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).disabled(ctx.disabled()));
    }

    /// Detail preview for ToastHost severities.
    static WidgetSpec toastDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                ActionButton.of("Info", () -> ctx.showToast().accept(ToastRequest.info("Informational toast")))
                        .disabled(ctx.disabled()),
                ActionButton.of("Success", () -> ctx.showToast().accept(ToastRequest.success("Operation succeeded")))
                        .disabled(ctx.disabled()),
                ActionButton.of("Warning", () -> ctx.showToast().accept(ToastRequest.warning("Check settings")))
                        .disabled(ctx.disabled()),
                ActionButton.of("Error", () -> ctx.showToast().accept(ToastRequest.error("Request failed")))
                        .variant(ControlVariant.NEGATIVE).disabled(ctx.disabled()));
    }
}
