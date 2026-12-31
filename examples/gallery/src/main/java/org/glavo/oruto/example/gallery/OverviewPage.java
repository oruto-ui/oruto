package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.widgets.AdaptivePairWidget;
import org.glavo.oruto.core.widgets.BreakpointSwitchWidget;
import org.glavo.oruto.core.widgets.ResponsiveGridWidget;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.ComboBoxWidget;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Landing exhibition room introducing Oruto Gallery with an optical glass aurora hero, live bar, and room grid.
@NotNullByDefault
final class OverviewPage {
    /// Utility container only.
    private OverviewPage() {}

    /// Builds the redesigned Overview room.
    static Widget build(GalleryState state, Consumer<@Nullable Locale> selectLocale,
                        ReadableSignal<@Nullable Widget> activeFontPicker, FontPicker.Opener openFontPicker) {
        var m = state.messages();
        var hero = buildHero(state);
        var quickBar = buildLiveStudioBar(state, selectLocale, activeFontPicker, openFontPicker);
        var roomsHeader = GalleryComponents.sectionHeader(m.ovShowcaseTitle(), m.ovShowcaseHelp(), null);
        var grid = ResponsiveGridWidget.of(280f, List.of(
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
                        m.navPlatform(), m.ovCardPlatform(), m.ovTagWebview(), GalleryComponents.Tone.NOTICE))).gap(14f).uniformRowHeight(false);
        return FlexWidget.create(FlexDirection.BLOCK).gap(state.vertical() ? 26f : 16f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(hero, quickBar, roomsHeader, grid);
    }

    /// Builds the flagship aurora hero with a cached animated backdrop and draggable optical glass lens.
    private static Widget buildHero(GalleryState state) {
        var m = state.messages();
        var eyebrow = GalleryComponents.staticBadge(m.ovEyebrow(), GalleryComponents.Tone.INFORMATIVE);
        var title = TextWidget.of(m.ovTitle()).maxLines(1)
                .style(s -> s.fontSize(28f).fontWeight(700).foreground(Color.WHITE));
        var subtitle = TextWidget.of(m.ovSubtitle()).maxLines(2)
                .style(s -> s.fontSize(13.5f).foreground(Color.argb8(0xdce8f1ff)));

        var motionBtn = ActionButtonWidget.of(m.ovAnimate(), () -> {
            boolean next = !state.heroAnimating.peek();
            state.heroAnimating.set(next);
            state.statusMessage.set(next ? state.messages().ovAnimating() : state.messages().ovIdle());
        }).bindLabel(() -> state.heroAnimating.get() ? state.messages().ovPause() : state.messages().ovAnimate())
                .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL).size(ControlSize.M);
        motionBtn.testTag("gallery.motion");

        var controlsBtn = ActionButtonWidget.of(m.ovExploreControls(), () -> state.page.set(GalleryState.PAGE_DESIGN))
                .variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.OUTLINE).size(ControlSize.M);

        var graphicsBtn = ActionButtonWidget.of(m.ovOpenGraphics(), () -> state.page.set(GalleryState.PAGE_GRAPHICS))
                .variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.QUIET).size(ControlSize.M);

        var heroTheme = Theme.dynamic(Signal.computed(() -> {
            var current = state.theme.get();
            return current.appearance() == ThemeAppearance.HIGH_CONTRAST
                    ? current : current.withAppearance(ThemeAppearance.DARK);
        }));
        var actions = FlexWidget.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(motionBtn, controlsBtn, graphicsBtn);

        var copy = FlexWidget.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.START)
                .children(eyebrow, title, subtitle, actions);
        var foreground = new EnvironmentProvider(heroTheme.environment(),
                BoxWidget.create().style(s -> s.paddingInline(28f).paddingBlock(state.vertical() ? 38f : 28f)).child(copy));

        var lens = new HeroGlassLens(state);
        return BoxWidget.create().clipContent(true).style(s -> s.rounded(18f))
                .child(new HeroGlassStage(new HeroAuroraCanvas(state), foreground, lens));
    }

    /// Groups live appearance and localization controls into labeled, responsive columns.
    private static Widget buildLiveStudioBar(GalleryState state, Consumer<@Nullable Locale> selectLocale,
                                             ReadableSignal<@Nullable Widget> activeFontPicker,
                                             FontPicker.Opener openFontPicker) {
        var m = state.messages();
        var languages = ComboBoxWidget.controlled(StudioMessages.supportedLocales(), GalleryState::languageLabel,
                state.locale, selectLocale::accept);
        languages.semanticName(m.menuLanguage());
        languages.testTag("gallery.overview.language");

        var packs = BreakpointSwitchWidget.ofCompact(464f, compact -> {
            Widget selector = compact
                    ? ComboBoxWidget.controlled(List.of(GalleryState.ThemePack.values()), pack -> pack.label(m),
                            state.themePack, state.themePack::set)
                    : SegmentedControlWidget.controlled(List.of(
                            SegmentOption.of(GalleryState.ThemePack.ORUTO, m.themeOruto()),
                            SegmentOption.of(GalleryState.ThemePack.SPECTRUM2, m.themeSpectrum()),
                            SegmentOption.of(GalleryState.ThemePack.MATERIAL3, m.themeMaterial3()),
                            SegmentOption.of(GalleryState.ThemePack.FLUENT2, m.themeFluent2())),
                            state.themePack, state.themePack::set).size(ControlSize.M).fullWidth(true);
            selector.semanticName(m.menuTheme());
            return selector.testTag("gallery.overview.themePack");
        });

        var fontPicker = FontPicker.trigger(state, FontPicker.Mode.UI, state.uiFontFamily,
                state::uiFontDisplayLabel, activeFontPicker, state.uiFontFamily::set, openFontPicker);
        fontPicker.testTag("gallery.overview.font");

        var preferences = AdaptivePairWidget.of(388f,
                GalleryComponents.studioField(m.menuLanguage(), languages), GalleryComponents.studioField(m.tyUiFont(), fontPicker)).gap(12f);
        var bar = AdaptivePairWidget.of(880f,
                GalleryComponents.studioField(m.menuTheme(), packs), preferences).gap(16f).weights(1.2f, 1f);
        return GalleryComponents.surfaceCard(bar);
    }

    /// Builds one clickable capability room card.
    private static Widget roomCard(GalleryState state, int destination, GalleryIcons.Icon icon,
                                   String title, String description, @Nullable String subtleMeta,
                                   GalleryComponents.Tone tone) {
        var iconTile = BoxWidget.create().size(34f, 34f).child(
                BoxWidget.create().style(s -> s.paddingInline(9f).paddingBlock(9f))
                        .child(GalleryIcons.of(icon, 16f, t -> GalleryComponents.toneFg(t, tone))));
        iconTile.style(s -> s.rounded(9f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(GalleryComponents.toneBg(Theme.from(iconTile.environment()), tone)))
                .bind(StyleKey.BORDER_COLOR, () -> GalleryComponents.toneBorder(Theme.from(iconTile.environment()), tone)));

        var top = FlexWidget.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(iconTile, FlexLayoutData.grow(1).applyTo(GalleryComponents.text(title, 14.5f, 600, false).maxLines(1)));
        var desc = GalleryComponents.text(description, 12.5f, 400, true).maxLines(3);
        var content = FlexWidget.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        if (subtleMeta == null) {
            content.children(top, desc);
        } else {
            var metaRow = FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(GalleryComponents.staticBadge(subtleMeta, tone), FlexLayoutData.grow(1).applyTo(BoxWidget.create()));
            content.children(top, desc, metaRow);
        }

        var card = new ClickableCard(() -> {
            state.page.set(destination);
            state.statusMessage.set(state.messages().opened(title));
        }, title, state.vertical());
        card.child(content);
        return card;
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

    /// Draggable optical glass capsule rendered inside the Overview aurora hero.
    @NotNullByDefault
    private static final class HeroGlassLens extends ContainerWidget {
        /// Glass card surface.
        private final BoxWidget glass;
        /// Relative horizontal center while positioned freely on wide heroes.
        private float fracX = 0.78f;
        /// Relative vertical center while positioned freely on wide heroes.
        private float fracY = 0.50f;
        /// Active pointer ID when dragging, or -1 when idle.
        private int pointer = -1;
        /// Pointer grab offsets relative to the lens center.
        private float grabX;
        /// Vertical pointer grab offset relative to the lens center.
        private float grabY;
        /// Tracks whether the user dragged the lens manually away from its default spot.
        private boolean moved;

        /// Builds the refractive capsule with live backend and motion telemetry.
        HeroGlassLens(GalleryState state) {
            var m = state.messages();
            var label = TextWidget.of(m.ovLensTitle()).maxLines(1)
                    .style(s -> s.fontSize(13f).fontWeight(700).foreground(Color.WHITE));
            var hint = TextWidget.of(m.ovLensHint()).maxLines(1)
                    .style(s -> s.fontSize(11.5f).foreground(Color.argb8(0xd6e6f3ff)));
            var statusText = Signal.computed(() -> state.backendId.get().toUpperCase(Locale.ROOT)
                    + " · " + (state.heroAnimating.get() ? m.ovAnimating() : m.ovIdle()));
            var status = TextWidget.bind(statusText::get).maxLines(1)
                    .style(s -> s.fontSize(11f).fontWeight(600).foreground(Color.argb8(0xffb5f5ec)));
            glass = BoxWidget.create().child(
                    FlexWidget.create(FlexDirection.BLOCK).gap(4f).crossAxisAlignment(CrossAxisAlignment.START)
                            .children(label, hint, status));
            glass.style(s -> s.rounded(18f).paddingInline(18f).paddingBlock(14f).borderWidth(1f)
                    .borderColor(Color.argb8(0x70ffffff))
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(state.heroAnimating.get()
                            ? Color.argb8(0x2cffffff) : Color.TRANSPARENT))
                    .bind(StyleKey.OPTICAL_GLASS, () -> state.heroAnimating.get()
                            ? Optional.empty()
                            : Optional.of(OpticalGlassSpec.liquid(
                                    4.5f, 22f, 3.8f, 0.88f, Color.argb8(0x22ffffff))))
                    .cursor(CursorShape.GRAB));
            glass.touchSlopEnabled(false);
            glass.onPointer(EventPhase.AT_TARGET, this::onDrag);
            children(glass);
        }

        /// Clears active drag state on unmount.
        @Override
        protected void onUnmount() {
            pointer = -1;
            super.onUnmount();
        }

        /// Updates the relative coordinates inside the owning hero stage.
        private void onDrag(RoutedEventContext<PointerEvent> cx) {
            var ev = cx.event();
            var dispatcher = runtime().inputDispatcher();
            if (ev.pointerId() == pointer && (ev.action() == PointerAction.UP || ev.action() == PointerAction.CANCEL)) {
                dispatcher.releasePointerCapture(pointer);
                pointer = -1;
            } else {
                var hits = runtime().lastHitTestSnapshot();
                @Nullable var parentWidget = parent();
                var stage = hits == null || parentWidget == null ? null : hits.entry(parentWidget, null);
                var entry = hits == null ? null : hits.entry(this, null);
                if (stage == null || entry == null) return;
                var box = entry.worldBounds();
                if (ev.action() == PointerAction.DOWN && ev.button() <= 1 && pointer < 0) {
                    pointer = ev.pointerId();
                    grabX = ev.x() - box.centerX();
                    grabY = ev.y() - box.centerY();
                    dispatcher.setPointerCapture(pointer, glass, null);
                } else if (ev.action() == PointerAction.MOVE && pointer == ev.pointerId()) {
                    var b = stage.worldBounds();
                    fracX = clampFraction(ev.x() - grabX - b.x(), b.width(), box.width());
                    fracY = clampFraction(ev.y() - grabY - b.y(), b.height(), box.height());
                    moved = true;
                    if (parentWidget != null) parentWidget.markDirty(DirtyDomain.LAYOUT);
                } else {
                    return;
                }
            }
            cx.preventDefault();
            cx.stopPropagation();
        }

        /// Keeps the draggable capsule inside its stage margins.
        private static float clampFraction(float center, float extent, float size) {
            float inset = size / 2f + 14f;
            return extent <= inset * 2f ? 0.5f : Math.clamp(center, inset, extent - inset) / extent;
        }

        /// Measures the glass capsule once within the provided limits.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var measured = cx.layout(glass, limits, false);
            cx.place(glass, 0f, 0f);
            return measured;
        }
    }

    /// Single-pass hero stage placing background, foreground copy, and draggable glass lens cleanly.
    @NotNullByDefault
    private static final class HeroGlassStage extends ContainerWidget {
        /// Animated aurora backdrop.
        private final Widget background;
        /// Foreground title, subtitle, and actions.
        private final Widget foreground;
        /// Draggable optical glass capsule.
        private final HeroGlassLens lens;

        /// Combines backdrop, foreground copy, and lens inside one stage.
        HeroGlassStage(Widget background, Widget foreground, HeroGlassLens lens) {
            this.background = background;
            this.foreground = foreground;
            this.lens = lens;
            children(background, foreground, lens);
        }

        /// Docks the lens below foreground copy on narrow horizontal viewports and floats it on wide ones.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            boolean vertical = cx.writingMode().isVertical();
            float maxW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 960f;
            boolean dockBelow = !vertical && maxW < 760f;
            var fgLimits = dockBelow || vertical
                    ? limits
                    : new BoxConstraints(0f, Math.max(260f, maxW * 0.62f), 0f, limits.maxHeight());
            var fg = cx.layout(foreground, fgLimits, false);
            var lensSize = cx.layout(lens, BoxConstraints.loose(new Size(
                    Math.min(260f, Math.max(180f, maxW - 40f)), 112f)), false);

            float stageW = vertical ? fg.width() : maxW;
            float stageH = dockBelow
                    ? fg.height() + lensSize.height() + 14f
                    : Math.max(fg.height(), vertical ? fg.height() : Math.max(188f, lensSize.height() + 56f));
            var total = limits.constrain(new Size(stageW, stageH));
            cx.layout(background, BoxConstraints.tightFor(total.width(), total.height()), false);
            cx.place(background, 0f, 0f);
            cx.place(foreground, 0f, dockBelow ? 0f : (total.height() - fg.height()) / 2f);

            if (dockBelow && !lens.moved) {
                cx.place(lens, 24f, fg.height() - 4f);
            } else if (vertical && !lens.moved) {
                float lx = Math.max(16f, (total.width() - lensSize.width()) / 2f);
                float ly = Math.max(16f, total.height() - lensSize.height() - 24f);
                cx.place(lens, lx, ly);
            } else {
                float lx = Math.clamp(total.width() * lens.fracX - lensSize.width() / 2f,
                        14f, Math.max(14f, total.width() - lensSize.width() - 14f));
                float ly = Math.clamp(total.height() * lens.fracY - lensSize.height() / 2f,
                        14f, Math.max(14f, total.height() - lensSize.height() - 14f));
                cx.place(lens, lx, ly);
            }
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

        /// Fills whatever tight dimensions the owning HeroGlassStage supplies.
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
                double wave = 0.5 + 0.5 * Math.sin(phase + i * 0.42);
                double pulse = 0.45 + 0.55 * Math.cos(phase * 0.7 - i * 0.23);
                float barH = (float) Math.max(8d, maxBarH * (0.18 + 0.82 * wave * pulse));
                float x = gap + i * (barW + gap);
                canvas.fillRect(new Rect(x, h - barH, barW, barH), BAR_BRUSHES[i & 3]);
            }
        }
    }
}
