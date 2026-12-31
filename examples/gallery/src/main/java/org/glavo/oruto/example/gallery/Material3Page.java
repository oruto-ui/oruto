package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.widgets.AdaptivePairWidget;
import org.glavo.oruto.core.widgets.ResponsiveGridWidget;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.LinearGradient;
import org.glavo.oruto.theme.material3.Material3ColorScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.Material3TypeScale;
import org.glavo.oruto.theme.material3.color.ImageSeedExtractor;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.theme.material3.component.M3AdaptiveNavigationScaffoldWidget;
import org.glavo.oruto.theme.material3.component.M3BottomSheetWidget;
import org.glavo.oruto.theme.material3.component.M3CardWidget;
import org.glavo.oruto.theme.material3.component.M3DialogWidget;
import org.glavo.oruto.theme.material3.component.M3ExtendedFabWidget;
import org.glavo.oruto.theme.material3.component.M3FabWidget;
import org.glavo.oruto.theme.material3.component.M3ListItemWidget;
import org.glavo.oruto.theme.material3.component.M3NavigationItem;
import org.glavo.oruto.theme.material3.component.M3SnackbarWidget;
import org.glavo.oruto.theme.material3.component.M3TextFieldWidget;
import org.glavo.oruto.theme.material3.component.M3TopAppBarWidget;
import org.glavo.oruto.widgets.PresentationDetent;
import org.glavo.oruto.theme.spectrum2.Spectrum2Appearance;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.BadgeWidget;
import org.glavo.oruto.widgets.CheckboxWidget;
import org.glavo.oruto.widgets.ComboBoxWidget;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.ProgressBarWidget;
import org.glavo.oruto.widgets.RadioGroupWidget;
import org.glavo.oruto.widgets.RadioOption;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.widgets.SliderWidget;
import org.glavo.oruto.widgets.SpinnerWidget;
import org.glavo.oruto.widgets.TagWidget;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.icon.IconWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Interactive Material Design 3 showcase demonstrating HCT dynamic color, 46 roles, skins, and signature components.
@NotNullByDefault
final class Material3Page {
    /// Utility container only.
    private Material3Page() {}

    /// Named role swatch entry bound dynamically to the active `Material3ColorScheme`.
    @NotNullByDefault
    private record RoleSwatch(String label, Function<Material3ColorScheme, Color> extractor) {}

    /// Complete 46-role Material Design 3 color grid.
    private static final @Unmodifiable List<RoleSwatch> ROLES = List.of(
            new RoleSwatch("primary", Material3ColorScheme::primary),
            new RoleSwatch("onPrimary", Material3ColorScheme::onPrimary),
            new RoleSwatch("primaryContainer", Material3ColorScheme::primaryContainer),
            new RoleSwatch("onPrimaryContainer", Material3ColorScheme::onPrimaryContainer),
            new RoleSwatch("primaryFixed", Material3ColorScheme::primaryFixed),
            new RoleSwatch("primaryFixedDim", Material3ColorScheme::primaryFixedDim),
            new RoleSwatch("onPrimaryFixed", Material3ColorScheme::onPrimaryFixed),
            new RoleSwatch("onPrimaryFixedVar", Material3ColorScheme::onPrimaryFixedVariant),
            new RoleSwatch("inversePrimary", Material3ColorScheme::inversePrimary),
            new RoleSwatch("secondary", Material3ColorScheme::secondary),
            new RoleSwatch("onSecondary", Material3ColorScheme::onSecondary),
            new RoleSwatch("secondaryContainer", Material3ColorScheme::secondaryContainer),
            new RoleSwatch("onSecondaryCont", Material3ColorScheme::onSecondaryContainer),
            new RoleSwatch("secondaryFixed", Material3ColorScheme::secondaryFixed),
            new RoleSwatch("secondaryFixedDim", Material3ColorScheme::secondaryFixedDim),
            new RoleSwatch("onSecondaryFixed", Material3ColorScheme::onSecondaryFixed),
            new RoleSwatch("onSecondaryFixVar", Material3ColorScheme::onSecondaryFixedVariant),
            new RoleSwatch("tertiary", Material3ColorScheme::tertiary),
            new RoleSwatch("onTertiary", Material3ColorScheme::onTertiary),
            new RoleSwatch("tertiaryContainer", Material3ColorScheme::tertiaryContainer),
            new RoleSwatch("onTertiaryCont", Material3ColorScheme::onTertiaryContainer),
            new RoleSwatch("tertiaryFixed", Material3ColorScheme::tertiaryFixed),
            new RoleSwatch("tertiaryFixedDim", Material3ColorScheme::tertiaryFixedDim),
            new RoleSwatch("onTertiaryFixed", Material3ColorScheme::onTertiaryFixed),
            new RoleSwatch("onTertiaryFixVar", Material3ColorScheme::onTertiaryFixedVariant),
            new RoleSwatch("error", Material3ColorScheme::error),
            new RoleSwatch("onError", Material3ColorScheme::onError),
            new RoleSwatch("errorContainer", Material3ColorScheme::errorContainer),
            new RoleSwatch("onErrorContainer", Material3ColorScheme::onErrorContainer),
            new RoleSwatch("surfaceDim", Material3ColorScheme::surfaceDim),
            new RoleSwatch("surface", Material3ColorScheme::surface),
            new RoleSwatch("surfaceBright", Material3ColorScheme::surfaceBright),
            new RoleSwatch("containerLowest", Material3ColorScheme::surfaceContainerLowest),
            new RoleSwatch("containerLow", Material3ColorScheme::surfaceContainerLow),
            new RoleSwatch("container", Material3ColorScheme::surfaceContainer),
            new RoleSwatch("containerHigh", Material3ColorScheme::surfaceContainerHigh),
            new RoleSwatch("containerHighest", Material3ColorScheme::surfaceContainerHighest),
            new RoleSwatch("onSurface", Material3ColorScheme::onSurface),
            new RoleSwatch("onSurfaceVariant", Material3ColorScheme::onSurfaceVariant),
            new RoleSwatch("surfaceTint", Material3ColorScheme::surfaceTint),
            new RoleSwatch("outline", Material3ColorScheme::outline),
            new RoleSwatch("outlineVariant", Material3ColorScheme::outlineVariant),
            new RoleSwatch("inverseSurface", Material3ColorScheme::inverseSurface),
            new RoleSwatch("inverseOnSurface", Material3ColorScheme::inverseOnSurface),
            new RoleSwatch("scrim", Material3ColorScheme::scrim),
            new RoleSwatch("shadow", Material3ColorScheme::shadow));

    /// Builds the Material Design 3 tab body.
    static Widget build(GalleryState state) {
        var m = state.messages();
        var activate = SwitchWidget.of(state.themePack, pack -> pack == GalleryState.ThemePack.MATERIAL3
                ? BadgeWidget.of("Active", Tone.ACCENT)
                : ActionButtonWidget.of("Activate Material 3", () -> state.themePack.set(GalleryState.ThemePack.MATERIAL3))
                        .variant(ControlVariant.ACCENT));
        var variant = ComboBoxWidget.controlled(List.of(Material3SchemeVariant.values()),
                Enum::name, state.m3Variant, value -> {
                    state.m3Variant.set(value);
                    state.themePack.set(GalleryState.ThemePack.MATERIAL3);
                });
        var expressive = ToggleSwitchWidget.controlled(m.m3Expressive(), state.m3Expressive, value -> {
            state.m3Expressive.set(value);
            state.themePack.set(GalleryState.ThemePack.MATERIAL3);
        });
        var dark = ToggleSwitchWidget.controlled("Dark", Signal.computedBoolean(
                () -> state.effectiveAppearance.get() == Spectrum2Appearance.DARK), value -> {
            state.selectAppearance(value ? Spectrum2Appearance.DARK : Spectrum2Appearance.LIGHT);
            state.themePack.set(GalleryState.ThemePack.MATERIAL3);
        });
        var colors = new java.util.ArrayList<Widget>();
        for (int rgb : List.of(0x6750A4, 0x006A6A, 0xA33A51, 0x7C5800, 0x275CB3)) {
            var seed = Color.argb8(0xff000000 | rgb);
            colors.add(IconButtonWidget.custom((canvas, rect, ink, width) -> {
                canvas.fillCircle(rect.centerX(), rect.centerY(), rect.width() / 2f, Brush.solid(seed));
                if (state.m3Seed.peek().equals(seed)) {
                    canvas.strokeCircle(rect.centerX(), rect.centerY(), rect.width() / 2f + 3f, 2f, Brush.solid(ink));
                }
            }, "Seed " + Integer.toHexString(rgb), () -> state.selectM3Seed(seed))
                    .selected(Signal.computed(() -> state.m3Seed.get().equals(seed))).controlStyle(ControlStyle.QUIET));
        }
        var seeds = row().children(colors.toArray(Widget[]::new));
        var hero = GalleryComponents.surfaceCard(column().children(
                AdaptivePairWidget.of(500f,
                        column().children(title(m.m3Title(), Material3TypeScale::headlineMedium),
                                GalleryComponents.text(m.m3Subtitle(), 14f, 400, true)), activate).gap(12f).weights(3f, 1f),
                AdaptivePairWidget.of(620f, seeds,
                        row().children(GalleryComponents.fieldLabel(m.m3Variant()), variant)).gap(12f),
                row().children(expressive, dark), imageSeedCard(state)));
        hero.testTag("gallery.material3.hero");
        return column().children(hero, controlsAndChipsCard(state), signatureComponentsCard(state),
                adaptivePreviewCard(), colorRolesCard());
    }

    /// Binds live type and ink roles from the surrounding theme.
    private static TextWidget title(String text, Function<Material3TypeScale, Material3TypeScale.TypeRole> role) {
        var label = TextWidget.of(text);
        label.style(s -> s.bind(StyleKey.FONT_SIZE,
                        () -> role.apply(Material3Tokens.from(label.environment()).typography()).fontSize())
                .bind(StyleKey.FONT_WEIGHT,
                        () -> (float) role.apply(Material3Tokens.from(label.environment()).typography()).fontWeight())
                .bind(StyleKey.FOREGROUND, () -> Material3Tokens.from(label.environment()).colors().onSurface()));
        return label;
    }

    /// Vertical catalog rhythm.
    private static FlexWidget column() {
        return FlexWidget.create(FlexDirection.BLOCK).gap(16f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Inline group of related actions.
    private static FlexWidget row() {
        return FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER);
    }

    /// Small artwork preview with the same diagonal interpolation as the seed source.
    private static BoxWidget artwork(Color start, Color end) {
        var gradient = new LinearGradient(new Point(0, 0), new Point(144, 58),
                List.of(new ColorStop(0, start), new ColorStop(1, end)), GradientSpread.CLAMP, GradientInterpolation.SRGB);
        return BoxWidget.create().height(58f).style(s -> s.rounded(12f).bind(StyleKey.BACKGROUND, () -> gradient));
    }

    /// Builds the interactive procedural artwork seed extractor bar.
    private static Widget imageSeedCard(GalleryState state) {
        var m = state.messages();
        var extracted = Signal.of(List.of(state.m3Seed.peek()));
        var presets = ResponsiveGridWidget.of(164f, List.of(
                artworkButton("Sunset Coral", Color.srgb8(232, 93, 74, 255), Color.srgb8(245, 166, 35, 255), state, extracted),
                artworkButton("Forest Emerald", Color.srgb8(28, 124, 84, 255), Color.srgb8(118, 190, 120, 255), state, extracted),
                artworkButton("Ocean Cobalt", Color.srgb8(24, 90, 196, 255), Color.srgb8(38, 166, 196, 255), state, extracted))).gap(12f).uniformRowHeight(false);

        var seedRow = SwitchWidget.of(extracted, seeds -> {
            var widgets = seeds.stream().map(color -> {
                var dot = BoxWidget.create().size(24f, 24f);
                dot.style(s -> s.rounded(999f).bg(color).borderWidth(1f)
                        .bind(StyleKey.BORDER_COLOR, () -> Theme.from(dot.environment()).palette().borderSubtle()));
                return (Widget) dot;
            }).toArray(Widget[]::new);
            return FlexWidget.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(widgets);
        });
        return FlexWidget.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                GalleryComponents.fieldLabel(m.m3ImageExtract()),
                presets, seedRow);
    }

    /// Generates a synthetic gradient artwork buffer, extracts vibrant seeds on click, and re-themes Gallery.
    private static Widget artworkButton(String label, Color a, Color b,
                                        GalleryState state, Signal<@Unmodifiable List<Color>> extracted) {
        return column().children(artwork(a, b), ActionButtonWidget.of(label, () -> {
            try (PixelBuffer img = syntheticArtwork(a, b)) {
                @Unmodifiable List<Color> seeds = ImageSeedExtractor.extractSeeds(img, 3, a);
                extracted.set(seeds);
                state.m3Variant.set(Material3SchemeVariant.CONTENT);
                state.selectM3Seed(seeds.getFirst());
            }
        }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE));
    }

    /// Creates a `48x48` procedural artwork `PixelBuffer` with neutral border and vibrant diagonal gradient.
    private static PixelBuffer syntheticArtwork(Color start, Color end) {
        var img = PixelBuffer.allocateHeap(48, 48, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB);
        MemorySegment seg = img.segment();
        var s = start.toSRGB();
        var e = end.toSRGB();
        for (int y = 0; y < 48; y++) {
            long row = img.rowOffset(y);
            for (int x = 0; x < 48; x++) {
                boolean border = x < 4 || x >= 44 || y < 4 || y >= 44;
                float t = (x + y) / 94f;
                int r = border ? 220 : Math.round((s.c0() * (1f - t) + e.c0() * t) * 255f);
                int g = border ? 220 : Math.round((s.c1() * (1f - t) + e.c1() * t) * 255f);
                int b = border ? 220 : Math.round((s.c2() * (1f - t) + e.c2() * t) * 255f);
                long off = row + x * 4L;
                seg.set(ValueLayout.JAVA_BYTE, off, (byte) r);
                seg.set(ValueLayout.JAVA_BYTE, off + 1, (byte) g);
                seg.set(ValueLayout.JAVA_BYTE, off + 2, (byte) b);
                seg.set(ValueLayout.JAVA_BYTE, off + 3, (byte) 255);
            }
        }
        return img;
    }

    /// Live form, selection and progress examples.
    private static Widget controlsAndChipsCard(GalleryState state) {
        var notice = state.m3SnackbarMessage;
        var invalid = Signal.ofBoolean(false);
        var buttons = ResponsiveGridWidget.of(124f, List.of(
                ActionButtonWidget.of("Filled", () -> notice.set("Changes saved")).variant(ControlVariant.ACCENT),
                ActionButtonWidget.of("Tonal", () -> notice.set("Added to collection")).variant(ControlVariant.PRIMARY),
                ActionButtonWidget.of("Elevated", () -> notice.set("Draft created")).variant(ControlVariant.SECONDARY),
                ActionButtonWidget.of("Outlined", () -> notice.set("Link copied")).controlStyle(ControlStyle.OUTLINE),
                ActionButtonWidget.of("Text", () -> notice.set("Details opened")).controlStyle(ControlStyle.QUIET),
                ActionButtonWidget.of("Error", () -> invalid.set(true)).variant(ControlVariant.NEGATIVE),
                row().children(IconButtonWidget.of(StandardIcon.CHECK, "Accept", () -> invalid.set(false))
                                .controlStyle(ControlStyle.FILL).variant(ControlVariant.ACCENT),
                        IconButtonWidget.of(StandardIcon.INFO, "Info", () -> notice.set("Three new updates"))
                                .controlStyle(ControlStyle.OUTLINE).badgeCount(Signal.ofInt(3), Tone.NEGATIVE)))).gap(10f).uniformRowHeight(false);
        var fields = AdaptivePairWidget.of(560f,
                M3TextFieldWidget.of(M3TextFieldWidget.Variant.OUTLINED, "Collection name")
                        .leadingIcon(StandardIcon.SEARCH).clearable().supportingText("Shown to collaborators")
                        .errorText(Signal.computed(() -> invalid.get() ? "Choose a unique name" : null)).maxLength(32),
                M3TextFieldWidget.of(M3TextFieldWidget.Variant.FILLED, "Description")
                        .trailingIcon(StandardIcon.INFO).supportingText("A short summary")
                        .errorText(Signal.computed(() -> invalid.get() ? "Enter a description" : null)).maxLength(80)).gap(16f);
        var filter = Signal.of(true);
        var removed = Signal.of(false);
        var chips = row().children(TagWidget.of("Filter").selectable(filter, filter::set),
                TagWidget.of("Assist").leadingIcon(StandardIcon.PLUS).selectable(false, ignored -> notice.set("Suggestion added")),
                SwitchWidget.of(removed, hidden -> hidden ? ActionButtonWidget.of("Restore", () -> removed.set(false))
                        .controlStyle(ControlStyle.QUIET) : TagWidget.of("Input").removable(() -> removed.set(true))));
        var unit = Signal.of("Week");
        var segments = SegmentedControlWidget.controlled(List.of(SegmentOption.of("Day", "Day"),
                SegmentOption.of("Week", "Week"), SegmentOption.of("Month", "Month")), unit, unit::set);
        var options = AdaptivePairWidget.of(620f,
                column().children(chips, row().children(CheckboxWidget.of("Pin"), ToggleSwitchWidget.of("Sync", true))),
                column().children(segments, row().children(
                        RadioGroupWidget.of(List.of(new RadioOption<>(1, "List"), new RadioOption<>(2, "Grid")), 1),
                        ComboBoxWidget.of(List.of("Recent", "Popular", "Saved"), "Recent")))).gap(12f);
        var progress = Signal.ofFloat(.6f);
        var sliders = AdaptivePairWidget.of(540f,
                column().children(SliderWidget.of(0, 100, 5, 60).showTicks(true).showValueBubble(true)
                                .onChange(value -> progress.set(value.floatValue() / 100f)),
                        ProgressBarWidget.controlled(progress)),
                column().children(RangeSlider.of(0, 100, 5, 20, 75),
                        row().children(FlexLayoutData.grow(1).applyTo(ProgressBarWidget.indeterminate()), SpinnerWidget.create()))).gap(16f);
        return GalleryComponents.surfaceCard(column().children(
                title("Controls and feedback", Material3TypeScale::titleLarge), buttons, fields,
                ToggleSwitchWidget.controlled("Simulate validation error", invalid, invalid::set), options, sliders));
    }

    /// A media card with a persistent action.
    private static Widget note(GalleryState state, M3CardWidget.Variant variant, String title, String summary, int rgb) {
        var content = column().children(artwork(Color.argb8(0xff000000 | rgb), state.m3Seed.peek()),
                title(title, Material3TypeScale::titleMedium), GalleryComponents.text(summary, 14f, 400, true),
                ActionButtonWidget.of("Save", () -> state.m3SnackbarMessage.set(title + " saved")).controlStyle(ControlStyle.QUIET));
        return new M3CardWidget(variant, content).cornerRadius(16f);
    }

    /// Composes cards, settings and window overlay triggers.
    private static Widget signatureComponentsCard(GalleryState state) {
        var expanded = Signal.ofBoolean(true);
        var cards = ResponsiveGridWidget.of(212f, List.of(
                note(state, M3CardWidget.Variant.ELEVATED, "Coastal paths", "Six walks along the Pacific shore.", 0x008899),
                note(state, M3CardWidget.Variant.FILLED, "After sunset", "A field guide to blue hour photography.", 0xe58152),
                note(state, M3CardWidget.Variant.OUTLINED, "Quiet mornings", "Notes from a week in the mountains.", 0x648e58))).gap(16f).uniformRowHeight(false);
        var sync = Signal.ofBoolean(true);
        var list = column().gap(0f).children(
                M3ListItemWidget.of("Offline access").supporting("Keep saved guides on this device")
                        .leading(IconWidget.of(StandardIcon.CHECK)).trailing(ToggleSwitchWidget.controlled("", sync, sync::set))
                        .onClick(() -> sync.set(!sync.peek())),
                M3ListItemWidget.of("Shared collections").overline("LIBRARY").trailing(BadgeWidget.of("3", Tone.NEGATIVE))
                        .onClick(() -> state.m3SheetDetent.set(PresentationDetent.MEDIUM)),
                M3ListItemWidget.of("Manage storage").trailing(IconWidget.of(StandardIcon.CHEVRON_RIGHT))
                        .onClick(() -> state.m3DialogOpen.set(true)));
        var actions = AdaptivePairWidget.of(650f,
                row().children(M3FabWidget.of(IconWidget.of(StandardIcon.PLUS), "Toggle label", () -> expanded.set(!expanded.peek())),
                        new M3ExtendedFabWidget(IconWidget.of(StandardIcon.CHECK), "Compose", expanded,
                                () -> expanded.set(!expanded.peek()))),
                ResponsiveGridWidget.of(116f, List.of(
                        ActionButtonWidget.of("Dialog", () -> state.m3DialogOpen.set(true)),
                        ActionButtonWidget.of("Sheet", () -> state.m3SheetDetent.set(PresentationDetent.MEDIUM)),
                        ActionButtonWidget.of("Snackbar", () -> state.m3SnackbarMessage.set("Guide added to your library")))).gap(8f).uniformRowHeight(false)).gap(16f).weights(1f, 1.6f);
        return GalleryComponents.surfaceCard(column().children(
                title("Library", Material3TypeScale::titleLarge), cards, list, actions));
    }

    /// Confirmation mounted at the window root.
    static Widget dialog(GalleryState state) {
        return M3DialogWidget.controlled("Clear offline guides?",
                TextWidget.of("Saved guides stay in your library. Download them again to read offline."),
                state.m3DialogOpen, () -> state.m3DialogOpen.set(false))
                .actions("Clear", "Cancel").onConfirm(() -> state.m3SnackbarMessage.set("Offline copies cleared"));
    }

    /// Modal sheet shared by all catalog triggers.
    static Widget sheet(GalleryState state) {
        return M3BottomSheetWidget.modal(column().children(GalleryComponents.text("Shared collections", 24f, 400, false),
                GalleryComponents.text("Choose a collection to add to your library.", 14f, 400, true),
                ActionButtonWidget.of("Add coastal paths", () -> {
                    state.m3SheetDetent.set(null);
                    state.m3SnackbarMessage.set("Coastal paths added");
                }), ActionButtonWidget.of("Close", () -> state.m3SheetDetent.set(null))
                        .controlStyle(ControlStyle.QUIET)), state.m3SheetDetent, state.m3SheetDetent::set);
    }

    /// A transient notification floats above the lower window edge.
    static Widget snackbar(GalleryState state) {
        return SwitchWidget.of(state.m3SnackbarMessage, message -> {
            if (message.isEmpty()) return BoxWidget.create();
            var snack = M3SnackbarWidget.of(message).dismissible(true).duration(Duration.ofSeconds(4))
                    .onDismiss(() -> state.m3SnackbarMessage.set(""));
            return new SnackbarHost(snack);
        });
    }

    /// Positions the snackbar without stretching its content.
    @NotNullByDefault
    private static final class SnackbarHost extends ContainerWidget {
        /// Installs one live notification.
        SnackbarHost(Widget child) {
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
            children(child);
        }

        /// Centers the message with a sixteen-unit window gutter.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var child = children().getFirst();
            float w = limits.maxWidth(), h = limits.maxHeight();
            float width = Math.min(460f, Math.max(0, w - 32f));
            var m = cx.layout(child, new BoxConstraints(width, width, 0, h), false);
            cx.place(child, (w - width) / 2f, Math.max(0, h - m.height() - 16f));
            return LayoutMetrics.of(w, h);
        }
    }

    /// Provides an inline width-simulated preview of `M3AdaptiveNavigationScaffold`.
    private static Widget adaptivePreviewCard() {
        var previewWidth = Signal.of(720f);
        var selectedDest = Signal.of("home");
        var controls = SegmentedControlWidget.controlled(List.of(
                        SegmentOption.of(420f, "Compact (420)"),
                        SegmentOption.of(720f, "Medium (720)"),
                        SegmentOption.of(920f, "Expanded (920)")),
                previewWidth, previewWidth::set).size(ControlSize.S);

        var frame = SwitchWidget.of(previewWidth, w -> {
            var scaffold = new M3AdaptiveNavigationScaffoldWidget(
                    () -> List.of(
                            new M3NavigationItem("home", "Home", IconWidget.of(StandardIcon.INFO).size(22f),
                                    IconWidget.of(StandardIcon.CHECK).size(22f), null),
                            M3NavigationItem.of("work", "Work", IconWidget.of(StandardIcon.CHECK).size(18f), "2"),
                            M3NavigationItem.of("prefs", "Prefs", IconWidget.of(StandardIcon.SEARCH).size(18f))),
                    selectedDest, selectedDest::set,
                    () -> BoxWidget.create().style(s -> s.paddingInline(16f).paddingBlock(16f))
                            .child(GalleryComponents.boundText(() -> "Route: " + selectedDest.get(), 14f, 600, false)))
                    .topBar(() -> M3TopAppBarWidget.of("Adaptive Preview"));
            var preview = BoxWidget.create().size(w, 280f).child(scaffold);
            return BoxWidget.create().size(w, 280f).clipContent(true).style(s -> s.rounded(12f))
                    .child(ScrollViewWidget.of(preview));
        });

        return GalleryComponents.surfaceCard(FlexWidget.create(FlexDirection.BLOCK).gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.START).children(
                        title("Adaptive navigation", Material3TypeScale::titleLarge),
                        controls,
                        frame));
    }

    /// Keeps the full palette out of the initial page height.
    private static Widget colorRolesCard() {
        var open = Signal.of(false);
        return GalleryComponents.surfaceCard(column().children(
                ActionButtonWidget.of("46 color roles", () -> open.set(!open.peek())).controlStyle(ControlStyle.QUIET),
                SwitchWidget.of(open, show -> show ? column().children(group("Primary", 0, 9), group("Secondary", 9, 17),
                        group("Tertiary", 17, 25), group("Error", 25, 29), group("Surface ladder", 29, 40),
                        group("Outline and inverse", 40, ROLES.size())) : BoxWidget.create())));
    }

    /// Groups related live color roles with contrasting labels inside their tiles.
    private static Widget group(String name, int start, int end) {
        var tiles = ROLES.subList(start, end).stream().map(role -> {
            var tile = BoxWidget.create().height(52f);
            var label = TextWidget.bind(() -> {
                var color = role.extractor().apply(Material3Tokens.from(tile.environment()).colors());
                return role.label() + "\n#" + String.format(Locale.ROOT, "%06X", color.toARGB8() & 0xFFFFFF);
            });
            label.style(s -> s.fontSize(12f).fontWeight(500).bind(StyleKey.FOREGROUND, () -> {
                var color = role.extractor().apply(Material3Tokens.from(tile.environment()).colors()).toLinearSRGB();
                return .2126 * color.c0() + .7152 * color.c1() + .0722 * color.c2() > .179 ? Color.BLACK : Color.WHITE;
            }));
            tile.style(s -> s.rounded(12f).paddingInline(10f).paddingBlock(8f).bind(StyleKey.BACKGROUND,
                    () -> Brush.solid(role.extractor().apply(Material3Tokens.from(tile.environment()).colors()))));
            return (Widget) tile.child(label);
        }).toList();
        return column().gap(8f).children(title(name, Material3TypeScale::labelLarge),
                ResponsiveGridWidget.of(162f, tiles).gap(6f).uniformRowHeight(false));
    }
}
