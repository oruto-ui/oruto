package org.glavo.oruto.example.gallery;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.animation.Edge;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ResponsiveGrid;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.Wrap;
import org.glavo.oruto.example.gallery.GalleryState.ThemePack;
import org.glavo.oruto.example.gallery.WidgetCatalogRegistry.CatalogCategory;
import org.glavo.oruto.example.gallery.WidgetCatalogRegistry.CatalogEntry;
import org.glavo.oruto.example.gallery.WidgetCatalogRegistry.CatalogPreviewContext;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.ThemeScope;
import org.glavo.oruto.theme.spectrum2.Spectrum2Appearance;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.Breadcrumb;
import org.glavo.oruto.widgets.BreadcrumbItem;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.Divider;
import org.glavo.oruto.widgets.EmptyState;
import org.glavo.oruto.widgets.Popover;
import org.glavo.oruto.widgets.PopoverController;
import org.glavo.oruto.widgets.PopoverPlacement;
import org.glavo.oruto.widgets.SearchField;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.Tag;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Standalone top-level Widget Catalog room powered by local {@link ThemeScope} isolation
/// and 4-theme side-by-side comparison.
@NotNullByDefault
final class WidgetCatalogPage {
    /// Width of the wide desktop left category directory pane.
    private static final float DIRECTORY_WIDTH = 248f;

    /// Sentinel wrapper representing "Follow Global" in nullable {@link ComboBox} overrides.
    @NotNullByDefault
    private record Choice<T>(@Nullable T value, String label) {}

    /// Resolved preview target bundle keeping toolbar notices and {@link ThemeScope} synchronized.
    @NotNullByDefault
    private record StageKey(String categoryId, @Nullable String selectedId, String query, boolean compareMode) {}

    /// Utility container only.
    private WidgetCatalogPage() {}

    /// Builds the full-viewport Widget Catalog workspace with independent directory and stage scrolling.
    static WidgetSpec build(GalleryState state, DemoFonts fonts, ReadableBooleanSignal compactMode) {
        var m = state.messages();
        var activeOverlay = Signal.of((@Nullable WidgetSpec) null);
        Runnable clearOverlay = () -> {
            if (activeOverlay.peek() != null) activeOverlay.set(null);
        };

        var ctx = new CatalogPreviewContext(
                state.catalogDisabled,
                state.catalogAnimate,
                event -> state.catalogLastEvent.set(event),
                activeOverlay::set,
                clearOverlay,
                state.toasts::show,
                fonts);

        // Compute the effective preview pack, auto-switching for exclusive categories/entries.
        var autoPack = Signal.computed(() -> resolveAutoPack(state));
        var effectivePack = Signal.computed(() -> {
            @Nullable ThemePack forced = autoPack.get();
            if (forced != null) return forced;
            @Nullable ThemePack override = state.catalogThemeOverride.get();
            return override != null ? override : state.themePack.get();
        });
        var previewTheme = Signal.computed(() -> {
            var pack = effectivePack.get();
            @Nullable var appOverride = state.catalogAppearanceOverride.get();
            var app = appOverride != null ? appOverride : state.appearance.get();
            @Nullable var densityOverride = state.catalogDensityOverride.get();
            var targetDensity = densityOverride != null ? densityOverride : state.density.get();
            boolean expressive = pack == ThemePack.MATERIAL3
                    && (state.catalogThemeOverride.get() != null
                    ? state.catalogExpressive.get() : state.m3Expressive.get());
            return state.buildTheme(pack, app, targetDensity, expressive);
        });
        var isolateHc = Signal.computed(() -> {
            @Nullable var appOverride = state.catalogAppearanceOverride.get();
            return appOverride != null && appOverride != Spectrum2Appearance.HIGH_CONTRAST;
        });

        var stageBar = buildStageBar(state, m, autoPack, effectivePack, clearOverlay);
        var stageKey = Signal.computed(() -> new StageKey(
                state.catalogCategory.get(),
                state.catalogSelectedId.get(),
                state.widgetCatalogSearch.get().trim(),
                state.catalogCompareMode.get()));

        var stageBody = Switch.of(stageKey, key -> {
            WidgetSpec view;
            if (key.compareMode()) {
                view = buildCompareView(state, m, ctx, key, clearOverlay);
            } else {
                @Nullable var detailEntry = WidgetCatalogRegistry.findById(key.selectedId());
                view = detailEntry != null
                        ? buildDetailView(state, m, ctx, detailEntry, clearOverlay)
                        : buildCategoryGrid(state, m, ctx, key, clearOverlay);
            }
            return wrapStageTransition(view);
        });

        var stageScroll = state.vertical()
                ? ScrollView.horizontal(Box.of(stageBody).padding(16f, 16f))
                : ScrollView.vertical(Box.of(stageBody).padding(16f, 16f));

        var scopedStage = Switch.of(isolateHc, isolate ->
                ThemeScope.of(previewTheme, buildStageSurface(stageScroll, activeOverlay))
                        .isolateHighContrast(isolate));

        var rightPane = Flex.block(stageBar, GalleryComponents.divider(false), Flex.grow(1f, scopedStage))
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);

        var isCompact = Signal.computed(() -> compactMode.get() || state.vertical());
        var topNavSlot = Switch.of(isCompact, c -> c
                ? Flex.block(buildCompactTopNav(state, m, clearOverlay), GalleryComponents.divider(false))
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                : Box.create().size(0f, 0f));
        var dirSlot = Switch.of(isCompact, c -> c
                ? Box.create().size(0f, 0f)
                : Flex.inline(buildWideDirectory(state, m, clearOverlay), GalleryComponents.divider(true))
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));

        return Flex.block(
                topNavSlot,
                Flex.grow(1f, Flex.inline(dirSlot, Flex.grow(1f, rightPane))
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH)))
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Resolves the forced exclusive pack when the active category or selected entry supports only one theme.
    private static @Nullable ThemePack resolveAutoPack(GalleryState state) {
        if (state.catalogCompareMode.get()) return null;
        @Nullable var selected = WidgetCatalogRegistry.findById(state.catalogSelectedId.get());
        if (selected != null) {
            return selected.exclusivePack();
        }
        if (!state.widgetCatalogSearch.get().isBlank()) {
            var matches = WidgetCatalogRegistry.search(state.widgetCatalogSearch.get(), state.messages());
            if (matches.size() == 1) return matches.getFirst().exclusivePack();
            return null;
        }
        return CatalogCategory.fromId(state.catalogCategory.get()).exclusivePack();
    }

    /// Builds the themed preview stage background hosting the scrollable body and local overlays.
    private static WidgetSpec buildStageSurface(WidgetSpec content, Signal<@Nullable WidgetSpec> activeOverlay) {
        var overlay = Switch.of(activeOverlay, spec -> spec == null ? Box.create().size(0f, 0f) : spec);
        return () -> {
            var box = Box.of(Stack.of(content, overlay)).materialize();
            box.style(s -> s.bind(StyleKey.BACKGROUND,
                    () -> Brush.solid(Theme.from(box.environment()).palette().canvas())));
            return box;
        };
    }

    /// Builds the crisp single-row control bar with a labeled {@code Preview Options} popover.
    private static WidgetSpec buildStageBar(GalleryState state, StudioMessages m,
                                            ReadableSignal<@Nullable ThemePack> autoPack,
                                            ReadableSignal<ThemePack> effectivePack,
                                            Runnable clearOverlay) {
        var modeSwitch = SegmentedControl.controlled(List.of(
                        SegmentOption.of(Boolean.FALSE, m.catModeSingle()),
                        SegmentOption.of(Boolean.TRUE, m.catModeCompare())),
                Signal.computed(state.catalogCompareMode::get), next -> {
                    clearOverlay.run();
                    state.catalogCompareMode.set(next);
                }).size(ControlSize.S).testTag("catalog.compareToggle");

        var packChoices = new ArrayList<Choice<ThemePack>>();
        packChoices.add(new Choice<>(null, m.catFollowGlobal()));
        for (var p : ThemePack.values()) {
            packChoices.add(new Choice<>(p, p.label(m)));
        }
        var packSelected = Signal.computed(() -> findChoice(packChoices, state.catalogThemeOverride.get()));
        var packPicker = ComboBox.controlled(packChoices,
                choice -> m.catThemePrefix(choice.label()), packSelected,
                c -> state.catalogThemeOverride.set(c.value()));

        var packSlot = Switch.of(Signal.computed(state.catalogCompareMode::get), compare -> compare
                ? Box.create().size(0f, 0f)
                : packPicker);

        var exclusiveNotice = Switch.of(autoPack, forced -> forced == null
                ? Box.create().size(0f, 0f)
                : Badge.of(m.catExclusiveNotice(forced.label(m)), Tone.INFORMATIVE));

        var overrideCount = Signal.computed(() -> {
            int count = 0;
            if (state.catalogAppearanceOverride.get() != null) count++;
            if (state.catalogDensityOverride.get() != null) count++;
            if (state.catalogDisabled.get()) count++;
            if (state.catalogAnimate.get()) count++;
            if (state.catalogExpressive.get()) count++;
            return count;
        });
        var hasOverrides = Signal.computedBoolean(() ->
                state.catalogThemeOverride.get() != null || overrideCount.get() > 0);
        Runnable resetOverrides = () -> {
            clearOverlay.run();
            state.catalogThemeOverride.set(null);
            state.catalogAppearanceOverride.set(null);
            state.catalogDensityOverride.set(null);
            state.catalogDisabled.set(false);
            state.catalogAnimate.set(false);
            state.catalogExpressive.set(false);
        };

        var resetBtn = Switch.of(Signal.computed(hasOverrides::get), dirty -> dirty
                ? ActionButton.of(m.catReset(), resetOverrides)
                        .size(ControlSize.S).controlStyle(ControlStyle.QUIET)
                : Box.create().size(0f, 0f));

        var eventBadge = Switch.of(state.catalogLastEvent, ev -> ev.isEmpty()
                ? Box.create().size(0f, 0f)
                : Badge.of(ev, Tone.NEUTRAL));

        var appChoices = new ArrayList<Choice<Spectrum2Appearance>>();
        appChoices.add(new Choice<>(null, m.catFollowGlobal()));
        for (var a : Spectrum2Appearance.values()) {
            appChoices.add(new Choice<>(a, GalleryState.appearanceLabel(a, m)));
        }
        var appSelected = Signal.computed(() -> findChoice(appChoices, state.catalogAppearanceOverride.get()));
        var appPicker = ComboBox.controlled(appChoices, Choice::label, appSelected,
                c -> state.catalogAppearanceOverride.set(c.value()));

        var densityChoices = new ArrayList<Choice<Density>>();
        densityChoices.add(new Choice<>(null, m.catFollowGlobal()));
        for (var d : Density.values()) {
            densityChoices.add(new Choice<>(d, densityLabel(d, m)));
        }
        var densitySelected = Signal.computed(() -> findChoice(densityChoices, state.catalogDensityOverride.get()));
        var densityPicker = ComboBox.controlled(densityChoices, Choice::label, densitySelected,
                c -> state.catalogDensityOverride.set(c.value()));

        var popoverController = new PopoverController();
        var optionsTrigger = ActionButton.of(
                Signal.computed(() -> {
                    int active = overrideCount.get();
                    return active > 0 ? m.catPreviewOptions() + " (" + active + ")" : m.catPreviewOptions();
                }),
                popoverController::toggle)
                .size(ControlSize.S)
                .controlStyle(ControlStyle.OUTLINE)
                .testTag("catalog.previewOptions");

        var expressiveSlot = Switch.of(Signal.computed(() ->
                state.catalogCompareMode.get() || effectivePack.get() == ThemePack.MATERIAL3),
                show -> show
                        ? ToggleSwitch.controlled(m.catExpressive(), state.catalogExpressive,
                                state.catalogExpressive::set)
                        : Box.create().size(0f, 0f));

        var optionsPopover = Popover.of(popoverController, optionsTrigger, () ->
                Box.of(Flex.block(
                        GalleryComponents.studioField(state.theme, m.catAppearance(), appPicker),
                        GalleryComponents.studioField(state.theme, m.catDensity(), densityPicker),
                        Divider.horizontal(),
                        ToggleSwitch.controlled(m.catDisabled(), state.catalogDisabled, state.catalogDisabled::set),
                        ToggleSwitch.controlled(m.catAnimate(), state.catalogAnimate, state.catalogAnimate::set),
                        expressiveSlot,
                        Divider.horizontal(),
                        ActionButton.of(m.catReset(), resetOverrides)
                                .size(ControlSize.S)
                                .controlStyle(ControlStyle.QUIET)
                                .disabled(Signal.computedBoolean(() -> !hasOverrides.get())))
                        .gap(10f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH))
                        .width(248f))
                .placement(PopoverPlacement.BOTTOM_END)
                .padding(14f, 12f)
                .maxWidth(280f);

        var leftCluster = Wrap.of(modeSwitch, packSlot, exclusiveNotice)
                .spacing(10f).runSpacing(6f).crossAxisAlignment(CrossAxisAlignment.CENTER);
        var rightCluster = Flex.inline(eventBadge, resetBtn, optionsPopover)
                .gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER);

        var barContent = Flex.inline(Flex.grow(1f, leftCluster), rightCluster)
                .gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER);
        return Box.of(barContent).padding(16f, 8f)
                .background(Signal.computed(() -> Brush.solid(state.theme.get().palette().surface())));
    }

    /// Wraps stage content in subtle compositor fade and bottom slide matching {@code GalleryShell}.
    private static WidgetSpec wrapStageTransition(WidgetSpec view) {
        var enter = PresenceTransition.fade()
                .combinedWith(PresenceTransition.slide(Edge.BOTTOM, 8f))
                .withTransition(new TweenTransition(150_000_000L, Easing.EASE_OUT));
        var exit = PresenceTransition.fade()
                .withTransition(new TweenTransition(90_000_000L, Easing.EASE_IN));
        return Box.of(view).transition(enter, exit);
    }

    /// Builds the wide left category and control directory pane.
    private static WidgetSpec buildWideDirectory(GalleryState state, StudioMessages m, Runnable clearOverlay) {
        var search = SearchField.controlled(state.widgetCatalogSearch, v -> {
            clearOverlay.run();
            state.widgetCatalogSearch.set(v);
        }).placeholder(m.catSearchPlaceholder()).size(ControlSize.S).testTag("catalog.search");

        var list = CatalogDirectoryTree.build(state, m, clearOverlay);

        var heading = Flex.block(
                GalleryComponents.text(state.theme, m.catTitle(), 15f, 700, false).maxLines(1),
                search).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH);

        return Box.of(Flex.block(heading, Flex.grow(1f, ScrollView.vertical(list)))
                        .gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH))
                .width(DIRECTORY_WIDTH)
                .padding(12f, 12f)
                .background(Signal.computed(() -> Brush.solid(state.theme.get().palette().surfaceSubtle())));
    }

    /// Builds the compact top filter bar used below 900dp or in vertical writing modes.
    private static WidgetSpec buildCompactTopNav(GalleryState state, StudioMessages m, Runnable clearOverlay) {
        var search = SearchField.controlled(state.widgetCatalogSearch, v -> {
            clearOverlay.run();
            state.widgetCatalogSearch.set(v);
        }).placeholder(m.catSearchPlaceholder()).size(ControlSize.S);

        var categories = List.of(CatalogCategory.values());
        var selectedCat = Signal.computed(() -> CatalogCategory.fromId(state.catalogCategory.get()));
        var catPicker = ComboBox.controlled(categories, c -> c.label(m), selectedCat, cat -> {
            clearOverlay.run();
            state.catalogCategory.set(cat.id());
            state.catalogSelectedId.set(null);
        });

        return Box.of(Wrap.of(search, catPicker).spacing(8f).runSpacing(8f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER))
                .padding(12f, 10f)
                .background(Signal.computed(() -> Brush.solid(state.theme.get().palette().surfaceSubtle())));
    }

    /// Builds the category overview grid of interactive showcase cards inside the preview {@link ThemeScope}.
    private static WidgetSpec buildCategoryGrid(GalleryState state, StudioMessages m,
                                                CatalogPreviewContext ctx, StageKey key, Runnable clearOverlay) {
        var entries = key.query().isEmpty()
                ? WidgetCatalogRegistry.byCategory(CatalogCategory.fromId(key.categoryId()))
                : WidgetCatalogRegistry.search(key.query(), m);
        if (entries.isEmpty()) {
            return EmptyState.of(m.catEmpty()).icon(StandardIcon.SEARCH);
        }
        var cards = new ArrayList<WidgetSpec>(entries.size());
        for (var entry : entries) {
            var header = Flex.inline(
                    Flex.grow(1f, Flex.block(
                            WidgetCatalogPreviews.envText(entry.title().apply(m), 14f, 600f),
                            WidgetCatalogPreviews.mutedText(entry.apiName())).gap(2f)),
                    ActionButton.of(m.catInspect() + " →", () -> {
                        clearOverlay.run();
                        state.catalogCategory.set(entry.category().id());
                        state.catalogSelectedId.set(entry.id());
                    }).controlStyle(ControlStyle.QUIET).size(ControlSize.S))
                    .gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER);
            var preview = entry.cardPreview().apply(ctx, m);
            cards.add(scopedCard(Flex.block(header, preview).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)));
        }
        var title = key.query().isEmpty()
                ? CatalogCategory.fromId(key.categoryId()).label(m)
                : m.catTitle() + " (" + entries.size() + ")";
        return Flex.block(
                WidgetCatalogPreviews.envText(title, 20f, 700f),
                WidgetCatalogPreviews.mutedText(m.catSubtitle()),
                ResponsiveGrid.of(280f, cards.toArray(WidgetSpec[]::new)).gap(14f).uniformRowHeight(false))
                .gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Builds the focused Control Detail view showing the full matrix, breadcrumbs, and theme badges.
    private static WidgetSpec buildDetailView(GalleryState state, StudioMessages m,
                                              CatalogPreviewContext ctx, CatalogEntry entry, Runnable clearOverlay) {
        var breadcrumb = Breadcrumb.of(
                BreadcrumbItem.of(m.catTitle(), () -> {
                    clearOverlay.run();
                    state.catalogSelectedId.set(null);
                }),
                BreadcrumbItem.of(entry.category().label(m), () -> {
                    clearOverlay.run();
                    state.catalogCategory.set(entry.category().id());
                    state.catalogSelectedId.set(null);
                }),
                BreadcrumbItem.current(entry.title().apply(m)));

        var actions = Wrap.of(
                ActionButton.of("← " + m.catBack(), () -> {
                    clearOverlay.run();
                    state.catalogSelectedId.set(null);
                }).controlStyle(ControlStyle.OUTLINE).size(ControlSize.S),
                ActionButton.of(m.catCompareCta(), () -> {
                    clearOverlay.run();
                    state.catalogCompareMode.set(true);
                }).variant(ControlVariant.ACCENT).size(ControlSize.S))
                .spacing(8f).runSpacing(6f).crossAxisAlignment(CrossAxisAlignment.CENTER);

        var badges = entry.supportedPacks().stream()
                .<WidgetSpec>map(p -> Badge.of(p.label(m),
                        entry.exclusivePack() != null ? Tone.ACCENT : Tone.NEUTRAL))
                .toArray(WidgetSpec[]::new);

        var header = Flex.block(
                breadcrumb,
                Flex.inline(
                        Flex.grow(1f, Flex.block(
                                WidgetCatalogPreviews.envText(entry.title().apply(m), 22f, 700f),
                                WidgetCatalogPreviews.mutedText(entry.apiName() + " — " + entry.summary().apply(m)))
                                .gap(4f)),
                        actions).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER),
                Wrap.of(badges).spacing(6f).runSpacing(6f))
                .gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH);

        var body = scopedCard(entry.detailPreview().apply(ctx, m));
        return Flex.block(header, body).gap(16f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Builds the 4-theme side-by-side comparison matrix (or appearance matrix for exclusive controls).
    private static WidgetSpec buildCompareView(GalleryState state, StudioMessages m,
                                               CatalogPreviewContext ctx, StageKey key, Runnable clearOverlay) {
        var visible = key.query().isEmpty()
                ? WidgetCatalogRegistry.byCategory(CatalogCategory.fromId(key.categoryId()))
                : WidgetCatalogRegistry.search(key.query(), m);
        @Nullable var spotlight = WidgetCatalogRegistry.findById(key.selectedId());
        if (spotlight == null && !visible.isEmpty()) {
            spotlight = visible.getFirst();
        }
        if (spotlight == null) {
            return EmptyState.of(m.catEmpty()).icon(StandardIcon.SEARCH);
        }
        var target = spotlight;
        var chips = visible.stream().<WidgetSpec>map(entry ->
                Tag.of(entry.title().apply(m))
                        .selectable(entry.id().equals(target.id()), selected -> {
                            clearOverlay.run();
                            state.catalogSelectedId.set(entry.id());
                        }).size(ControlSize.S)).toArray(WidgetSpec[]::new);

        var detailToggle = ToggleSwitch.controlled(
                state.catalogCompareDetail.peek() ? m.catExpandDetail() : m.catCompactCard(),
                state.catalogCompareDetail, state.catalogCompareDetail::set);

        var cards = new ArrayList<WidgetSpec>();
        if (target.supportedPacks().size() == ThemePack.values().length) {
            for (var pack : ThemePack.values()) {
                var packTheme = Signal.computed(() -> {
                    @Nullable var appOverride = state.catalogAppearanceOverride.get();
                    var app = appOverride != null ? appOverride : state.appearance.get();
                    @Nullable var densityOverride = state.catalogDensityOverride.get();
                    var targetDensity = densityOverride != null ? densityOverride : state.density.get();
                    boolean expressive = pack == ThemePack.MATERIAL3 && state.catalogExpressive.get();
                    return state.buildTheme(pack, app, targetDensity, expressive);
                });
                var preview = Switch.of(Signal.computed(state.catalogCompareDetail::get),
                        full -> full ? target.detailPreview().apply(ctx, m) : target.cardPreview().apply(ctx, m));
                var cardContent = Flex.block(
                        Badge.of(pack.label(m), Tone.ACCENT),
                        preview).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
                cards.add(ThemeScope.of(packTheme, compareSurfaceCard(cardContent))
                        .isolateHighContrast(state.catalogAppearanceOverride.peek() != null
                                && state.catalogAppearanceOverride.peek() != Spectrum2Appearance.HIGH_CONTRAST)
                        .testTag("catalog.compare." + pack.name()));
            }
        } else {
            ThemePack pack = Objects.requireNonNull(target.exclusivePack());
            record VariantSpec(String label, Spectrum2Appearance app, boolean expressive) {}
            var variants = pack == ThemePack.MATERIAL3
                    ? List.of(
                            new VariantSpec("Light", Spectrum2Appearance.LIGHT, false),
                            new VariantSpec("Dark", Spectrum2Appearance.DARK, false),
                            new VariantSpec("High Contrast", Spectrum2Appearance.HIGH_CONTRAST, false),
                            new VariantSpec("Light · Expressive", Spectrum2Appearance.LIGHT, true))
                    : List.of(
                            new VariantSpec("Light", Spectrum2Appearance.LIGHT, false),
                            new VariantSpec("Dark", Spectrum2Appearance.DARK, false),
                            new VariantSpec("High Contrast", Spectrum2Appearance.HIGH_CONTRAST, false));
            for (var variant : variants) {
                var variantTheme = Signal.computed(() -> {
                    @Nullable var densityOverride = state.catalogDensityOverride.get();
                    var targetDensity = densityOverride != null ? densityOverride : state.density.get();
                    return state.buildTheme(pack, variant.app(), targetDensity, variant.expressive());
                });
                var preview = Switch.of(Signal.computed(state.catalogCompareDetail::get),
                        full -> full ? target.detailPreview().apply(ctx, m) : target.cardPreview().apply(ctx, m));
                var cardContent = Flex.block(
                        Badge.of(pack.label(m) + " · " + variant.label(), Tone.ACCENT),
                        preview).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
                cards.add(ThemeScope.of(variantTheme, compareSurfaceCard(cardContent))
                        .isolateHighContrast(variant.app() != Spectrum2Appearance.HIGH_CONTRAST));
            }
        }

        return Flex.block(
                Flex.inline(
                        Flex.grow(1f, WidgetCatalogPreviews.envText(
                                target.title().apply(m) + " — " + target.apiName(), 19f, 700f)),
                        detailToggle).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER),
                Wrap.of(chips).spacing(6f).runSpacing(6f),
                ResponsiveGrid.of(320f, cards.toArray(WidgetSpec[]::new)).gap(14f).uniformRowHeight(false))
                .gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Creates a bordered surface card reading colors solely from its enclosing {@link ThemeScope}.
    private static WidgetSpec scopedCard(WidgetSpec content) {
        return () -> {
            var box = Box.of(content).padding(16f, 14f).cornerRadius(12f)
                    .styleConfigurer(s -> s.borderWidth(1f)).materialize();
            box.style(s -> s
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(box.environment()).palette().surface()))
                    .bind(StyleKey.BORDER_COLOR, () -> {
                        var t = Theme.from(box.environment());
                        return t.appearance() == ThemeAppearance.HIGH_CONTRAST
                                ? t.palette().border() : t.palette().borderSubtle();
                    }));
            return box;
        };
    }

    /// Creates a comparison card painted with its own theme canvas background and border.
    private static WidgetSpec compareSurfaceCard(WidgetSpec content) {
        return () -> {
            var box = Box.of(content).padding(16f, 14f).cornerRadius(12f)
                    .styleConfigurer(s -> s.borderWidth(1f)).materialize();
            box.style(s -> s
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(box.environment()).palette().canvas()))
                    .bind(StyleKey.BORDER_COLOR, () -> {
                        var t = Theme.from(box.environment());
                        return t.appearance() == ThemeAppearance.HIGH_CONTRAST
                                ? t.palette().border() : t.palette().borderSubtle();
                    }));
            return box;
        };
    }

    /// Finds the matching wrapped choice entry for a nullable override value.
    private static <T> Choice<T> findChoice(List<Choice<T>> choices, @Nullable T target) {
        for (var choice : choices) {
            if (Objects.equals(choice.value(), target)) return choice;
        }
        return choices.getFirst();
    }

    /// Returns a localized display name for {@code density}.
    private static String densityLabel(Density density, StudioMessages m) {
        return switch (density) {
            case COMPACT -> m.compact();
            case COMFORTABLE -> m.comfortable();
            case TOUCH -> m.touch();
        };
    }
}
