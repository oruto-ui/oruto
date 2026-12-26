package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.Widget;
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
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexItem;
import org.glavo.oruto.core.widgets.Row;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.glavo.oruto.widgets.theme.ControlStyle;
import org.glavo.oruto.widgets.theme.ControlVariant;
import org.glavo.oruto.widgets.theme.Theme;
import org.glavo.oruto.widgets.theme.ThemeAppearance;
import java.util.Locale;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Landing exhibition page introducing Oruto Gallery with a compact animated hero, quick switch bar, and room grid.
@NotNullByDefault
final class OverviewPage {
    /// Utility container only.
    private OverviewPage() {}

    /// Builds the Overview page.
    static Widget build(GalleryState state, Consumer<@Nullable Locale> selectLocale,
                        ReadableSignal<@Nullable Widget> activeFontPicker, FontPicker.Opener openFontPicker) {
        var m = state.messages();
        var hero = buildHero(state);
        var quickBar = buildQuickBar(state, selectLocale, activeFontPicker, openFontPicker);

        var roomsHeader = GalleryComponents.sectionHeader(m.ovShowcaseTitle(), null, null);
        var row1 = Flex.create(FlexDirection.INLINE).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexItem.grow(1).applyTo(roomCard(state, GalleryState.PAGE_CONTROLS, GalleryIcons.Icon.CONTROLS,
                        m.navControls(), m.ovCardControls(), null, GalleryComponents.Tone.ACCENT)),
                FlexItem.grow(1).applyTo(roomCard(state, GalleryState.PAGE_TYPOGRAPHY, GalleryIcons.Icon.TYPOGRAPHY,
                        m.navTypography(), m.ovCardTypography(), null, GalleryComponents.Tone.INFORMATIVE)));
        var row2 = Flex.create(FlexDirection.INLINE).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexItem.grow(1).applyTo(roomCard(state, GalleryState.PAGE_COLLECTIONS, GalleryIcons.Icon.COLLECTIONS,
                        m.navCollections(), m.ovCardCollections(), m.itemCount(GalleryState.CATALOG_SIZE),
                        GalleryComponents.Tone.POSITIVE)),
                FlexItem.grow(1).applyTo(roomCard(state, GalleryState.PAGE_EDITOR, GalleryIcons.Icon.EDITOR,
                        m.navEditor(), m.ovCardEditor(), null, GalleryComponents.Tone.NOTICE)));
        var row3 = Flex.create(FlexDirection.INLINE).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexItem.grow(1).applyTo(roomCard(state, GalleryState.PAGE_GRAPHICS, GalleryIcons.Icon.GRAPHICS,
                        m.navGraphics(), m.ovCardGraphics(), null, GalleryComponents.Tone.ACCENT)),
                FlexItem.grow(1).applyTo(roomCard(state, GalleryState.PAGE_WEBVIEW, GalleryIcons.Icon.WEBVIEW,
                        m.navWebview(), m.ovCardWebview(), null, GalleryComponents.Tone.INFORMATIVE)));
        var row4 = Flex.create(FlexDirection.INLINE).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexItem.grow(1).applyTo(roomCard(state, GalleryState.PAGE_DESKTOP, GalleryIcons.Icon.DESKTOP,
                        m.navDesktop(), m.ovCardDesktop(), null, GalleryComponents.Tone.POSITIVE)),
                FlexItem.grow(1).applyTo(roomCard(state, GalleryState.PAGE_CHARTS, GalleryIcons.Icon.CHARTS,
                        m.navCharts(), m.chSubtitle(), null, GalleryComponents.Tone.ACCENT)));
        return Flex.create(FlexDirection.BLOCK).gap(state.vertical() ? 32f : 14f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(hero, quickBar, roomsHeader, row1, row2, row3, row4);
    }

    /// Shows only destinations available in the single-canvas application.
    static Widget browser(GalleryState state) {
        var m = state.messages();
        return Flex.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                buildHero(state),
                GalleryComponents.sectionHeader(m.ovShowcaseTitle(), null, null),
                roomCard(state, GalleryState.PAGE_CONTROLS, GalleryIcons.Icon.CONTROLS,
                        m.navControls(), m.ovCardControls(), null, GalleryComponents.Tone.ACCENT),
                roomCard(state, GalleryState.PAGE_COLLECTIONS, GalleryIcons.Icon.COLLECTIONS,
                        m.navCollections(), m.ovCardCollections(), m.itemCount(GalleryState.CATALOG_SIZE),
                        GalleryComponents.Tone.POSITIVE),
                roomCard(state, GalleryState.PAGE_CHARTS, GalleryIcons.Icon.CHARTS,
                        m.navCharts(), m.chSubtitle(), null, GalleryComponents.Tone.ACCENT),
                roomCard(state, GalleryState.PAGE_GRAPHICS, GalleryIcons.Icon.GRAPHICS,
                        m.navGraphics(), "Drag curve handles and the glass lens or compare motion presets.",
                        null, GalleryComponents.Tone.INFORMATIVE));
    }

    /// Builds the compact Spectrum 2 hero banner with animated ambient background and action controls.
    private static Widget buildHero(GalleryState state) {
        var m = state.messages();
        var title = TextWidget.of(m.ovTitle()).maxLines(1)
                .style(s -> s.fontSize(26f).fontWeight(700).foreground(Color.WHITE));
        var subtitle = TextWidget.of(m.ovSubtitle()).maxLines(2)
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
                    ? current : current.withAppearance(ThemeAppearance.DARK);
        }));
        var actions = new EnvironmentProvider(Environment.empty().with(Theme.KEY, heroTheme),
                Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(motionBtn, controlsBtn, graphicsBtn));

        var leftBlock = Flex.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.START)
                .children(title, subtitle);
        var leftSlot = state.vertical() ? leftBlock : FlexItem.grow(1).applyTo(leftBlock);

        var foreground = Box.create().style(s -> s.paddingInline(26f).paddingBlock(state.vertical() ? 48f : 24f)).child(
                Flex.create(state.vertical() ? FlexDirection.BLOCK : FlexDirection.INLINE)
                        .gap(20f).crossAxisAlignment(state.vertical() ? CrossAxisAlignment.START : CrossAxisAlignment.CENTER)
                        .children(leftSlot, actions));

        return Box.create().clipContent(true).style(s -> s.rounded(16f))
                .child(new HeroStage(new HeroAmbientCanvas(state), foreground));
    }

    /// Builds a sleek single-row language and UI font switcher bar right below the hero.
    private static Widget buildQuickBar(GalleryState state, Consumer<@Nullable Locale> selectLocale,
                                        ReadableSignal<@Nullable Widget> activeFontPicker,
                                        FontPicker.Opener openFontPicker) {
        var languages = Flex.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                localeChip(state, "en", "English", () -> selectLocale.accept(Locale.ENGLISH)),
                localeChip(state, "zh-CN", "简体中文", () -> selectLocale.accept(Locale.SIMPLIFIED_CHINESE)),
                localeChip(state, "ja", "日本語", () -> selectLocale.accept(Locale.JAPANESE)),
                localeChip(state, "ar", "العربية", () -> selectLocale.accept(Locale.forLanguageTag("ar"))),
                localeChip(state, "mn-Mong", "ᠮᠣᠩᠭᠣᠯ",
                        () -> selectLocale.accept(Locale.forLanguageTag("mn-Mong"))));

        var fontPicker = FontPicker.trigger(state, FontPicker.Mode.UI, state.uiFontFamily,
                state::uiFontDisplayLabel, activeFontPicker, state.uiFontFamily::set, openFontPicker);
        var fontSlot = state.vertical() ? fontPicker : Box.create().width(196f).child(fontPicker);

        var row = Flex.create(FlexDirection.INLINE).gap(14f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(languages, FlexItem.grow(1).applyTo(Box.create()), fontSlot);
        var card = GalleryComponents.surfaceCard(row);
        card.style(s -> s.paddingBlock(10f));
        return card;
    }

    /// Creates a language quick-switch chip highlighting the active display locale.
    private static Widget localeChip(GalleryState state, String tag, String caption, Runnable action) {
        var selected = Signal.computed(() -> state.locale.get().toLanguageTag().equals(tag));
        return new GalleryComponents.FilterChip(selected, caption, action);
    }

    /// Builds one clickable Spectrum 2 capability destination card.
    private static Widget roomCard(GalleryState state, int destination, GalleryIcons.Icon icon,
                                   String title, String description, @Nullable String subtleMeta,
                                   GalleryComponents.Tone tone) {
        var iconTile = Box.create().size(32f, 32f).child(
                Box.create().style(s -> s.paddingInline(8f).paddingBlock(8f))
                        .child(GalleryIcons.of(icon, 16f, t -> GalleryComponents.toneFg(t, tone))));
        iconTile.style(s -> s.rounded(8f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(GalleryComponents.toneBg(Theme.from(iconTile.environment()), tone)))
                .bind(StyleKey.BORDER_COLOR, () -> GalleryComponents.toneBorder(Theme.from(iconTile.environment()), tone)));

        var top = subtleMeta == null
                ? Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(iconTile, FlexItem.grow(1).applyTo(GalleryComponents.text(title, 14f, 600, false).maxLines(1)))
                : Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(iconTile,
                                FlexItem.grow(1).applyTo(GalleryComponents.text(title, 14f, 600, false).maxLines(1)),
                                GalleryComponents.text(subtleMeta, 11.5f, 500, true).maxLines(1));
        var desc = GalleryComponents.text(description, 12.5f, 400, true).maxLines(2);

        var card = new ClickableCard(() -> {
            state.page.set(destination);
            state.statusMessage.set(state.messages().opened(title));
        }, title, state.vertical());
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
        ClickableCard(Runnable onActivate, String label, boolean vertical) {
            this.onActivate = onActivate;
            focusable(true);
            semanticName(label);
            surface = Box.create();
            surface.style(s -> s
                    .rounded(12f).paddingInline(16f).paddingBlock(vertical ? 22f : 12f).borderWidth(1f)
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
