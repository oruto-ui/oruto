package org.glavo.oruto.example.gallery;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ResponsiveGrid;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.example.gallery.WidgetCatalogRegistry.CatalogPreviewContext;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.LinearGradient;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.fluent2.Fluent2TypeScale;
import org.glavo.oruto.theme.fluent2.component.Fluent2Card;
import org.glavo.oruto.theme.fluent2.component.Fluent2ContentDialog;
import org.glavo.oruto.theme.fluent2.component.Fluent2ContentDialogDefaultButton;
import org.glavo.oruto.theme.fluent2.component.Fluent2Expander;
import org.glavo.oruto.theme.fluent2.component.Fluent2Flyout;
import org.glavo.oruto.theme.fluent2.component.Fluent2InfoBar;
import org.glavo.oruto.theme.fluent2.component.Fluent2ListItem;
import org.glavo.oruto.theme.fluent2.component.Fluent2NavItem;
import org.glavo.oruto.theme.fluent2.component.Fluent2NavigationEntry;
import org.glavo.oruto.theme.fluent2.component.Fluent2NavigationView;
import org.glavo.oruto.theme.fluent2.component.Fluent2PaneDisplayMode;
import org.glavo.oruto.theme.fluent2.component.Fluent2Persona;
import org.glavo.oruto.theme.fluent2.component.Fluent2PersonaSize;
import org.glavo.oruto.theme.fluent2.component.Fluent2Presence;
import org.glavo.oruto.theme.fluent2.component.Fluent2SettingsCard;
import org.glavo.oruto.theme.fluent2.component.Fluent2Surface;
import org.glavo.oruto.theme.fluent2.component.Fluent2SurfaceKind;
import org.glavo.oruto.theme.fluent2.component.Fluent2Text;
import org.glavo.oruto.theme.material3.component.M3BottomAppBar;
import org.glavo.oruto.theme.material3.component.M3BottomSheet;
import org.glavo.oruto.theme.material3.component.M3Card;
import org.glavo.oruto.theme.material3.component.M3CardVariant;
import org.glavo.oruto.theme.material3.component.M3Carousel;
import org.glavo.oruto.theme.material3.component.M3CarouselController;
import org.glavo.oruto.theme.material3.component.M3CarouselStrategy;
import org.glavo.oruto.theme.material3.component.M3DatePicker;
import org.glavo.oruto.theme.material3.component.M3Dialog;
import org.glavo.oruto.theme.material3.component.M3Divider;
import org.glavo.oruto.theme.material3.component.M3ExtendedFab;
import org.glavo.oruto.theme.material3.component.M3Fab;
import org.glavo.oruto.theme.material3.component.M3FabColorTone;
import org.glavo.oruto.theme.material3.component.M3FabMenu;
import org.glavo.oruto.theme.material3.component.M3FabMenuItem;
import org.glavo.oruto.theme.material3.component.M3FabSize;
import org.glavo.oruto.theme.material3.component.M3ListItem;
import org.glavo.oruto.theme.material3.component.M3LoadingIndicator;
import org.glavo.oruto.theme.material3.component.M3NavigationBar;
import org.glavo.oruto.theme.material3.component.M3NavigationDrawer;
import org.glavo.oruto.theme.material3.component.M3NavigationItem;
import org.glavo.oruto.theme.material3.component.M3NavigationRail;
import org.glavo.oruto.theme.material3.component.M3SearchBar;
import org.glavo.oruto.theme.material3.component.M3SearchSuggestion;
import org.glavo.oruto.theme.material3.component.M3SearchView;
import org.glavo.oruto.theme.material3.component.M3SearchViewWidget;
import org.glavo.oruto.theme.material3.component.M3SideSheet;
import org.glavo.oruto.theme.material3.component.M3Snackbar;
import org.glavo.oruto.theme.material3.component.M3SplitButton;
import org.glavo.oruto.theme.material3.component.M3SplitButtonVariant;
import org.glavo.oruto.theme.material3.component.M3TextField;
import org.glavo.oruto.theme.material3.component.M3TextFieldVariant;
import org.glavo.oruto.theme.material3.component.M3TimeFormat;
import org.glavo.oruto.theme.material3.component.M3TimePicker;
import org.glavo.oruto.theme.material3.component.M3Toolbar;
import org.glavo.oruto.theme.material3.component.M3ToolbarColor;
import org.glavo.oruto.theme.material3.component.M3ToolbarStyle;
import org.glavo.oruto.theme.material3.component.M3Tooltip;
import org.glavo.oruto.theme.material3.component.M3TooltipAction;
import org.glavo.oruto.theme.material3.component.M3TopAppBar;
import org.glavo.oruto.theme.material3.component.M3TopAppBarStyle;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.CommandBarItem;
import org.glavo.oruto.widgets.DateRange;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.PresentationDetent;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.icon.Icon;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.caption;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.col;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.envText;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.frame;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.mutedText;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.wrapRow;

/// Pure subtree-theme-aware preview builders for Material Design 3 and Fluent 2 exclusive components.
@NotNullByDefault
final class WidgetCatalogThemePreviews {
    /// Sample carousel card record.
    private record Slide(String id, String title, String subtitle, int colorA, int colorB) {}

    /// Utility container only.
    private WidgetCatalogThemePreviews() {}

    /// Creates sample Material 3 navigation items shared across bar, rail, and drawer previews.
    private static List<M3NavigationItem> navItems() {
        return List.of(
                M3NavigationItem.of("home", "Home", Icon.of(StandardIcon.INFO).size(18f)),
                M3NavigationItem.of("work", "Work", Icon.of(StandardIcon.CHECK).size(18f), "3"),
                M3NavigationItem.of("find", "Search", Icon.of(StandardIcon.SEARCH).size(18f)));
    }

    // =========================================================================
    // MATERIAL 3 (20)
    // =========================================================================

    /// Card preview for M3Fab and M3ExtendedFab.
    static WidgetSpec m3FabCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                M3Fab.of(Icon.of(StandardIcon.PLUS), "Create", () -> ctx.onEvent().accept("M3Fab clicked"))
                        .size(M3FabSize.REGULAR),
                M3ExtendedFab.of(Icon.of(StandardIcon.CHECK), "Compose", Signal.ofBoolean(true),
                        () -> ctx.onEvent().accept("M3ExtendedFab clicked")));
    }

    /// Detail preview for M3Fab sizes and color tones.
    static WidgetSpec m3FabDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var expanded = Signal.ofBoolean(true);
        return col(
                caption("Sizes & Tones"),
                wrapRow(
                        M3Fab.of(Icon.of(StandardIcon.PLUS), "Small", () -> ctx.onEvent().accept("FAB Small"))
                                .size(M3FabSize.SMALL).tone(M3FabColorTone.PRIMARY_CONTAINER),
                        M3Fab.of(Icon.of(StandardIcon.PLUS), "Regular", () -> ctx.onEvent().accept("FAB Regular"))
                                .size(M3FabSize.REGULAR).tone(M3FabColorTone.SECONDARY_CONTAINER),
                        M3Fab.of(Icon.of(StandardIcon.PLUS), "Medium", () -> ctx.onEvent().accept("FAB Medium"))
                                .size(M3FabSize.MEDIUM).tone(M3FabColorTone.TERTIARY_CONTAINER)),
                caption("Extended FAB Toggle"),
                wrapRow(
                        M3ExtendedFab.of(Icon.of(StandardIcon.PLUS), "New Note", expanded,
                                () -> expanded.set(!expanded.peek())),
                        ToggleSwitch.controlled("Expanded", expanded, expanded::set)));
    }

    /// Card preview for M3FabMenu.
    static WidgetSpec m3FabMenuCard(CatalogPreviewContext ctx, StudioMessages m) {
        return M3FabMenu.of(Icon.of(StandardIcon.PLUS), "Quick actions", List.of(
                M3FabMenuItem.of(StandardIcon.PLUS, "Note", () -> ctx.onEvent().accept("FabMenu: Note")),
                M3FabMenuItem.of(StandardIcon.CHECK, "Task", () -> ctx.onEvent().accept("FabMenu: Task"))));
    }

    /// Detail preview for M3FabMenu.
    static WidgetSpec m3FabMenuDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return Box.of(M3FabMenu.of(Icon.of(StandardIcon.PLUS), "Actions", List.of(
                M3FabMenuItem.of(StandardIcon.PLUS, "Create Note", () -> ctx.onEvent().accept("Note")),
                M3FabMenuItem.of(StandardIcon.CHECK, "Upload File", () -> ctx.onEvent().accept("Upload")),
                M3FabMenuItem.of(StandardIcon.CALENDAR, "Schedule Event", () -> ctx.onEvent().accept("Event")))))
                .padding(12f, 16f);
    }

    /// Card preview for M3SplitButton.
    static WidgetSpec m3SplitButtonCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                M3SplitButton.of(StandardIcon.PLUS, "Create", () -> ctx.onEvent().accept("Split: Create"),
                                List.of(MenuItem.of("Duplicate", () -> ctx.onEvent().accept("Duplicate"))))
                        .variant(M3SplitButtonVariant.FILLED)
                        .trailingAccessibleName("Create options"),
                M3SplitButton.of("Share", () -> ctx.onEvent().accept("Split: Share"),
                                List.of(MenuItem.of("Copy link", () -> ctx.onEvent().accept("Copy link"))))
                        .variant(M3SplitButtonVariant.TONAL)
                        .trailingAccessibleName("Share options"));
    }

    /// Detail preview for M3SplitButton variants.
    static WidgetSpec m3SplitButtonDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                M3SplitButton.of(StandardIcon.PLUS, "Filled", () -> ctx.onEvent().accept("Filled"),
                                List.of(MenuItem.of("Option A", () -> ctx.onEvent().accept("Option A"))))
                        .variant(M3SplitButtonVariant.FILLED)
                        .trailingAccessibleName("Filled menu"),
                M3SplitButton.of("Tonal", () -> ctx.onEvent().accept("Tonal"),
                                List.of(MenuItem.of("Option B", () -> ctx.onEvent().accept("Option B"))))
                        .variant(M3SplitButtonVariant.TONAL)
                        .trailingAccessibleName("Tonal menu"),
                M3SplitButton.of("Outlined", () -> ctx.onEvent().accept("Outlined"),
                                List.of(MenuItem.of("Option C", () -> ctx.onEvent().accept("Option C"))))
                        .variant(M3SplitButtonVariant.OUTLINED)
                        .trailingAccessibleName("Outlined menu"));
    }

    /// Card preview for M3LoadingIndicator gated on Animate.
    static WidgetSpec m3LoadingIndicatorCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                M3LoadingIndicator.controlled(ctx.animate()).size(40f),
                M3LoadingIndicator.controlled(ctx.animate()).contained(true).size(40f));
    }

    /// Detail preview for M3LoadingIndicator sizes and contained mode.
    static WidgetSpec m3LoadingIndicatorDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                mutedText("Shape morphing runs only while Animate is enabled (zero idle tickers when off)."),
                wrapRow(
                        M3LoadingIndicator.controlled(ctx.animate()).size(36f),
                        M3LoadingIndicator.controlled(ctx.animate()).size(52f),
                        M3LoadingIndicator.controlled(ctx.animate()).contained(true).size(52f)));
    }

    /// Card preview for M3Card variants.
    static WidgetSpec m3CardCard(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                M3Card.of(M3CardVariant.ELEVATED, Box.of(envText("Elevated", 13f, 600f)).padding(12f, 10f)),
                M3Card.of(M3CardVariant.OUTLINED, Box.of(envText("Outlined", 13f, 600f)).padding(12f, 10f)));
    }

    /// Detail preview for all three M3Card variants.
    static WidgetSpec m3CardDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return ResponsiveGrid.of(180f,
                M3Card.of(M3CardVariant.ELEVATED, Box.of(col(envText("Elevated", 15f, 600f),
                        mutedText("Tonal elevation shadow."))).padding(16f, 14f)),
                M3Card.of(M3CardVariant.FILLED, Box.of(col(envText("Filled", 15f, 600f),
                        mutedText("Highest container tone."))).padding(16f, 14f)),
                M3Card.of(M3CardVariant.OUTLINED, Box.of(col(envText("Outlined", 15f, 600f),
                        mutedText("Subtle outline variant."))).padding(16f, 14f)))
                .gap(12f).uniformRowHeight(false);
    }

    /// Card preview for M3ListItem.
    static WidgetSpec m3ListItemCard(CatalogPreviewContext ctx, StudioMessages m) {
        return M3ListItem.of("Shared collections")
                .supporting("Synced across devices")
                .leading(Icon.of(StandardIcon.CHECK))
                .trailing(Badge.of("3", Tone.NEGATIVE))
                .onClick(() -> ctx.onEvent().accept("M3ListItem clicked"));
    }

    /// Detail preview for 1-, 2-, and 3-line M3ListItem configurations.
    static WidgetSpec m3ListItemDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var sync = Signal.ofBoolean(true);
        return M3Card.of(M3CardVariant.OUTLINED, col(
                M3ListItem.of("One-line row").leading(Icon.of(StandardIcon.INFO))
                        .trailing(Icon.of(StandardIcon.CHEVRON_RIGHT)),
                M3ListItem.of("Two-line row").supporting("Supporting description text")
                        .trailing(ToggleSwitch.controlled("", sync, sync::set)),
                M3ListItem.of("Three-line row").overline("LIBRARY").supporting("Overline, headline, and badge.")
                        .trailing(Badge.of("New", Tone.ACCENT))));
    }

    /// Card preview for M3TextField.
    static WidgetSpec m3TextFieldCard(CatalogPreviewContext ctx, StudioMessages m) {
        return M3TextField.of(M3TextFieldVariant.OUTLINED, "Label")
                .leadingIcon(StandardIcon.SEARCH).clearable(true);
    }

    /// Detail preview for Filled and Outlined M3TextField states.
    static WidgetSpec m3TextFieldDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var invalid = Signal.ofBoolean(false);
        return col(
                ToggleSwitch.controlled("Simulate error", invalid, invalid::set),
                M3TextField.of(M3TextFieldVariant.OUTLINED, "Collection name")
                        .leadingIcon(StandardIcon.SEARCH).clearable(true)
                        .supportingText("Shown to collaborators")
                        .errorText(Signal.computed(() -> invalid.get() ? "Required field" : null)).maxLength(32),
                M3TextField.of(M3TextFieldVariant.FILLED, "Description")
                        .trailingIcon(StandardIcon.INFO)
                        .supportingText("Optional summary")
                        .errorText(Signal.computed(() -> invalid.get() ? "Enter a summary" : null)).maxLength(80));
    }

    /// Card preview for M3TopAppBar.
    static WidgetSpec m3TopAppBarCard(CatalogPreviewContext ctx, StudioMessages m) {
        return M3TopAppBar.of("App Title").style(M3TopAppBarStyle.SMALL);
    }

    /// Detail preview for all M3TopAppBar styles.
    static WidgetSpec m3TopAppBarDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Center-Aligned / Small / Medium / Large"),
                M3TopAppBar.of("Center").style(M3TopAppBarStyle.CENTER_ALIGNED),
                M3TopAppBar.of("Small").style(M3TopAppBarStyle.SMALL),
                M3TopAppBar.of("Medium").style(M3TopAppBarStyle.MEDIUM).subtitle("Secondary subtitle"),
                M3TopAppBar.of("Large").style(M3TopAppBarStyle.LARGE));
    }

    /// Card preview for M3NavigationBar.
    static WidgetSpec m3NavigationCard(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.of("home");
        return M3NavigationBar.controlled(navItems(), selected, id -> {
            selected.set(id);
            ctx.onEvent().accept("M3Nav: " + id);
        });
    }

    /// Detail preview for M3NavigationBar, M3NavigationRail, and M3NavigationDrawer.
    static WidgetSpec m3NavigationDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.of("home");
        return col(
                caption("Bottom Navigation Bar"),
                M3NavigationBar.controlled(navItems(), selected, selected::set),
                caption("Rail & Standard Drawer"),
                Flex.inline(
                        Box.of(M3NavigationRail.controlled(navItems(), selected, selected::set)).height(200f),
                        Flex.grow(1f, Box.of(M3NavigationDrawer.standard(navItems(), selected, selected::set))
                                .height(200f)))
                        .gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Card preview for M3Divider.
    static WidgetSpec m3DividerCard(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                M3Divider.horizontal(),
                M3Divider.inset(),
                M3Divider.horizontal().subheader("Subheader"));
    }

    /// Detail preview for M3Divider variants.
    static WidgetSpec m3DividerDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Full Width"), M3Divider.horizontal(),
                caption("Inset"), M3Divider.inset(),
                caption("Middle Inset"), M3Divider.middleInset(),
                caption("With Subheader"), M3Divider.horizontal().subheader("Section Heading"));
    }

    /// Card preview for M3Tooltip.
    static WidgetSpec m3TooltipCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                M3Tooltip.plain(ActionButton.of("Plain", () -> {}), "Quick tip").shortcut("Ctrl+H"),
                M3Tooltip.rich(ActionButton.of("Rich", () -> {}).controlStyle(ControlStyle.OUTLINE),
                                "Longer contextual copy with optional actions.")
                        .subhead("Material 3"));
    }

    /// Detail preview for M3Tooltip plain and rich with actions.
    static WidgetSpec m3TooltipDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                M3Tooltip.plain(ActionButton.of("Plain Tooltip", () -> {}), "Single-line hint").shortcut("Ctrl+/"),
                M3Tooltip.rich(ActionButton.of("Rich Tooltip", () -> {}).controlStyle(ControlStyle.OUTLINE),
                                "Rich tooltips support subheads, descriptions, and interactive action buttons.")
                        .subhead("ThemeScope Ready")
                        .actions(List.of(M3TooltipAction.of("Learn more", () -> ctx.onEvent().accept("M3Tooltip action")))));
    }

    /// Card preview for M3Toolbar.
    static WidgetSpec m3ToolbarCard(CatalogPreviewContext ctx, StudioMessages m) {
        return M3Toolbar.floating(List.of(
                CommandBarItem.of("Add", StandardIcon.PLUS, () -> ctx.onEvent().accept("Toolbar: Add")),
                CommandBarItem.of("Check", StandardIcon.CHECK, () -> ctx.onEvent().accept("Toolbar: Check"))))
                .colorStyle(M3ToolbarColor.STANDARD);
    }

    /// Detail preview for docked, floating standard, and floating vibrant M3Toolbar.
    static WidgetSpec m3ToolbarDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var mode = Signal.of("docked");
        var items = List.of(
                CommandBarItem.of("Add", StandardIcon.PLUS, () -> ctx.onEvent().accept("Add")),
                CommandBarItem.of("Check", StandardIcon.CHECK, () -> ctx.onEvent().accept("Check")),
                CommandBarItem.of("Find", StandardIcon.SEARCH, () -> ctx.onEvent().accept("Find")));
        return col(
                SegmentedControl.controlled(List.of(
                        SegmentOption.of("docked", "Docked"),
                        SegmentOption.of("floating", "Floating"),
                        SegmentOption.of("vibrant", "Vibrant")), mode, mode::set).size(ControlSize.S),
                Switch.of(mode, active -> switch (active) {
                    case "floating" -> M3Toolbar.floating(items).colorStyle(M3ToolbarColor.STANDARD);
                    case "vibrant" -> M3Toolbar.floating(items).colorStyle(M3ToolbarColor.VIBRANT);
                    default -> M3Toolbar.docked(items).style(M3ToolbarStyle.DOCKED);
                }));
    }

    /// Card preview for M3SideSheet.
    static WidgetSpec m3SideSheetCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ActionButton.of("Open Side Sheet", () -> openM3SideSheet(ctx));
    }

    /// Detail preview for co-planar standard and modal M3SideSheet.
    static WidgetSpec m3SideSheetDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var open = Signal.ofBoolean(true);
        return col(
                wrapRow(
                        ActionButton.of("Toggle Standard Sheet", () -> open.set(!open.peek()))
                                .controlStyle(ControlStyle.OUTLINE),
                        ActionButton.of("Open Modal Side Sheet", () -> openM3SideSheet(ctx))),
                Box.of(M3SideSheet.standard("Inspector", open, open::set,
                        Box.of(mutedText("Primary workspace content.")).padding(16f, 20f),
                        Box.of(mutedText("Co-planar side sheet details.")).padding(16f, 16f)))
                        .height(140f).clipContent(true).cornerRadius(12f));
    }

    /// Launches a modal M3SideSheet inside the active ThemeScope overlay host.
    private static void openM3SideSheet(CatalogPreviewContext ctx) {
        var open = Signal.ofBoolean(true);
        ctx.openStageOverlay().accept(M3SideSheet.modal("Modal Side Sheet", open, v -> {
            open.set(v);
            if (!v) ctx.closeStageOverlay().run();
        }, Box.of(mutedText("Modal side sheet content inheriting ThemeScope.")).padding(16f, 16f)));
    }

    /// Card preview for M3BottomSheet.
    static WidgetSpec m3BottomSheetCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ActionButton.of("Open M3 Bottom Sheet", () -> openM3BottomSheet(ctx));
    }

    /// Detail preview for M3BottomSheet.
    static WidgetSpec m3BottomSheetDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                mutedText("Opens inside the preview ThemeScope overlay stack."),
                ActionButton.of("Present M3BottomSheet", () -> openM3BottomSheet(ctx)));
    }

    /// Launches a modal M3BottomSheet inside the stage overlay stack.
    private static void openM3BottomSheet(CatalogPreviewContext ctx) {
        var detent = Signal.of((@Nullable PresentationDetent) PresentationDetent.MEDIUM);
        ctx.openStageOverlay().accept(M3BottomSheet.modal(
                col(envText("Shared Collections", 18f, 500f),
                        mutedText("Choose an item from the Material 3 bottom sheet."),
                        ActionButton.of("Close", () -> {
                            detent.set(null);
                            ctx.closeStageOverlay().run();
                        })),
                detent, next -> {
                    detent.set(next);
                    if (next == null) ctx.closeStageOverlay().run();
                }));
    }

    /// Card preview for M3Dialog.
    static WidgetSpec m3DialogCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ActionButton.of("Open M3 Dialog", () -> openM3Dialog(ctx));
    }

    /// Detail preview for M3Dialog.
    static WidgetSpec m3DialogDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                mutedText("Material Design 3 confirmation dialog with 28dp rounding and tonal scrim."),
                ActionButton.of("Present M3Dialog", () -> openM3Dialog(ctx)));
    }

    /// Launches a modal M3Dialog inside the active ThemeScope overlay host.
    private static void openM3Dialog(CatalogPreviewContext ctx) {
        var open = Signal.ofBoolean(true);
        ctx.openStageOverlay().accept(M3Dialog.controlled(open, () -> {
            open.set(false);
            ctx.closeStageOverlay().run();
        }, "Discard changes?", mutedText("Unsaved edits will be removed from this preview."))
                .actions("Discard", "Cancel")
                .onConfirm(() -> ctx.onEvent().accept("M3Dialog confirmed")));
    }

    /// Card preview for M3Snackbar.
    static WidgetSpec m3SnackbarCard(CatalogPreviewContext ctx, StudioMessages m) {
        return M3Snackbar.of("Saved to library").dismissible(false).duration(Duration.ZERO);
    }

    /// Detail preview for M3Snackbar.
    static WidgetSpec m3SnackbarDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                M3Snackbar.of("Changes synced cleanly").dismissible(true).duration(Duration.ZERO)
                        .onDismiss(() -> ctx.onEvent().accept("M3Snackbar dismissed")),
                M3Snackbar.of("Item archived").action("Undo", () -> ctx.onEvent().accept("M3Snackbar Undo"))
                        .duration(Duration.ZERO));
    }

    /// Card preview for M3SearchBar & M3SearchView.
    static WidgetSpec m3SearchCard(CatalogPreviewContext ctx, StudioMessages m) {
        return M3SearchBar.of("Search components…", () -> ctx.onEvent().accept("M3SearchBar clicked"))
                .elevated(true);
    }

    /// Detail preview for M3SearchView docked suggestions.
    static WidgetSpec m3SearchDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var open = Signal.ofBoolean(false);
        var query = Signal.of("");
        var all = List.of(
                M3SearchSuggestion.of("carousel", "M3Carousel", "Dynamic keyline masking", StandardIcon.SEARCH, "M3"),
                M3SearchSuggestion.of("date", "M3DatePicker", "Modal, docked, and range", StandardIcon.CALENDAR, "M3"),
                M3SearchSuggestion.of("time", "M3TimePicker", "12h/24h radial dial", StandardIcon.INFO, "M3"));
        var filtered = Signal.of(all);
        return M3SearchView.<String>of(open, open::set, query, q -> {
                    query.set(q);
                    filtered.set(all.stream()
                            .filter(s -> s.headline().toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT)))
                            .toList());
                }, M3SearchBar.of("Search M3 components", () -> open.set(true)).elevated(true))
                .mode(M3SearchViewWidget.Mode.DOCKED)
                .suggestions(filtered, key -> ctx.onEvent().accept("M3Search selected: " + key));
    }

    /// Card preview for M3DatePicker.
    static WidgetSpec m3DatePickerCard(CatalogPreviewContext ctx, StudioMessages m) {
        var date = Signal.of((@Nullable LocalDate) LocalDate.of(2026, 10, 14));
        return ActionButton.of("Open M3 Date Picker", () -> openM3DatePicker(ctx, date));
    }

    /// Detail preview for docked, modal single, and modal range M3DatePicker.
    static WidgetSpec m3DatePickerDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var date = Signal.of((@Nullable LocalDate) LocalDate.of(2026, 10, 14));
        var range = Signal.of((@Nullable DateRange) new DateRange(
                LocalDate.of(2026, 10, 10), LocalDate.of(2026, 10, 18)));
        return col(
                wrapRow(
                        ActionButton.of("Modal Date Picker", () -> openM3DatePicker(ctx, date)),
                        ActionButton.of("Modal Range Picker", () -> {
                            var open = Signal.ofBoolean(true);
                            ctx.openStageOverlay().accept(M3DatePicker.rangeModal(open, v -> {
                                open.set(v);
                                if (!v) ctx.closeStageOverlay().run();
                            }, range, r -> {
                                if (r != null) {
                                    range.set(r);
                                    ctx.onEvent().accept("M3Range: " + r.start() + " - " + r.end());
                                }
                            }));
                        }).controlStyle(ControlStyle.OUTLINE)),
                M3DatePicker.docked(date, date::set).title("Docked date"));
    }

    /// Launches a modal M3DatePicker inside the active ThemeScope overlay host.
    private static void openM3DatePicker(CatalogPreviewContext ctx, Signal<@Nullable LocalDate> date) {
        var open = Signal.ofBoolean(true);
        ctx.openStageOverlay().accept(M3DatePicker.modal(open, v -> {
            open.set(v);
            if (!v) ctx.closeStageOverlay().run();
        }, date, d -> {
            if (d != null) {
                date.set(d);
                ctx.onEvent().accept("M3Date: " + d);
            }
        }));
    }

    /// Card preview for M3TimePicker.
    static WidgetSpec m3TimePickerCard(CatalogPreviewContext ctx, StudioMessages m) {
        var time = Signal.of(LocalTime.of(9, 30));
        return ActionButton.of("Open M3 Time Picker", () -> openM3TimePicker(ctx, time, M3TimeFormat.HOUR_12));
    }

    /// Detail preview for 12-hour and 24-hour M3TimePicker.
    static WidgetSpec m3TimePickerDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var time = Signal.of(LocalTime.of(9, 30));
        var h24 = Signal.ofBoolean(false);
        return col(
                ToggleSwitch.controlled("24-hour dial", h24, h24::set),
                ActionButton.of("Present M3TimePicker", () -> openM3TimePicker(ctx, time,
                        h24.peek() ? M3TimeFormat.HOUR_24 : M3TimeFormat.HOUR_12)),
                envText(Signal.computed(() -> "Selected time: " + time.get()), 13f, 500f));
    }

    /// Launches a modal M3TimePicker inside the active ThemeScope overlay host.
    private static void openM3TimePicker(CatalogPreviewContext ctx, Signal<LocalTime> time, M3TimeFormat format) {
        var open = Signal.ofBoolean(true);
        ctx.openStageOverlay().accept(M3TimePicker.modal(open, v -> {
            open.set(v);
            if (!v) ctx.closeStageOverlay().run();
        }, time, t -> {
            time.set(t);
            ctx.onEvent().accept("M3Time: " + t);
        }).format(format));
    }

    /// Card preview for M3Carousel.
    static WidgetSpec m3CarouselCard(CatalogPreviewContext ctx, StudioMessages m) {
        return buildCarousel(M3CarouselStrategy.MULTI_BROWSE, 128f);
    }

    /// Detail preview for M3Carousel with strategy switcher.
    static WidgetSpec m3CarouselDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var strategy = Signal.of(M3CarouselStrategy.MULTI_BROWSE);
        var controller = new M3CarouselController();
        return col(
                SegmentedControl.controlled(List.of(
                        SegmentOption.of(M3CarouselStrategy.MULTI_BROWSE, "Multi-browse"),
                        SegmentOption.of(M3CarouselStrategy.HERO, "Hero"),
                        SegmentOption.of(M3CarouselStrategy.CENTER_ALIGNED_HERO, "Center"),
                        SegmentOption.of(M3CarouselStrategy.UNCONTAINED, "Uncontained")),
                        strategy, strategy::set).size(ControlSize.S),
                wrapRow(
                        ActionButton.of("Previous", controller::previous).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE),
                        ActionButton.of("Next", controller::next).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE)),
                Switch.of(strategy, active -> buildCarousel(active, 190f).controller(controller)));
    }

    /// Shared carousel builder using dynamic reveal captions.
    private static M3Carousel<Slide> buildCarousel(M3CarouselStrategy strategy, float height) {
        var items = Signal.of(List.of(
                new Slide("s1", "Pacific Ridge", "Focal keyline card", 0x6750A4, 0x2F6690),
                new Slide("s2", "Desert Dusk", "Rounded clipping", 0xA33A51, 0xE58152),
                new Slide("s3", "Alpine Mist", "Smooth reveal", 0x006A6A, 0x4EA8DE),
                new Slide("s4", "Harbor Light", "Snap & fling", 0x275CB3, 0x5E60CE)));
        return M3Carousel.of(items, Slide::id, (itemSig, infoSig) -> {
            var slide = itemSig.peek();
            var bg = new LinearGradient(new Point(0, 0), new Point(220, height),
                    List.of(new ColorStop(0, Color.argb8(0xff000000 | slide.colorA())),
                            new ColorStop(1, Color.argb8(0xff000000 | slide.colorB()))),
                    GradientSpread.CLAMP, GradientInterpolation.SRGB);
            var copy = col(
                    Text.of(slide.title()).fontSize(14f).fontWeight(600f).color(Color.WHITE).maxLines(1),
                    Text.of(slide.subtitle()).fontSize(11f).color(Color.argb8(0xDDFFFFFF)).maxLines(1));
            return Box.of(Box.of(copy).padding(12f, 12f)
                            .styleConfigurer(s -> s.bind(StyleKey.OPACITY, () -> infoSig.get().revealFraction())))
                    .background(bg);
        }).strategy(strategy).viewportHeight(height);
    }

    /// Card preview for M3BottomAppBar.
    static WidgetSpec m3BottomAppBarCard(CatalogPreviewContext ctx, StudioMessages m) {
        return M3BottomAppBar.of(
                        org.glavo.oruto.widgets.IconButton.of(StandardIcon.SEARCH, "Search", () -> {}),
                        org.glavo.oruto.widgets.IconButton.of(StandardIcon.SETTINGS, "Settings", () -> {}))
                .fab(M3Fab.of(Icon.of(StandardIcon.PLUS).size(20f), "Create",
                        () -> ctx.onEvent().accept("M3BottomAppBar FAB clicked")));
    }

    /// Detail preview for M3BottomAppBar with multiple leading actions and trailing FAB.
    static WidgetSpec m3BottomAppBarDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Docked 80dp Bottom App Bar with Trailing FAB"),
                M3BottomAppBar.of(
                                org.glavo.oruto.widgets.IconButton.of(StandardIcon.CHECK, "Complete",
                                        () -> ctx.onEvent().accept("Complete")),
                                org.glavo.oruto.widgets.IconButton.of(StandardIcon.SEARCH, "Search",
                                        () -> ctx.onEvent().accept("Search")),
                                org.glavo.oruto.widgets.IconButton.of(StandardIcon.CALENDAR, "Schedule",
                                        () -> ctx.onEvent().accept("Schedule")),
                                org.glavo.oruto.widgets.IconButton.of(StandardIcon.SETTINGS, "Settings",
                                        () -> ctx.onEvent().accept("Settings")))
                        .fab(M3Fab.of(Icon.of(StandardIcon.PLUS).size(22f), "New item",
                                () -> ctx.onEvent().accept("New item"))),
                mutedText("Supports M3BottomAppBarScrollBehavior.exitOnScroll() with NestedScrollConnection."));
    }

    // =========================================================================
    // FLUENT 2 (7)
    // =========================================================================

    /// Card preview for Fluent2Surface.
    static WidgetSpec fluent2SurfaceCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Fluent2Surface.of(Fluent2SurfaceKind.ACRYLIC_DEFAULT,
                envText("Acrylic Default with 1px top-lit rim", 12.5f, 500f)).padding(14f, 12f);
    }

    /// Detail preview for all Fluent2SurfaceKind materials.
    static WidgetSpec fluent2SurfaceDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return ResponsiveGrid.of(200f,
                Fluent2Surface.of(Fluent2SurfaceKind.MICA, envText("MICA", 12.5f, 600f)).padding(14f, 14f),
                Fluent2Surface.of(Fluent2SurfaceKind.MICA_ALT, envText("MICA_ALT", 12.5f, 600f)).padding(14f, 14f),
                Fluent2Surface.of(Fluent2SurfaceKind.ACRYLIC_DEFAULT, envText("ACRYLIC_DEFAULT", 12.5f, 600f)).padding(14f, 14f),
                Fluent2Surface.of(Fluent2SurfaceKind.ACRYLIC_THIN, envText("ACRYLIC_THIN", 12.5f, 600f)).padding(14f, 14f),
                Fluent2Surface.of(Fluent2SurfaceKind.ACRYLIC_ACCENT, envText("ACRYLIC_ACCENT", 12.5f, 600f)).padding(14f, 14f),
                Fluent2Surface.of(Fluent2SurfaceKind.CARD, envText("CARD", 12.5f, 600f)).padding(14f, 14f),
                Fluent2Surface.of(Fluent2SurfaceKind.CARD_SECONDARY, envText("CARD_SECONDARY", 12.5f, 600f)).padding(14f, 14f),
                Fluent2Surface.of(Fluent2SurfaceKind.LAYER, envText("LAYER", 12.5f, 600f)).padding(14f, 14f))
                .gap(10f).uniformRowHeight(false);
    }

    /// Card preview for Fluent2Card.
    static WidgetSpec fluent2CardCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Fluent2Card.of(col(
                Fluent2Text.of("Interactive Card", Fluent2TypeScale.BODY_STRONG),
                Fluent2Text.of("8dp radius and elevation border", Fluent2TypeScale.CAPTION).muted(true)))
                .interactive(() -> ctx.onEvent().accept("Fluent2Card clicked"));
    }

    /// Detail preview for static and interactive Fluent2Card.
    static WidgetSpec fluent2CardDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return ResponsiveGrid.of(220f,
                Fluent2Card.of(col(Fluent2Text.of("Default Card", Fluent2TypeScale.BODY_STRONG),
                        Fluent2Text.of("Standard 1px elevation stroke.", Fluent2TypeScale.CAPTION).muted(true))),
                Fluent2Card.of(col(Fluent2Text.of("Clickable Card", Fluent2TypeScale.BODY_STRONG),
                        Fluent2Text.of("Hover/press and Space/Enter activation.", Fluent2TypeScale.CAPTION).muted(true)))
                        .interactive(() -> ctx.onEvent().accept("Fluent2Card activated")),
                Fluent2Card.of(col(Fluent2Text.of("Layer Surface Card", Fluent2TypeScale.BODY_STRONG),
                        Fluent2Text.of("Nested elevated container.", Fluent2TypeScale.CAPTION).muted(true)))
                        .surface(Fluent2SurfaceKind.LAYER))
                .gap(12f).uniformRowHeight(false);
    }

    /// Card preview for Fluent2SettingsCard.
    static WidgetSpec fluent2SettingsCardCard(CatalogPreviewContext ctx, StudioMessages m) {
        var on = Signal.ofBoolean(true);
        return Fluent2SettingsCard.of("System appearance")
                .description("Sync with Windows theme")
                .icon(StandardIcon.INFO)
                .trailing(ToggleSwitch.controlled("", on, on::set));
    }

    /// Detail preview for Fluent2SettingsCard.
    static WidgetSpec fluent2SettingsCardDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var sync = Signal.ofBoolean(true);
        return col(
                Fluent2SettingsCard.of("Hardware acceleration")
                        .description("Use Direct3D 11 or Vulkan when available.")
                        .icon(StandardIcon.CHECK)
                        .trailing(ToggleSwitch.controlled("", sync, sync::set)),
                Fluent2SettingsCard.of("Display diagnostics")
                        .description("Inspect active monitor color space and DPI scale.")
                        .icon(StandardIcon.SEARCH)
                        .onClick(() -> ctx.onEvent().accept("Fluent2SettingsCard opened")));
    }

    /// Card preview for Fluent2Expander.
    static WidgetSpec fluent2ExpanderCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Fluent2Expander.of("Appearance options",
                mutedText("Nested WinUI 3 settings row inside expander body."))
                .icon(StandardIcon.INFO)
                .expanded(false);
    }

    /// Detail preview for Fluent2Expander.
    static WidgetSpec fluent2ExpanderDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var open = Signal.ofBoolean(true);
        return Fluent2Expander.of("Advanced graphics",
                        col(mutedText("Configure transparency and HDR presentation."),
                                ActionButton.of("Reset defaults", () -> ctx.onEvent().accept("Expander reset"))
                                        .size(ControlSize.S)))
                .description("Expand to reveal nested controls")
                .icon(StandardIcon.INFO)
                .headerAccessory(Badge.of("Fluent 2", Tone.ACCENT))
                .expanded(open, open::set);
    }

    /// Card preview for Fluent2InfoBar.
    static WidgetSpec fluent2InfoBarCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Fluent2InfoBar.of(Fluent2InfoBar.Severity.INFORMATIONAL,
                "Fluent 2 Active", "Subtle elevation borders enabled.");
    }

    /// Detail preview for all Fluent2InfoBar severities.
    static WidgetSpec fluent2InfoBarDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                Fluent2InfoBar.of(Fluent2InfoBar.Severity.INFORMATIONAL, "Informational", "FYI message."),
                Fluent2InfoBar.of(Fluent2InfoBar.Severity.SUCCESS, "Success", "Changes saved cleanly."),
                Fluent2InfoBar.of(Fluent2InfoBar.Severity.WARNING, "Warning", "Restart required for some changes.")
                        .action("Restart", () -> ctx.onEvent().accept("InfoBar Restart")),
                Fluent2InfoBar.of(Fluent2InfoBar.Severity.ERROR, "Error", "Failed to apply settings.")
                        .onDismiss(() -> ctx.onEvent().accept("InfoBar dismissed")));
    }

    /// Card preview for Fluent2NavItem.
    static WidgetSpec fluent2NavItemCard(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.ofBoolean(true);
        return col(
                Fluent2NavItem.of("Home").icon(StandardIcon.INFO).selected(selected)
                        .onClick(() -> selected.set(true)),
                Fluent2NavItem.of("Settings").icon(StandardIcon.SEARCH)
                        .badge(Badge.count(2))
                        .onClick(() -> selected.set(false)));
    }

    /// Detail preview for Fluent2NavItem group.
    static WidgetSpec fluent2NavItemDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var active = Signal.of("home");
        return frame(col(
                Fluent2NavItem.of("Home").icon(StandardIcon.INFO)
                        .selected(Signal.computedBoolean(() -> "home".equals(active.get())))
                        .onClick(() -> active.set("home")),
                Fluent2NavItem.of("Updates").icon(StandardIcon.CHECK)
                        .selected(Signal.computedBoolean(() -> "updates".equals(active.get())))
                        .badge(Badge.count(4))
                        .onClick(() -> active.set("updates")),
                Fluent2NavItem.of("Search").icon(StandardIcon.SEARCH)
                        .selected(Signal.computedBoolean(() -> "search".equals(active.get())))
                        .onClick(() -> active.set("search"))));
    }

    /// Card preview for Fluent2Text.
    static WidgetSpec fluent2TextCard(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                Fluent2Text.of("Subtitle", Fluent2TypeScale.SUBTITLE),
                Fluent2Text.of("Body Strong", Fluent2TypeScale.BODY_STRONG),
                Fluent2Text.of("Caption muted", Fluent2TypeScale.CAPTION).muted(true));
    }

    /// Detail preview for full Fluent2TypeScale ramp.
    static WidgetSpec fluent2TextDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                Fluent2Text.of("Display", Fluent2TypeScale.DISPLAY),
                Fluent2Text.of("Title Large", Fluent2TypeScale.TITLE_LARGE),
                Fluent2Text.of("Title", Fluent2TypeScale.TITLE),
                Fluent2Text.of("Subtitle", Fluent2TypeScale.SUBTITLE),
                Fluent2Text.of("Body Large", Fluent2TypeScale.BODY_LARGE),
                Fluent2Text.of("Body Strong", Fluent2TypeScale.BODY_STRONG),
                Fluent2Text.of("Body", Fluent2TypeScale.BODY),
                Fluent2Text.of("Caption", Fluent2TypeScale.CAPTION).muted(true));
    }

    /// Card preview for Fluent2NavigationView.
    static WidgetSpec fluent2NavigationViewCard(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.of("home");
        return Box.of(Fluent2NavigationView.controlled(selected, selected::set)
                .paneDisplayMode(Fluent2PaneDisplayMode.LEFT)
                .openPaneLength(148f)
                .menuItems(List.of(
                        Fluent2NavigationEntry.item("home", "Home", StandardIcon.INFO),
                        Fluent2NavigationEntry.item("search", "Search", StandardIcon.SEARCH)))
                .contentBuilder(key -> Box.of(Fluent2Text.of("Page: " + key, Fluent2TypeScale.SUBTITLE)).padding(8f, 8f)))
                .height(140f);
    }

    /// Detail preview for Fluent2NavigationView with hierarchy and settings footer.
    static WidgetSpec fluent2NavigationViewDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.of("home");
        return Box.of(Fluent2NavigationView.controlled(selected, selected::set)
                .paneDisplayMode(Fluent2PaneDisplayMode.AUTO)
                .openPaneLength(210f)
                .paneTitle("Settings")
                .showSettingsItem(true, "settings")
                .menuItems(List.of(
                        Fluent2NavigationEntry.item("home", "System", StandardIcon.INFO),
                        Fluent2NavigationEntry.<String>header("Personalization"),
                        Fluent2NavigationEntry.item("appearance", "Appearance", StandardIcon.EYE)
                                .children(
                                        Fluent2NavigationEntry.item("colors", "Colors"),
                                        Fluent2NavigationEntry.item("themes", "Themes"))))
                .contentBuilder(key -> Box.of(col(
                        Fluent2Text.of("Destination: " + key, Fluent2TypeScale.SUBTITLE),
                        mutedText("Resize viewport across 640dp / 1008dp to switch modes.")))
                        .padding(12f, 10f)))
                .height(240f);
    }

    /// Card preview for Fluent2ContentDialog.
    static WidgetSpec fluent2ContentDialogCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ActionButton.of("Open ContentDialog", () -> {
            var open = Signal.ofBoolean(true);
            ctx.openStageOverlay().accept(Fluent2ContentDialog.controlled(open, next -> {
                        open.set(next);
                        if (!next) ctx.closeStageOverlay().run();
                    }, "Save changes?", Text.of("Unsaved edits will be lost if you close now."))
                    .primaryButtonText("Save")
                    .secondaryButtonText("Don't save")
                    .closeButtonText("Cancel")
                    .defaultButton(Fluent2ContentDialogDefaultButton.PRIMARY)
                    .onResult(r -> ctx.onEvent().accept("ContentDialog: " + r)));
        }).controlStyle(ControlStyle.OUTLINE);
    }

    /// Detail preview for Fluent2ContentDialog.
    static WidgetSpec fluent2ContentDialogDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                mutedText("WinUI 3 two-zone modal dialog with equal-width action row."),
                fluent2ContentDialogCard(ctx, m));
    }

    /// Card preview for Fluent2Flyout.
    static WidgetSpec fluent2FlyoutCard(CatalogPreviewContext ctx, StudioMessages m) {
        var open = Signal.ofBoolean(false);
        return Fluent2Flyout.controlled(open, open::set,
                ActionButton.of("Show Flyout", () -> open.set(!open.peek())).controlStyle(ControlStyle.OUTLINE),
                () -> col(
                        Fluent2Text.of("Quick options", Fluent2TypeScale.BODY_STRONG),
                        mutedText("Acrylic surface with 8dp corners.")));
    }

    /// Detail preview for Fluent2Flyout and menu flyout.
    static WidgetSpec fluent2FlyoutDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                fluent2FlyoutCard(ctx, m),
                Fluent2Flyout.menu(
                        ActionButton.of("Menu Flyout", () -> {}).controlStyle(ControlStyle.OUTLINE),
                        List.of(
                                MenuItem.of("Rename", () -> ctx.onEvent().accept("Flyout: Rename")),
                                MenuItem.separator(),
                                MenuItem.of("Duplicate", () -> ctx.onEvent().accept("Flyout: Duplicate")))));
    }

    /// Card preview for Fluent2ListItem.
    static WidgetSpec fluent2ListItemCard(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.ofBoolean(true);
        return col(
                Fluent2ListItem.of("Display").icon(StandardIcon.EYE).selected(selected).onClick(() -> selected.set(true)),
                Fluent2ListItem.of("System").icon(StandardIcon.SETTINGS).selected(Signal.ofBoolean(false))
                        .onClick(() -> selected.set(false)));
    }

    /// Detail preview for Fluent2ListItem hierarchy depths.
    static WidgetSpec fluent2ListItemDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var active = Signal.of("display");
        return frame(col(
                Fluent2ListItem.of("Display").icon(StandardIcon.EYE)
                        .selected(Signal.computedBoolean(() -> "display".equals(active.get())))
                        .onClick(() -> active.set("display")),
                Fluent2ListItem.of("Night light").depth(1)
                        .selected(Signal.computedBoolean(() -> "night".equals(active.get())))
                        .onClick(() -> active.set("night")),
                Fluent2ListItem.of("Scale & layout").depth(1)
                        .selected(Signal.computedBoolean(() -> "scale".equals(active.get())))
                        .onClick(() -> active.set("scale"))));
    }

    /// Card preview for Fluent2Persona.
    static WidgetSpec fluent2PersonaCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Fluent2Persona.of("Ada Lovelace")
                .secondaryText("Principal Engineer")
                .presence(Fluent2Presence.AVAILABLE)
                .size(Fluent2PersonaSize.SIZE_40);
    }

    /// Detail preview for Fluent2Persona size tiers and presence indicators.
    static WidgetSpec fluent2PersonaDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Presence States"),
                wrapRow(
                        Fluent2Persona.of("Ada Lovelace").secondaryText("Available")
                                .presence(Fluent2Presence.AVAILABLE).size(Fluent2PersonaSize.SIZE_32),
                        Fluent2Persona.of("Grace Hopper").secondaryText("Away")
                                .presence(Fluent2Presence.AWAY).size(Fluent2PersonaSize.SIZE_32),
                        Fluent2Persona.of("Alan Turing").secondaryText("Busy")
                                .presence(Fluent2Presence.BUSY).size(Fluent2PersonaSize.SIZE_32),
                        Fluent2Persona.of("Margaret Hamilton").secondaryText("Do not disturb")
                                .presence(Fluent2Presence.DO_NOT_DISTURB).size(Fluent2PersonaSize.SIZE_32),
                        Fluent2Persona.of("Linus Torvalds").secondaryText("Offline")
                                .presence(Fluent2Presence.OFFLINE).size(Fluent2PersonaSize.SIZE_32)),
                caption("Size Tiers"),
                wrapRow(
                        Fluent2Persona.of("Size 24").size(Fluent2PersonaSize.SIZE_24),
                        Fluent2Persona.of("Size 48").secondaryText("Design Systems").size(Fluent2PersonaSize.SIZE_48),
                        Fluent2Persona.of("Size 56").secondaryText("Core UI").tertiaryText("In a call")
                                .presence(Fluent2Presence.AVAILABLE).size(Fluent2PersonaSize.SIZE_56)));
    }
}
