package org.glavo.oruto.example.gallery;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.AdaptivePair;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FitAxes;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ResponsiveGrid;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.ViewThatFits;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.ThemeScope;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControl;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Landing exhibition room introducing Oruto Gallery with an animated aurora hero, live bar, and room grid.
@NotNullByDefault
final class OverviewPage {
    /// Utility container only.
    private OverviewPage() {}

    /// Builds the redesigned Overview room.
    static WidgetSpec build(GalleryState state, Consumer<@Nullable Locale> selectLocale,
                            ReadableSignal<@Nullable Widget> activeFontPicker, FontPicker.Opener openFontPicker) {
        var m = state.messages();
        var hero = buildHero(state);
        var quickBar = buildLiveStudioBar(state, selectLocale, activeFontPicker, openFontPicker);
        var roomsHeader = GalleryComponents.sectionHeader(state.theme, m.ovShowcaseTitle(), m.ovShowcaseHelp(), null);
        var grid = ResponsiveGrid.of(280f,
                roomCard(state, GalleryState.PAGE_CATALOG, GalleryIcons.Icon.CATALOG,
                        m.navCatalog(), m.ovCardCatalogDesc(),
                        Integer.toString(WidgetCatalogRegistry.entries().size()),
                        GalleryComponents.Tone.ACCENT),
                roomCard(state, GalleryState.PAGE_DESIGN, GalleryIcons.Icon.CONTROLS,
                        m.navControls(), m.ovCardControls(), m.ovTagControls(), GalleryComponents.Tone.ACCENT),
                roomCard(state, GalleryState.PAGE_TYPOGRAPHY, GalleryIcons.Icon.TYPOGRAPHY,
                        m.navTypography(), m.ovCardTypography(), m.ovTagTypography(), GalleryComponents.Tone.INFORMATIVE),
                roomCard(state, GalleryState.PAGE_DATA, GalleryIcons.Icon.DATA,
                        m.navData(), m.ovCardData(), m.itemCount(GalleryState.CATALOG_SIZE),
                        GalleryComponents.Tone.POSITIVE),
                roomCard(state, GalleryState.PAGE_GRAPHICS, GalleryIcons.Icon.GRAPHICS,
                        m.navGraphics(), m.ovCardGraphics(), m.ovTagGraphics(), GalleryComponents.Tone.ACCENT),
                roomCard(state, GalleryState.PAGE_PLATFORM, GalleryIcons.Icon.PLATFORM,
                        m.navPlatform(), m.ovCardPlatform(), m.ovTagWebview(), GalleryComponents.Tone.NOTICE))
                .gap(14f).uniformRowHeight(false);
        return Flex.block(hero, quickBar, roomsHeader, grid)
                .gap(state.vertical() ? 26f : 16f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Builds the flagship aurora hero with a cached animated backdrop.
    private static WidgetSpec buildHero(GalleryState state) {
        var m = state.messages();
        var eyebrow = GalleryComponents.staticBadge(m.ovEyebrow(), GalleryComponents.Tone.INFORMATIVE);
        var title = Text.of(m.ovTitle()).maxLines(1).fontSize(28f).fontWeight(700).color(Color.WHITE);
        var subtitle = Text.of(m.ovSubtitle()).maxLines(2).fontSize(13.5f).color(Color.argb8(0xdce8f1ff));

        var motionBtn = ActionButton.of(
                Signal.computed(() -> state.heroAnimating.get() ? state.messages().ovPause() : state.messages().ovAnimate()),
                () -> {
                    boolean next = !state.heroAnimating.peek();
                    state.heroAnimating.set(next);
                    state.statusMessage.set(next ? state.messages().ovAnimating() : state.messages().ovIdle());
                })
                .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL).size(ControlSize.M)
                .testTag("gallery.motion");

        var controlsBtn = ActionButton.of(m.ovExploreControls(), () -> state.page.set(GalleryState.PAGE_DESIGN))
                .variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.OUTLINE).size(ControlSize.M);

        var graphicsBtn = ActionButton.of(m.ovOpenGraphics(), () -> state.page.set(GalleryState.PAGE_GRAPHICS))
                .variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.QUIET).size(ControlSize.M);

        var actions = Flex.inline(motionBtn, controlsBtn, graphicsBtn)
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        var copy = Flex.block(eyebrow, title, subtitle, actions)
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.START);
        var foreground = ThemeScope.derive(
                current -> current.appearance() == ThemeAppearance.HIGH_CONTRAST
                        ? current : current.withAppearance(ThemeAppearance.DARK),
                Box.of(copy).padding(28f, state.vertical() ? 38f : 28f));

        WidgetSpec stage = () -> new HeroStage(new HeroAuroraCanvas(state), foreground.materialize());
        return Box.of(stage).clipContent(true).cornerRadius(18f);
    }

    /// Groups live appearance and localization controls into labeled, responsive columns.
    private static WidgetSpec buildLiveStudioBar(GalleryState state, Consumer<@Nullable Locale> selectLocale,
                                                 ReadableSignal<@Nullable Widget> activeFontPicker,
                                                 FontPicker.Opener openFontPicker) {
        var m = state.messages();
        var languages = ComboBox.controlled(StudioMessages.supportedLocales(), GalleryState::languageLabel,
                state.locale, selectLocale::accept)
                .semanticName(m.menuLanguage())
                .testTag("gallery.overview.language");

        var segmented = SegmentedControl.controlled(List.of(
                        SegmentOption.of(GalleryState.ThemePack.ORUTO, m.themeOruto()),
                        SegmentOption.of(GalleryState.ThemePack.SPECTRUM2, m.themeSpectrum()),
                        SegmentOption.of(GalleryState.ThemePack.MATERIAL3, m.themeMaterial3()),
                        SegmentOption.of(GalleryState.ThemePack.FLUENT2, m.themeFluent2())),
                state.themePack, state.themePack::set)
                .size(ControlSize.M).fullWidth(true)
                .semanticName(m.menuTheme())
                .testTag("gallery.overview.themePack");
        var combo = ComboBox.controlled(List.of(GalleryState.ThemePack.values()), pack -> pack.label(m),
                state.themePack, state.themePack::set)
                .semanticName(m.menuTheme())
                .testTag("gallery.overview.themePack");
        var packs = ViewThatFits.of(FitAxes.INLINE, segmented, combo);

        WidgetSpec fontPicker = () -> FontPicker.trigger(state, FontPicker.Mode.UI, state.uiFontFamily,
                state::uiFontDisplayLabel, activeFontPicker, state.uiFontFamily::set, openFontPicker)
                .testTag("gallery.overview.font");

        var preferences = AdaptivePair.of(388f,
                GalleryComponents.studioField(state.theme, m.menuLanguage(), languages),
                GalleryComponents.studioField(state.theme, m.tyUiFont(), fontPicker)).gap(12f);
        var bar = AdaptivePair.of(880f,
                GalleryComponents.studioField(state.theme, m.menuTheme(), packs), preferences).gap(16f).weights(1.25f, 1f);
        return GalleryComponents.surfaceCard(bar);
    }

    /// Builds one clickable capability room card.
    private static WidgetSpec roomCard(GalleryState state, int destination, GalleryIcons.Icon icon,
                                       String title, String description, @Nullable String subtleMeta,
                                       GalleryComponents.Tone tone) {
        WidgetSpec iconLeaf = () -> GalleryIcons.of(icon, 16f, t -> GalleryComponents.toneFg(t, tone));
        var iconTile = Box.of(Box.of(iconLeaf).padding(9f, 9f))
                .size(34f, 34f)
                .cornerRadius(9f)
                .styleConfigurer(s -> s.borderWidth(1f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(GalleryComponents.toneBg(state.theme.get(), tone)))
                        .bind(StyleKey.BORDER_COLOR, () -> GalleryComponents.toneBorder(state.theme.get(), tone)));

        var top = Flex.inline(iconTile,
                Flex.grow(1f, GalleryComponents.text(state.theme, title, 14.5f, 600, false).maxLines(1)))
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);
        var desc = GalleryComponents.text(state.theme, description, 12.5f, 400, true).maxLines(3);
        WidgetSpec content;
        if (subtleMeta == null) {
            content = Flex.block(top, desc).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        } else {
            var metaRow = Flex.inline(GalleryComponents.staticBadge(subtleMeta, tone), Flex.grow(1f, Box.create()))
                    .gap(8f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER);
            content = Flex.block(top, desc, metaRow).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        }

        return () -> {
            var card = new ClickableCard(() -> {
                state.page.set(destination);
                state.statusMessage.set(state.messages().opened(title));
            }, title, state.vertical());
            card.child(content.materialize());
            return card;
        };
    }

    /// Accessible clickable card with hover border tint and keyboard focus ring.
    @NotNullByDefault
    private static final class ClickableCard extends ContainerWidget {
        /// Inner content container.
        private final BoxWidget surface;

        /// Configures pointer and keyboard activation.
        ClickableCard(Runnable onActivate, String label, boolean vertical) {
            focusable(true);
            semanticName(label);
            surface = BoxWidget.create();
            surface.style(s -> s
                    .rounded(14f).paddingInline(18f).paddingBlock(vertical ? 20f : 16f).borderWidth(1f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(surface.environment()).palette().surface()))
                    .bind(StyleKey.BORDER_COLOR, () -> {
                        var t = Theme.from(surface.environment());
                        return t.appearance() == ThemeAppearance.HIGH_CONTRAST
                                ? t.palette().border() : t.palette().borderSubtle();
                    })
                    .pseudo(PseudoState.HOVERED, h -> h
                            .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(surface.environment()).palette().surfaceHover()))
                            .bind(StyleKey.BORDER_COLOR, () -> Theme.from(surface.environment()).palette().accent()))
                    .pseudo(PseudoState.FOCUS_VISIBLE, f -> f
                            .bind(StyleKey.BORDER_COLOR, () -> Theme.from(surface.environment()).palette().focusRing())));
            children(surface);
            onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                    onActivate.run();
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            });
            onPointer(EventPhase.BUBBLING, cx -> {
                if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                    onActivate.run();
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            });
            onKey(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == KeyAction.DOWN
                        && (cx.event().physicalKey() == PhysicalKey.ENTER || cx.event().physicalKey() == PhysicalKey.SPACE)) {
                    onActivate.run();
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            });
        }

        /// Exposes card activation semantics.
        @Override
        public SemanticRole semanticRole() {
            return SemanticRole.BUTTON;
        }

        /// Installs card body content.
        void child(Widget content) {
            surface.child(content);
        }

        /// Measures the inner surface card directly.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var metrics = cx.layout(surface, limits, false);
            cx.place(surface, 0f, 0f);
            return metrics;
        }
    }

    /// Single-pass hero stage placing the animated backdrop behind foreground copy.
    @NotNullByDefault
    private static final class HeroStage extends ContainerWidget {
        /// Animated aurora backdrop.
        private final Widget background;
        /// Foreground title, subtitle, and actions.
        private final Widget foreground;

        /// Combines backdrop and foreground copy inside one stage.
        HeroStage(Widget background, Widget foreground) {
            this.background = background;
            this.foreground = foreground;
            children(background, foreground);
        }

        /// Measures foreground across the full stage width and stretches the backdrop tightly behind it.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            boolean vertical = cx.writingMode().isVertical();
            float maxW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 960f;
            var fg = cx.layout(foreground, limits, false);
            float stageW = vertical ? fg.width() : maxW;
            float stageH = Math.max(fg.height(), vertical ? fg.height() : 188f);
            var total = limits.constrain(new Size(stageW, stageH));
            cx.layout(background, BoxConstraints.tightFor(total.width(), total.height()), false);
            cx.place(background, 0f, 0f);
            cx.place(foreground, 0f, vertical ? 0f : (total.height() - fg.height()) / 2f);
            return LayoutMetrics.of(total.width(), total.height());
        }
    }

    /// Zero-allocation animated OKLab aurora canvas reusing a cached DisplayList for static geometry.
    @NotNullByDefault
    private static final class HeroAuroraCanvas extends Widget implements OverlayPainter, FrameTicker {
        /// Number of ambient wave bars animated along the lower hero edge.
        private static final int BAR_COUNT = 18;
        /// Precomputed static bar brushes to avoid per-frame allocations during playback profiling.
        private static final Brush[] BAR_BRUSHES = {
                Brush.solid(Color.argb8(0x287ff7e1)),
                Brush.solid(Color.argb8(0x3673c2ff)),
                Brush.solid(Color.argb8(0x2c9e91ff)),
                Brush.solid(Color.argb8(0x22ffffff))
        };
        /// Shared gallery state owning motion toggle and phase angle.
        private final GalleryState state;
        /// Cached static aurora backdrop and orbital arcs.
        private DisplayList backdrop = DisplayList.EMPTY;
        /// Last cached backdrop width.
        private float lastW;
        /// Last cached backdrop height.
        private float lastH;
        /// Last frame timestamp in nanoseconds, or 0 when idle.
        private long lastNanos;
        /// Cached reduced-motion preference updated reactively when the environment changes.
        private boolean reducedMotion;
        /// Next wave phase staged by {@link #tick(long)} for post-commit application.
        private float pendingPhase;
        /// Reused callback avoiding per-frame lambda allocations during playback.
        private final Runnable applyPhase = this::applyPendingPhase;

        /// Creates the ambient aurora canvas bound to gallery motion state.
        HeroAuroraCanvas(GalleryState state) {
            this.state = state;
            focusable(false);
        }

        /// Registers the frame ticker and reactive paint subscription.
        @Override
        protected void onMount() {
            super.onMount();
            runtime().addTicker(mountScope(), this);
            watchPaint(() -> {
                reducedMotion = environment().get(Environment.REDUCED_MOTION);
                if (!state.heroAnimating.get() || reducedMotion) {
                    lastNanos = 0L;
                }
            });
        }

        /// Clears timing state on unmount.
        @Override
        protected void onUnmount() {
            lastNanos = 0L;
            super.onUnmount();
        }

        /// Reports whether motion is enabled and reduced motion is not requested.
        private boolean shouldAnimate() {
            return state.heroAnimating.peek() && !reducedMotion;
        }

        /// Runs only while motion is toggled on and reduced motion is off.
        @Override
        public boolean isActive() {
            return shouldAnimate();
        }

        /// Commits the staged wave phase after the current frame tick.
        private void applyPendingPhase() {
            if (isMounted() && shouldAnimate()) {
                state.heroPhase.set(pendingPhase);
                markDirty(DirtyDomain.PAINT);
            }
        }

        /// Advances the wave phase deterministically without allocating scene state.
        @Override
        public void tick(long nanos) {
            if (!shouldAnimate()) {
                lastNanos = 0L;
                return;
            }
            if (lastNanos == 0L) {
                lastNanos = nanos;
                return;
            }
            double dt = Math.clamp((nanos - lastNanos) * 1e-9, 0d, 0.25d);
            lastNanos = nanos;
            pendingPhase = (float) ((state.heroPhase.peek() + dt * 0.7) % (Math.PI * 2.0));
            runtime().scheduleAfterCommit(applyPhase);
        }

        /// Fills whatever tight dimensions the owning HeroStage supplies.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 800f;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 220f;
            var size = limits.constrain(new Size(w, h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Records the static OKLab aurora gradient, glowing spheres, and geometric orbital rings.
        private static void recordBackdrop(Canvas canvas, float w, float h) {
            canvas.fillRect(new Rect(0f, 0f, w, h),
                    Gradient.linearOklab(0f, 0f, w, h, Color.argb8(0xff0a183b), Color.argb8(0xff3e1f91)));
            canvas.fillCircle(w * 0.84f, h * 0.22f, Math.max(w, h) * 0.28f, Brush.solid(Color.argb8(0x3638bdf8)));
            canvas.fillCircle(w * 0.62f, h * 0.82f, Math.max(w, h) * 0.24f, Brush.solid(Color.argb8(0x2ca855f7)));
            canvas.fillCircle(w * 0.14f, h * 0.90f, Math.max(w, h) * 0.24f, Brush.solid(Color.argb8(0x242dd4bf)));
            canvas.strokeCircle(w * 0.78f, h * 0.50f, h * 0.58f, 1.2f, Brush.solid(Color.argb8(0x1fffffff)));
            canvas.strokeCircle(w * 0.78f, h * 0.50f, h * 0.88f, 1.0f, Brush.solid(Color.argb8(0x12ffffff)));
        }

        /// Replays the cached backdrop and overlays animated translucent wave bars with zero allocations.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            float w = area.width();
            float h = area.height();
            if (w <= 0f || h <= 0f) return;
            if (lastW != w || lastH != h) {
                backdrop = DisplayList.record(c -> recordBackdrop(c, w, h));
                lastW = w;
                lastH = h;
            }
            canvas.drawDisplayList(backdrop);
            float phase = state.heroPhase.peek();
            float gap = 6f;
            float barW = Math.max(4f, (w - gap * (BAR_COUNT + 1)) / BAR_COUNT);
            float maxBarH = h * 0.34f;
            for (int i = 0; i < BAR_COUNT; i++) {
                double wave = 0.5 + 0.5 * Math.sin(phase * 3.0 + i * 0.42);
                double pulse = 0.45 + 0.55 * Math.cos(phase * 2.0 - i * 0.23);
                float barH = (float) Math.max(8d, maxBarH * (0.18 + 0.82 * wave * pulse));
                float x = gap + i * (barW + gap);
                canvas.fillRect(new Rect(x, h - barH, barW, barH), BAR_BRUSHES[i & 3]);
            }
        }
    }
}
