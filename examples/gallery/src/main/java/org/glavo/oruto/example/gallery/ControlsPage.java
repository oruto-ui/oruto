package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.widgets.AdaptivePairWidget;
import org.glavo.oruto.core.widgets.ResponsiveGridWidget;
import org.glavo.oruto.core.widgets.WrapWidget;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.FloatSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.View;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.Show;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.theme.spectrum2.Spectrum2Accent;
import org.glavo.oruto.theme.spectrum2.Spectrum2Appearance;
import org.glavo.oruto.widgets.AccordionWidget;
import org.glavo.oruto.widgets.AccordionItem;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.AutocompleteWidget;
import org.glavo.oruto.widgets.AutocompleteOption;
import org.glavo.oruto.widgets.AvatarWidget;
import org.glavo.oruto.widgets.AvatarGroupWidget;
import org.glavo.oruto.widgets.AvatarShape;
import org.glavo.oruto.widgets.AvatarStatus;
import org.glavo.oruto.widgets.BadgeWidget;
import org.glavo.oruto.widgets.BadgeVariant;
import org.glavo.oruto.widgets.BreadcrumbWidget;
import org.glavo.oruto.widgets.BreadcrumbItem;
import org.glavo.oruto.widgets.ButtonMatrix;
import org.glavo.oruto.widgets.ButtonMatrixCell;
import org.glavo.oruto.widgets.ButtonMatrixRow;
import org.glavo.oruto.widgets.ButtonMatrixStyle;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.CheckboxWidget;
import org.glavo.oruto.widgets.ColorPickerWidget;
import org.glavo.oruto.widgets.ComboBoxWidget;
import org.glavo.oruto.widgets.ContextMenuWidget;
import org.glavo.oruto.widgets.DatePickerWidget;
import org.glavo.oruto.widgets.DialogWidget;
import org.glavo.oruto.widgets.DisclosureWidget;
import org.glavo.oruto.widgets.DrawerWidget;
import org.glavo.oruto.widgets.EmptyStateWidget;
import org.glavo.oruto.widgets.FormFieldWidget;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.IconButtonShape;
import org.glavo.oruto.widgets.InlineAlertWidget;
import org.glavo.oruto.widgets.MenuWidget;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.ModalWidget;
import org.glavo.oruto.widgets.NumberFieldWidget;
import org.glavo.oruto.widgets.PasswordFieldWidget;
import org.glavo.oruto.widgets.PopoverWidget;
import org.glavo.oruto.widgets.ProgressBarWidget;
import org.glavo.oruto.widgets.SearchFieldWidget;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.widgets.SkeletonWidget;
import org.glavo.oruto.widgets.SliderWidget;
import org.glavo.oruto.widgets.SpinnerWidget;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.TabsWidget;
import org.glavo.oruto.widgets.TagWidget;
import org.glavo.oruto.widgets.TagGroupWidget;
import org.glavo.oruto.widgets.editor.TextAreaWidget;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.core.toast.ToastRequest;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.TooltipWidget;
import org.glavo.oruto.widgets.icon.IconWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.osk.OSKKeyboard;
import org.glavo.oruto.widgets.osk.OSKLayouts;
import org.glavo.oruto.theme.fluent2.Fluent2Surface;
import org.glavo.oruto.theme.fluent2.Fluent2SurfaceKind;
import org.glavo.oruto.theme.fluent2.component.Fluent2Expander;
import org.glavo.oruto.theme.fluent2.component.Fluent2InfoBar;
import org.glavo.oruto.theme.fluent2.component.Fluent2SettingsCard;
import java.util.Set;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemePalette;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Design System room pairing a live theme bar with tabbed forms, components, overlays, and palette tokens.
@NotNullByDefault
final class ControlsPage {
    /// Utility container only.
    private ControlsPage() {}

    /// Controls shared by the page and its containing stack.
    @NotNullByDefault
    record Overlays(DialogWidget reset, DialogWidget apply, DrawerWidget drawer, ModalWidget preview) {}

    /// Creates the form dialogs, notes drawer and project preview.
    static Overlays overlays(GalleryState state) {
        var m = state.messages();
        var resetDialog = DialogWidget.of(m.ctResetTitle(), TextWidget.of(m.ctResetBody()))
                .actions(m.reset(), m.cancel()).autoFocusCancel(true)
                .onConfirm(state::resetSettingsForm);

        var applyDialog = DialogWidget.of(m.ctApplyTitle(), TextWidget.of(m.ctApplyBody()))
                .actions(m.apply(), m.cancel())
                .onConfirm(() -> state.toasts.show(ToastRequest.success(m.ctApplied())));

        var drawer = DrawerWidget.of(m.ctDrawer(), () -> notes(state));
        drawer.footer(ActionButtonWidget.of(m.close(), drawer::close));
        var preview = ModalWidget.of(() -> FlexWidget.create(FlexDirection.BLOCK).gap(12).children(
                GalleryComponents.text(state.projectName.peek(), 18, 600, false),
                GalleryComponents.text(state.projectNotes.peek().isBlank() ? m.ctNotesHint() : state.projectNotes.peek(),
                        14, 400, true))).title(m.ctModal()).maxWidth(440).maxHeight(360);
        return new Overlays(resetDialog, applyDialog, drawer, preview);
    }

    /// Builds the Design System room with a persistent theme pack bar above three focused tabs.
    static Widget build(GalleryState state, Overlays overlays, @Nullable Runnable openInspector,
                        Consumer<Widget> openSummaryPopup) {
        var m = state.messages();
        var liveBadge = SwitchWidget.of(Signal.computed(() -> state.lastControlEvent.get().isEmpty()), empty -> empty
                ? BoxWidget.create()
                : GalleryComponents.badge(() -> state.lastControlEvent.get(), GalleryComponents.Tone.INFORMATIVE));
        Widget headerTrailing = liveBadge;
        if (openInspector != null) {
            var popOutBtn = ActionButtonWidget.of(m.mwOpen(), openInspector)
                    .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY);
            headerTrailing = FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(liveBadge, popOutBtn);
        }

        var header = GalleryComponents.pageHeader(m.ctTitle(), m.ctSubtitle(), headerTrailing);
        // Keep the live theme pack selector mounted above Tabs so projectName stays mounted during pack switches.
        var themeBar = themeStudioBar(state);
        var tabs = TabsWidget.controlled(List.of(
                TabItem.of(GalleryState.DESIGN_TAB_FORM, m.ctTabForm(),
                        () -> BoxWidget.create().style(s -> s.paddingBlock(12f)).child(
                                settingsFormCard(state, overlays.reset()::open, overlays.apply()::open, openSummaryPopup))),
                TabItem.of(GalleryState.DESIGN_TAB_COMPONENTS, m.ctTabComponents(),
                        () -> BoxWidget.create().style(s -> s.paddingBlock(12f)).child(
                                FlexWidget.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                                        .children(
                                                AdaptivePairWidget.of(680f,
                                                        buttonsCard(state),
                                                        overlaysCard(state, overlays.drawer()::open, overlays.preview()::open)).gap(16f),
                                                feedbackCard(state),
                                                workspace(m),
                                                matrixAndOSKCard(state)))),
                TabItem.of(GalleryState.DESIGN_TAB_TOKENS, m.ctTabTokens(),
                        () -> BoxWidget.create().style(s -> s.paddingBlock(12f)).child(
                                FlexWidget.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                                        .children(pickersAndDisplayCard(state), paletteTokensCard(state)))),
                TabItem.of(GalleryState.DESIGN_TAB_MATERIAL3, m.m3Tab(),
                        () -> BoxWidget.create().style(s -> s.paddingBlock(12f)).child(Material3Page.build(state)))),
                state.designTab, state.designTab::set);
        tabs.bar().testTag("gallery.design.tabs");

        return FlexWidget.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(header, themeBar, tabs);
    }

    /// Persistent live theme-pack and Spectrum 2 preset strip mounted above the Design System tabs.
    private static Widget themeStudioBar(GalleryState state) {
        var m = state.messages();
        var packs = SegmentedControlWidget.controlled(List.of(
                        SegmentOption.of(GalleryState.ThemePack.ORUTO, m.themeOruto()),
                        SegmentOption.of(GalleryState.ThemePack.SPECTRUM2, m.themeSpectrum()),
                        SegmentOption.of(GalleryState.ThemePack.MATERIAL3, m.themeMaterial3()),
                        SegmentOption.of(GalleryState.ThemePack.FLUENT2, m.themeFluent2())),
                state.themePack, state.themePack::set).size(ControlSize.S);
        packs.testTag("gallery.themePack");
        packs.semanticName(m.menuTheme());
        var presets = SwitchWidget.of(state.themePack, pack -> {
            if (pack == GalleryState.ThemePack.ORUTO) {
                var dots = FlexWidget.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(paletteDot(ThemePalette::accent), paletteDot(ThemePalette::informative),
                                paletteDot(ThemePalette::positive), paletteDot(ThemePalette::notice),
                                paletteDot(ThemePalette::negative));
                return FlexWidget.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(FlexLayoutData.grow(1).applyTo(BoxWidget.create()), dots,
                                GalleryComponents.badge(() -> GalleryState.appearanceLabel(
                                        state.effectiveAppearance.get(), m), GalleryComponents.Tone.NEUTRAL));
            }
            if (pack == GalleryState.ThemePack.MATERIAL3) {
                var variant = ComboBoxWidget.controlled(List.of(Material3SchemeVariant.values()),
                        Enum::name, state.m3Variant, state.m3Variant::set);
                var contrast = ComboBoxWidget.controlled(List.of(0.0, 0.5, 1.0),
                        v -> v >= 0.99 ? m.m3High() : v >= 0.49 ? m.m3Medium() : m.m3Standard(),
                        state.m3Contrast, state.m3Contrast::set);
                var motion = ToggleSwitchWidget.controlled(m.m3Expressive(), state.m3Expressive, state.m3Expressive::set);
                return FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(FlexLayoutData.grow(1).applyTo(BoxWidget.create()),
                                GalleryComponents.fieldLabel(m.m3Variant()), variant,
                                GalleryComponents.fieldLabel(m.m3Contrast()), contrast, motion);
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
            var appearance = ComboBoxWidget.controlled(List.of(Spectrum2Appearance.values()),
                    value -> GalleryState.appearanceLabel(value, m), state.appearance, state::selectAppearance);
            var accent = ComboBoxWidget.controlled(List.of(Spectrum2Accent.values()),
                    value -> GalleryState.accentLabel(value, m), state.s2Accent, state::selectAccent);
            appearance.semanticName(m.menuTheme());
            accent.semanticName(m.ctColorPicker());
            return FlexWidget.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(FlexLayoutData.grow(1).applyTo(BoxWidget.create()),
                            GalleryComponents.fieldLabel(m.menuTheme()), appearance,
                            GalleryComponents.fieldLabel(m.ctColorPicker()), accent);
        });
        var row = AdaptivePairWidget.of(700f, packs, presets).gap(12f).weights(1f, 1.4f);
        var card = GalleryComponents.surfaceCard(row);
        card.style(s -> s.paddingBlock(10f));
        return card;
    }

    /// Creates a compact circular live swatch dot for the theme studio strip.
    private static Widget paletteDot(Function<ThemePalette, Color> extractor) {
        var dot = BoxWidget.create().size(12f, 12f);
        dot.style(s -> s.rounded(999f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(extractor.apply(Theme.from(dot.environment()).palette())))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(dot.environment()).palette().borderSubtle()));
        return dot;
    }

    /// Records control interaction feedback into both the header badge and status bar.
    private static void report(GalleryState state, String label) {
        String text = state.messages().ctPressed(label);
        state.lastControlEvent.set(text);
        state.statusMessage.set(text);
    }

    /// Builds the responsive two-column Workspace Settings form showcasing validation, tri-state flags, and ranges.
    private static Widget settingsFormCard(GalleryState state, Runnable openResetDialog, Runnable openApplyDialog,
                                           Consumer<Widget> openSummaryPopup) {
        var m = state.messages();
        var blank = Signal.computed(() -> state.projectName.get().isBlank());
        var shortKey = Signal.computed(() -> !state.accessKey.get().isEmpty() && state.accessKey.get().length() < 8);
        var projectInput = TextFieldWidget.controlled(state.projectName, state.projectName::set)
                .clearable(true).invalid(blank).onSubmit(openApplyDialog);
        projectInput.input().testTag("gallery.projectName");
        var keyInput = PasswordFieldWidget.controlled(state.accessKey, state.accessKey::set).invalid(shortKey);
        var keyStrength = ProgressBarWidget.controlled(Signal.computedFloat(() -> {
            int len = state.accessKey.get().length();
            return len == 0 ? 0.08f : Math.min(1f, 0.2f + len * 0.1f);
        }));
        var envSelect = ComboBoxWidget.controlled(List.of("prod", "staging", "local"), key -> switch (key) {
            case "staging" -> m.ctEnvStaging();
            case "local" -> m.ctEnvLocal();
            default -> m.ctEnvProd();
        }, state.environment, state.environment::set);

        var tiers = SegmentedControlWidget.controlled(List.of(
                SegmentOption.of("standard", m.ctTierStandard()),
                SegmentOption.of("perf", m.ctTierPerf()),
                SegmentOption.of("edge", m.ctTierEdge())),
                state.tier, state.tier::set).fullWidth(true);
        var leftForm = FlexWidget.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FormFieldWidget.of(m.ctProjectName(), projectInput).required(true)
                        .error(Signal.computed(() -> blank.get() ? m.ctRequired() : null)),
                FormFieldWidget.of(m.ctAccessKey(), keyInput)
                        .description(() -> state.accessKey.get().length() >= 8 ? m.ctKeyReady() : m.ctKeyHint())
                        .error(Signal.computed(() -> shortKey.get() ? m.ctKeyHint() : null)),
                keyStrength,
                notes(state),
                FormFieldWidget.of(m.ctEnv(), envSelect),
                FormFieldWidget.of(m.ctTier(), tiers));
        var parentCheck = CheckboxWidget.controlled(m.ctFeatAll(), state.allFeaturesState, requested -> {
            boolean enable = requested == CheckState.CHECKED || state.allFeaturesState.peek() != CheckState.CHECKED;
            state.featTelemetry.set(enable);
            state.featCaching.set(enable);
        });
        var childChecks = BoxWidget.create().style(s -> s.paddingInline(18f)).child(
                FlexWidget.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.START).children(
                        CheckboxWidget.controlled(m.ctFeatTelemetry(),
                                Signal.computed(() -> state.featTelemetry.get() ? CheckState.CHECKED : CheckState.UNCHECKED),
                                v -> state.featTelemetry.set(v == CheckState.CHECKED)),
                        CheckboxWidget.controlled(m.ctFeatCaching(),
                                Signal.computed(() -> state.featCaching.get() ? CheckState.CHECKED : CheckState.UNCHECKED),
                                v -> state.featCaching.set(v == CheckState.CHECKED))));

        var budgetReadout = GalleryComponents.boundText(() -> {
            var r = state.budgetRange.get();
            return Math.round(r.lower()) + "% – " + Math.round(r.upper()) + "%";
        }, 12f, 600, true).maxLines(1);
        var budgetSlider = RangeSlider.controlled(0, 100, 1, state.budgetRange, state.budgetRange::set);
        budgetSlider.style(s -> s
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(budgetSlider.environment()).palette().surfaceActive()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(budgetSlider.environment()).palette().accent())
                .bind(StyleKey.FOREGROUND, () -> Theme.from(budgetSlider.environment()).palette().focusRing()));

        var rightForm = FlexWidget.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                GalleryComponents.fieldLabel(m.ctFeatures()),
                parentCheck, childChecks,
                GalleryComponents.divider(state.vertical()),
                ToggleSwitchWidget.controlled(m.ctLiveSync(), state.liveSync, state.liveSync::set),
                ToggleSwitchWidget.controlled(m.ctStrictMode(), state.strictMode, state.strictMode::set),
                FormFieldWidget.of(m.ctWorkers(), NumberFieldWidget.controlled(state.workers, state.workers::set)
                        .range(1, 64).suffix(m.ctThreads())),
                FormFieldWidget.of(m.ctSearch(), SearchFieldWidget.controlled(state.filter, state.filter::set)
                        .placeholder(m.ctSearch())),
                FormFieldWidget.of(m.ctThreshold(), SliderWidget.controlled(10, 100, 1,
                        Signal.computed(() -> state.alertThreshold.get().doubleValue()),
                        v -> state.alertThreshold.set(v.floatValue())).showValueBubble(true)
                        .formatValue(v -> Math.round(v) + "%"))
                        .trailing(GalleryComponents.boundText(() -> Math.round(state.alertThreshold.get())
                                + "%", 12, 600, true)),
                FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        FlexLayoutData.grow(1).applyTo(GalleryComponents.fieldLabel(m.ctBudget())),
                        budgetReadout),
                state.vertical() ? BoxWidget.create().width(100f).child(budgetSlider) : budgetSlider);

        var summaryBtn = ActionButtonWidget.of(m.ctSummary(), () -> {})
                .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE).size(ControlSize.S)
                .leadingIcon(StandardIcon.INFO);
        summaryBtn.onClick(() -> openSummaryPopup.accept(summaryBtn));

        var resetBtn = ActionButtonWidget.of(m.reset(), openResetDialog)
                .variant(ControlVariant.NEGATIVE).controlStyle(ControlStyle.QUIET).size(ControlSize.S);
        var applyBtn = ActionButtonWidget.of(m.apply(), openApplyDialog)
                .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL).size(ControlSize.S)
                .leadingIcon(StandardIcon.CHECK);

        var footer = FlexWidget.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(resetBtn, FlexLayoutData.grow(1).applyTo(BoxWidget.create()), summaryBtn, applyBtn);

        return GalleryComponents.surfaceCard(
                FlexWidget.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.ctFormTitle(), m.ctFormHelp(), null),
                        AdaptivePairWidget.of(680f, leftForm, rightForm).gap(24f),
                        GalleryComponents.divider(state.vertical()),
                        footer));
    }

    /// Showcases button variants, styles, sizes, icons, and the StandardIcon library.
    private static Widget buttonsCard(GalleryState state) {
        var m = state.messages();
        var fills = WrapWidget.create().gap(8f).children(
                ActionButtonWidget.of(m.ctAccent(), () -> report(state, m.ctAccent()))
                        .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL),
                ActionButtonWidget.of(m.ctPrimary(), () -> report(state, m.ctPrimary()))
                        .variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.FILL),
                ActionButtonWidget.of(m.ctDanger(), () -> report(state, m.ctDanger()))
                        .variant(ControlVariant.NEGATIVE).controlStyle(ControlStyle.FILL),
                ActionButtonWidget.of(m.ctDisabled(), () -> {}).disabled(true));

        var outlines = WrapWidget.create().gap(8f).children(
                ActionButtonWidget.of(m.ctOutline(), () -> report(state, m.ctOutline()))
                        .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.OUTLINE),
                ActionButtonWidget.of(m.ctSecondary(), () -> report(state, m.ctSecondary()))
                        .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                ActionButtonWidget.of(m.ctQuiet(), () -> report(state, m.ctQuiet()))
                        .variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.QUIET));

        var sizes = WrapWidget.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ActionButtonWidget.of(m.ctSmall(), () -> report(state, m.ctSmall())).size(ControlSize.S),
                ActionButtonWidget.of(m.ctMedium(), () -> report(state, m.ctMedium())).size(ControlSize.M)
                        .leadingIcon(StandardIcon.SEARCH),
                ActionButtonWidget.of(m.ctLarge(), () -> report(state, m.ctLarge())).size(ControlSize.L)
                        .trailingIcon(StandardIcon.CHEVRON_RIGHT));

        var pinned = Signal.of(false);
        var live = Signal.computed(state.liveSync::get);
        var actions = WrapWidget.create().gap(8).children(
                IconButtonWidget.of(StandardIcon.CHECK, m.ctLiveSync(), () -> state.liveSync.set(!state.liveSync.peek()))
                        .selected(live).badgeDot(live, Tone.POSITIVE),
                IconButtonWidget.of(StandardIcon.INFO, m.ctSummary(), () -> report(state, m.ctSummary()))
                        .controlStyle(ControlStyle.OUTLINE).badgeCount(Signal.ofInt(12), Tone.INFORMATIVE),
                IconButtonWidget.custom((canvas, bounds, ink, stroke) ->
                                GalleryIcons.paint(canvas, GalleryIcons.Icon.INSPECTOR, bounds, ink, stroke),
                        m.ctCtxInspect(), () -> pinned.set(!pinned.peek())).selected(pinned)
                        .controlStyle(ControlStyle.FILL).shape(IconButtonShape.CIRCLE));
        var icons = WrapWidget.create().gap(14f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                IconWidget.of(StandardIcon.CHECK).size(17),
                IconWidget.of(StandardIcon.MINUS).size(17),
                IconWidget.of(StandardIcon.SEARCH).size(17),
                IconWidget.of(StandardIcon.INFO).size(17),
                IconWidget.of(StandardIcon.WARNING).size(17),
                IconWidget.of(StandardIcon.ERROR).size(17),
                IconWidget.of(StandardIcon.SUCCESS).size(17),
                IconWidget.of(StandardIcon.CLOSE).size(17),
                IconWidget.of(StandardIcon.CHEVRON_LEFT).size(17),
                IconWidget.of(StandardIcon.CHEVRON_RIGHT).size(17));

        return GalleryComponents.surfaceCard(
                FlexWidget.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.ctButtonsTitle(), m.ctButtonsHelp(), null),
                        fills, outlines, sizes,
                        GalleryComponents.divider(state.vertical()),
                        GalleryComponents.fieldLabel(m.ctIconsLabel()),
                        icons, actions));
    }

    /// Showcases menus, context menus, tooltips, retained disclosures, progress indicators, and toast triggers.
    private static Widget overlaysCard(GalleryState state, Runnable openDrawer, Runnable openModal) {
        var m = state.messages();
        FloatSignal progress = Signal.ofFloat(0.64f);

        var menu = MenuWidget.of(m.ctMenu(), List.of(
                MenuItem.of(m.ctMenuNew(),
                        org.glavo.oruto.core.input.KeyboardAccelerator.primary(org.glavo.oruto.core.input.PhysicalKey.N),
                        () -> report(state, m.ctMenuNew())),
                MenuItem.of(m.ctMenuDup(),
                        org.glavo.oruto.core.input.KeyboardAccelerator.primary(org.glavo.oruto.core.input.PhysicalKey.D),
                        () -> report(state, m.ctMenuDup())),
                MenuItem.separator(),
                MenuItem.disabled(m.ctMenuArchive()),
                MenuItem.of(m.ctMenuExport(),
                        org.glavo.oruto.core.input.KeyboardAccelerator.primary(org.glavo.oruto.core.input.PhysicalKey.E),
                        () -> report(state, m.ctMenuExport()))));

        var open = Signal.ofBoolean(false);
        var trigger = ActionButtonWidget.of(m.ctQuickSettings(), () -> open.set(!open.peek()))
                .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE);
        var quick = PopoverWidget.controlled(trigger, open, open::set, () ->
                FlexWidget.create(FlexDirection.BLOCK).gap(8).children(
                        BadgeWidget.bind(state.projectName::get, Tone.ACCENT),
                        ToggleSwitchWidget.controlled(m.ctLiveSync(), state.liveSync, state.liveSync::set),
                        ToggleSwitchWidget.controlled(m.ctStrictMode(), state.strictMode, state.strictMode::set)))
                .maxWidth(360);
        var tipBtn = TooltipWidget.of(
                ActionButtonWidget.of("?", () -> report(state, m.ctTooltipHint()))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                m.ctTooltipHint()).shortcut("F1");

        var ctxTarget = GalleryComponents.subtlePanel(GalleryComponents.text(m.ctContext(), 12.5f, 500, true).maxLines(1));
        var ctxMenu = new ContextMenuWidget(ctxTarget, List.of(
                MenuItem.of(m.ctCtxInspect(), () -> report(state, m.ctCtxInspect())),
                MenuItem.of(m.ctCtxCopy(),
                        org.glavo.oruto.core.input.KeyboardAccelerator.primary(org.glavo.oruto.core.input.PhysicalKey.C),
                        () -> report(state, m.ctCtxCopy())),
                MenuItem.separator(),
                MenuItem.of(m.ctCtxReset(), () -> state.lastControlEvent.set(""))));

        var disclosure = DisclosureWidget.of(m.ctDisclosure(),
                GalleryComponents.subtlePanel(GalleryComponents.text(m.ctDisclosureBody(), 12f, 400, true).maxLines(3)))
                .keepMounted(true).initiallyExpanded(false);

        var bar = ProgressBarWidget.controlled(progress);
        var progressRow = FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ActionButtonWidget.of("−15%", () -> progress.set(Math.max(0f, progress.peek() - 0.15f)))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButtonWidget.of("+15%", () -> progress.set(Math.min(1f, progress.peek() + 0.15f)))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                FlexLayoutData.grow(1).applyTo(GalleryComponents.boundText(
                        () -> Math.round(progress.get() * 100f) + "%", 12.5f, 600, true)),
                SpinnerWidget.create().fixedSize(20f, 20f));

        var toasts = WrapWidget.create().gap(6f).children(
                ActionButtonWidget.of(m.ctToastInfo(), () -> state.toasts.show(ToastRequest.info(m.ctToastSample(m.ctToastInfo()))))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButtonWidget.of(m.ctToastOk(), () -> state.toasts.show(ToastRequest.success(m.ctToastSample(m.ctToastOk()))))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButtonWidget.of(m.ctToastWarn(), () -> state.toasts.show(ToastRequest.warning(m.ctToastSample(m.ctToastWarn()))))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButtonWidget.of(m.ctToastErr(), () -> state.toasts.show(ToastRequest.error(m.ctToastSample(m.ctToastErr()))))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.NEGATIVE));

        return GalleryComponents.surfaceCard(
                FlexWidget.create(FlexDirection.BLOCK).gap(11f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.ctOverlaysTitle(), m.ctOverlaysHelp(), null),
                        FlexWidget.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                                .children(menu, quick, tipBtn),
                        FlexWidget.create(FlexDirection.INLINE).gap(8).children(
                                ActionButtonWidget.of(m.ctDrawer(), openDrawer).size(ControlSize.S),
                                ActionButtonWidget.of(m.ctModal(), openModal).size(ControlSize.S)),
                        ctxMenu,
                        disclosure,
                        GalleryComponents.fieldLabel(m.ctProgressLabel()),
                        bar, progressRow,
                        toasts));
    }

    /// Groups status indicators and feedback controls.
    private static Widget feedbackCard(GalleryState state) {
        var m = state.messages();
        var path = BreadcrumbWidget.of(
                BreadcrumbItem.of(m.ctTitle(), () -> report(state, m.ctTitle())),
                BreadcrumbItem.of(m.ctFormTitle(), () -> report(state, m.ctFormTitle())),
                BreadcrumbItem.of(m.ctEnv(), () -> report(state, m.ctEnv())),
                BreadcrumbItem.current(m.ctFeatures())).maxVisible(3);
        var badges = WrapWidget.create().gap(6).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(BadgeWidget.dot(Tone.POSITIVE), BadgeWidget.of(m.ctEnvProd(), Tone.POSITIVE).icon(StandardIcon.SUCCESS),
                        BadgeWidget.of(m.ctTierPerf(), Tone.ACCENT).variant(BadgeVariant.SOLID),
                        BadgeWidget.of(m.ctEnvStaging(), Tone.WARNING).variant(BadgeVariant.OUTLINE), BadgeWidget.count(128));
        var notice = SwitchWidget.of(state.showNotice, show -> show
                ? InlineAlertWidget.of(Tone.INFORMATIVE, m.ctPreviewTitle(), m.ctPreviewBody())
                        .action(m.ctSummary(), () -> state.toasts.show(ToastRequest.info(state.projectName.peek())))
                        .dismissible(() -> state.showNotice.set(false))
                : ActionButtonWidget.of(m.ctRestoreNotice(), () -> state.showNotice.set(true)).controlStyle(ControlStyle.QUIET));
        var tags = SwitchWidget.of(state.showEdgeTag, show -> {
            var telemetry = TagWidget.of(m.ctFeatTelemetry()).selectable(state.featTelemetry, state.featTelemetry::set);
            var caching = TagWidget.of(m.ctFeatCaching()).selectable(state.featCaching, state.featCaching::set);
            return show ? TagGroupWidget.of(telemetry, caching,
                    TagWidget.of(m.ctTierEdge(), Tone.INFORMATIVE).removable(() -> state.showEdgeTag.set(false)))
                    : FlexWidget.create(FlexDirection.BLOCK).gap(4).children(TagGroupWidget.of(telemetry, caching),
                            ActionButtonWidget.of(m.ctRestoreTag(), () -> state.showEdgeTag.set(true))
                                    .size(ControlSize.S).controlStyle(ControlStyle.QUIET));
        });
        var sections = AccordionWidget.of(List.of(
                AccordionItem.of("modules", m.ctFeatures(), tags),
                AccordionItem.of("settings", m.ctFormTitle(), () -> GalleryComponents.text(m.ctFormHelp(), 13, 400, true)),
                AccordionItem.of("advanced", m.ctDisclosure(), () -> ToggleSwitchWidget.controlled(
                        m.ctStrictMode(), state.strictMode, state.strictMode::set)))).initiallyExpanded("modules");
        return GalleryComponents.surfaceCard(FlexWidget.create(FlexDirection.BLOCK).gap(10)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(path, notice, badges, GalleryComponents.divider(state.vertical()), sections));
    }

    /// Shows the live semantic palette tokens adapting across themes and accents.
    private static Widget paletteTokensCard(GalleryState state) {
        var m = state.messages();
        var grid = ResponsiveGridWidget.of(112f, List.of(
                swatch(m.ctTokAccent(), ThemePalette::accent),
                swatch(m.ctTokInfo(), ThemePalette::informative),
                swatch(m.ctTokPos(), ThemePalette::positive),
                swatch(m.ctTokNotice(), ThemePalette::notice),
                swatch(m.ctTokNeg(), ThemePalette::negative),
                swatch(m.ctTokSelect(), ThemePalette::selectionFill),
                swatch(m.ctTokSurface(), ThemePalette::surface),
                swatch(m.ctTokCanvas(), ThemePalette::canvas))).gap(10f).uniformRowHeight(false);
        return GalleryComponents.surfaceCard(
                FlexWidget.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.ctPaletteTitle(), m.ctPaletteHelp(), null),
                        grid));
    }

    /// Builds a single reactive color swatch tile.
    private static Widget swatch(String label, Function<ThemePalette, Color> extractor) {
        var chip = BoxWidget.create().height(42f);
        chip.style(s -> s.rounded(8f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(extractor.apply(Theme.from(chip.environment()).palette())))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(chip.environment()).palette().borderSubtle()));
        return FlexWidget.create(FlexDirection.BLOCK).gap(4f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(chip, GalleryComponents.text(label, 11f, 500, true).maxLines(1));
    }

    /// Edits the same notes in the workspace and side sheet.
    static Widget notes(GalleryState state) {
        var m = state.messages();
        return FormFieldWidget.of(m.ctNotes(), TextAreaWidget.controlled(state.projectNotes, state.projectNotes::set)
                .placeholder(m.ctNotesHint()).autoResize(2, 5).maxLength(240).showCharacterCount(true));
    }

    /// Demonstrates shared option data and dynamic reorderable tabs.
    private static Widget workspace(StudioMessages m) {
        var options = List.of(
                AutocompleteOption.grouped("overview", m.navOverview(), m.navDiscover()),
                AutocompleteOption.grouped("controls", m.navControls(), m.navDiscover()),
                AutocompleteOption.grouped("type", m.navTypography(), m.navDiscover()),
                AutocompleteOption.grouped("data", m.navData(), m.navWorkspaces()),
                AutocompleteOption.grouped("graphics", m.navGraphics(), m.navWorkspaces()),
                AutocompleteOption.grouped("platform", m.navPlatform(), m.navWorkspaces()));
        var single = AutocompleteWidget.of(options, null).placeholder(m.ctSearch()).emptyText(m.cmdEmpty());
        var multiple = AutocompleteWidget.multi(options, List.of("data")).placeholder(m.ctSearch()).emptyText(m.cmdEmpty());
        var pickers = AdaptivePairWidget.of(620f,
                FormFieldWidget.of(m.ctPicker(), single),
                FormFieldWidget.of(m.ctTagsPicker(), multiple)).gap(16f);
        var next = Signal.ofInt(3);
        Function<Integer, TabItem<Integer>> tab = id -> TabItem.closable(id, m.ctTab() + " " + id,
                () -> GalleryComponents.text(m.ctTabHelp(), 13, 400, true));
        var items = Signal.of(List.of(tab.apply(1), tab.apply(2), tab.apply(3)));
        var selected = Signal.of(1);
        var tabs = TabsWidget.dynamic(items, selected, selected::set).onAdd(() -> {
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
        return GalleryComponents.surfaceCard(FlexWidget.create(FlexDirection.BLOCK).gap(12)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH).children(pickers, tabs));
    }

    /// Showcases declarative {@link ButtonMatrix} variants (separated/connected, single/multi-select,
    /// hold-to-repeat) and the optional non-focus-stealing {@link OSKKeyboard}.
    private static Widget matrixAndOSKCard(GalleryState state) {
        return GalleryComponents.surfaceCard(new MatrixAndOSKView(state).materialize());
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
                    new OSKKeyboardSpec(() -> targetRef[0], () -> showOSK.set(false)))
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

    /// Leaf spec wrapping the optional pure-Java {@link OSKKeyboard}.
    @NotNullByDefault
    private record OSKKeyboardSpec(
            java.util.function.Supplier<@Nullable TextInputClient> targetResolver,
            Runnable onDismiss
    ) implements WidgetSpec {
        @Override
        public Widget materialize() {
            return new OSKKeyboard(targetResolver, OSKLayouts.qwerty()).onDismiss(onDismiss);
        }
    }

    /// Showcases ColorPicker, single/range DatePicker, Avatar/AvatarGroup, Skeleton, and EmptyState.
    private static Widget pickersAndDisplayCard(GalleryState state) {
        var m = state.messages();
        var colorPicker = ColorPickerWidget.controlled(state.accentPreview, state.accentPreview::set);
        var singleDate = DatePickerWidget.controlled(state.releaseDate, state.releaseDate::set).clearable(true);
        var rangeDate = DatePickerWidget.rangeControlled(state.sprintRange, state.sprintRange::set).clearable(true);

        var pickerRow = ResponsiveGridWidget.of(210f, List.of(
                FormFieldWidget.of(m.ctColorPicker(), colorPicker),
                FormFieldWidget.of(m.ctDatePicker(), singleDate),
                FormFieldWidget.of(m.ctDateRange(), rangeDate))).gap(16f).uniformRowHeight(false);

        var avatars = FlexWidget.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                AvatarWidget.of("Alice Chen").size(ControlSize.M).status(AvatarStatus.ONLINE),
                AvatarWidget.of("Devon Park").size(ControlSize.M).shape(AvatarShape.ROUNDED).status(AvatarStatus.AWAY),
                AvatarWidget.of("Maya Patel").size(ControlSize.M).status(AvatarStatus.BUSY),
                GalleryComponents.divider(true),
                AvatarGroupWidget.of(
                        AvatarWidget.of("Lin Wan"),
                        AvatarWidget.of("Noah Kim"),
                        AvatarWidget.of("Sora Sato"),
                        AvatarWidget.of("Tariq Ali"),
                        AvatarWidget.of("Elena Ro"),
                        AvatarWidget.of("Omar Z")).maxVisible(4).size(32f));

        var toggle = ToggleSwitchWidget.controlled(m.ctSkeletonToggle(), state.loadingPreview, state.loadingPreview::set);
        var previewSlot = SwitchWidget.of(Signal.computed(state.loadingPreview::get), loading -> loading
                ? GalleryComponents.subtlePanel(FlexWidget.create(FlexDirection.INLINE).gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(SkeletonWidget.circle(36f), FlexLayoutData.grow(1).applyTo(SkeletonWidget.text(3))))
                : GalleryComponents.subtlePanel(EmptyStateWidget.of(m.ctEmptyTitle(), m.ctEmptyBody())
                        .icon(StandardIcon.SEARCH)
                        .compact(true)
                        .primaryAction(ActionButtonWidget.of(m.ctSkeletonToggle(),
                                () -> state.loadingPreview.set(true))
                                .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE))));

        return GalleryComponents.surfaceCard(FlexWidget.create(FlexDirection.BLOCK).gap(14f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(
                        GalleryComponents.sectionHeader(m.ctPickersTitle(), null, null),
                        pickerRow,
                        GalleryComponents.divider(state.vertical()),
                        AdaptivePairWidget.of(620f,
                                FlexWidget.create(FlexDirection.BLOCK).gap(6f).children(
                                        GalleryComponents.fieldLabel(m.ctAvatars()), avatars),
                                toggle).gap(12f).weights(1.5f, 1f),
                        previewSlot));
    }
}
