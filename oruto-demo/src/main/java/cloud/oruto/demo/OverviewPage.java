package cloud.oruto.demo;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.RoundedRect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.FrameTicker;
import cloud.oruto.core.component.ContainerWidget;
import cloud.oruto.core.component.EnvironmentProvider;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.input.EventPhase;
import cloud.oruto.core.input.KeyAction;
import cloud.oruto.core.input.PhysicalKey;
import cloud.oruto.core.input.PointerAction;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.core.scene.OverlayPainter;
import cloud.oruto.core.semantics.SemanticRole;
import cloud.oruto.core.style.PseudoState;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.Flex;
import cloud.oruto.core.widgets.FlexDirection;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.scene.DisplayList;
import cloud.oruto.scene.Gradient;
import cloud.oruto.scene.OpticalGlassSpec;
import cloud.oruto.spi.surface.CursorShape;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.theme.ControlSize;
import cloud.oruto.widgets.theme.ControlStyle;
import cloud.oruto.widgets.theme.ControlVariant;
import cloud.oruto.widgets.theme.Theme;
import cloud.oruto.widgets.theme.ThemeAppearance;
import cloud.oruto.widgets.theme.Themes;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Landing exhibition page introducing Oruto Gallery with an animated hero, optical glass telemetry, and room cards.
@NotNullByDefault
final class OverviewPage {
    /// Utility container only.
    private OverviewPage() {}

    /// Builds the Overview page.
    static Widget build(GalleryState state, Supplier<String> backendLabel, Consumer<@Nullable Locale> selectLocale,
                        Supplier<Boolean> isAutoLocale, Consumer<@Nullable ThemeAppearance> selectAppearance,
                        Supplier<Boolean> isFollowSystem) {
        var m = state.messages();
        var hero = buildHero(state, backendLabel);
        var quickBar = buildQuickBar(state, selectLocale, isAutoLocale, selectAppearance, isFollowSystem);

        var roomsHeader = GalleryComponents.sectionHeader(m.ovShowcaseTitle(), m.ovShowcaseHelp(), null);
        var row1 = Flex.create(FlexDirection.INLINE).gap(14).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexItem.grow(1).applyTo(roomCard(state, GalleryState.PAGE_CONTROLS, GalleryIcons.Icon.CONTROLS,
                        m.navControls(), m.ovCardControls(), m.ovTagControls(), GalleryComponents.Tone.ACCENT)),
                FlexItem.grow(1).applyTo(roomCard(state, GalleryState.PAGE_TYPOGRAPHY, GalleryIcons.Icon.TYPOGRAPHY,
                        m.navTypography(), m.ovCardTypography(), m.ovTagTypography(), GalleryComponents.Tone.INFORMATIVE)));
        var row2 = Flex.create(FlexDirection.INLINE).gap(14).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexItem.grow(1).applyTo(roomCard(state, GalleryState.PAGE_COLLECTIONS, GalleryIcons.Icon.COLLECTIONS,
                        m.navCollections(), m.ovCardCollections(), m.ovTagCollections(), GalleryComponents.Tone.POSITIVE)),
                FlexItem.grow(1).applyTo(roomCard(state, GalleryState.PAGE_EDITOR, GalleryIcons.Icon.EDITOR,
                        m.navEditor(), m.ovCardEditor(), m.ovTagEditor(), GalleryComponents.Tone.NOTICE)));
        var row3 = Flex.create(FlexDirection.INLINE).gap(14).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexItem.grow(1).applyTo(roomCard(state, GalleryState.PAGE_GRAPHICS, GalleryIcons.Icon.GRAPHICS,
                        m.navGraphics(), m.ovCardGraphics(), m.ovTagGraphics(), GalleryComponents.Tone.ACCENT)),
                FlexItem.grow(1).applyTo(roomCard(state, GalleryState.PAGE_WEBVIEW, GalleryIcons.Icon.WEBVIEW,
                        m.navWebview(), m.ovCardWebview(), m.ovTagWebview(), GalleryComponents.Tone.INFORMATIVE)));
        var row4 = Flex.create(FlexDirection.INLINE).gap(14).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexItem.grow(1).applyTo(roomCard(state, GalleryState.PAGE_DESKTOP, GalleryIcons.Icon.DESKTOP,
                        m.navDesktop(), m.ovCardDesktop(), m.ovTagDesktop(), GalleryComponents.Tone.POSITIVE)),
                FlexItem.grow(1).applyTo(Box.create()));

        return Flex.create(FlexDirection.BLOCK).gap(state.vertical() ? 22f : 14f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(hero, quickBar, roomsHeader, row1, row2, row3, row4);
    }

    /// Builds the featured Spectrum 2 hero banner with animated ambient background and optical glass telemetry lens.
    private static Widget buildHero(GalleryState state, Supplier<String> backendLabel) {
        var m = state.messages();
        var eyebrow = Box.create()
                .style(s -> s.bg(Brush.solid(Color.argb8(0x28ffffff)))
                        .borderWidth(1f).borderColor(Color.argb8(0x3affffff))
                        .rounded(999f).paddingInline(10f).paddingBlock(3f))
                .child(TextWidget.of(m.ovEyebrow()).maxLines(1)
                        .style(s -> s.fontSize(10.5f).fontWeight(700).foreground(Color.argb8(0xffd7e8ff))));

        var title = TextWidget.of(m.ovTitle()).maxLines(1)
                .style(s -> s.fontSize(30f).fontWeight(700).foreground(Color.WHITE));
        var subtitle = TextWidget.of(m.ovSubtitle()).maxLines(3)
                .style(s -> s.fontSize(13.5f).foreground(Color.argb8(0xdce8f1ff)));

        var motionBtn = ActionButton.of(m.ovAnimate(), () -> {
            boolean next = !state.heroAnimating.peek();
            state.heroAnimating.set(next);
            state.statusMessage.set(next ? state.messages().ovAnimating() : state.messages().ovIdle());
        }).bindLabel(() -> state.heroAnimating.get() ? state.messages().ovPause() : state.messages().ovAnimate())
                .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL).size(ControlSize.M);
        motionBtn.testTag("gallery.motion");

        var controlsBtn = ActionButton.of(m.ovExploreControls(), () -> state.page.set(GalleryState.PAGE_CONTROLS))
                .variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.OUTLINE).size(ControlSize.M);

        var graphicsBtn = ActionButton.of(m.ovOpenGraphics(), () -> state.page.set(GalleryState.PAGE_GRAPHICS))
                .variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.QUIET).size(ControlSize.M);

        var heroTheme = Theme.dynamic(Signal.computed(() -> {
            var current = state.theme.get();
            return current.appearance() == ThemeAppearance.HIGH_CONTRAST
                    ? current : Themes.dark().withDensity(current.density());
        }));
        var actions = new EnvironmentProvider(Environment.empty().with(Theme.KEY, heroTheme),
                Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(motionBtn, controlsBtn, graphicsBtn));

        var leftBlock = Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.START)
                .children(eyebrow, title, subtitle, actions);
        var leftSlot = state.vertical() ? leftBlock : FlexItem.grow(1).applyTo(leftBlock);

        var telemetry = Box.create()
                .style(s -> s.rounded(14f).borderWidth(1f).borderColor(Color.argb8(0x40ffffff))
                        .paddingInline(18f).paddingBlock(14f)
                        .set(StyleKey.OPTICAL_GLASS, Optional.of(OpticalGlassSpec.liquid(
                                12f, 14f, 2.0f, 0.72f, Color.argb8(0x28ffffff)))))
                .child(Flex.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        telemetryRow(m.ovRenderer(), backendLabel),
                        telemetryRow(m.ovTheme(), () -> {
                            var mm = state.messages();
                            var t = state.theme.get();
                            String app = switch (t.appearance()) {
                                case LIGHT -> mm.light();
                                case DARK -> mm.dark();
                                case HIGH_CONTRAST -> mm.highContrast();
                            };
                            String den = switch (t.density()) {
                                case COMPACT -> mm.compact();
                                case COMFORTABLE -> mm.comfortable();
                                case TOUCH -> mm.touch();
                            };
                            return app + " · " + den;
                        }),
                        telemetryRow(m.ovLanguage(), () -> {
                            var loc = state.locale.get();
                            String mode = loc.getScript().equals("Mong") ? "VERTICAL_LR"
                                    : state.messages().isRightToLeft() ? "RTL" : "LTR";
                            return loc.toLanguageTag() + " · " + mode;
                        }),
                        telemetryRow(m.ovMotion(), () -> state.heroAnimating.get()
                                ? state.messages().ovAnimating() : state.messages().ovIdle())));
        if (!state.vertical()) telemetry.width(268f);

        var foreground = Box.create().style(s -> s.paddingInline(26f).paddingBlock(20f)).child(
                Flex.create(state.vertical() ? FlexDirection.BLOCK : FlexDirection.INLINE)
                        .gap(24f).crossAxisAlignment(state.vertical() ? CrossAxisAlignment.STRETCH : CrossAxisAlignment.CENTER)
                        .children(leftSlot, telemetry));

        return Box.create().clipContent(true).style(s -> s.rounded(16f))
                .child(new HeroStage(new HeroAmbientCanvas(state), foreground));
    }

    /// Creates a crisp single-row readout inside the hero glass telemetry panel.
    private static Widget telemetryRow(String key, Supplier<String> value) {
        return Flex.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexItem.grow(1).applyTo(TextWidget.of(key).maxLines(1)
                        .style(s -> s.fontSize(10f).fontWeight(700).foreground(Color.argb8(0xb8dbe8ff)))),
                TextWidget.bind(value).maxLines(1)
                        .style(s -> s.fontSize(12f).fontWeight(600).foreground(Color.WHITE)));
    }

    /// Builds the live theme and language personalization strip right below the hero.
    private static Widget buildQuickBar(GalleryState state, Consumer<@Nullable Locale> selectLocale,
                                        Supplier<Boolean> isAutoLocale,
                                        Consumer<@Nullable ThemeAppearance> selectAppearance,
                                        Supplier<Boolean> isFollowSystem) {
        var m = state.messages();
        var appearances = Flex.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                new GalleryComponents.FilterChip(Signal.computed(isFollowSystem), m.followSystem(),
                        () -> selectAppearance.accept(null)),
                new GalleryComponents.FilterChip(
                        Signal.computed(() -> !isFollowSystem.get() && state.theme.get().appearance() == ThemeAppearance.LIGHT),
                        m.light(), () -> selectAppearance.accept(ThemeAppearance.LIGHT)),
                new GalleryComponents.FilterChip(
                        Signal.computed(() -> !isFollowSystem.get() && state.theme.get().appearance() == ThemeAppearance.DARK),
                        m.dark(), () -> selectAppearance.accept(ThemeAppearance.DARK)),
                new GalleryComponents.FilterChip(
                        Signal.computed(() -> !isFollowSystem.get() && state.theme.get().appearance() == ThemeAppearance.HIGH_CONTRAST),
                        m.highContrast(), () -> selectAppearance.accept(ThemeAppearance.HIGH_CONTRAST)));

        var languages = Flex.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                localeChip(state, isAutoLocale, "en", "English", () -> selectLocale.accept(Locale.ENGLISH)),
                localeChip(state, isAutoLocale, "zh-CN", "简体中文", () -> selectLocale.accept(Locale.SIMPLIFIED_CHINESE)),
                localeChip(state, isAutoLocale, "ja", "日本語", () -> selectLocale.accept(Locale.JAPANESE)),
                localeChip(state, isAutoLocale, "ar", "العربية", () -> selectLocale.accept(Locale.forLanguageTag("ar"))),
                localeChip(state, isAutoLocale, "mn-Mong", "ᠮᠣᠩᠭᠣᠯ",
                        () -> selectLocale.accept(Locale.forLanguageTag("mn-Mong"))));

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.ovQuickControls(), m.ovQuickHelp(), null),
                        Flex.create(FlexDirection.INLINE).gap(16f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                                .children(appearances, GalleryComponents.divider(!state.vertical()), languages)));
    }

    /// Creates a language quick-switch chip highlighting the active display locale.
    private static Widget localeChip(GalleryState state, Supplier<Boolean> isAutoLocale, String tag, String caption,
                                     Runnable action) {
        var selected = Signal.computed(() -> state.locale.get().toLanguageTag().equals(tag));
        return new GalleryComponents.FilterChip(selected, caption, action);
    }

    /// Builds one clickable Spectrum 2 capability destination card.
    private static Widget roomCard(GalleryState state, int destination, GalleryIcons.Icon icon,
                                   String title, String description, String tag, GalleryComponents.Tone tone) {
        var iconTile = Box.create().size(36f, 36f).child(
                Box.create().style(s -> s.paddingInline(10f).paddingBlock(10f))
                        .child(GalleryIcons.of(icon, 16f, t -> GalleryComponents.toneFg(t, tone))));
        iconTile.style(s -> s.rounded(10f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(GalleryComponents.toneBg(Theme.from(iconTile.environment()), tone)))
                .bind(StyleKey.BORDER_COLOR, () -> GalleryComponents.toneBorder(Theme.from(iconTile.environment()), tone)));

        var top = Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(iconTile, FlexItem.grow(1).applyTo(GalleryComponents.text(title, 14.5f, 600, false).maxLines(1)),
                        GalleryComponents.staticBadge(tag, tone));
        var desc = GalleryComponents.text(description, 12.5f, 400, true).maxLines(2);

        var card = new ClickableCard(() -> {
            state.page.set(destination);
            state.statusMessage.set(state.messages().opened(title));
        }, title);
        card.child(Flex.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(top, desc));
        return card;
    }

    /// Accessible clickable Spectrum 2 card with hover border tint and focus ring.
    @NotNullByDefault
    private static final class ClickableCard extends ContainerWidget {
        /// Activation handler.
        private final Runnable onActivate;
        /// Inner content container.
        private final Box surface;

        /// Configures pointer and keyboard activation.
        ClickableCard(Runnable onActivate, String label) {
            this.onActivate = onActivate;
            focusable(true);
            semanticName(label);
            surface = Box.create();
            surface.style(s -> s
                    .cursor(CursorShape.POINTER)
                    .rounded(12f).paddingInline(16f).paddingBlock(12f).borderWidth(1f)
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

    /// Two-layer hero container sizing the ambient canvas to match the foreground content exactly.
    @NotNullByDefault
    private static final class HeroStage extends ContainerWidget {
        /// Animated background canvas.
        private final Widget background;
        /// Foreground hero typography, actions, and telemetry panel.
        private final Widget foreground;

        /// Places background behind foreground.
        HeroStage(Widget background, Widget foreground) {
            this.background = background;
            this.foreground = foreground;
            children(background, foreground);
        }

        /// Sizes foreground naturally and stretches background to the exact same bounds.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var fgMetrics = cx.layout(foreground, limits, false);
            cx.layout(background, BoxConstraints.tightFor(fgMetrics.width(), fgMetrics.height()), false);
            cx.place(background, 0f, 0f);
            cx.place(foreground, 0f, 0f);
            return fgMetrics;
        }
    }

    /// Zero-allocation animated OKLab hero canvas reusing a cached DisplayList for static backdrop geometry.
    @NotNullByDefault
    private static final class HeroAmbientCanvas extends Widget implements OverlayPainter, FrameTicker {
        /// Number of wave bars animated across the lower hero strip.
        private static final int BAR_COUNT = 28;
        /// Precomputed static bar brushes to avoid per-frame color allocation.
        private static final Brush[] BAR_BRUSHES = {
                Brush.solid(Color.argb8(0x287ff7e1)),
                Brush.solid(Color.argb8(0x3673c2ff)),
                Brush.solid(Color.argb8(0x2c9e91ff)),
                Brush.solid(Color.argb8(0x22ffffff))
        };
        /// Shared gallery state owning motion toggle and phase angle.
        private final GalleryState state;
        /// Cached static backdrop gradient and geometric rings.
        private DisplayList backdrop = DisplayList.EMPTY;
        /// Last recorded backdrop dimensions.
        private float lastW, lastH;
        /// Last frame timestamp in nanoseconds, or 0 when idle.
        private long lastNanos;

        /// Creates the ambient canvas bound to gallery motion state.
        HeroAmbientCanvas(GalleryState state) {
            this.state = state;
            focusable(false);
        }

        /// Registers the frame ticker and reactive paint subscription.
        @Override
        protected void onMount() {
            super.onMount();
            runtime().addTicker(mountScope(), this);
            watchPaint(() -> {
                state.heroPhase.get();
                if (!state.heroAnimating.get()) lastNanos = 0L;
            });
        }

        /// Clears timing state on unmount.
        @Override
        protected void onUnmount() {
            lastNanos = 0L;
            super.onUnmount();
        }

        /// Runs only while motion is toggled on.
        @Override
        public boolean isActive() {
            return state.heroAnimating.peek();
        }

        /// Advances the wave phase deterministically without allocating scene state.
        @Override
        public void tick(long nanos) {
            if (!state.heroAnimating.peek()) {
                lastNanos = 0L;
                return;
            }
            if (lastNanos == 0L) {
                lastNanos = nanos;
                return;
            }
            double dt = Math.clamp((nanos - lastNanos) * 1e-9, 0d, 0.25d);
            lastNanos = nanos;
            float next = (float) ((state.heroPhase.peek() + dt * 2.1) % (Math.PI * 2.0));
            runtime().scheduleAfterCommit(() -> {
                if (isMounted() && state.heroAnimating.peek()) {
                    state.heroPhase.set(next);
                    markDirty(DirtyDomain.PAINT);
                }
            });
        }

        /// Fills whatever tight dimensions the owning HeroStage supplies.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 800f;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 220f;
            var size = limits.constrain(new Size(w, h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Records the static OKLab gradient backdrop and subtle Spectrum geometric lines.
        private static void recordBackdrop(Canvas canvas, float w, float h) {
            canvas.fillRect(new Rect(0f, 0f, w, h),
                    Gradient.linearOklab(0f, 0f, w, h, Color.argb8(0xff0f204e), Color.argb8(0xff4e2ea8)));
            canvas.fillCircle(w * 0.86f, h * 0.16f, Math.max(w, h) * 0.28f, Brush.solid(Color.argb8(0x28568cff)));
            canvas.fillCircle(w * 0.14f, h * 0.94f, Math.max(w, h) * 0.24f, Brush.solid(Color.argb8(0x1f36e3ca)));
            canvas.strokeCircle(w * 0.78f, h * 0.50f, h * 0.62f, 1f, Brush.solid(Color.argb8(0x16ffffff)));
            canvas.strokeCircle(w * 0.78f, h * 0.50f, h * 0.90f, 1f, Brush.solid(Color.argb8(0x0fffffff)));
        }

        /// Replays the cached backdrop and overlays animated translucent energy bars with zero extra allocations.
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
                double wave = 0.5 + 0.5 * Math.sin(phase + i * 0.42);
                double pulse = 0.45 + 0.55 * Math.cos(phase * 0.7 - i * 0.23);
                float barH = (float) Math.max(8d, maxBarH * (0.18 + 0.82 * wave * pulse));
                float x = gap + i * (barW + gap);
                canvas.fillRect(new Rect(x, h - barH, barW, barH), BAR_BRUSHES[i & 3]);
            }
        }
    }
}
