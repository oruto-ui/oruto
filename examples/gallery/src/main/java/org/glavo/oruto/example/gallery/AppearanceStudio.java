package org.glavo.oruto.example.gallery;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FitAxes;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.ViewThatFits;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.theme.spectrum2.Spectrum2Accent;
import org.glavo.oruto.theme.spectrum2.Spectrum2Appearance;
import org.glavo.oruto.theme.spectrum2.Spectrum2Theme;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.Popover;
import org.glavo.oruto.widgets.PopoverPlacement;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.widgets.Tooltip;
import org.glavo.oruto.widgets.TooltipPlacement;
import org.jetbrains.annotations.NotNullByDefault;

/// Unified Appearance Studio popover consolidating theme pack, appearance, accent, density, language, and UI font.
@NotNullByDefault
final class AppearanceStudio {
    /// Utility container only.
    private AppearanceStudio() {}

    /// Builds the header trigger and anchored popover for live visual customization.
    static WidgetSpec build(GalleryState state, Runnable followSystem, GalleryShell.FontActions picker,
                            TooltipPlacement placement) {
        var m = state.messages();
        var open = Signal.ofBoolean(false);
        WidgetSpec trigger = () -> {
            var button = IconButtonWidget.custom((canvas, bounds, tint, stroke) ->
                            GalleryIcons.paint(canvas, GalleryIcons.Icon.PALETTE, bounds, tint, stroke),
                    m.appearanceStudio(), open::toggle).size(ControlSize.S).selected(Signal.computed(open::get));
            button.testTag("gallery.appearanceStudio");
            return button;
        };
        var wrappedTrigger = Tooltip.of(trigger, m.appearanceStudio()).placement(placement);
        var popoverPlacement = state.verticalRl() ? PopoverPlacement.START
                : state.vertical() ? PopoverPlacement.END : PopoverPlacement.BOTTOM_END;
        var popover = Popover.controlled(open, open::set, wrappedTrigger,
                () -> content(state, followSystem, picker))
                .placement(popoverPlacement)
                .maxWidth(state.vertical() ? 560f : 330f)
                .padding(14f, 14f);
        return state.vertical() ? popover.maxHeight(440f) : popover;
    }

    /// Constructs the popover controls lazily when opened.
    private static WidgetSpec content(GalleryState state, Runnable followSystem, GalleryShell.FontActions picker) {
        var m = state.messages();
        var packsSegmented = SegmentedControl.controlled(List.of(
                        SegmentOption.of(GalleryState.ThemePack.ORUTO, m.themeOruto()),
                        SegmentOption.of(GalleryState.ThemePack.SPECTRUM2, m.themeSpectrum()),
                        SegmentOption.of(GalleryState.ThemePack.MATERIAL3, m.themeMaterial3()),
                        SegmentOption.of(GalleryState.ThemePack.FLUENT2, m.themeFluent2())),
                state.themePack, state.themePack::set).size(ControlSize.S).fullWidth(true)
                .semanticName(m.menuTheme());
        var packsCombo = ComboBox.controlled(List.of(GalleryState.ThemePack.values()), pack -> pack.label(m),
                state.themePack, state.themePack::set).semanticName(m.menuTheme());
        var packs = ViewThatFits.of(FitAxes.INLINE, packsSegmented, packsCombo);

        var appearances = SegmentedControl.controlled(List.of(
                        SegmentOption.of(Spectrum2Appearance.LIGHT, m.light()),
                        SegmentOption.of(Spectrum2Appearance.DARK, m.dark()),
                        SegmentOption.of(Spectrum2Appearance.DARKEST, m.darkest()),
                        SegmentOption.of(Spectrum2Appearance.HIGH_CONTRAST, m.highContrast())),
                state.appearance, state::selectAppearance).size(ControlSize.S).fullWidth(true);

        var followToggle = ToggleSwitch.controlled(m.followSystem(),
                Signal.computedBoolean(state.followSystem::get), enabled -> {
                    if (enabled) followSystem.run();
                    else state.followSystem.set(false);
                });

        var accentSwatches = new ArrayList<WidgetSpec>(Spectrum2Accent.values().length);
        for (var accent : Spectrum2Accent.values()) {
            accentSwatches.add(accentSwatch(state, accent, GalleryState.accentLabel(accent, m)));
        }
        var accentRow = Flex.inline(accentSwatches).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER);

        var densities = SegmentedControl.controlled(List.of(
                        SegmentOption.of(Density.COMPACT, m.compact()),
                        SegmentOption.of(Density.COMFORTABLE, m.comfortable()),
                        SegmentOption.of(Density.TOUCH, m.touch())),
                state.density, state.density::set).size(ControlSize.S).fullWidth(true);

        var langRow = Flex.inline(
                GalleryComponents.selectableTag(Signal.computed(state::isAutomatic), "Auto",
                        () -> state.selectLanguage(null)),
                langTag(state, "en", "EN", Locale.ENGLISH),
                langTag(state, "zh-CN", "中", Locale.SIMPLIFIED_CHINESE),
                langTag(state, "ja", "日", Locale.JAPANESE),
                langTag(state, "ar", "AR", Locale.forLanguageTag("ar")),
                langTag(state, "mn-Mong", "MN", Locale.forLanguageTag("mn-Mong")))
                .gap(6f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        var fontTrigger = FontPicker.trigger(state, FontPicker.Mode.UI, state.uiFontFamily,
                state::uiFontDisplayLabel, picker.active(), state::selectUIFont, picker.open());

        var packOptions = Switch.of(state.themePack, pack -> {
            if (pack == GalleryState.ThemePack.MATERIAL3) {
                var seedSwatches = new ArrayList<WidgetSpec>();
                for (var seed : GalleryState.M3_SEEDS) {
                    seedSwatches.add(m3SeedSwatch(state, seed));
                }
                var sysBtn = GalleryComponents.selectableTag(
                        Signal.computed(state.m3UseSystemAccent::get), m.m3SystemAccent(),
                        state::selectM3SystemAccent);
                var seedRow = Flex.inline(seedSwatches).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER);
                var variantOptions = List.of(
                        SegmentOption.of(Material3SchemeVariant.TONAL_SPOT, "Tonal"),
                        SegmentOption.of(Material3SchemeVariant.EXPRESSIVE, "Expr"),
                        SegmentOption.of(Material3SchemeVariant.VIBRANT, "Vibr"),
                        SegmentOption.of(Material3SchemeVariant.FIDELITY, "Fidel"),
                        SegmentOption.of(Material3SchemeVariant.MONOCHROME, "Mono"));
                var variants = SegmentedControl.controlled(variantOptions, state.m3Variant, state.m3Variant::set)
                        .size(ControlSize.S).fullWidth(true);
                var contrastOptions = List.of(
                        SegmentOption.of(0.0, m.m3Standard()),
                        SegmentOption.of(0.5, m.m3Medium()),
                        SegmentOption.of(1.0, m.m3High()));
                var contrast = SegmentedControl.controlled(contrastOptions, state.m3Contrast, state.m3Contrast::set)
                        .size(ControlSize.S).fullWidth(true);
                var motion = ToggleSwitch.controlled(m.m3Expressive(), state.m3Expressive, state.m3Expressive::set);
                return Flex.block(
                        Flex.inline(GalleryComponents.fieldLabel(state.theme, m.m3Seed()), sysBtn)
                                .gap(6f)
                                .crossAxisAlignment(CrossAxisAlignment.CENTER),
                        seedRow,
                        GalleryComponents.fieldLabel(state.theme, m.m3Variant()),
                        variants,
                        GalleryComponents.fieldLabel(state.theme, m.m3Contrast()),
                        contrast,
                        motion)
                        .gap(6f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH);
            }
            if (pack == GalleryState.ThemePack.FLUENT2) {
                var swatches = new ArrayList<WidgetSpec>(GalleryState.FLUENT2_ACCENTS.size());
                for (var accent : GalleryState.FLUENT2_ACCENTS) {
                    swatches.add(fluent2AccentSwatch(state, accent));
                }
                var swatchRow = Flex.inline(swatches).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER);
                return Flex.block(GalleryComponents.fieldLabel(state.theme, m.ctColorPicker()), swatchRow)
                        .gap(6f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH);
            }
            return Flex.block(GalleryComponents.fieldLabel(state.theme, m.ctColorPicker()), accentRow)
                    .gap(6f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
        });

        var rows = new ArrayList<WidgetSpec>();
        rows.add(GalleryComponents.text(state.theme, m.appearanceStudio(), 14f, 700, false));
        rows.add(GalleryComponents.fieldLabel(state.theme, m.menuTheme()));
        rows.add(packs);
        rows.add(appearances);
        rows.add(followToggle);
        rows.add(packOptions);
        rows.add(GalleryComponents.divider(state.vertical()));
        rows.add(GalleryComponents.fieldLabel(state.theme, m.menuDensity()));
        rows.add(densities);
        if (state.isChinese()) {
            rows.add(ToggleSwitch.controlled(m.menuChineseVertical(), state.chineseVertical,
                    state::setChineseVertical));
        }
        rows.add(GalleryComponents.divider(state.vertical()));
        rows.add(GalleryComponents.fieldLabel(state.theme, m.menuLanguage()));
        rows.add(langRow);
        rows.add(GalleryComponents.fieldLabel(state.theme, m.tyUiFont()));
        rows.add(() -> fontTrigger);
        var body = Flex.block(rows).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        return state.vertical() ? ScrollView.horizontal(body) : body;
    }

    /// Creates one quick-switch locale tag inside the Appearance Studio popover.
    private static WidgetSpec langTag(GalleryState state, String tag, String label, Locale locale) {
        return GalleryComponents.selectableTag(
                Signal.computed(() -> !state.isAutomatic() && state.locale.get().toLanguageTag().equals(tag)),
                label, () -> state.selectLanguage(locale));
    }

    /// Creates a circular swatch button for selecting a Spectrum 2 accent family.
    private static WidgetSpec accentSwatch(GalleryState state, Spectrum2Accent accent, String label) {
        var color = swatchColor(accent);
        var active = Signal.computed(() -> state.themePack.get() == GalleryState.ThemePack.SPECTRUM2
                && state.s2Accent.get() == accent);
        WidgetSpec dot = () -> {
            var box = BoxWidget.create().size(24f, 24f);
            box.focusable(true);
            box.semanticName(label);
            box.style(s -> s.rounded(999f).bg(color)
                    .bind(StyleKey.BORDER_WIDTH, () -> active.get() ? 2.5f : 1f)
                    .bind(StyleKey.BORDER_COLOR, () -> active.get()
                            ? Theme.from(box.environment()).palette().textPrimary()
                            : Theme.from(box.environment()).palette().borderSubtle())
                    .pseudo(PseudoState.FOCUS_VISIBLE, f -> f
                            .bind(StyleKey.BORDER_COLOR, () -> Theme.from(box.environment()).palette().focusRing())));
            box.onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                    state.selectAccent(accent);
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            });
            return box;
        };
        return Tooltip.of(dot, label).placement(TooltipPlacement.BOTTOM);
    }

    /// Resolves the representative preview color for a Spectrum 2 accent.
    private static Color swatchColor(Spectrum2Accent accent) {
        return Spectrum2Theme.light(accent).palette().accent();
    }

    /// Creates a circular Material 3 seed color swatch.
    private static WidgetSpec m3SeedSwatch(GalleryState state, Color color) {
        var active = Signal.computed(() -> state.themePack.get() == GalleryState.ThemePack.MATERIAL3
                && !state.m3UseSystemAccent.get() && state.m3Seed.get().equals(color));
        return () -> {
            var dot = BoxWidget.create().size(22f, 22f);
            dot.focusable(true);
            dot.semanticName(String.format(Locale.ROOT, "#%06X", color.toARGB8() & 0xFFFFFF));
            dot.style(s -> s.rounded(999f).bg(color)
                    .bind(StyleKey.BORDER_WIDTH, () -> active.get() ? 2.5f : 1f)
                    .bind(StyleKey.BORDER_COLOR, () -> active.get()
                            ? Theme.from(dot.environment()).palette().textPrimary()
                            : Theme.from(dot.environment()).palette().borderSubtle()));
            dot.onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                    state.selectM3Seed(color);
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            });
            return dot;
        };
    }

    /// Creates a circular Windows accent swatch for selecting a Fluent 2 seed color.
    private static WidgetSpec fluent2AccentSwatch(GalleryState state, Color color) {
        var active = Signal.computed(() -> state.themePack.get() == GalleryState.ThemePack.FLUENT2
                && color.equals(state.fluent2Accent.get()));
        return () -> {
            var dot = BoxWidget.create().size(22f, 22f);
            dot.focusable(true);
            dot.semanticName(String.format(Locale.ROOT, "#%06X", color.toARGB8() & 0xFFFFFF));
            dot.style(s -> s.rounded(999f).bg(color)
                    .bind(StyleKey.BORDER_WIDTH, () -> active.get() ? 2.5f : 1f)
                    .bind(StyleKey.BORDER_COLOR, () -> active.get()
                            ? Theme.from(dot.environment()).palette().textPrimary()
                            : Theme.from(dot.environment()).palette().borderSubtle()));
            dot.onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                    state.selectFluent2Accent(color);
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            });
            return dot;
        };
    }
}
