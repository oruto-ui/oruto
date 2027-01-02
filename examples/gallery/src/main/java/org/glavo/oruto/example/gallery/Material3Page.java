package org.glavo.oruto.example.gallery;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.AdaptivePair;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ResponsiveGrid;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.LinearGradient;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.material3.M3ButtonShape;
import org.glavo.oruto.theme.material3.M3IconButtonWidth;
import org.glavo.oruto.theme.material3.M3MenuStyle;
import org.glavo.oruto.theme.material3.M3ProgressStyle;
import org.glavo.oruto.theme.material3.M3SliderTrackSize;
import org.glavo.oruto.theme.material3.M3Styles;
import org.glavo.oruto.theme.material3.Material3ColorScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.Material3TypeScale;
import org.glavo.oruto.theme.material3.color.ImageSeedExtractor;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.theme.material3.component.M3AdaptiveNavigationScaffold;
import org.glavo.oruto.theme.material3.component.M3BottomSheet;
import org.glavo.oruto.theme.material3.component.M3ButtonGroup;
import org.glavo.oruto.theme.material3.component.M3ButtonGroupItem;
import org.glavo.oruto.theme.material3.component.M3Card;
import org.glavo.oruto.theme.material3.component.M3CardVariant;
import org.glavo.oruto.theme.material3.component.M3Carousel;
import org.glavo.oruto.theme.material3.component.M3CarouselController;
import org.glavo.oruto.theme.material3.component.M3CarouselStrategy;
import org.glavo.oruto.theme.material3.component.M3DatePicker;
import org.glavo.oruto.theme.material3.component.M3Dialog;
import org.glavo.oruto.theme.material3.component.M3Divider;
import org.glavo.oruto.theme.material3.component.M3ExposedDropdownMenu;
import org.glavo.oruto.theme.material3.component.M3ExtendedFab;
import org.glavo.oruto.theme.material3.component.M3Fab;
import org.glavo.oruto.theme.material3.component.M3FabMenu;
import org.glavo.oruto.theme.material3.component.M3FabMenuItem;
import org.glavo.oruto.theme.material3.component.M3ListItem;
import org.glavo.oruto.theme.material3.component.M3ListDetailScaffold;
import org.glavo.oruto.theme.material3.component.M3LoadingIndicator;
import org.glavo.oruto.theme.material3.component.M3NavigationBar;
import org.glavo.oruto.theme.material3.component.M3NavigationBarItemLayout;
import org.glavo.oruto.theme.material3.component.M3NavigationItem;
import org.glavo.oruto.theme.material3.component.M3NavigationRail;
import org.glavo.oruto.theme.material3.component.M3SearchBar;
import org.glavo.oruto.theme.material3.component.M3SearchSuggestion;
import org.glavo.oruto.theme.material3.component.M3SearchView;
import org.glavo.oruto.theme.material3.component.M3SearchViewWidget;
import org.glavo.oruto.theme.material3.component.M3SegmentedList;
import org.glavo.oruto.theme.material3.component.M3SideSheet;
import org.glavo.oruto.theme.material3.component.M3SideSheetController;
import org.glavo.oruto.theme.material3.component.M3Snackbar;
import org.glavo.oruto.theme.material3.component.M3SnackbarDuration;
import org.glavo.oruto.theme.material3.component.M3SnackbarHost;
import org.glavo.oruto.theme.material3.component.M3SnackbarRequest;
import org.glavo.oruto.theme.material3.component.M3SnackbarResult;
import org.glavo.oruto.theme.material3.component.M3SplitButton;
import org.glavo.oruto.theme.material3.component.M3SplitButtonVariant;
import org.glavo.oruto.theme.material3.component.M3SupportingPaneScaffold;
import org.glavo.oruto.theme.material3.component.M3TextField;
import org.glavo.oruto.theme.material3.component.M3TextFieldVariant;
import org.glavo.oruto.widgets.TimeFormat;
import org.glavo.oruto.theme.material3.component.M3TimePicker;
import org.glavo.oruto.theme.material3.component.M3Toolbar;
import org.glavo.oruto.theme.material3.component.M3ToolbarColor;
import org.glavo.oruto.theme.material3.component.M3ToolbarStyle;
import org.glavo.oruto.theme.material3.component.M3Tooltip;
import org.glavo.oruto.theme.material3.component.M3TooltipAction;
import org.glavo.oruto.theme.material3.component.M3TopAppBar;
import org.glavo.oruto.theme.spectrum2.Spectrum2Appearance;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.Checkbox;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.CommandBarItem;
import org.glavo.oruto.widgets.DateRange;
import org.glavo.oruto.widgets.IconButton;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.InspectorCompactPresentation;
import org.glavo.oruto.widgets.ListItem;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.PullToRefresh;
import org.glavo.oruto.widgets.PresentationDetent;
import org.glavo.oruto.widgets.ProgressBar;
import org.glavo.oruto.widgets.ProgressRing;
import org.glavo.oruto.widgets.RadioGroup;
import org.glavo.oruto.widgets.RadioOption;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.Slider;
import org.glavo.oruto.widgets.Spinner;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.TabStyle;
import org.glavo.oruto.widgets.Tabs;
import org.glavo.oruto.widgets.Tag;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.icon.Icon;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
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
    static WidgetSpec build(GalleryState state) {
        var m = state.messages();
        var activate = Switch.of(state.themePack, pack -> pack == GalleryState.ThemePack.MATERIAL3
                ? Badge.of("Active", Tone.ACCENT)
                : ActionButton.of("Activate Material 3", () -> state.themePack.set(GalleryState.ThemePack.MATERIAL3))
                        .variant(ControlVariant.ACCENT));
        var variant = ComboBox.controlled(List.of(Material3SchemeVariant.values()),
                Enum::name, state.m3Variant, value -> {
                    state.m3Variant.set(value);
                    state.themePack.set(GalleryState.ThemePack.MATERIAL3);
                });
        var expressive = ToggleSwitch.controlled(m.m3Expressive(), state.m3Expressive, value -> {
            state.m3Expressive.set(value);
            state.themePack.set(GalleryState.ThemePack.MATERIAL3);
        });
        var dark = ToggleSwitch.controlled("Dark", Signal.computedBoolean(
                () -> state.effectiveAppearance.get() == Spectrum2Appearance.DARK), value -> {
            state.selectAppearance(value ? Spectrum2Appearance.DARK : Spectrum2Appearance.LIGHT);
            state.themePack.set(GalleryState.ThemePack.MATERIAL3);
        });
        var colors = new ArrayList<WidgetSpec>();
        for (int rgb : List.of(0x6750A4, 0x006A6A, 0xA33A51, 0x7C5800, 0x275CB3)) {
            var seed = Color.argb8(0xff000000 | rgb);
            colors.add(() -> IconButtonWidget.custom((canvas, rect, ink, width) -> {
                canvas.fillCircle(rect.centerX(), rect.centerY(), rect.width() / 2f, Brush.solid(seed));
                if (state.m3Seed.peek().equals(seed)) {
                    canvas.strokeCircle(rect.centerX(), rect.centerY(), rect.width() / 2f + 3f, 2f, Brush.solid(ink));
                }
            }, "Seed " + Integer.toHexString(rgb), () -> state.selectM3Seed(seed))
                    .selected(Signal.computed(() -> state.m3Seed.get().equals(seed))).controlStyle(ControlStyle.QUIET));
        }
        var seeds = row().children(colors);
        var hero = Box.of(GalleryComponents.surfaceCard(column().children(
                AdaptivePair.of(500f,
                        column().children(title(state, m.m3Title(), Material3TypeScale::headlineMedium),
                                GalleryComponents.text(state.theme, m.m3Subtitle(), 14f, 400, true)), activate)
                        .gap(12f).weights(3f, 1f),
                AdaptivePair.of(620f, seeds,
                        row().children(GalleryComponents.fieldLabel(state.theme, m.m3Variant()), variant)).gap(12f),
                row().children(expressive, dark), imageSeedCard(state))))
                .testTag("gallery.material3.hero");
        return column().children(hero, controlsAndChipsCard(state), expressiveAndMotionCard(state),
                expressiveButtonsSlidersProgressCard(state),
                inputsMenusSegmentedPullCard(state),
                searchAndPickersCard(state), chromeTooltipsSheetsCard(state), carouselShowcaseCard(state),
                navigationTabsAndDialogsCard(state),
                canonicalAdaptiveScaffoldsCard(state),
                signatureComponentsCard(state), adaptivePreviewCard(state), colorRolesCard(state));
    }

    /// Binds live type and ink roles from the active theme tokens.
    private static WidgetSpec title(GalleryState state, String text,
                                    Function<Material3TypeScale, Material3TypeScale.TypeRole> role) {
        return Text.of(text)
                .fontSize(Signal.computedFloat(() -> {
                    @Nullable var tokens = state.theme.get().extension(Material3Tokens.class);
                    return tokens != null ? role.apply(tokens.typography()).fontSize()
                            : role.apply(Material3TypeScale.DEFAULT).fontSize();
                }))
                .fontWeight(Signal.computedFloat(() -> {
                    @Nullable var tokens = state.theme.get().extension(Material3Tokens.class);
                    return tokens != null ? (float) role.apply(tokens.typography()).fontWeight()
                            : (float) role.apply(Material3TypeScale.DEFAULT).fontWeight();
                }))
                .color(Signal.computed(() -> {
                    @Nullable var tokens = state.theme.get().extension(Material3Tokens.class);
                    return tokens != null ? tokens.colors().onSurface() : state.theme.get().palette().textPrimary();
                }));
    }

    /// Vertical catalog rhythm.
    private static Flex column() {
        return Flex.block().gap(16f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Inline group of related actions.
    private static Flex row() {
        return Flex.inline().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER);
    }

    /// Small artwork preview with the same diagonal interpolation as the seed source.
    private static Box artwork(Color start, Color end) {
        var gradient = new LinearGradient(new Point(0, 0), new Point(144, 58),
                List.of(new ColorStop(0, start), new ColorStop(1, end)),
                GradientSpread.CLAMP, GradientInterpolation.SRGB);
        return Box.create().height(58f).cornerRadius(12f).background(gradient);
    }

    /// Builds the interactive procedural artwork seed extractor bar.
    private static WidgetSpec imageSeedCard(GalleryState state) {
        var m = state.messages();
        var extracted = Signal.of(List.of(state.m3Seed.peek()));
        var presets = ResponsiveGrid.of(164f,
                artworkButton("Sunset Coral", Color.srgb8(232, 93, 74, 255), Color.srgb8(245, 166, 35, 255), state, extracted),
                artworkButton("Forest Emerald", Color.srgb8(28, 124, 84, 255), Color.srgb8(118, 190, 120, 255), state, extracted),
                artworkButton("Ocean Cobalt", Color.srgb8(24, 90, 196, 255), Color.srgb8(38, 166, 196, 255), state, extracted))
                .gap(12f).uniformRowHeight(false);

        var seedRow = Switch.of(extracted, seeds -> {
            var widgets = seeds.stream().<WidgetSpec>map(color -> Box.create()
                    .size(24f, 24f)
                    .cornerRadius(999f)
                    .background(color)
                    .styleConfigurer(s -> s.borderWidth(1f))
                    .borderColor(Signal.computed(() -> state.theme.get().palette().borderSubtle()))).toList();
            return Flex.inline(widgets).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER);
        });
        return Flex.block(GalleryComponents.fieldLabel(state.theme, m.m3ImageExtract()), presets, seedRow)
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Generates a synthetic gradient artwork buffer, extracts vibrant seeds on click, and re-themes Gallery.
    private static WidgetSpec artworkButton(String label, Color a, Color b,
                                            GalleryState state, Signal<@Unmodifiable List<Color>> extracted) {
        return column().children(artwork(a, b), ActionButton.of(label, () -> {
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
    private static WidgetSpec controlsAndChipsCard(GalleryState state) {
        var notice = state.m3SnackbarMessage;
        var invalid = Signal.ofBoolean(false);
        var buttons = ResponsiveGrid.of(124f,
                ActionButton.of("Filled", () -> notice.set("Changes saved")).variant(ControlVariant.ACCENT),
                ActionButton.of("Tonal", () -> notice.set("Added to collection")).variant(ControlVariant.PRIMARY),
                ActionButton.of("Elevated", () -> notice.set("Draft created")).variant(ControlVariant.SECONDARY),
                ActionButton.of("Outlined", () -> notice.set("Link copied")).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of("Text", () -> notice.set("Details opened")).controlStyle(ControlStyle.QUIET),
                ActionButton.of("Error", () -> invalid.set(true)).variant(ControlVariant.NEGATIVE),
                row().children(
                        IconButton.of(StandardIcon.CHECK, "Accept", () -> invalid.set(false))
                                .controlStyle(ControlStyle.FILL).variant(ControlVariant.ACCENT),
                        IconButton.of(StandardIcon.INFO, "Info", () -> notice.set("Three new updates"))
                                .controlStyle(ControlStyle.OUTLINE).badgeCount(Signal.ofInt(3), Tone.NEGATIVE)))
                .gap(10f).uniformRowHeight(false);
        var fields = AdaptivePair.of(560f,
                M3TextField.of(M3TextFieldVariant.OUTLINED, "Collection name")
                        .leadingIcon(StandardIcon.SEARCH).clearable(true).supportingText("Shown to collaborators")
                        .errorText(Signal.computed(() -> invalid.get() ? "Choose a unique name" : null)).maxLength(32),
                M3TextField.of(M3TextFieldVariant.FILLED, "Description")
                        .trailingIcon(StandardIcon.INFO).supportingText("A short summary")
                        .errorText(Signal.computed(() -> invalid.get() ? "Enter a description" : null)).maxLength(80))
                .gap(16f);
        var filter = Signal.of(true);
        var removed = Signal.of(false);
        var chips = row().children(
                Tag.of("Filter").selectable(filter, filter::set),
                Tag.of("Assist").leadingIcon(StandardIcon.PLUS).selectable(false, ignored -> notice.set("Suggestion added")),
                Switch.of(removed, hidden -> hidden
                        ? ActionButton.of("Restore", () -> removed.set(false)).controlStyle(ControlStyle.QUIET)
                        : Tag.of("Input").removable(() -> removed.set(true))));
        var unit = Signal.of("Week");
        var segments = SegmentedControl.controlled(List.of(
                SegmentOption.of("Day", "Day"),
                SegmentOption.of("Week", "Week"),
                SegmentOption.of("Month", "Month")), unit, unit::set);
        var options = AdaptivePair.of(620f,
                column().children(chips, row().children(Checkbox.of("Pin", org.glavo.oruto.widgets.CheckState.UNCHECKED),
                        ToggleSwitch.of("Sync", true))),
                column().children(segments, row().children(
                        RadioGroup.of(List.of(new RadioOption<>(1, "List"), new RadioOption<>(2, "Grid")), 1),
                        ComboBox.of(List.of("Recent", "Popular", "Saved"), Function.identity(), "Recent"))))
                .gap(12f);
        var progress = Signal.ofFloat(.6f);
        WidgetSpec rangeSlider = () -> RangeSlider.of(0, 100, 5, 20, 75);
        var sliders = AdaptivePair.of(540f,
                column().children(
                        Slider.of(0, 100, 5, 60).showTicks(true).showValueBubble(true)
                                .onChange(value -> progress.set((float) value / 100f)),
                        ProgressBar.of(progress)),
                column().children(
                        rangeSlider,
                        row().children(Flex.grow(1f, ProgressBar.indeterminate()), Spinner.create())))
                .gap(16f);
        return GalleryComponents.surfaceCard(column().children(
                title(state, "Controls and feedback", Material3TypeScale::titleLarge), buttons, fields,
                ToggleSwitch.controlled("Simulate validation error", invalid, invalid::set), options, sliders));
    }

    /// A media card with a persistent action.
    private static WidgetSpec note(GalleryState state, M3CardVariant variant, String title, String summary, int rgb) {
        var content = column().children(artwork(Color.argb8(0xff000000 | rgb), state.m3Seed.peek()),
                title(state, title, Material3TypeScale::titleMedium),
                GalleryComponents.text(state.theme, summary, 14f, 400, true),
                ActionButton.of("Save", () -> state.m3SnackbarMessage.set(title + " saved")).controlStyle(ControlStyle.QUIET));
        return M3Card.of(variant, content).cornerRadius(16f);
    }

    /// Expressive split buttons, shape-morphing loading indicators, and FAB menu showcase.
    private static WidgetSpec expressiveAndMotionCard(GalleryState state) {
        var notice = state.m3SnackbarMessage;
        var splitFilled = M3SplitButton.of(StandardIcon.PLUS, "Create",
                        () -> notice.set("Created item"),
                        List.of(MenuItem.of("Duplicate", () -> notice.set("Duplicated")),
                                MenuItem.of("Archive", () -> notice.set("Archived"))))
                .variant(M3SplitButtonVariant.FILLED)
                .trailingAccessibleName("Create options")
                .testTag("gallery.material3.splitButton");
        var splitTonal = M3SplitButton.of("Share",
                        () -> notice.set("Shared link"),
                        List.of(MenuItem.of("Copy URL", () -> notice.set("URL copied"))))
                .variant(M3SplitButtonVariant.TONAL)
                .trailingAccessibleName("Share options");
        var splitOutlined = M3SplitButton.of("Export",
                        () -> notice.set("Exported PDF"),
                        List.of(MenuItem.of("Export PNG", () -> notice.set("Exported PNG"))))
                .variant(M3SplitButtonVariant.OUTLINED)
                .trailingAccessibleName("Export options");

        // Keep paused by default so resting Gallery rooms maintain zero active idle tickers.
        var loadingActive = Signal.ofBoolean(false);
        var loadingToggle = ToggleSwitch.controlled("Animate indicator", loadingActive, loadingActive::set);
        var loadingRow = row().gap(16f).children(
                M3LoadingIndicator.controlled(loadingActive).size(48f),
                M3LoadingIndicator.controlled(loadingActive).contained(true).size(48f),
                loadingToggle);

        var fabMenu = M3FabMenu.of(Icon.of(StandardIcon.PLUS), "Quick actions", List.of(
                M3FabMenuItem.of(StandardIcon.PLUS, "Create Note", () -> notice.set("New note")),
                M3FabMenuItem.of(StandardIcon.CHECK, "Upload File", () -> notice.set("Upload queued")),
                M3FabMenuItem.of(StandardIcon.CALENDAR, "New Folder", () -> notice.set("Folder created"))));

        var splitRow = ResponsiveGrid.of(148f, splitFilled, splitTonal, splitOutlined)
                .gap(8f).uniformRowHeight(false);
        return GalleryComponents.surfaceCard(column().children(
                title(state, "Expressive actions and motion", Material3TypeScale::titleLarge),
                AdaptivePair.of(640f,
                        column().children(splitRow, loadingRow),
                        Box.of(fabMenu).padding(12f, 12f)).gap(16f)));
    }

    /// Showcases Expressive `XS`/square/wide buttons, button groups, centered & sized sliders, and wavy progress.
    private static WidgetSpec expressiveButtonsSlidersProgressCard(GalleryState state) {
        var notice = state.m3SnackbarMessage;
        var shapeButtons = row().gap(8f).children(
                ActionButton.of("XS", () -> notice.set("XS clicked")).size(ControlSize.XS),
                ActionButton.of("Square", () -> notice.set("Square clicked"))
                        .use(M3Styles.buttonShape(M3ButtonShape.SQUARE)),
                IconButton.of(StandardIcon.PLUS, "Narrow add", () -> notice.set("Narrow icon"))
                        .controlStyle(ControlStyle.FILL).variant(ControlVariant.PRIMARY)
                        .use(M3Styles.iconButtonWidth(M3IconButtonWidth.NARROW)),
                IconButton.of(StandardIcon.STAR, "Wide star", () -> notice.set("Wide icon"))
                        .controlStyle(ControlStyle.FILL).variant(ControlVariant.ACCENT)
                        .use(M3Styles.iconButtonWidth(M3IconButtonWidth.WIDE)));

        var connectedSingle = Signal.of("week");
        var connectedMulti = Signal.of(java.util.Set.of("bold"));
        var stdGroup = M3ButtonGroup.standard(List.of(
                M3ButtonGroupItem.of("edit", "Edit", StandardIcon.SETTINGS),
                M3ButtonGroupItem.of("add", "Add", StandardIcon.PLUS),
                M3ButtonGroupItem.of("done", "Done", StandardIcon.CHECK)),
                key -> notice.set("Group action: " + key));
        var singleGroup = M3ButtonGroup.connectedSingle(List.of(
                M3ButtonGroupItem.of("day", "Day"),
                M3ButtonGroupItem.of("week", "Week"),
                M3ButtonGroupItem.of("month", "Month")),
                connectedSingle, connectedSingle::set)
                .showSelectedCheckmark(true)
                .testTag("gallery.material3.connectedGroup");
        var multiGroup = M3ButtonGroup.connectedMulti(List.of(
                M3ButtonGroupItem.of("bold", "Bold"),
                M3ButtonGroupItem.of("italic", "Italic"),
                M3ButtonGroupItem.of("star", "Star", StandardIcon.STAR)),
                connectedMulti, connectedMulti::set)
                .controlStyle(ControlStyle.OUTLINE);

        var centeredValue = Signal.ofDouble(0.0);
        var thickValue = Signal.ofDouble(65.0);
        var sliderSection = column().gap(12f).children(
                Slider.controlled(-50, 50, 1, centeredValue, centeredValue::set)
                        .centered(true).showValueBubble(true),
                Slider.controlled(0, 100, 1, thickValue, thickValue::set)
                        .use(M3Styles.sliderTrackSize(M3SliderTrackSize.M))
                        .use(M3Styles.sliderInsetIcon(StandardIcon.SETTINGS)));

        var wavyEnabled = Signal.ofBoolean(false);
        var wavyToggle = ToggleSwitch.controlled("Wavy progress", wavyEnabled, wavyEnabled::set);
        var wavyProgress = Signal.ofFloat(0.62f);
        var progressRow = Switch.of(Signal.computed(() -> wavyEnabled.get()), (Boolean wavy) -> (WidgetSpec) row().gap(16f).children(
                Flex.grow(1f, ProgressBar.of(wavyProgress)
                        .use(M3Styles.progressStyle(wavy ? M3ProgressStyle.WAVY : M3ProgressStyle.FLAT))),
                ProgressRing.controlled(wavyProgress)
                        .use(M3Styles.progressStyle(wavy ? M3ProgressStyle.WAVY : M3ProgressStyle.FLAT))));

        return GalleryComponents.surfaceCard(column().gap(12f).children(
                title(state, "Expressive buttons, groups, sliders & wavy progress", Material3TypeScale::titleLarge),
                shapeButtons,
                AdaptivePair.of(640f, stdGroup, column().gap(8f).children(singleGroup, multiGroup)).gap(12f),
                sliderSection,
                wavyToggle,
                progressRow));
    }

    /// Showcases prefix/suffix & multiline text fields, exposed dropdowns, grouped/vibrant menus,
    /// segmented lists, and M3 Expressive pull-to-refresh.
    private static WidgetSpec inputsMenusSegmentedPullCard(GalleryState state) {
        var notice = state.m3SnackbarMessage;
        var priceField = M3TextField.of(M3TextFieldVariant.OUTLINED, "Amount")
                .prefixText("$").suffixText("USD").supportingText("Prefix/suffix appear when elevated");
        var notesField = M3TextField.multiline(M3TextFieldVariant.FILLED, "Notes", 2, 5)
                .leadingIcon(StandardIcon.INFO).supportingText("Auto-grows across 2..5 lines").maxLength(240);

        record RegionOption(String id, String label, String group) {}
        var regions = List.of(
                new RegionOption("us-west", "US West", "Americas"),
                new RegionOption("us-east", "US East", "Americas"),
                new RegionOption("eu-cent", "EU Central", "Europe"),
                new RegionOption("ap-east", "Asia East", "Asia-Pacific"));
        var selectedRegion = Signal.<@Nullable RegionOption>of(regions.getFirst());
        var selectedFilter = Signal.<@Nullable RegionOption>of(null);
        var dropdowns = AdaptivePair.of(560f,
                M3ExposedDropdownMenu.of(M3TextFieldVariant.OUTLINED, "Region",
                                regions, RegionOption::label, selectedRegion, selectedRegion::set)
                        .groupKey(RegionOption::group)
                        .menuGrouped(true)
                        .supportingText("Grouped non-editable exposed dropdown"),
                M3ExposedDropdownMenu.editable(M3TextFieldVariant.FILLED, "Filter region",
                                regions, RegionOption::label, selectedFilter, selectedFilter::set)
                        .menuStyle(M3MenuStyle.VIBRANT)
                        .clearable(true)
                        .supportingText("Editable vibrant dropdown with live filter"))
                .gap(16f);

        var groupedMenu = org.glavo.oruto.widgets.Menu.of("Grouped Menu", List.of(
                MenuItem.of("New file", () -> notice.set("New file")),
                MenuItem.of("Duplicate", () -> notice.set("Duplicate")),
                MenuItem.separator(),
                MenuItem.of("Archive", () -> notice.set("Archive")),
                MenuItem.of("Delete", () -> notice.set("Delete"))))
                .use(M3Styles.menuGrouped(true));
        var vibrantMenu = org.glavo.oruto.widgets.Menu.of("Vibrant Menu", List.of(
                MenuItem.of("Standard", () -> notice.set("Standard")),
                MenuItem.of("Expressive", () -> notice.set("Expressive")),
                MenuItem.separator(),
                MenuItem.of("High contrast", () -> notice.set("High contrast"))))
                .use(M3Styles.menuStyle(M3MenuStyle.VIBRANT))
                .use(M3Styles.menuGrouped(true));
        var menuRow = row().gap(10f).children(groupedMenu, vibrantMenu);

        var activeSeg = Signal.of("wifi");
        var segmentedList = M3SegmentedList.of(
                M3ListItem.of("Wi-Fi").supporting("Connected to Studio-5G")
                        .leading(Icon.of(StandardIcon.CHECK))
                        .selected(Signal.computedBoolean(() -> "wifi".equals(activeSeg.get())))
                        .onClick(() -> activeSeg.set("wifi")),
                M3ListItem.of("Bluetooth").supporting("2 devices paired")
                        .leading(Icon.of(StandardIcon.SETTINGS))
                        .selected(Signal.computedBoolean(() -> "bt".equals(activeSeg.get())))
                        .onClick(() -> activeSeg.set("bt")),
                ListItem.of("Notifications").supportingText("Neutral ListItem inside M3SegmentedList")
                        .selected(Signal.computedBoolean(() -> "notif".equals(activeSeg.get())))
                        .onClick(() -> activeSeg.set("notif")));

        var refreshing = Signal.ofBoolean(false);
        var pullDemo = PullToRefresh.of(refreshing, () -> {
                    refreshing.set(true);
                    notice.set("Refreshing feed...");
                }, ScrollView.vertical(Box.of(column().gap(6f).children(
                        GalleryComponents.text(state.theme, "Pull down or click Simulate Refresh.", 13f, 400, true),
                        GalleryComponents.text(state.theme, "Expressive mode shows a morphing badge.", 12f, 400, true)))
                        .padding(12f, 12f)))
                .threshold(64f);
        var pullControls = row().gap(8f).children(
                ActionButton.of("Simulate Refresh", () -> refreshing.set(true))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of("Settle", () -> refreshing.set(false))
                        .size(ControlSize.S).controlStyle(ControlStyle.QUIET));

        return GalleryComponents.surfaceCard(column().gap(12f).children(
                title(state, "Inputs, exposed dropdowns, menus, segmented lists & pull-to-refresh",
                        Material3TypeScale::titleLarge),
                AdaptivePair.of(560f, priceField, notesField).gap(16f),
                dropdowns,
                menuRow,
                segmentedList,
                pullControls,
                Box.of(pullDemo).height(110f).clipContent(true).cornerRadius(12f)));
    }

    /// Search bar/view, single & range date pickers, and 12h/24h time picker showcase.
    private static WidgetSpec searchAndPickersCard(GalleryState state) {
        var notice = state.m3SnackbarMessage;
        var searchOpen = Signal.ofBoolean(false);
        var query = Signal.of("");
        var catalog = List.of(
                M3SearchSuggestion.of("carousel", "M3Carousel", "Dynamic keyline masking", StandardIcon.SEARCH, "New"),
                M3SearchSuggestion.of("date", "M3DatePicker", "Modal, docked, and range", StandardIcon.CALENDAR, "New"),
                M3SearchSuggestion.of("time", "M3TimePicker", "12h/24h radial clock dial", StandardIcon.INFO, "New"),
                M3SearchSuggestion.of("search", "M3SearchView", "Docked & full-screen", StandardIcon.SEARCH, "New"));
        var filtered = Signal.of(catalog);
        var search = M3SearchView.<String>of(searchOpen, searchOpen::set, query, q -> {
                    query.set(q);
                    filtered.set(catalog.stream()
                            .filter(s -> s.headline().toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT)))
                            .toList());
                }, M3SearchBar.of("Search M3 components", () -> searchOpen.set(true)).elevated(true))
                .mode(M3SearchViewWidget.Mode.DOCKED)
                .suggestions(filtered, key -> notice.set("Selected " + key));

        var pickerButtons = ResponsiveGrid.of(156f,
                ActionButton.of("Open Date Picker", () -> state.m3DatePickerOpen.set(true))
                        .testTag("gallery.material3.openDatePicker"),
                ActionButton.of("Range Picker", () -> state.m3RangePickerOpen.set(true)),
                ActionButton.of("Open Time Picker", () -> state.m3TimePickerOpen.set(true))
                        .testTag("gallery.material3.openTimePicker"),
                ToggleSwitch.controlled("24h dial", state.m3Time24h, state.m3Time24h::set))
                .gap(8f).uniformRowHeight(false);

        return GalleryComponents.surfaceCard(column().children(
                title(state, "Search and pickers", Material3TypeScale::titleLarge),
                search,
                AdaptivePair.of(760f,
                        M3DatePicker.docked(state.m3SelectedDate, state.m3SelectedDate::set).title("Docked date"),
                        pickerButtons).gap(12f)));
    }

    /// Divider variants, plain & rich tooltips, docked/floating toolbars, and standard/modal side sheets.
    private static WidgetSpec chromeTooltipsSheetsCard(GalleryState state) {
        var notice = state.m3SnackbarMessage;
        var dividers = column().gap(8f).children(
                M3Divider.horizontal(),
                M3Divider.inset(),
                M3Divider.middleInset(),
                M3Divider.horizontal().subheader("Subheader divider"));

        var tooltips = row().gap(12f).children(
                M3Tooltip.plain(ActionButton.of("Plain tooltip", () -> {}), "Quick help label").shortcut("Ctrl+H"),
                M3Tooltip.rich(ActionButton.of("Rich tooltip", () -> {}).controlStyle(ControlStyle.OUTLINE),
                                "Rich tooltips support subheads, longer copy, and inline actions.")
                        .subhead("Material Design 3")
                        .actions(List.of(M3TooltipAction.of("Learn more", () -> notice.set("Tooltip action")))));

        var toolbarMode = Signal.of("docked");
        var toolbarSwitcher = SegmentedControl.controlled(List.of(
                SegmentOption.of("docked", "Docked"),
                SegmentOption.of("floating", "Floating"),
                SegmentOption.of("vibrant", "Vibrant")), toolbarMode, toolbarMode::set).size(ControlSize.S);
        var toolbarItems = List.of(
                CommandBarItem.of("Add", StandardIcon.PLUS, () -> notice.set("Added")),
                CommandBarItem.of("Check", StandardIcon.CHECK, () -> notice.set("Checked")),
                CommandBarItem.of("Find", StandardIcon.SEARCH, () -> notice.set("Finding")));
        var toolbarPreview = Switch.of(toolbarMode, mode -> switch (mode) {
            case "floating" -> M3Toolbar.floating(toolbarItems).colorStyle(M3ToolbarColor.STANDARD);
            case "vibrant" -> M3Toolbar.floating(toolbarItems).colorStyle(M3ToolbarColor.VIBRANT);
            default -> M3Toolbar.docked(toolbarItems).style(M3ToolbarStyle.DOCKED);
        });

        var standardOpen = Signal.ofBoolean(false);
        var sheetControls = row().children(
                ActionButton.of("Toggle Standard Sheet", () -> standardOpen.set(!standardOpen.peek()))
                        .controlStyle(ControlStyle.OUTLINE),
                ActionButton.of("Open Modal Sheet", () -> state.m3ModalSideSheetOpen.set(true)));
        var sideSheetStage = M3SideSheet.standard(
                "Inspector", standardOpen, standardOpen::set,
                Box.of(GalleryComponents.text(state.theme, "Primary workspace surface", 13f, 400, true))
                        .padding(16f, 24f),
                Box.of(GalleryComponents.text(state.theme, "Standard co-planar sheet details.", 13f, 400, true))
                        .padding(16f, 16f));

        return GalleryComponents.surfaceCard(column().children(
                title(state, "Dividers, tooltips, toolbars, and side sheets", Material3TypeScale::titleLarge),
                dividers,
                tooltips,
                toolbarSwitcher,
                toolbarPreview,
                sheetControls,
                Box.of(sideSheetStage).height(132f).clipContent(true).cornerRadius(12f)));
    }

    /// Interactive MD3 Carousel showcasing keyline masking, strategy switching, and revealFraction captions.
    private static WidgetSpec carouselShowcaseCard(GalleryState state) {
        record CarouselCard(String id, String title, String subtitle, int rgbA, int rgbB) {}
        var cards = Signal.of(List.of(
                new CarouselCard("c1", "Pacific Ridge", "Multi-browse focal card", 0x6750A4, 0x2F6690),
                new CarouselCard("c2", "Desert Dusk", "Dynamic rounded mask", 0xA33A51, 0xE58152),
                new CarouselCard("c3", "Alpine Mist", "Smooth reveal captions", 0x006A6A, 0x4EA8DE),
                new CarouselCard("c4", "Cedar Trail", "Keyed virtualization", 0x4F772D, 0x90A955),
                new CarouselCard("c5", "Harbor Light", "Momentum fling & snap", 0x275CB3, 0x5E60CE),
                new CarouselCard("c6", "Amber Basin", "RTL & vertical ready", 0x7C5800, 0xD4A373)));
        var strategy = Signal.of(M3CarouselStrategy.MULTI_BROWSE);
        var controller = new M3CarouselController();
        var strategySwitch = SegmentedControl.controlled(List.of(
                SegmentOption.of(M3CarouselStrategy.MULTI_BROWSE, "Multi-browse"),
                SegmentOption.of(M3CarouselStrategy.HERO, "Hero"),
                SegmentOption.of(M3CarouselStrategy.CENTER_ALIGNED_HERO, "Center Hero"),
                SegmentOption.of(M3CarouselStrategy.UNCONTAINED, "Uncontained")),
                strategy, strategy::set)
                .size(ControlSize.S)
                .testTag("gallery.material3.carouselStrategy");
        var navRow = row().children(
                ActionButton.of("Previous", controller::previous).controlStyle(ControlStyle.OUTLINE).size(ControlSize.S),
                ActionButton.of("Next", controller::next).controlStyle(ControlStyle.OUTLINE).size(ControlSize.S));

        var carousel = Switch.of(strategy, active -> M3Carousel.of(cards, CarouselCard::id,
                (itemSig, infoSig) -> {
                    var item = itemSig.peek();
                    var caption = column().gap(2f).children(
                            Text.of(item.title()).fontSize(16f).fontWeight(600f).color(Color.WHITE).maxLines(1),
                            Text.of(item.subtitle()).fontSize(12f).fontWeight(400f).color(Color.argb8(0xDDFFFFFF)).maxLines(1));
                    var bg = new LinearGradient(new Point(0, 0), new Point(260, 200),
                            List.of(new ColorStop(0, Color.argb8(0xff000000 | item.rgbA())),
                                    new ColorStop(1, Color.argb8(0xff000000 | item.rgbB()))),
                            GradientSpread.CLAMP, GradientInterpolation.SRGB);
                    return Box.of(Box.of(caption).padding(16f, 16f)
                                    .styleConfigurer(s -> s.bind(
                                            org.glavo.oruto.core.style.StyleKey.OPACITY,
                                            () -> infoSig.get().revealFraction())))
                            .background(bg);
                })
                .controller(controller)
                .strategy(active)
                .viewportHeight(200f));

        return GalleryComponents.surfaceCard(column().children(
                title(state, "MD3 Carousel", Material3TypeScale::titleLarge),
                AdaptivePair.of(520f, strategySwitch, navRow).gap(12f),
                carousel));
    }

    /// Composes cards, settings and window overlay triggers.
    private static WidgetSpec signatureComponentsCard(GalleryState state) {
        var expanded = Signal.ofBoolean(true);
        var cards = ResponsiveGrid.of(212f,
                note(state, M3CardVariant.ELEVATED, "Coastal paths", "Six walks along the Pacific shore.", 0x008899),
                note(state, M3CardVariant.FILLED, "After sunset", "A field guide to blue hour photography.", 0xe58152),
                note(state, M3CardVariant.OUTLINED, "Quiet mornings", "Notes from a week in the mountains.", 0x648e58))
                .gap(16f).uniformRowHeight(false);
        var sync = Signal.ofBoolean(true);
        var list = column().gap(0f).children(
                M3ListItem.of("Offline access").supporting("Keep saved guides on this device")
                        .leading(Icon.of(StandardIcon.CHECK))
                        .trailing(ToggleSwitch.controlled("", sync, sync::set))
                        .onClick(() -> sync.set(!sync.peek())),
                M3ListItem.of("Shared collections").overline("LIBRARY").trailing(Badge.of("3", Tone.NEGATIVE))
                        .onClick(() -> state.m3SheetDetent.set(PresentationDetent.MEDIUM)),
                M3ListItem.of("Manage storage").trailing(Icon.of(StandardIcon.CHEVRON_RIGHT))
                        .onClick(() -> state.m3DialogOpen.set(true)));
        var actions = AdaptivePair.of(650f,
                row().children(
                        M3Fab.of(Icon.of(StandardIcon.PLUS), "Toggle label", () -> expanded.set(!expanded.peek())),
                        M3ExtendedFab.of(Icon.of(StandardIcon.CHECK), "Compose", expanded,
                                () -> expanded.set(!expanded.peek()))),
                ResponsiveGrid.of(116f,
                        ActionButton.of("Dialog", () -> state.m3DialogOpen.set(true)),
                        ActionButton.of("Sheet", () -> state.m3SheetDetent.set(PresentationDetent.MEDIUM)),
                        ActionButton.of("Snackbar", () -> state.m3SnackbarMessage.set("Guide added to your library")))
                        .gap(8f).uniformRowHeight(false))
                .gap(16f).weights(1f, 1.6f);
        return GalleryComponents.surfaceCard(column().children(
                title(state, "Library", Material3TypeScale::titleLarge), cards, list, actions));
    }

    /// Showcases Secondary Tabs, Expanded Navigation Rail, Horizontal Navigation Bar, Full-Screen Dialog, and Snackbar Host queue.
    private static WidgetSpec navigationTabsAndDialogsCard(GalleryState state) {
        var tabStyle = Signal.of(TabStyle.SECONDARY);
        var tabSelected = Signal.of("overview");
        var tabStyleSwitch = SegmentedControl.controlled(List.of(
                SegmentOption.of(TabStyle.PRIMARY, "Primary Tabs"),
                SegmentOption.of(TabStyle.SECONDARY, "Secondary Tabs")),
                tabStyle, tabStyle::set).size(ControlSize.S);
        var tabsDemo = Switch.of(tabStyle, style -> Tabs.controlled(List.of(
                TabItem.of("overview", "Overview",
                        Box.of(GalleryComponents.text(state.theme, "Overview panel content.", 13f, 400, true))
                                .padding(12f, 12f)).withIcon(StandardIcon.INFO),
                TabItem.of("files", "Files",
                        Box.of(GalleryComponents.text(state.theme, "Files panel content.", 13f, 400, true))
                                .padding(12f, 12f)).withIcon(StandardIcon.CLOCK),
                TabItem.of("settings", "Settings",
                        Box.of(GalleryComponents.text(state.theme, "Settings panel content.", 13f, 400, true))
                                .padding(12f, 12f)).withIcon(StandardIcon.SETTINGS)),
                tabSelected, tabSelected::set).tabStyle(style));

        var railExpanded = Signal.ofBoolean(false);
        var railSelected = Signal.of("inbox");
        var railItems = List.of(
                M3NavigationItem.section("Mail"),
                M3NavigationItem.of("inbox", "Inbox", Icon.of(StandardIcon.INFO).size(20f), "4"),
                M3NavigationItem.of("sent", "Sent", Icon.of(StandardIcon.CHECK).size(20f)),
                M3NavigationItem.section("Library"),
                M3NavigationItem.of("saved", "Saved", Icon.of(StandardIcon.STAR).size(20f)));
        var rail = M3NavigationRail.controlled(railItems, railSelected, railSelected::set)
                .expanded(railExpanded)
                .showExpandToggle(true)
                .onToggleExpanded(() -> railExpanded.set(!railExpanded.peek()))
                .header(M3ExtendedFab.of(Icon.of(StandardIcon.PLUS), "Compose", railExpanded,
                        () -> state.m3SnackbarController.show("New draft created")))
                .showDivider(true);
        var railPreview = Box.of(Flex.inline(
                rail,
                Flex.grow(1f, Box.of(GalleryComponents.boundText(state.theme,
                        () -> "Rail " + (railExpanded.get() ? "expanded" : "collapsed") + " · " + railSelected.get(),
                        13f, 500, false)).padding(16f, 16f)))
                .crossAxisAlignment(CrossAxisAlignment.STRETCH))
                .height(290f).clipContent(true).cornerRadius(12f);

        var barLayout = Signal.of(M3NavigationBarItemLayout.HORIZONTAL);
        var barSelected = Signal.of("home");
        var barLayoutSwitch = SegmentedControl.controlled(List.of(
                SegmentOption.of(M3NavigationBarItemLayout.VERTICAL, "Vertical"),
                SegmentOption.of(M3NavigationBarItemLayout.HORIZONTAL, "Horizontal"),
                SegmentOption.of(M3NavigationBarItemLayout.AUTO_RESPONSIVE, "Auto (600dp)")),
                barLayout, barLayout::set).size(ControlSize.S);
        var barItems = List.of(
                M3NavigationItem.of("home", "Home", Icon.of(StandardIcon.INFO).size(20f)),
                M3NavigationItem.of("explore", "Explore", Icon.of(StandardIcon.SEARCH).size(20f), "2"),
                M3NavigationItem.of("saved", "Saved", Icon.of(StandardIcon.STAR).size(20f)));
        var barPreview = Switch.of(barLayout, layout -> Box.of(
                M3NavigationBar.controlled(barItems, barSelected, barSelected::set).itemLayout(layout))
                .clipContent(true).cornerRadius(12f));

        var lastSnackResult = Signal.of("Idle");
        var snackControls = row().gap(8f).children(
                ActionButton.of("Queue Short", () -> state.m3SnackbarController
                        .show("Saved draft to workspace")
                        .thenAccept(r -> lastSnackResult.set("Short: " + r))),
                ActionButton.of("Queue Action", () -> state.m3SnackbarController
                        .show(M3SnackbarRequest.of("Item archived", "Undo")
                                .dismissible(true)
                                .duration(M3SnackbarDuration.LONG))
                        .thenAccept(r -> lastSnackResult.set("Action: " + r))),
                ActionButton.of("Replace Now", () -> state.m3SnackbarController
                        .show(M3SnackbarRequest.of("Replaced active snackbar")
                                .replaceCurrent(true))
                        .thenAccept(r -> lastSnackResult.set("Replace: " + r)))
                        .controlStyle(ControlStyle.OUTLINE),
                ActionButton.of("Clear Queue", state.m3SnackbarController::clearQueue)
                        .controlStyle(ControlStyle.QUIET),
                GalleryComponents.boundText(state.theme, () -> "Last: " + lastSnackResult.get(), 12f, 400, true));

        var dialogControls = row().gap(8f).children(
                ActionButton.of("Open Full-Screen Dialog", () -> state.m3FullScreenDialogOpen.set(true))
                        .variant(ControlVariant.ACCENT),
                ToggleSwitch.controlled("Adaptive (<600dp)", state.m3AdaptiveFullScreen,
                        state.m3AdaptiveFullScreen::set));

        return GalleryComponents.surfaceCard(column().gap(12f).children(
                title(state, "Secondary tabs, expanded rail, horizontal bar, dialog & snackbar queue",
                        Material3TypeScale::titleLarge),
                tabStyleSwitch,
                Box.of(tabsDemo).height(96f).clipContent(true).cornerRadius(12f),
                railPreview,
                barLayoutSwitch,
                barPreview,
                dialogControls,
                snackControls));
    }

    /// Showcases M3ListDetailScaffold and M3SupportingPaneScaffold canonical adaptive layouts.
    private static WidgetSpec canonicalAdaptiveScaffoldsCard(GalleryState state) {
        var ldWidth = Signal.of(900f);
        var ldSelection = Signal.<@Nullable String>of("doc-1");
        var ldResizable = Signal.ofBoolean(true);
        var ldControls = row().gap(8f).children(
                SegmentedControl.controlled(List.of(
                        SegmentOption.of(420f, "Compact (420)"),
                        SegmentOption.of(900f, "Expanded (900)")),
                        ldWidth, ldWidth::set).size(ControlSize.S),
                ToggleSwitch.controlled("Resizable", ldResizable, ldResizable::set));
        var ldItems = List.of("doc-1", "doc-2", "doc-3");
        var ldDemo = Switch.of(Signal.computed(() -> ldWidth.get() + (ldResizable.get() ? 0.5f : 0f)), key -> {
            float w = ldWidth.peek();
            boolean res = ldResizable.peek();
            var scaffold = M3ListDetailScaffold.ofSelection(
                    ldSelection, ldSelection::set,
                    () -> Flex.block(ldItems.stream().<WidgetSpec>map(id -> M3ListItem.of("Document " + id)
                            .supporting("Preview summary")
                            .selected(Signal.computedBoolean(() -> id.equals(ldSelection.get())))
                            .onClick(() -> ldSelection.set(id))).toList())
                            .gap(0f).crossAxisAlignment(CrossAxisAlignment.STRETCH),
                    id -> Box.of(column().gap(8f).children(
                            title(state, "Detail: " + id, Material3TypeScale::titleMedium),
                            GalleryComponents.text(state.theme, "State survives breakpoint switches.", 13f, 400, true),
                            ActionButton.of("Back to list", () -> ldSelection.set(null))
                                    .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE)))
                            .padding(16f, 16f),
                    () -> Box.of(GalleryComponents.text(state.theme, "Select a document.", 13f, 400, true))
                            .padding(16f, 16f))
                    .resizable(res);
            return Box.of(ScrollView.vertical(Box.of(scaffold).size(w, 220f)))
                    .size(w, 220f).clipContent(true).cornerRadius(12f);
        });

        var spOpen = Signal.ofBoolean(true);
        var spPresentation = Signal.of(InspectorCompactPresentation.DRAWER);
        var spControls = row().gap(8f).children(
                ActionButton.of("Toggle Supporting Pane", () -> spOpen.set(!spOpen.peek()))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE),
                SegmentedControl.controlled(List.of(
                        SegmentOption.of(InspectorCompactPresentation.DRAWER, "Side Sheet"),
                        SegmentOption.of(InspectorCompactPresentation.BOTTOM_SHEET, "Bottom Sheet")),
                        spPresentation, spPresentation::set).size(ControlSize.S));
        var spDemo = Switch.of(spPresentation, pres -> Box.of(
                M3SupportingPaneScaffold.controlled(spOpen, spOpen::set,
                        () -> Box.of(GalleryComponents.text(state.theme, "Main canvas content", 13f, 500, false))
                                .padding(16f, 16f),
                        () -> Box.of(GalleryComponents.text(state.theme, "Supporting pane metadata", 13f, 400, true))
                                .padding(16f, 16f))
                        .compactPresentation(pres)
                        .resizable(true)
                        .title("Supporting Details"))
                .height(180f).clipContent(true).cornerRadius(12f));

        return GalleryComponents.surfaceCard(column().gap(12f).children(
                title(state, "Adaptive canonical scaffolds", Material3TypeScale::titleLarge),
                ldControls,
                ldDemo,
                spControls,
                spDemo));
    }

    /// Modal date/time pickers and modal side sheet mounted at the window root for full-viewport scrims.
    static WidgetSpec overlays(GalleryState state) {
        var notice = state.m3SnackbarMessage;
        return org.glavo.oruto.core.widgets.Stack.of(
                M3DatePicker.modal(state.m3DatePickerOpen, state.m3DatePickerOpen::set, state.m3SelectedDate, d -> {
                    if (d != null) {
                        state.m3SelectedDate.set(d);
                        notice.set("Date: " + d);
                    }
                }),
                M3DatePicker.rangeModal(state.m3RangePickerOpen, state.m3RangePickerOpen::set, state.m3SelectedRange, r -> {
                    if (r != null) {
                        state.m3SelectedRange.set(r);
                        notice.set("Range: " + r.start() + " – " + r.end());
                    }
                }),
                Switch.of(Signal.computed(() -> state.m3Time24h.get()),
                        h24 -> M3TimePicker.modal(state.m3TimePickerOpen, state.m3TimePickerOpen::set,
                                state.m3SelectedTime, t -> {
                                    state.m3SelectedTime.set(t);
                                    notice.set("Time: " + t);
                                }).format(h24 ? TimeFormat.HOUR_24 : TimeFormat.HOUR_12)),
                M3SideSheet.modal("Modal side sheet", state.m3ModalSideSheetOpen, state.m3ModalSideSheetOpen::set,
                        Box.of(GalleryComponents.text(state.theme,
                                "Modal side sheet content with scrim & Escape.", 13f, 400, true))
                                .padding(16f, 16f)),
                Switch.of(Signal.computed(() -> state.m3AdaptiveFullScreen.get()), adaptive ->
                        M3Dialog.controlledFullScreen(
                                state.m3FullScreenDialogOpen,
                                () -> state.m3FullScreenDialogOpen.set(false),
                                "New Event",
                                Box.of(column().gap(12f).children(
                                        M3TextField.of(M3TextFieldVariant.OUTLINED, "Event title"),
                                        M3TextField.multiline(M3TextFieldVariant.FILLED, "Notes", 3, 6),
                                        GalleryComponents.text(state.theme,
                                                "Full-screen dialog with SafeArea insets, scrollable body, and Save action.",
                                                13f, 400, true)))
                                        .padding(16f, 16f))
                                .fullScreen(!adaptive)
                                .adaptiveFullScreen(adaptive)
                                .saveLabel("Save")
                                .onConfirm(() -> state.m3SnackbarController.show("Event saved"))),
                M3SnackbarHost.of(state.m3SnackbarController));
    }

    /// Confirmation mounted at the window root.
    static WidgetSpec dialog(GalleryState state) {
        return M3Dialog.controlled(
                state.m3DialogOpen,
                () -> state.m3DialogOpen.set(false),
                "Clear offline guides?",
                Text.of("Saved guides stay in your library. Download them again to read offline."))
                .actions("Clear", "Cancel")
                .onConfirm(() -> state.m3SnackbarMessage.set("Offline copies cleared"));
    }

    /// Modal sheet shared by all catalog triggers.
    static WidgetSpec sheet(GalleryState state) {
        return M3BottomSheet.modal(
                column().children(
                        GalleryComponents.text(state.theme, "Shared collections", 24f, 400, false),
                        GalleryComponents.text(state.theme, "Choose a collection to add to your library.", 14f, 400, true),
                        ActionButton.of("Add coastal paths", () -> {
                            state.m3SheetDetent.set(null);
                            state.m3SnackbarMessage.set("Coastal paths added");
                        }),
                        ActionButton.of("Close", () -> state.m3SheetDetent.set(null)).controlStyle(ControlStyle.QUIET)),
                state.m3SheetDetent,
                state.m3SheetDetent::set);
    }

    /// A transient notification floats above the lower window edge.
    static WidgetSpec snackbar(GalleryState state) {
        return Switch.of(state.m3SnackbarMessage, message -> {
            if (message.isEmpty()) return Box.create();
            var snack = M3Snackbar.of(message).dismissible(true).duration(Duration.ofSeconds(4))
                    .onDismiss(() -> state.m3SnackbarMessage.set(""));
            return () -> new SnackbarHost(snack.materialize());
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
    private static WidgetSpec adaptivePreviewCard(GalleryState state) {
        var previewWidth = Signal.of(720f);
        var selectedDest = Signal.of("home");
        var controls = SegmentedControl.controlled(List.of(
                        SegmentOption.of(420f, "Compact (420)"),
                        SegmentOption.of(720f, "Medium (720)"),
                        SegmentOption.of(920f, "Expanded (920)")),
                previewWidth, previewWidth::set).size(ControlSize.S);

        var frame = Switch.of(previewWidth, w -> {
            var scaffold = M3AdaptiveNavigationScaffold.of(
                    List.of(
                            new M3NavigationItem("home", "Home", Icon.of(StandardIcon.INFO).size(22f),
                                    Icon.of(StandardIcon.CHECK).size(22f), null),
                            M3NavigationItem.of("work", "Work", Icon.of(StandardIcon.CHECK).size(18f), "2"),
                            M3NavigationItem.of("prefs", "Prefs", Icon.of(StandardIcon.SEARCH).size(18f))),
                    selectedDest, selectedDest::set,
                    () -> Box.of(GalleryComponents.boundText(state.theme,
                            () -> "Route: " + selectedDest.get(), 14f, 600, false)).padding(16f, 16f))
                    .topBar(() -> M3TopAppBar.of("Adaptive Preview"));
            return Box.of(ScrollView.vertical(Box.of(scaffold).size(w, 280f)))
                    .size(w, 280f).clipContent(true).cornerRadius(12f);
        });

        return GalleryComponents.surfaceCard(
                Flex.block(
                        title(state, "Adaptive navigation", Material3TypeScale::titleLarge),
                        controls,
                        frame)
                        .gap(10f)
                        .crossAxisAlignment(CrossAxisAlignment.START));
    }

    /// Keeps the full palette out of the initial page height.
    private static WidgetSpec colorRolesCard(GalleryState state) {
        var open = Signal.of(false);
        return GalleryComponents.surfaceCard(column().children(
                ActionButton.of("46 color roles", () -> open.set(!open.peek())).controlStyle(ControlStyle.QUIET),
                Switch.of(open, show -> show ? column().children(
                        group(state, "Primary", 0, 9),
                        group(state, "Secondary", 9, 17),
                        group(state, "Tertiary", 17, 25),
                        group(state, "Error", 25, 29),
                        group(state, "Surface ladder", 29, 40),
                        group(state, "Outline and inverse", 40, ROLES.size())) : Box.create())));
    }

    /// Groups related live color roles with contrasting labels inside their tiles.
    private static WidgetSpec group(GalleryState state, String name, int start, int end) {
        var tiles = ROLES.subList(start, end).stream().<WidgetSpec>map(role -> {
            var colorSignal = Signal.computed(() -> {
                @Nullable var tokens = state.theme.get().extension(Material3Tokens.class);
                return tokens != null ? role.extractor().apply(tokens.colors()) : state.theme.get().palette().surface();
            });
            var label = Text.of(Signal.computed(() -> {
                var color = colorSignal.get();
                return role.label() + "\n#" + String.format(Locale.ROOT, "%06X", color.toARGB8() & 0xFFFFFF);
            }))
                    .fontSize(12f)
                    .fontWeight(500)
                    .color(Signal.computed(() -> {
                        var color = colorSignal.get().toLinearSRGB();
                        return .2126 * color.c0() + .7152 * color.c1() + .0722 * color.c2() > .179
                                ? Color.BLACK : Color.WHITE;
                    }));
            return Box.of(label)
                    .height(52f)
                    .cornerRadius(12f)
                    .padding(10f, 8f)
                    .background(Signal.computed(() -> Brush.solid(colorSignal.get())));
        }).toList();
        return column().gap(8f).children(
                title(state, name, Material3TypeScale::labelLarge),
                ResponsiveGrid.of(162f, tiles.toArray(WidgetSpec[]::new)).gap(6f).uniformRowHeight(false));
    }
}
