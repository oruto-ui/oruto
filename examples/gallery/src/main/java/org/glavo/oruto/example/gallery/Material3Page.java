package org.glavo.oruto.example.gallery;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Switch;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexItem;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.material3.Material3ColorScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.color.ImageSeedExtractor;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.theme.material3.component.M3AdaptiveNavigationScaffold;
import org.glavo.oruto.theme.material3.component.M3BottomSheet;
import org.glavo.oruto.theme.material3.component.M3Card;
import org.glavo.oruto.theme.material3.component.M3Dialog;
import org.glavo.oruto.theme.material3.component.M3ExtendedFab;
import org.glavo.oruto.theme.material3.component.M3Fab;
import org.glavo.oruto.theme.material3.component.M3ListItem;
import org.glavo.oruto.theme.material3.component.M3NavigationItem;
import org.glavo.oruto.theme.material3.component.M3Snackbar;
import org.glavo.oruto.theme.material3.component.M3TopAppBar;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.IconButton;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.Slider;
import org.glavo.oruto.widgets.Tag;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.icon.IconWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.glavo.oruto.widgets.theme.ControlStyle;
import org.glavo.oruto.widgets.theme.ControlVariant;
import org.glavo.oruto.widgets.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;

/// Interactive Material Design 3 showcase demonstrating HCT dynamic color, 46 roles, skins, and signature components.
@NotNullByDefault
final class Material3Page {
    /// Utility container only.
    private Material3Page() {}

    /// Named role swatch entry bound dynamically to the active `Material3ColorScheme`.
    @NotNullByDefault
    private record RoleSwatch(String label, Function<Material3ColorScheme, Color> extractor) {}

    /// Complete 46-role Material Design 3 color grid.
    private static final List<RoleSwatch> ROLES = List.of(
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
        var activateBtn = ActionButton.of(m.themeMaterial3(), () -> state.themePack.set(GalleryState.ThemePack.MATERIAL3))
                .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL).size(ControlSize.S);

        return Flex.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                GalleryComponents.surfaceCard(Flex.create(FlexDirection.BLOCK).gap(10f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                                GalleryComponents.sectionHeader(m.m3Title(), m.m3Subtitle(), activateBtn),
                                imageSeedCard(state))),
                controlsAndChipsCard(),
                signatureComponentsCard(state),
                adaptivePreviewCard(),
                colorRolesCard());
    }

    /// Builds the interactive procedural artwork seed extractor bar.
    private static Widget imageSeedCard(GalleryState state) {
        var m = state.messages();
        var extracted = Signal.of(List.of(state.m3Seed.peek()));
        var presets = Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                artworkButton("Sunset Coral", Color.srgb8(232, 93, 74, 255), Color.srgb8(245, 166, 35, 255), state, extracted),
                artworkButton("Forest Emerald", Color.srgb8(28, 124, 84, 255), Color.srgb8(118, 190, 120, 255), state, extracted),
                artworkButton("Ocean Cobalt", Color.srgb8(24, 90, 196, 255), Color.srgb8(38, 166, 196, 255), state, extracted));

        var seedRow = Switch.of(extracted, seeds -> {
            var widgets = seeds.stream().map(color -> {
                var dot = Box.create().size(24f, 24f);
                dot.style(s -> s.rounded(999f).bg(color).borderWidth(1f)
                        .bind(StyleKey.BORDER_COLOR, () -> Theme.from(dot.environment()).palette().borderSubtle()));
                return (Widget) dot;
            }).toArray(Widget[]::new);
            return Flex.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(widgets);
        });
        return Flex.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                GalleryComponents.fieldLabel(m.m3ImageExtract()),
                Flex.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(presets, seedRow));
    }

    /// Generates a synthetic gradient artwork buffer, extracts vibrant seeds on click, and re-themes Gallery.
    private static Widget artworkButton(String label, Color a, Color b,
                                        GalleryState state, Signal<List<Color>> extracted) {
        return ActionButton.of(label, () -> {
            try (PixelBuffer img = syntheticArtwork(a, b)) {
                List<Color> seeds = ImageSeedExtractor.extractSeeds(img, 3, a);
                extracted.set(seeds);
                state.m3Variant.set(Material3SchemeVariant.CONTENT);
                state.selectM3Seed(seeds.getFirst());
            }
        }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE);
    }

    /// Creates a `48x48` procedural artwork `PixelBuffer` with neutral border and vibrant diagonal gradient.
    private static PixelBuffer syntheticArtwork(Color start, Color end) {
        var img = PixelBuffer.allocateHeap(48, 48, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB);
        MemorySegment seg = img.segment();
        var s = start.toSrgb();
        var e = end.toSrgb();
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

    /// Demonstrates all 5 button emphases, IconButtons, Switch, MD3 Slider/RangeSlider, Chips, and Segmented Buttons.
    private static Widget controlsAndChipsCard() {
        var buttons = Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ActionButton.of("Filled", () -> {}).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL),
                ActionButton.of("Tonal", () -> {}).variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.FILL),
                ActionButton.of("Elevated", () -> {}).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.FILL),
                ActionButton.of("Outlined", () -> {}).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of("Text", () -> {}).controlStyle(ControlStyle.QUIET),
                IconButton.of(StandardIcon.CHECK, "Check", () -> {}).controlStyle(ControlStyle.FILL)
                        .variant(ControlVariant.ACCENT),
                IconButton.of(StandardIcon.INFO, "Info", () -> {}).controlStyle(ControlStyle.OUTLINE)
                        .badgeCount(Signal.ofInt(3), Tone.NEGATIVE));

        var chipSel = Signal.of(true);
        var chips = Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                Tag.of("Filter").selectable(chipSel, chipSel::set),
                Tag.of("Assist", Tone.ACCENT),
                Tag.of("Input").removable(() -> {}),
                Badge.of("New", Tone.NEGATIVE),
                ToggleSwitch.of("Expressive Switch", true),
                SegmentedControl.controlled(List.of(
                        SegmentOption.of("day", "Day"),
                        SegmentOption.of("week", "Week"),
                        SegmentOption.of("month", "Month")), Signal.of("week"), ignored -> {}));

        var sliders = new GalleryLayout.ResponsivePair(620f, 16f, 1f, 1f,
                Slider.of(0, 100, 10, 62).showTicks(true).showValueBubble(true),
                RangeSlider.of(0, 100, 5, 22, 74));

        return GalleryComponents.surfaceCard(Flex.create(FlexDirection.BLOCK).gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(buttons, chips, sliders));
    }

    /// Demonstrates `M3Card`, `M3ListItem`, `M3Fab`, `M3ExtendedFab`, `M3TopAppBar`, `M3Snackbar`, `M3Dialog`, and `M3BottomSheet`.
    private static Widget signatureComponentsCard(GalleryState state) {
        var fabExpanded = Signal.of(true);
        var dialogOpen = Signal.ofBoolean(false);
        var sheetDetent = Signal.of(M3BottomSheet.Detent.HIDDEN);
        var snackbarVisible = Signal.ofBoolean(false);

        var cards = new GalleryLayout.ResponsiveGrid(180f, 12f, List.of(
                M3Card.elevated(GalleryComponents.text("Elevated Card", 14f, 600, false)).onClick(() -> {}),
                M3Card.filled(GalleryComponents.text("Filled Card", 14f, 600, false)).onClick(() -> {}),
                M3Card.outlined(GalleryComponents.text("Outlined Card", 14f, 600, false)).onClick(() -> {})));

        var listItems = Flex.create(FlexDirection.BLOCK).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                M3ListItem.of("Single-line item")
                        .leading(IconWidget.of(StandardIcon.INFO).size(18f)).divider(true).onClick(() -> {}),
                M3ListItem.of("Two-line item").supporting("Supporting body copy")
                        .leading(IconWidget.of(StandardIcon.CHECK).size(18f)).divider(true).onClick(() -> {}),
                M3ListItem.of("Three-line item").overline("OVERLINE").supporting("Extended supporting copy")
                        .trailing(Badge.of("3", Tone.NEGATIVE)).onClick(() -> {}));

        var actions = Flex.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                M3Fab.of(IconWidget.of(StandardIcon.CHECK).size(20f), "Primary FAB",
                        () -> fabExpanded.set(!fabExpanded.peek())).size(M3Fab.FabSize.SMALL),
                new M3ExtendedFab(IconWidget.of(StandardIcon.SEARCH).size(20f), "Compose", fabExpanded,
                        () -> fabExpanded.set(!fabExpanded.peek())),
                ActionButton.of("Dialog", () -> dialogOpen.set(true)).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of("Bottom Sheet", () -> sheetDetent.set(M3BottomSheet.Detent.PARTIAL))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of("Snackbar", () -> snackbarVisible.set(true))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE));

        var snackSlot = Switch.of(Signal.computed(snackbarVisible::get), show -> show
                ? M3Snackbar.of("Dynamic Material 3 palette updated.")
                        .action("Undo", () -> snackbarVisible.set(false))
                        .duration(Duration.ofSeconds(4))
                        .onDismiss(() -> snackbarVisible.set(false))
                : Box.create());

        var overlayArea = Box.create().height(200f).child(
                M3BottomSheet.standard(
                        Flex.create(FlexDirection.BLOCK).gap(8f).children(
                                GalleryComponents.text("M3BottomSheet Detent Preview", 14f, 600, false),
                                ActionButton.of("Close Sheet", () -> sheetDetent.set(M3BottomSheet.Detent.HIDDEN))
                                        .size(ControlSize.S)),
                        sheetDetent, sheetDetent::set));

        var dialog = M3Dialog.controlled("Material 3 Dialog",
                TextWidget.of("Rounded 28dp container with surfaceContainerHigh elevation."),
                dialogOpen, () -> dialogOpen.set(false))
                .actions("Got it", "Cancel");

        return GalleryComponents.surfaceCard(Flex.create(FlexDirection.BLOCK).gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(M3TopAppBar.of("Signature Components"), cards, listItems, actions, snackSlot,
                        overlayArea, dialog));
    }

    /// Provides an inline width-simulated preview of `M3AdaptiveNavigationScaffold`.
    private static Widget adaptivePreviewCard() {
        var previewWidth = Signal.of(720f);
        var selectedDest = Signal.of("home");
        var controls = SegmentedControl.controlled(List.of(
                        SegmentOption.of(420f, "Compact (420)"),
                        SegmentOption.of(720f, "Medium (720)"),
                        SegmentOption.of(920f, "Expanded (920)")),
                previewWidth, previewWidth::set).size(ControlSize.S);

        var frame = Switch.of(previewWidth, w -> {
            var scaffold = new M3AdaptiveNavigationScaffold(
                    () -> List.of(
                            M3NavigationItem.of("home", "Home", IconWidget.of(StandardIcon.INFO).size(18f)),
                            M3NavigationItem.of("work", "Work", IconWidget.of(StandardIcon.CHECK).size(18f), "2"),
                            M3NavigationItem.of("prefs", "Prefs", IconWidget.of(StandardIcon.SEARCH).size(18f))),
                    selectedDest, selectedDest::set,
                    () -> Box.create().style(s -> s.paddingInline(16f).paddingBlock(16f))
                            .child(GalleryComponents.boundText(() -> "Route: " + selectedDest.get(), 14f, 600, false)))
                    .topBar(() -> M3TopAppBar.of("Adaptive Preview"));
            return Box.create().size(w, 260f).clipContent(true).style(s -> s.rounded(12f).borderWidth(1f)
                    .bind(StyleKey.BORDER_COLOR, () -> Theme.from(scaffold.environment()).palette().borderSubtle()))
                    .child(scaffold);
        });

        return GalleryComponents.surfaceCard(Flex.create(FlexDirection.BLOCK).gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.START).children(
                        GalleryComponents.sectionHeader("M3AdaptiveNavigationScaffold",
                                "Switches between NavigationBar, NavigationRail, and NavigationDrawer by width.",
                                controls),
                        frame));
    }

    /// Displays all 46 live Material Design 3 semantic color roles.
    private static Widget colorRolesCard() {
        var tiles = ROLES.stream().map(role -> {
            var swatch = Box.create().height(34f);
            swatch.style(s -> s.rounded(6f).borderWidth(1f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(
                            role.extractor().apply(Material3Tokens.from(swatch.environment()).colors())))
                    .bind(StyleKey.BORDER_COLOR, () -> Theme.from(swatch.environment()).palette().borderSubtle()));
            var label = GalleryComponents.boundText(() -> {
                var c = role.extractor().apply(Material3Tokens.from(swatch.environment()).colors());
                return role.label() + " #" + String.format(Locale.ROOT, "%06X", c.toArgb8() & 0xFFFFFF);
            }, 10f, 500, true).maxLines(1);
            return (Widget) Flex.create(FlexDirection.BLOCK).gap(3f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(swatch, label);
        }).toList();
        return GalleryComponents.surfaceCard(Flex.create(FlexDirection.BLOCK).gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.fieldLabel("46 Material 3 Color Roles"),
                        new GalleryLayout.ResponsiveGrid(155f, 8f, tiles)));
    }
}
