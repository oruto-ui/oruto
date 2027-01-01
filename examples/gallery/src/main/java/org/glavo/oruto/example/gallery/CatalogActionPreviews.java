package org.glavo.oruto.example.gallery;

import java.util.List;
import java.util.Set;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ButtonBar;
import org.glavo.oruto.widgets.ButtonBarItem;
import org.glavo.oruto.widgets.ButtonMatrix;
import org.glavo.oruto.widgets.ButtonMatrixCell;
import org.glavo.oruto.widgets.ButtonMatrixRow;
import org.glavo.oruto.widgets.ButtonMatrixSelectionMode;
import org.glavo.oruto.widgets.ButtonMatrixStyle;
import org.glavo.oruto.widgets.CommandBar;
import org.glavo.oruto.widgets.CommandBarFlyoutWidget;
import org.glavo.oruto.widgets.CommandBarItem;
import org.glavo.oruto.widgets.CommandBarLabelPosition;
import org.glavo.oruto.widgets.HyperlinkButton;
import org.glavo.oruto.widgets.IconButton;
import org.glavo.oruto.widgets.IconButtonShape;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentSizing;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.SplitButton;
import org.glavo.oruto.widgets.ToggleButton;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.example.gallery.WidgetCatalogRegistry.CatalogPreviewContext;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.caption;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.col;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.frame;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.mutedText;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.wrapRow;

/// Action control previews for the widget catalog.
@NotNullByDefault
final class CatalogActionPreviews {
    /// Static helpers only.
    private CatalogActionPreviews() {}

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
        return () -> {
            var holder = new @Nullable Widget[1];
            var button = ActionButton.of("Show Flyout", () -> openCommandBarFlyout(ctx, holder[0], false))
                    .leadingIcon(StandardIcon.PLUS)
                    .controlStyle(ControlStyle.OUTLINE)
                    .disabled(ctx.disabled())
                    .materialize();
            holder[0] = button;
            return button;
        };
    }

    /// Detail preview for CommandBarFlyout.
    static WidgetSpec commandBarFlyoutDetail(CatalogPreviewContext ctx, StudioMessages m) {
        WidgetSpec trigger = () -> {
            var holder = new @Nullable Widget[1];
            var button = ActionButton.of("Show CommandBarFlyout", () -> openCommandBarFlyout(ctx, holder[0], true))
                    .leadingIcon(StandardIcon.PLUS)
                    .variant(ControlVariant.ACCENT)
                    .disabled(ctx.disabled())
                    .materialize();
            holder[0] = button;
            return button;
        };
        return col(
                caption("Floating Mini-Toolbar with Expandable Secondary Commands"),
                mutedText("Click the button to anchor a CommandBarFlyout inside the local ThemeScope overlay stack."),
                wrapRow(trigger));
    }

    /// Opens a {@link CommandBarFlyoutWidget} anchored to {@code trigger} inside the stage overlay stack.
    private static void openCommandBarFlyout(CatalogPreviewContext ctx, @Nullable Widget trigger, boolean detail) {
        var flyout = new CommandBarFlyoutWidget()
                .primaryCommands(detail
                        ? List.of(
                                CommandBarItem.of("New", StandardIcon.PLUS, () -> ctx.onEvent().accept("New")),
                                CommandBarItem.of("Done", StandardIcon.CHECK, () -> ctx.onEvent().accept("Done")),
                                CommandBarItem.of("Find", StandardIcon.SEARCH, () -> ctx.onEvent().accept("Find")))
                        : List.of(
                                CommandBarItem.of("Add", StandardIcon.PLUS, () -> ctx.onEvent().accept("Flyout: Add")),
                                CommandBarItem.of("Check", StandardIcon.CHECK, () -> ctx.onEvent().accept("Flyout: Check"))))
                .secondaryCommands(detail
                        ? List.of(
                                CommandBarItem.of("Inspect", () -> ctx.onEvent().accept("Inspect")),
                                CommandBarItem.separator(),
                                CommandBarItem.of("Remove", () -> ctx.onEvent().accept("Remove"))
                                        .withRole(ActionRole.DESTRUCTIVE))
                        : List.of(
                                CommandBarItem.of("More info", () -> ctx.onEvent().accept("Flyout: Info"))));
        flyout.showAt(resolveFlyoutAnchor(trigger));
        ctx.openStageOverlay().accept(() -> flyout);
    }

    /// Converts {@code trigger}'s world bounds into coordinates relative to the enclosing stage overlay stack.
    private static Rect resolveFlyoutAnchor(@Nullable Widget trigger) {
        var fallback = new Rect(24f, 24f, 120f, 32f);
        if (trigger == null || !trigger.isMounted()) return fallback;
        @Nullable var hits = trigger.runtime().lastHitTestSnapshot();
        if (hits == null) return fallback;
        @Nullable var triggerHit = hits.entry(trigger, null);
        if (triggerHit == null) return fallback;
        @Nullable Widget cursor = trigger.parent();
        @Nullable Widget overlayStack = null;
        while (cursor != null) {
            if (cursor instanceof ScrollViewWidget) {
                overlayStack = cursor.parent();
                break;
            }
            cursor = cursor.parent();
        }
        @Nullable var stackHit = overlayStack == null ? null : hits.entry(overlayStack, null);
        if (stackHit == null) return fallback;
        var b = triggerHit.worldBounds();
        var s = stackHit.worldBounds();
        return new Rect(b.x() - s.x(), b.y() - s.y(), b.width(), b.height());
    }

    /// Card preview for ToggleButton.
    static WidgetSpec toggleButtonCard(CatalogPreviewContext ctx, StudioMessages m) {
        var pinned = Signal.ofBoolean(true);
        return wrapRow(
                ToggleButton.controlled("Pin", pinned, next -> {
                    pinned.set(next);
                    ctx.onEvent().accept("ToggleButton pinned=" + next);
                }).leadingIcon(StandardIcon.CHECK).variant(ControlVariant.ACCENT).disabled(ctx.disabled()),
                ToggleButton.of("Italic", false, next -> ctx.onEvent().accept("Italic=" + next))
                        .controlStyle(ControlStyle.OUTLINE).disabled(ctx.disabled()));
    }

    /// Detail preview for ToggleButton styles and sizes.
    static WidgetSpec toggleButtonDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var bold = Signal.ofBoolean(true);
        var mute = Signal.ofBoolean(false);
        return col(
                caption("Controlled & Styles"),
                wrapRow(
                        ToggleButton.controlled("Bold", bold, bold::set)
                                .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL).disabled(ctx.disabled()),
                        ToggleButton.controlled("Mute", mute, mute::set)
                                .controlStyle(ControlStyle.OUTLINE).disabled(ctx.disabled()),
                        ToggleButton.of("Quiet", true, _ -> {})
                                .controlStyle(ControlStyle.QUIET).disabled(ctx.disabled())),
                caption("Sizes"),
                wrapRow(
                        ToggleButton.of("Small", true, _ -> {}).size(ControlSize.S).disabled(ctx.disabled()),
                        ToggleButton.of("Medium", true, _ -> {}).size(ControlSize.M).disabled(ctx.disabled()),
                        ToggleButton.of("Large", true, _ -> {}).size(ControlSize.L).disabled(ctx.disabled())));
    }

    /// Card preview for HyperlinkButton.
    static WidgetSpec hyperlinkButtonCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                HyperlinkButton.of("Documentation", () -> ctx.onEvent().accept("Hyperlink: Docs"))
                        .disabled(ctx.disabled()),
                HyperlinkButton.of("Visited link", () -> ctx.onEvent().accept("Hyperlink: Visited"))
                        .visited(true).disabled(ctx.disabled()));
    }

    /// Detail preview for HyperlinkButton states and underline policy.
    static WidgetSpec hyperlinkButtonDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Link States"),
                wrapRow(
                        HyperlinkButton.of("Release notes", () -> ctx.onEvent().accept("Release notes"))
                                .leadingIcon(StandardIcon.INFO).disabled(ctx.disabled()),
                        HyperlinkButton.of("Visited docs", () -> ctx.onEvent().accept("Visited"))
                                .visited(true).disabled(ctx.disabled()),
                        HyperlinkButton.of("Hover underline", () -> ctx.onEvent().accept("Hover"))
                                .underlineOnHoverOnly(true).disabled(ctx.disabled())));
    }

    /// Card preview for SplitButton.
    static WidgetSpec splitButtonCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                SplitButton.of("Run", () -> ctx.onEvent().accept("SplitButton: Run"), List.of(
                        MenuItem.of("Run with debug", () -> ctx.onEvent().accept("Debug")),
                        MenuItem.of("Run release", () -> ctx.onEvent().accept("Release"))))
                        .leadingIcon(StandardIcon.CHECK).variant(ControlVariant.ACCENT).disabled(ctx.disabled()),
                SplitButton.of("Export", () -> ctx.onEvent().accept("SplitButton: Export"), List.of(
                        MenuItem.of("PDF", () -> ctx.onEvent().accept("PDF")),
                        MenuItem.of("PNG", () -> ctx.onEvent().accept("PNG"))))
                        .controlStyle(ControlStyle.OUTLINE).disabled(ctx.disabled()));
    }

    /// Detail preview for SplitButton variants.
    static WidgetSpec splitButtonDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var items = List.of(
                MenuItem.of("Save Copy", () -> ctx.onEvent().accept("Save Copy")),
                MenuItem.of("Export PDF", () -> ctx.onEvent().accept("Export PDF")));
        return col(
                caption("Variants & Styles"),
                wrapRow(
                        SplitButton.of("Accent", () -> ctx.onEvent().accept("Accent"), items)
                                .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL).disabled(ctx.disabled()),
                        SplitButton.of("Primary", () -> ctx.onEvent().accept("Primary"), items)
                                .variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.FILL).disabled(ctx.disabled()),
                        SplitButton.of("Outline", () -> ctx.onEvent().accept("Outline"), items)
                                .controlStyle(ControlStyle.OUTLINE).disabled(ctx.disabled())));
    }
}
