package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.theme.spectrum2.Spectrum2Accent;
import org.glavo.oruto.theme.spectrum2.Spectrum2Appearance;
import org.glavo.oruto.theme.spectrum2.Spectrum2Theme;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.PopoverWidget;
import org.glavo.oruto.widgets.PopoverPlacement;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.glavo.oruto.widgets.TooltipWidget;
import org.glavo.oruto.widgets.TooltipPlacement;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.Theme;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;

/// Unified Appearance Studio popover consolidating theme pack, appearance, accent, density, language, and UI font.
@NotNullByDefault
final class AppearanceStudio {
    /// Utility container only.
    private AppearanceStudio() {}

    /// Builds the header trigger and anchored popover for live visual customization.
    static Widget build(GalleryState state, Runnable followSystem, GalleryShell.FontActions picker,
                        TooltipPlacement placement) {
        var m = state.messages();
        var open = Signal.ofBoolean(false);
        var trigger = IconButtonWidget.custom((canvas, bounds, tint, stroke) ->
                        GalleryIcons.paint(canvas, GalleryIcons.Icon.PALETTE, bounds, tint, stroke),
                m.appearanceStudio(), open::toggle).size(ControlSize.S).selected(Signal.computed(open::get));
        trigger.testTag("gallery.appearanceStudio");
        var wrappedTrigger = TooltipWidget.of(trigger, m.appearanceStudio()).placement(placement);
        return PopoverWidget.controlled(wrappedTrigger, open, open::set,
                () -> content(state, followSystem, picker))
                .placement(PopoverPlacement.BOTTOM_END)
                .maxWidth(330f)
                .padding(14f, 14f);
    }

    /// Constructs the popover controls lazily when opened.
    private static Widget content(GalleryState state, Runnable followSystem, GalleryShell.FontActions picker) {
        var m = state.messages();
        var packs = SegmentedControlWidget.controlled(List.of(
                        SegmentOption.of(GalleryState.ThemePack.ORUTO, m.themeOruto()),
                        SegmentOption.of(GalleryState.ThemePack.SPECTRUM2, m.themeSpectrum()),
                        SegmentOption.of(GalleryState.ThemePack.MATERIAL3, m.themeMaterial3()),
                        SegmentOption.of(GalleryState.ThemePack.FLUENT2, m.themeFluent2())),
                state.themePack, state.themePack::set).size(ControlSize.S).fullWidth(true);

        var appearances = SegmentedControlWidget.controlled(List.of(
                        SegmentOption.of(Spectrum2Appearance.LIGHT, m.light()),
                        SegmentOption.of(Spectrum2Appearance.DARK, m.dark()),
                        SegmentOption.of(Spectrum2Appearance.DARKEST, m.darkest()),
                        SegmentOption.of(Spectrum2Appearance.HIGH_CONTRAST, m.highContrast())),
                state.appearance, state::selectAppearance).size(ControlSize.S).fullWidth(true);

        var followToggle = ToggleSwitchWidget.controlled(m.followSystem(),
                Signal.computedBoolean(state.followSystem::get), enabled -> {
            if (enabled) followSystem.run();
            else state.followSystem.set(false);
        });

        var accentSwatches = new ArrayList<Widget>(Spectrum2Accent.values().length);
        for (var accent : Spectrum2Accent.values()) {
            accentSwatches.add(accentSwatch(state, accent, GalleryState.accentLabel(accent, m)));
        }
        var accentRow = FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(accentSwatches.toArray(Widget[]::new));

        var densities = SegmentedControlWidget.controlled(List.of(
                        SegmentOption.of(Density.COMPACT, m.compact()),
                        SegmentOption.of(Density.COMFORTABLE, m.comfortable()),
                        SegmentOption.of(Density.TOUCH, m.touch())),
                state.density, state.density::set).size(ControlSize.S).fullWidth(true);

        var langRow = FlexWidget.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                GalleryComponents.selectableTag(Signal.computed(state::isAutomatic), "Auto",
                        () -> state.selectLanguage(null)),
                langTag(state, "en", "EN", Locale.ENGLISH),
                langTag(state, "zh-CN", "中", Locale.SIMPLIFIED_CHINESE),
                langTag(state, "ja", "日", Locale.JAPANESE),
                langTag(state, "ar", "AR", Locale.forLanguageTag("ar")),
                langTag(state, "mn-Mong", "MN", Locale.forLanguageTag("mn-Mong")));

        var fontTrigger = FontPicker.trigger(state, FontPicker.Mode.UI, state.uiFontFamily,
                state::uiFontDisplayLabel, picker.active(), state::selectUIFont, picker.open());

        var packOptions = SwitchWidget.of(state.themePack, pack -> {
            if (pack == GalleryState.ThemePack.MATERIAL3) {
                var seedSwatches = new ArrayList<Widget>();
                for (var seed : GalleryState.M3_SEEDS) {
                    seedSwatches.add(m3SeedSwatch(state, seed));
                }
                var sysBtn = GalleryComponents.selectableTag(
                        Signal.computed(state.m3UseSystemAccent::get), m.m3SystemAccent(),
                        state::selectM3SystemAccent);
                var seedRow = FlexWidget.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(seedSwatches.toArray(Widget[]::new));
                var variantOptions = List.of(
                        SegmentOption.of(Material3SchemeVariant.TONAL_SPOT, "Tonal"),
                        SegmentOption.of(Material3SchemeVariant.EXPRESSIVE, "Expr"),
                        SegmentOption.of(Material3SchemeVariant.VIBRANT, "Vibr"),
                        SegmentOption.of(Material3SchemeVariant.FIDELITY, "Fidel"),
                        SegmentOption.of(Material3SchemeVariant.MONOCHROME, "Mono"));
                var variants = SegmentedControlWidget.controlled(variantOptions, state.m3Variant, state.m3Variant::set)
                        .size(ControlSize.S).fullWidth(true);
                var contrastOptions = List.of(
                        SegmentOption.of(0.0, m.m3Standard()),
                        SegmentOption.of(0.5, m.m3Medium()),
                        SegmentOption.of(1.0, m.m3High()));
                var contrast = SegmentedControlWidget.controlled(contrastOptions, state.m3Contrast, state.m3Contrast::set)
                        .size(ControlSize.S).fullWidth(true);
                var motion = ToggleSwitchWidget.controlled(m.m3Expressive(), state.m3Expressive, state.m3Expressive::set);
                return FlexWidget.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        FlexWidget.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                                .children(GalleryComponents.fieldLabel(m.m3Seed()), sysBtn),
                        seedRow,
                        GalleryComponents.fieldLabel(m.m3Variant()),
                        variants,
                        GalleryComponents.fieldLabel(m.m3Contrast()),
                        contrast,
                        motion);
            }
            if (pack == GalleryState.ThemePack.FLUENT2) {
                var swatches = new ArrayList<Widget>(GalleryState.FLUENT2_ACCENTS.size());
                for (var accent : GalleryState.FLUENT2_ACCENTS) {
                    swatches.add(fluent2AccentSwatch(state, accent));
                }
                var swatchRow = FlexWidget.create(FlexDirection.INLINE).gap(6f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(swatches.toArray(Widget[]::new));
                return FlexWidget.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(GalleryComponents.fieldLabel(m.ctColorPicker()), swatchRow);
            }
            return FlexWidget.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(GalleryComponents.fieldLabel(m.ctColorPicker()), accentRow);
        });

        var rows = new ArrayList<Widget>();
        rows.add(GalleryComponents.text(m.appearanceStudio(), 14f, 700, false));
        rows.add(GalleryComponents.fieldLabel(m.menuTheme()));
        rows.add(packs);
        rows.add(appearances);
        rows.add(followToggle);
        rows.add(packOptions);
        rows.add(GalleryComponents.divider(false));
        rows.add(GalleryComponents.fieldLabel(m.menuDensity()));
        rows.add(densities);
        if (state.isChinese()) {
            rows.add(ToggleSwitchWidget.controlled(m.menuChineseVertical(), state.chineseVertical,
                    state::setChineseVertical));
        }
        rows.add(GalleryComponents.divider(false));
        rows.add(GalleryComponents.fieldLabel(m.menuLanguage()));
        rows.add(langRow);
        rows.add(GalleryComponents.fieldLabel(m.tyUiFont()));
        rows.add(fontTrigger);
        return FlexWidget.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(rows.toArray(Widget[]::new));
    }

    /// Creates one quick-switch locale tag inside the Appearance Studio popover.
    private static Widget langTag(GalleryState state, String tag, String label, Locale locale) {
        return GalleryComponents.selectableTag(
                Signal.computed(() -> !state.isAutomatic() && state.locale.get().toLanguageTag().equals(tag)),
                label, () -> state.selectLanguage(locale));
    }

    /// Creates a circular swatch button for selecting a Spectrum 2 accent family.
    private static Widget accentSwatch(GalleryState state, Spectrum2Accent accent, String label) {
        var color = swatchColor(accent);
        var active = Signal.computed(() -> state.themePack.get() == GalleryState.ThemePack.SPECTRUM2
                && state.s2Accent.get() == accent);
        var dot = BoxWidget.create().size(24f, 24f);
        dot.focusable(true);
        dot.semanticName(label);
        dot.style(s -> s.rounded(999f).bg(color)
                .bind(StyleKey.BORDER_WIDTH, () -> active.get() ? 2.5f : 1f)
                .bind(StyleKey.BORDER_COLOR, () -> active.get()
                        ? Theme.from(dot.environment()).palette().textPrimary()
                        : Theme.from(dot.environment()).palette().borderSubtle())
                .pseudo(PseudoState.FOCUS_VISIBLE, f -> f
                        .bind(StyleKey.BORDER_COLOR, () -> Theme.from(dot.environment()).palette().focusRing())));
        dot.onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                state.selectAccent(accent);
                cx.preventDefault();
                cx.stopPropagation();
            }
        });
        return TooltipWidget.of(dot, label).placement(TooltipPlacement.BOTTOM);
    }

    /// Resolves the representative preview color for a Spectrum 2 accent.
    private static Color swatchColor(Spectrum2Accent accent) {
        return Spectrum2Theme.light(accent).palette().accent();
    }

    /// Creates a circular Material 3 seed color swatch.
    private static Widget m3SeedSwatch(GalleryState state, Color color) {
        var active = Signal.computed(() -> state.themePack.get() == GalleryState.ThemePack.MATERIAL3
                && !state.m3UseSystemAccent.get() && state.m3Seed.get().equals(color));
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
    }

    /// Creates a circular Windows accent swatch for selecting a Fluent 2 seed color.
    private static Widget fluent2AccentSwatch(GalleryState state, Color color) {
        var active = Signal.computed(() -> state.themePack.get() == GalleryState.ThemePack.FLUENT2
                && color.equals(state.fluent2Accent.get()));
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
    }
}
