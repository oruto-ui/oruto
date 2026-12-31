package org.glavo.oruto.example.gallery;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.FloatSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.View;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.toast.ToastRequest;
import org.glavo.oruto.core.widgets.AdaptivePair;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ResponsiveGrid;
import org.glavo.oruto.core.widgets.Show;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.Wrap;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemePalette;
import org.glavo.oruto.theme.fluent2.component.Fluent2Expander;
import org.glavo.oruto.theme.fluent2.component.Fluent2InfoBar;
import org.glavo.oruto.theme.fluent2.component.Fluent2SettingsCard;
import org.glavo.oruto.theme.fluent2.component.Fluent2Surface;
import org.glavo.oruto.theme.fluent2.component.Fluent2SurfaceKind;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.theme.spectrum2.Spectrum2Accent;
import org.glavo.oruto.theme.spectrum2.Spectrum2Appearance;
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
import org.glavo.oruto.widgets.ButtonMatrix;
import org.glavo.oruto.widgets.ButtonMatrixCell;
import org.glavo.oruto.widgets.ButtonMatrixRow;
import org.glavo.oruto.widgets.ButtonMatrixStyle;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.Checkbox;
import org.glavo.oruto.widgets.ColorPicker;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.ContextMenu;
import org.glavo.oruto.widgets.DatePicker;
import org.glavo.oruto.widgets.Dialog;
import org.glavo.oruto.widgets.DialogController;
import org.glavo.oruto.widgets.Disclosure;
import org.glavo.oruto.widgets.Drawer;
import org.glavo.oruto.widgets.DrawerController;
import org.glavo.oruto.widgets.EmptyState;
import org.glavo.oruto.widgets.FormField;
import org.glavo.oruto.widgets.IconButton;
import org.glavo.oruto.widgets.IconButtonShape;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.InlineAlert;
import org.glavo.oruto.widgets.Menu;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.Modal;
import org.glavo.oruto.widgets.ModalController;
import org.glavo.oruto.widgets.NumberField;
import org.glavo.oruto.widgets.PasswordField;
import org.glavo.oruto.widgets.Popover;
import org.glavo.oruto.widgets.ProgressBar;
import org.glavo.oruto.widgets.SearchField;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.Skeleton;
import org.glavo.oruto.widgets.Slider;
import org.glavo.oruto.widgets.Spinner;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.Tabs;
import org.glavo.oruto.widgets.Tag;
import org.glavo.oruto.widgets.TagGroup;
import org.glavo.oruto.widgets.TextField;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.Tooltip;
import org.glavo.oruto.widgets.editor.TextArea;
import org.glavo.oruto.widgets.icon.Icon;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.osk.OSKKeyboard;
import org.glavo.oruto.widgets.osk.OSKLayouts;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Design System room pairing a live theme bar with tabbed forms, components, overlays, and palette tokens.
@NotNullByDefault
final class ControlsPage {
    /// Utility container only.
    private ControlsPage() {}

    /// Controllers shared by the page triggers and the shell overlay stack.
    @NotNullByDefault
    record Overlays(DialogController reset, DialogController apply, DrawerController drawer, ModalController preview) {}

    /// Declarative overlay specs mounted at the shell root.
    @NotNullByDefault
    record OverlaySpecs(Dialog reset, Dialog apply, Drawer drawer, Modal preview) {}

    /// Creates the overlay controllers for the form dialogs, notes drawer, and project preview modal.
    static Overlays overlays(GalleryState state) {
        return new Overlays(new DialogController(), new DialogController(),
                new DrawerController(), new ModalController());
    }

    /// Creates the declarative overlay specs wired to {@code overlays}.
    static OverlaySpecs overlaySpecs(GalleryState state, Overlays overlays) {
        var m = state.messages();
        var resetDialog = Dialog.of(overlays.reset(), m.ctResetTitle(), Text.of(m.ctResetBody()))
                .actions(m.reset(), m.cancel())
                .autoFocusCancel(true)
                .onConfirm(state::resetSettingsForm);

        var applyDialog = Dialog.of(overlays.apply(), m.ctApplyTitle(), Text.of(m.ctApplyBody()))
                .actions(m.apply(), m.cancel())
                .onConfirm(() -> state.toasts.show(ToastRequest.success(m.ctApplied())));

        var drawer = Drawer.of(overlays.drawer(), m.ctDrawer(), () -> notes(state))
                .footer(ActionButton.of(m.close(), overlays.drawer()::close));

        var preview = Modal.of(overlays.preview(), () -> Flex.block(
                GalleryComponents.text(state.theme, state.projectName.peek(), 18, 600, false),
                GalleryComponents.text(state.theme,
                        state.projectNotes.peek().isBlank() ? m.ctNotesHint() : state.projectNotes.peek(),
                        14, 400, true)).gap(12))
                .title(m.ctModal()).maxWidth(440).maxHeight(360);
        return new OverlaySpecs(resetDialog, applyDialog, drawer, preview);
    }

    /// Builds the Design System room with a persistent theme pack bar above four focused tabs.
    static WidgetSpec build(GalleryState state, Overlays overlays, @Nullable Runnable openInspector,
                            Consumer<Widget> openSummaryPopup) {
        var m = state.messages();
        var liveBadge = Switch.of(Signal.computed(() -> state.lastControlEvent.get().isEmpty()), empty -> empty
                ? Box.create()
                : GalleryComponents.badge(() -> state.lastControlEvent.get(), GalleryComponents.Tone.INFORMATIVE));
        WidgetSpec headerTrailing = liveBadge;
        if (openInspector != null) {
            var popOutBtn = ActionButton.of(m.mwOpen(), openInspector)
                    .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY);
            headerTrailing = Flex.inline(liveBadge, popOutBtn)
                    .gap(8f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER);
        }

        var header = GalleryComponents.pageHeader(state.theme, m.ctTitle(), m.ctSubtitle(), headerTrailing);
        // Keep the live theme pack selector mounted above Tabs so projectName stays mounted during pack switches.
        var themeBar = themeStudioBar(state);
        var tabs = Tabs.controlled(List.of(
                TabItem.of(GalleryState.DESIGN_TAB_FORM, m.ctTabForm(),
                        () -> Box.of(settingsFormCard(state, overlays.reset()::open, overlays.apply()::open,
                                openSummaryPopup)).paddingBlock(12f)),
                TabItem.of(GalleryState.DESIGN_TAB_COMPONENTS, m.ctTabComponents(),
                        () -> Box.of(
                                Flex.block(
                                        AdaptivePair.of(680f,
                                                buttonsCard(state),
                                                overlaysCard(state, overlays.drawer()::open, overlays.preview()::open))
                                                .gap(16f),
                                        feedbackCard(state),
                                        workspace(m),
                                        matrixAndOSKCard(state))
                                        .gap(14f)
                                        .crossAxisAlignment(CrossAxisAlignment.STRETCH))
                                .paddingBlock(12f)),
                TabItem.of(GalleryState.DESIGN_TAB_TOKENS, m.ctTabTokens(),
                        () -> Box.of(
                                Flex.block(pickersAndDisplayCard(state), paletteTokensCard(state))
                                        .gap(14f)
                                        .crossAxisAlignment(CrossAxisAlignment.STRETCH))
                                .paddingBlock(12f)),
                TabItem.of(GalleryState.DESIGN_TAB_MATERIAL3, m.m3Tab(),
                        () -> Box.of(Material3Page.build(state)).paddingBlock(12f))),
                state.designTab, state.designTab::set)
                .barTestTag("gallery.design.tabs");

        return Flex.block(header, themeBar, tabs)
                .gap(14f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Persistent live theme-pack and Spectrum 2 preset strip mounted above the Design System tabs.
    private static WidgetSpec themeStudioBar(GalleryState state) {
        var m = state.messages();
        var packs = SegmentedControl.controlled(List.of(
                        SegmentOption.of(GalleryState.ThemePack.ORUTO, m.themeOruto()),
                        SegmentOption.of(GalleryState.ThemePack.SPECTRUM2, m.themeSpectrum()),
                        SegmentOption.of(GalleryState.ThemePack.MATERIAL3, m.themeMaterial3()),
                        SegmentOption.of(GalleryState.ThemePack.FLUENT2, m.themeFluent2())),
                state.themePack, state.themePack::set)
                .size(ControlSize.S)
                .testTag("gallery.themePack")
                .semanticName(m.menuTheme());
        var presets = Switch.of(state.themePack, pack -> {
            if (pack == GalleryState.ThemePack.ORUTO) {
                var dots = Flex.inline(
                        paletteDot(state, ThemePalette::accent),
                        paletteDot(state, ThemePalette::informative),
                        paletteDot(state, ThemePalette::positive),
                        paletteDot(state, ThemePalette::notice),
                        paletteDot(state, ThemePalette::negative))
                        .gap(6f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER);
                return Flex.inline(
                        Flex.grow(1f, Box.create()),
                        dots,
                        GalleryComponents.badge(() -> GalleryState.appearanceLabel(
                                state.effectiveAppearance.get(), m), GalleryComponents.Tone.NEUTRAL))
                        .gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER);
            }
            if (pack == GalleryState.ThemePack.MATERIAL3) {
                var variant = ComboBox.controlled(List.of(Material3SchemeVariant.values()),
                        Enum::name, state.m3Variant, state.m3Variant::set);
                var contrast = ComboBox.controlled(List.of(0.0, 0.5, 1.0),
                        v -> v >= 0.99 ? m.m3High() : v >= 0.49 ? m.m3Medium() : m.m3Standard(),
                        state.m3Contrast, state.m3Contrast::set);
                var motion = ToggleSwitch.controlled(m.m3Expressive(), state.m3Expressive, state.m3Expressive::set);
                return Flex.inline(
                        Flex.grow(1f, Box.create()),
                        GalleryComponents.fieldLabel(state.theme, m.m3Variant()), variant,
                        GalleryComponents.fieldLabel(state.theme, m.m3Contrast()), contrast,
                        motion)
                        .gap(8f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER);
            }
            if (pack == GalleryState.ThemePack.FLUENT2) {
                return Fluent2Surface.of(
                        Fluent2SurfaceKind.ACRYLIC_DEFAULT,
                        Flex.column(
                                Fluent2InfoBar.of(
                                        Fluent2InfoBar.Severity.INFORMATIONAL,
                                        "Fluent 2", "Reactive Acrylic surface with automatic fallback"),
                                Fluent2SettingsCard.of("System appearance")
                                        .description("Adapts contrast, density, and transparency live")
                                        .icon(StandardIcon.EYE)
                                        .onClick(() -> {}),
                                Fluent2Expander.of(
                                        "Elevation & Materials",
                                        Text.of("1px top-light gradient borders and 2dp bottom Accent focus bars"))
                                        .icon(StandardIcon.INFO))
                                .gap(8f)
                                .crossAxisAlignment(CrossAxisAlignment.STRETCH))
                        .padding(10f);
            }
            var appearance = ComboBox.controlled(List.of(Spectrum2Appearance.values()),
                    value -> GalleryState.appearanceLabel(value, m), state.appearance, state::selectAppearance)
                    .semanticName(m.menuTheme());
            var accent = ComboBox.controlled(List.of(Spectrum2Accent.values()),
                    value -> GalleryState.accentLabel(value, m), state.s2Accent, state::selectAccent)
                    .semanticName(m.ctColorPicker());
            return Flex.inline(
                    Flex.grow(1f, Box.create()),
                    GalleryComponents.fieldLabel(state.theme, m.menuTheme()), appearance,
                    GalleryComponents.fieldLabel(state.theme, m.ctColorPicker()), accent)
                    .gap(10f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER);
        });
        var row = AdaptivePair.of(760f, packs, presets).gap(12f).weights(1.15f, 1.25f);
        return GalleryComponents.surfaceCard(Box.of(row).paddingBlock(0f));
    }

    /// Creates a compact circular live swatch dot for the theme studio strip.
    private static WidgetSpec paletteDot(GalleryState state, Function<ThemePalette, Color> extractor) {
        return Box.create()
                .size(12f, 12f)
                .cornerRadius(999f)
                .borderWidth(BorderWidth.dp(1f))
                .background(Signal.computed(() -> Brush.solid(extractor.apply(state.theme.get().palette()))))
                .borderColor(Signal.computed(() -> state.theme.get().palette().borderSubtle()));
    }

    /// Records control interaction feedback into both the header badge and status bar.
    private static void report(GalleryState state, String label) {
        String text = state.messages().ctPressed(label);
        state.lastControlEvent.set(text);
        state.statusMessage.set(text);
    }

    /// Builds the responsive two-column Workspace Settings form showcasing validation, tri-state flags, and ranges.
    private static WidgetSpec settingsFormCard(GalleryState state, Runnable openResetDialog, Runnable openApplyDialog,
                                               Consumer<Widget> openSummaryPopup) {
        var m = state.messages();
        var blank = Signal.computedBoolean(() -> state.projectName.get().isBlank());
        var shortKey = Signal.computedBoolean(() -> !state.accessKey.get().isEmpty() && state.accessKey.get().length() < 8);
        var projectInput = TextField.controlled(state.projectName, state.projectName::set)
                .clearable(true)
                .invalid(blank)
                .onSubmit(openApplyDialog)
                .inputTestTag("gallery.projectName");
        var keyInput = PasswordField.controlled(state.accessKey, state.accessKey::set)
                .invalid(shortKey);
        var keyStrength = ProgressBar.of(Signal.computedFloat(() -> {
            int len = state.accessKey.get().length();
            return len == 0 ? 0.08f : Math.min(1f, 0.2f + len * 0.1f);
        }));
        var envSelect = ComboBox.controlled(List.of("prod", "staging", "local"), key -> switch (key) {
            case "staging" -> m.ctEnvStaging();
            case "local" -> m.ctEnvLocal();
            default -> m.ctEnvProd();
        }, state.environment, state.environment::set);

        var tiers = SegmentedControl.controlled(List.of(
                        SegmentOption.of("standard", m.ctTierStandard()),
                        SegmentOption.of("perf", m.ctTierPerf()),
                        SegmentOption.of("edge", m.ctTierEdge())),
                state.tier, state.tier::set).fullWidth(true);
        var leftForm = Flex.block(
                FormField.of(m.ctProjectName(), projectInput).required(true)
                        .error(Signal.computed(() -> blank.get() ? m.ctRequired() : null)),
                FormField.of(m.ctAccessKey(), keyInput)
                        .description(Signal.computed(() -> state.accessKey.get().length() >= 8 ? m.ctKeyReady() : m.ctKeyHint()))
                        .error(Signal.computed(() -> shortKey.get() ? m.ctKeyHint() : null)),
                keyStrength,
                notes(state),
                FormField.of(m.ctEnv(), envSelect),
                FormField.of(m.ctTier(), tiers))
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
        var parentCheck = Checkbox.controlled(m.ctFeatAll(), state.allFeaturesState, requested -> {
            boolean enable = requested == CheckState.CHECKED || state.allFeaturesState.peek() != CheckState.CHECKED;
            state.featTelemetry.set(enable);
            state.featCaching.set(enable);
        });
        var childChecks = Box.of(
                Flex.block(
                        Checkbox.controlled(m.ctFeatTelemetry(),
                                Signal.computed(() -> state.featTelemetry.get() ? CheckState.CHECKED : CheckState.UNCHECKED),
                                v -> state.featTelemetry.set(v == CheckState.CHECKED)),
                        Checkbox.controlled(m.ctFeatCaching(),
                                Signal.computed(() -> state.featCaching.get() ? CheckState.CHECKED : CheckState.UNCHECKED),
                                v -> state.featCaching.set(v == CheckState.CHECKED)))
                        .gap(6f)
                        .crossAxisAlignment(CrossAxisAlignment.START))
                .paddingInline(18f);

        var budgetReadout = GalleryComponents.boundText(state.theme, () -> {
            var r = state.budgetRange.get();
            return Math.round(r.lower()) + "% – " + Math.round(r.upper()) + "%";
        }, 12f, 600, true).maxLines(1);
        WidgetSpec budgetSlider = () -> {
            var slider = RangeSlider.controlled(0, 100, 1, state.budgetRange, state.budgetRange::set);
            slider.style(s -> s
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(slider.environment()).palette().surfaceActive()))
                    .bind(StyleKey.BORDER_COLOR, () -> Theme.from(slider.environment()).palette().accent())
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(slider.environment()).palette().focusRing()));
            return slider;
        };

        var rightForm = Flex.block(
                GalleryComponents.fieldLabel(state.theme, m.ctFeatures()),
                parentCheck, childChecks,
                GalleryComponents.divider(state.vertical()),
                ToggleSwitch.controlled(m.ctLiveSync(), state.liveSync, state.liveSync::set),
                ToggleSwitch.controlled(m.ctStrictMode(), state.strictMode, state.strictMode::set),
                FormField.of(m.ctWorkers(), NumberField.controlled(
                        Signal.computedDouble(() -> state.workers.get().doubleValue()),
                        v -> state.workers.set(v))
                        .range(1, 64).suffix(m.ctThreads())),
                FormField.of(m.ctSearch(), SearchField.controlled(state.filter, state.filter::set)
                        .placeholder(m.ctSearch())),
                FormField.of(m.ctThreshold(), Slider.controlled(10, 100, 1,
                        Signal.computedDouble(() -> state.alertThreshold.get().doubleValue()),
                        v -> state.alertThreshold.set((float) v))
                        .showValueBubble(true)
                        .formatValue(v -> Math.round(v) + "%"))
                        .trailing(GalleryComponents.boundText(state.theme,
                                () -> Math.round(state.alertThreshold.get()) + "%", 12, 600, true)),
                Flex.inline(
                        Flex.grow(1f, GalleryComponents.fieldLabel(state.theme, m.ctBudget())),
                        budgetReadout)
                        .gap(8f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER),
                state.vertical() ? Box.of(budgetSlider).width(100f) : budgetSlider)
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);

        WidgetSpec summaryBtn = () -> {
            var holder = new Widget[1];
            var button = ActionButton.of(m.ctSummary(), () -> openSummaryPopup.accept(holder[0]))
                    .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE).size(ControlSize.S)
                    .leadingIcon(StandardIcon.INFO).materialize();
            holder[0] = button;
            return button;
        };

        var resetBtn = ActionButton.of(m.reset(), openResetDialog)
                .variant(ControlVariant.NEGATIVE).controlStyle(ControlStyle.QUIET).size(ControlSize.S);
        var applyBtn = ActionButton.of(m.apply(), openApplyDialog)
                .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL).size(ControlSize.S)
                .leadingIcon(StandardIcon.CHECK);

        var footer = Flex.inline(resetBtn, Flex.grow(1f, Box.create()), summaryBtn, applyBtn)
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        return GalleryComponents.surfaceCard(
                Flex.block(
                        GalleryComponents.sectionHeader(state.theme, m.ctFormTitle(), m.ctFormHelp(), null),
                        AdaptivePair.of(680f, leftForm, rightForm).gap(24f),
                        GalleryComponents.divider(state.vertical()),
                        footer)
                        .gap(14f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Showcases button variants, styles, sizes, icons, and the StandardIcon library.
    private static WidgetSpec buttonsCard(GalleryState state) {
        var m = state.messages();
        var fills = Wrap.of(
                ActionButton.of(m.ctAccent(), () -> report(state, m.ctAccent()))
                        .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL),
                ActionButton.of(m.ctPrimary(), () -> report(state, m.ctPrimary()))
                        .variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.FILL),
                ActionButton.of(m.ctDanger(), () -> report(state, m.ctDanger()))
                        .variant(ControlVariant.NEGATIVE).controlStyle(ControlStyle.FILL),
                ActionButton.of(m.ctDisabled(), () -> {}).disabled(true)).gap(8f);

        var outlines = Wrap.of(
                ActionButton.of(m.ctOutline(), () -> report(state, m.ctOutline()))
                        .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of(m.ctSecondary(), () -> report(state, m.ctSecondary()))
                        .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of(m.ctQuiet(), () -> report(state, m.ctQuiet()))
                        .variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.QUIET)).gap(8f);

        var sizes = Wrap.of(
                ActionButton.of(m.ctSmall(), () -> report(state, m.ctSmall())).size(ControlSize.S),
                ActionButton.of(m.ctMedium(), () -> report(state, m.ctMedium())).size(ControlSize.M)
                        .leadingIcon(StandardIcon.SEARCH),
                ActionButton.of(m.ctLarge(), () -> report(state, m.ctLarge())).size(ControlSize.L)
                        .trailingIcon(StandardIcon.CHEVRON_RIGHT))
                .gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER);

        var pinned = Signal.ofBoolean(false);
        var live = Signal.computedBoolean(state.liveSync::get);
        WidgetSpec customIconBtn = () -> IconButtonWidget.custom((canvas, bounds, ink, stroke) ->
                        GalleryIcons.paint(canvas, GalleryIcons.Icon.INSPECTOR, bounds, ink, stroke),
                m.ctCtxInspect(), () -> pinned.set(!pinned.peek()))
                .selected(Signal.computed(pinned::get))
                .controlStyle(ControlStyle.FILL).shape(IconButtonShape.CIRCLE);
        var actions = Wrap.of(
                IconButton.of(StandardIcon.CHECK, m.ctLiveSync(), () -> state.liveSync.set(!state.liveSync.peek()))
                        .selected(live).badgeDot(live, Tone.POSITIVE),
                IconButton.of(StandardIcon.INFO, m.ctSummary(), () -> report(state, m.ctSummary()))
                        .controlStyle(ControlStyle.OUTLINE).badgeCount(Signal.ofInt(12), Tone.INFORMATIVE),
                customIconBtn).gap(8);
        var icons = Wrap.of(
                Icon.of(StandardIcon.CHECK).size(17),
                Icon.of(StandardIcon.MINUS).size(17),
                Icon.of(StandardIcon.SEARCH).size(17),
                Icon.of(StandardIcon.INFO).size(17),
                Icon.of(StandardIcon.WARNING).size(17),
                Icon.of(StandardIcon.ERROR).size(17),
                Icon.of(StandardIcon.SUCCESS).size(17),
                Icon.of(StandardIcon.CLOSE).size(17),
                Icon.of(StandardIcon.CHEVRON_LEFT).size(17),
                Icon.of(StandardIcon.CHEVRON_RIGHT).size(17))
                .gap(14f).crossAxisAlignment(CrossAxisAlignment.CENTER);

        return GalleryComponents.surfaceCard(
                Flex.block(
                        GalleryComponents.sectionHeader(state.theme, m.ctButtonsTitle(), m.ctButtonsHelp(), null),
                        fills, outlines, sizes,
                        GalleryComponents.divider(state.vertical()),
                        GalleryComponents.fieldLabel(state.theme, m.ctIconsLabel()),
                        icons, actions)
                        .gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Showcases menus, context menus, tooltips, retained disclosures, progress indicators, and toast triggers.
    private static WidgetSpec overlaysCard(GalleryState state, Runnable openDrawer, Runnable openModal) {
        var m = state.messages();
        FloatSignal progress = Signal.ofFloat(0.64f);

        var menu = Menu.of(m.ctMenu(), List.of(
                MenuItem.of(m.ctMenuNew(), KeyboardAccelerator.primary(PhysicalKey.N),
                        () -> report(state, m.ctMenuNew())),
                MenuItem.of(m.ctMenuDup(), KeyboardAccelerator.primary(PhysicalKey.D),
                        () -> report(state, m.ctMenuDup())),
                MenuItem.separator(),
                MenuItem.disabled(m.ctMenuArchive()),
                MenuItem.of(m.ctMenuExport(), KeyboardAccelerator.primary(PhysicalKey.E),
                        () -> report(state, m.ctMenuExport()))));

        var open = Signal.ofBoolean(false);
        var trigger = ActionButton.of(m.ctQuickSettings(), () -> open.set(!open.peek()))
                .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE);
        var quick = Popover.controlled(open, open::set, trigger, () ->
                Flex.block(
                        Badge.of(Signal.computed(state.projectName::get), Tone.ACCENT),
                        ToggleSwitch.controlled(m.ctLiveSync(), state.liveSync, state.liveSync::set),
                        ToggleSwitch.controlled(m.ctStrictMode(), state.strictMode, state.strictMode::set))
                        .gap(8))
                .maxWidth(360);
        var tipBtn = Tooltip.of(
                ActionButton.of("?", () -> report(state, m.ctTooltipHint()))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                m.ctTooltipHint()).shortcut("F1");

        var ctxTarget = GalleryComponents.subtlePanel(state.theme,
                GalleryComponents.text(state.theme, m.ctContext(), 12.5f, 500, true).maxLines(1));
        var ctxMenu = ContextMenu.of(ctxTarget, List.of(
                MenuItem.of(m.ctCtxInspect(), () -> report(state, m.ctCtxInspect())),
                MenuItem.of(m.ctCtxCopy(), KeyboardAccelerator.primary(PhysicalKey.C),
                        () -> report(state, m.ctCtxCopy())),
                MenuItem.separator(),
                MenuItem.of(m.ctCtxReset(), () -> state.lastControlEvent.set(""))));

        var disclosure = Disclosure.of(m.ctDisclosure(),
                GalleryComponents.subtlePanel(state.theme,
                        GalleryComponents.text(state.theme, m.ctDisclosureBody(), 12f, 400, true).maxLines(3)))
                .keepMounted(true).initiallyExpanded(false);

        var bar = ProgressBar.of(progress);
        var progressRow = Flex.inline(
                ActionButton.of("−15%", () -> progress.set(Math.max(0f, progress.peek() - 0.15f)))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of("+15%", () -> progress.set(Math.min(1f, progress.peek() + 0.15f)))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                Flex.grow(1f, GalleryComponents.boundText(state.theme,
                        () -> Math.round(progress.get() * 100f) + "%", 12.5f, 600, true)),
                Spinner.create().fixedSize(20f, 20f))
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        var toasts = Wrap.of(
                ActionButton.of(m.ctToastInfo(), () -> state.toasts.show(ToastRequest.info(m.ctToastSample(m.ctToastInfo()))))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of(m.ctToastOk(), () -> state.toasts.show(ToastRequest.success(m.ctToastSample(m.ctToastOk()))))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of(m.ctToastWarn(), () -> state.toasts.show(ToastRequest.warning(m.ctToastSample(m.ctToastWarn()))))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of(m.ctToastErr(), () -> state.toasts.show(ToastRequest.error(m.ctToastSample(m.ctToastErr()))))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.NEGATIVE)).gap(6f);

        return GalleryComponents.surfaceCard(
                Flex.block(
                        GalleryComponents.sectionHeader(state.theme, m.ctOverlaysTitle(), m.ctOverlaysHelp(), null),
                        Flex.inline(menu, quick, tipBtn).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER),
                        Flex.inline(
                                ActionButton.of(m.ctDrawer(), openDrawer).size(ControlSize.S),
                                ActionButton.of(m.ctModal(), openModal).size(ControlSize.S)).gap(8),
                        ctxMenu,
                        disclosure,
                        GalleryComponents.fieldLabel(state.theme, m.ctProgressLabel()),
                        bar, progressRow,
                        toasts)
                        .gap(11f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Groups status indicators and feedback controls.
    private static WidgetSpec feedbackCard(GalleryState state) {
        var m = state.messages();
        var path = Breadcrumb.of(
                BreadcrumbItem.of(m.ctTitle(), () -> report(state, m.ctTitle())),
                BreadcrumbItem.of(m.ctFormTitle(), () -> report(state, m.ctFormTitle())),
                BreadcrumbItem.of(m.ctEnv(), () -> report(state, m.ctEnv())),
                BreadcrumbItem.current(m.ctFeatures())).maxVisible(3);
        var badges = Wrap.of(
                Badge.dot(Tone.POSITIVE),
                Badge.of(m.ctEnvProd(), Tone.POSITIVE).icon(StandardIcon.SUCCESS),
                Badge.of(m.ctTierPerf(), Tone.ACCENT).variant(BadgeVariant.SOLID),
                Badge.of(m.ctEnvStaging(), Tone.WARNING).variant(BadgeVariant.OUTLINE),
                Badge.count(128))
                .gap(6).crossAxisAlignment(CrossAxisAlignment.CENTER);
        var notice = Switch.of(state.showNotice, show -> show
                ? InlineAlert.of(Tone.INFORMATIVE, m.ctPreviewTitle(), m.ctPreviewBody())
                        .action(m.ctSummary(), () -> state.toasts.show(ToastRequest.info(state.projectName.peek())))
                        .dismissible(() -> state.showNotice.set(false))
                : ActionButton.of(m.ctRestoreNotice(), () -> state.showNotice.set(true)).controlStyle(ControlStyle.QUIET));
        var tags = Switch.of(state.showEdgeTag, show -> {
            var telemetry = Tag.of(m.ctFeatTelemetry()).selectable(state.featTelemetry, state.featTelemetry::set);
            var caching = Tag.of(m.ctFeatCaching()).selectable(state.featCaching, state.featCaching::set);
            return show ? TagGroup.of(telemetry, caching,
                    Tag.of(m.ctTierEdge(), Tone.INFORMATIVE).removable(() -> state.showEdgeTag.set(false)))
                    : Flex.block(TagGroup.of(telemetry, caching),
                            ActionButton.of(m.ctRestoreTag(), () -> state.showEdgeTag.set(true))
                                    .size(ControlSize.S).controlStyle(ControlStyle.QUIET)).gap(4);
        });
        var sections = Accordion.of(List.of(
                AccordionItem.of("modules", m.ctFeatures(), tags),
                AccordionItem.of("settings", m.ctFormTitle(),
                        () -> GalleryComponents.text(state.theme, m.ctFormHelp(), 13, 400, true)),
                AccordionItem.of("advanced", m.ctDisclosure(),
                        () -> ToggleSwitch.controlled(m.ctStrictMode(), state.strictMode, state.strictMode::set))))
                .initiallyExpanded("modules");
        return GalleryComponents.surfaceCard(Flex.block(path, notice, badges,
                GalleryComponents.divider(state.vertical()), sections)
                .gap(10)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Shows the live semantic palette tokens adapting across themes and accents.
    private static WidgetSpec paletteTokensCard(GalleryState state) {
        var m = state.messages();
        var grid = ResponsiveGrid.of(112f,
                swatch(state, m.ctTokAccent(), ThemePalette::accent),
                swatch(state, m.ctTokInfo(), ThemePalette::informative),
                swatch(state, m.ctTokPos(), ThemePalette::positive),
                swatch(state, m.ctTokNotice(), ThemePalette::notice),
                swatch(state, m.ctTokNeg(), ThemePalette::negative),
                swatch(state, m.ctTokSelect(), ThemePalette::selectionFill),
                swatch(state, m.ctTokSurface(), ThemePalette::surface),
                swatch(state, m.ctTokCanvas(), ThemePalette::canvas))
                .gap(10f).uniformRowHeight(false);
        return GalleryComponents.surfaceCard(
                Flex.block(GalleryComponents.sectionHeader(state.theme, m.ctPaletteTitle(), m.ctPaletteHelp(), null), grid)
                        .gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Builds a single reactive color swatch tile.
    private static WidgetSpec swatch(GalleryState state, String label, Function<ThemePalette, Color> extractor) {
        var chip = Box.create()
                .height(42f)
                .cornerRadius(8f)
                .borderWidth(BorderWidth.dp(1f))
                .background(Signal.computed(() -> Brush.solid(extractor.apply(state.theme.get().palette()))))
                .borderColor(Signal.computed(() -> state.theme.get().palette().borderSubtle()));
        return Flex.block(chip, GalleryComponents.text(state.theme, label, 11f, 500, true).maxLines(1))
                .gap(4f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Edits the same notes in the workspace and side sheet.
    static WidgetSpec notes(GalleryState state) {
        var m = state.messages();
        return FormField.of(m.ctNotes(), TextArea.controlled(state.projectNotes, state.projectNotes::set)
                .placeholder(m.ctNotesHint()).autoResize(2, 5).maxLength(240).showCharacterCount(true));
    }

    /// Demonstrates shared option data and dynamic reorderable tabs.
    private static WidgetSpec workspace(StudioMessages m) {
        var options = List.of(
                AutocompleteOption.grouped("overview", m.navOverview(), m.navDiscover()),
                AutocompleteOption.grouped("controls", m.navControls(), m.navDiscover()),
                AutocompleteOption.grouped("type", m.navTypography(), m.navDiscover()),
                AutocompleteOption.grouped("data", m.navData(), m.navWorkspaces()),
                AutocompleteOption.grouped("graphics", m.navGraphics(), m.navWorkspaces()),
                AutocompleteOption.grouped("platform", m.navPlatform(), m.navWorkspaces()));
        var single = Autocomplete.of(options, null).placeholder(m.ctSearch()).emptyText(m.cmdEmpty());
        var multiple = Autocomplete.multi(options, List.of("data")).placeholder(m.ctSearch()).emptyText(m.cmdEmpty());
        var pickers = AdaptivePair.of(620f,
                FormField.of(m.ctPicker(), single),
                FormField.of(m.ctTagsPicker(), multiple)).gap(16f);
        var next = Signal.ofInt(3);
        Function<Integer, TabItem<Integer>> tab = id -> TabItem.closable(id, m.ctTab() + " " + id,
                () -> Text.of(m.ctTabHelp()).fontSize(13).fontWeight(400));
        var items = Signal.of(List.of(tab.apply(1), tab.apply(2), tab.apply(3)));
        var selected = Signal.of(1);
        var tabs = Tabs.dynamic(items, selected, selected::set).onAdd(() -> {
            next.inc();
            var copy = new ArrayList<>(items.peek());
            copy.add(tab.apply(next.peek()));
            items.set(List.copyOf(copy));
            selected.set(next.peek());
        }).onClose(key -> {
            var copy = new ArrayList<>(items.peek());
            int index = 0;
            while (index < copy.size() && !copy.get(index).key().equals(key)) index++;
            if (index == copy.size()) return;
            copy.remove(index);
            if (selected.peek().equals(key) && !copy.isEmpty()) selected.set(copy.get(Math.min(index, copy.size() - 1)).key());
            items.set(List.copyOf(copy));
        }).onReorder((from, to) -> {
            var copy = new ArrayList<>(items.peek());
            copy.add(to, copy.remove((int) from));
            items.set(List.copyOf(copy));
        });
        return GalleryComponents.surfaceCard(Flex.block(pickers, tabs)
                .gap(12)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Showcases declarative {@link ButtonMatrix} variants (separated/connected, single/multi-select,
    /// hold-to-repeat) and the optional non-focus-stealing {@link OSKKeyboard}.
    private static WidgetSpec matrixAndOSKCard(GalleryState state) {
        return GalleryComponents.surfaceCard(new MatrixAndOSKView(state));
    }

    /// Declarative showcase view for {@link ButtonMatrix} and {@link OSKKeyboard}.
    @NotNullByDefault
    private record MatrixAndOSKView(GalleryState state) implements View {
        @Override
        public WidgetSource build(BuildContext cx) {
            var selectedTool = Signal.<@Nullable String>of("select");
            var activeFormats = Signal.of(Set.of("bold"));
            var repeatCount = Signal.ofInt(10);
            var showOSK = Signal.ofBoolean(false);
            var oskText = Signal.of("Tap keys below");
            var targetRef = new @Nullable TextInputClient[1];

            var toolMatrix = ButtonMatrix.singleSelect(
                    List.of(ButtonMatrixRow.of(
                            ButtonMatrixCell.of("select", "Select"),
                            ButtonMatrixCell.of("pen", "Pen"),
                            ButtonMatrixCell.of("crop", "Crop"))),
                    selectedTool,
                    id -> {
                        selectedTool.set(id);
                        report(state, "Tool: " + (id == null ? "none" : id));
                    })
                    .style(ButtonMatrixStyle.SEPARATED)
                    .size(ControlSize.S);

            var formatMatrix = ButtonMatrix.multiSelect(
                    List.of(ButtonMatrixRow.of(
                            ButtonMatrixCell.of("bold", "B"),
                            ButtonMatrixCell.of("italic", "I"),
                            ButtonMatrixCell.of("underline", "U"),
                            ButtonMatrixCell.of("strike", "S"))),
                    activeFormats,
                    next -> {
                        activeFormats.set(next);
                        report(state, "Format: " + next);
                    })
                    .style(ButtonMatrixStyle.CONNECTED)
                    .size(ControlSize.S);

            var stepperMatrix = ButtonMatrix.of(
                    ButtonMatrixRow.of(
                            ButtonMatrixCell.of("dec", "−").repeatable(true),
                            ButtonMatrixCell.of("reset", "0"),
                            ButtonMatrixCell.of("inc", "+").repeatable(true).variant(ControlVariant.ACCENT)))
                    .style(ButtonMatrixStyle.CONNECTED)
                    .size(ControlSize.S)
                    .onActivate(id -> {
                        int next = switch (id) {
                            case "dec" -> repeatCount.peek() - 1;
                            case "inc" -> repeatCount.peek() + 1;
                            default -> 0;
                        };
                        repeatCount.set(next);
                        report(state, "Counter: " + next);
                    });

            var matrices = Flex.row(
                    Flex.column(Text.of("Separated · Single").fontSize(12f).fontWeight(600), toolMatrix).gap(6f),
                    Flex.column(Text.of("Connected · Multi").fontSize(12f).fontWeight(600), formatMatrix).gap(6f),
                    Flex.column(
                            Text.of(Signal.computed(() -> "Hold-to-repeat (" + repeatCount.get() + ")"))
                                    .fontSize(12f).fontWeight(600),
                            stepperMatrix)
                            .gap(6f))
                    .gap(16f)
                    .crossAxisAlignment(CrossAxisAlignment.START);

            var oskToggle = ToggleSwitch.controlled("Show On-Screen Keyboard", showOSK, showOSK::set);
            var oskSection = Show.when(showOSK, () -> Flex.column(
                    new OSKTargetInputSpec(oskText, targetRef),
                    OSKKeyboard.of(() -> targetRef[0]).layout(OSKLayouts.qwerty()).onDismiss(() -> showOSK.set(false)))
                    .gap(8f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH));

            return Flex.column(
                    Text.of("ButtonMatrix & On-Screen Keyboard").fontSize(15f).fontWeight(600),
                    matrices,
                    oskToggle,
                    oskSection)
                    .gap(12f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
        }
    }

    /// Leaf spec hosting a controlled {@link TextFieldWidget} exposing its {@link TextInputClient} to {@link OSKKeyboard}.
    @NotNullByDefault
    private record OSKTargetInputSpec(Signal<String> text, @Nullable TextInputClient[] targetRef) implements WidgetSpec {
        @Override
        public Widget materialize() {
            var field = TextFieldWidget.controlled(text, text::set).placeholder("Focus or tap on-screen keys");
            targetRef[0] = field.input();
            return field;
        }
    }

    /// Showcases ColorPicker, single/range DatePicker, Avatar/AvatarGroup, Skeleton, and EmptyState.
    private static WidgetSpec pickersAndDisplayCard(GalleryState state) {
        var m = state.messages();
        var colorPicker = ColorPicker.controlled(state.accentPreview, state.accentPreview::set);
        var singleDate = DatePicker.controlled(state.releaseDate, state.releaseDate::set).clearable(true);
        var rangeDate = DatePicker.controlledRange(state.sprintRange, state.sprintRange::set).clearable(true);

        var pickerRow = ResponsiveGrid.of(210f,
                FormField.of(m.ctColorPicker(), colorPicker),
                FormField.of(m.ctDatePicker(), singleDate),
                FormField.of(m.ctDateRange(), rangeDate))
                .gap(16f).uniformRowHeight(false);

        var avatars = Flex.inline(
                Avatar.of("Alice Chen").size(ControlSize.M).status(AvatarStatus.ONLINE),
                Avatar.of("Devon Park").size(ControlSize.M).shape(AvatarShape.ROUNDED).status(AvatarStatus.AWAY),
                Avatar.of("Maya Patel").size(ControlSize.M).status(AvatarStatus.BUSY),
                GalleryComponents.divider(true),
                AvatarGroup.of(
                        Avatar.of("Lin Wan"),
                        Avatar.of("Noah Kim"),
                        Avatar.of("Sora Sato"),
                        Avatar.of("Tariq Ali"),
                        Avatar.of("Elena Ro"),
                        Avatar.of("Omar Z")).maxVisible(4).size(32f))
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        var toggle = ToggleSwitch.controlled(m.ctSkeletonToggle(), state.loadingPreview, state.loadingPreview::set);
        var previewSlot = Switch.of(Signal.computed(state.loadingPreview::get), loading -> loading
                ? GalleryComponents.subtlePanel(state.theme,
                        Flex.inline(
                                Skeleton.circle(36f),
                                Flex.grow(1f, Flex.block(
                                        Skeleton.textLine(0.85f),
                                        Skeleton.textLine(0.70f),
                                        Skeleton.textLine(0.55f)).gap(6f)))
                                .gap(12f)
                                .crossAxisAlignment(CrossAxisAlignment.CENTER))
                : GalleryComponents.subtlePanel(state.theme,
                        EmptyState.of(m.ctEmptyTitle(), m.ctEmptyBody())
                                .icon(StandardIcon.SEARCH)
                                .compact(true)
                                .primaryAction(ActionButton.of(m.ctSkeletonToggle(),
                                        () -> state.loadingPreview.set(true))
                                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE))));

        return GalleryComponents.surfaceCard(Flex.block(
                GalleryComponents.sectionHeader(state.theme, m.ctPickersTitle(), null, null),
                pickerRow,
                GalleryComponents.divider(state.vertical()),
                AdaptivePair.of(620f,
                        Flex.block(GalleryComponents.fieldLabel(state.theme, m.ctAvatars()), avatars).gap(6f),
                        toggle).gap(12f).weights(1.5f, 1f),
                previewSlot)
                .gap(14f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }
}
