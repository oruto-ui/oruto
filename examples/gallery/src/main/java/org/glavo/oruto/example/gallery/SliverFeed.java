package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollPhysics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A single scrolling catalog with a floating toolbar and two sticky groups.
@NotNullByDefault
final class SliverFeed {
    /// Shared catalog and favorites.
    private final GalleryState state;
    /// Labels for this localized page.
    private final StudioMessages messages;
    /// Logical document travel for the live readout and return animation.
    private final ScrollController controller = new ScrollController();
    /// All interaction controls target the same viewport.
    private @Nullable SliverViewportWidget view;
    /// The announcement can also be resized while outside the viewport.
    private final BoxWidget banner = BoxWidget.create().height(72);
    /// Whether the announcement shows the longer explanation.
    private final BooleanSignal expanded = Signal.ofBoolean(false);
    /// Current boundary policy.
    private final BooleanSignal bouncing = Signal.ofBoolean(false);

    /// Creates the tab on demand.
    static Widget build(GalleryState state) {
        return new EnvironmentProvider(Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB),
                new SliverFeed(state).document());
    }

    /// Captures the current language for one tab mount.
    private SliverFeed(GalleryState state) {
        this.state = state;
        messages = state.messages();
    }

    /// Builds the persistent sections and defers cards and tiles until visible.
    private Widget document() {
        var catalog = state.allEntries();
        var toolbar = SliverSpec.header("toolbar", 48, 104, true, true, true, this::controls);
        var feed = SliverSpec.list("cards", Signal.of(catalog.subList(0, 500)), GalleryState.CatalogEntry::id,
                (entry, index) -> card(entry.peek()), 78);
        var media = SliverSpec.gridExtent(Signal.of(catalog.subList(500, 740)), GalleryState.CatalogEntry::id,
                (entry, index) -> tile(entry.peek()), 180, 126).key("tiles");
        banner.child(announcement());
        banner.testTag("sliver-banner");
        var spec = SliverViewport.vertical(
                toolbar,
                () -> SliverBox.of("banner", banner),
                SliverSpec.section("feed", label(messages.coSliverFeed(), 500), feed),
                SliverSpec.section("media", label(messages.coSliverMedia(), 240), media),
                SliverSpec.box(footer()))
                .controller(controller)
                .testTag("sliver-view");
        var realized = (SliverViewportWidget) spec.materialize();
        view = realized;
        return realized;
    }

    /// Keeps the control row at full height while the subtitle fades and clips away.
    private WidgetSpec controls(org.glavo.oruto.base.reactive.ReadableFloatSignal progress) {
        var physics = ActionButton.of(
                Signal.computed(() -> bouncing.get() ? messages.coSliverBounce() : messages.coSliverClamp()),
                () -> {
                    bouncing.set(!bouncing.peek());
                    requireView().physics(bouncing.peek() ? ScrollPhysics.bouncing() : ScrollPhysics.clamping());
                }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE)
                .testTag("sliver-physics");
        var metrics = controller.metricsSignal();
        var readout = GalleryComponents.boundText(state.theme, () -> messages.coSliverStats(
                Math.round(metrics.get().offset()), Math.round(progress.get() * 100)), 12, 600, true).maxLines(1);
        var row = Flex.row(physics,
                jump("banner", messages.coSliverBanner()), jump("feed", messages.coSliverFeed()),
                jump("media", messages.coSliverMedia()), resize("sliver-resize"),
                Flex.grow(1, Box.create()), readout).gap(6).crossAxisAlignment(CrossAxisAlignment.CENTER);
        var subtitle = GalleryComponents.text(state.theme, messages.coSliverHint(), 14, 500, true).maxLines(2).materialize();
        var detail = BoxWidget.create().clipContent(true).child(subtitle);
        detail.style(s -> s.paddingBlock(6).bind(StyleKey.OPACITY, () -> 1f - progress.get()));
        var background = BoxWidget.create().clipContent(true).child(FlexWidget.create(FlexDirection.BLOCK).gap(0)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        BoxWidget.create().height(48).child(row.materialize()), FlexLayoutData.grow(1).applyTo(detail)));
        background.style(s -> s.paddingInline(14).bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Theme.from(background.environment()).palette().surfaceElevated())));
        return WidgetSpec.fromFactory(() -> background);
    }

    /// Returns the realized viewport once mounted.
    private SliverViewportWidget requireView() {
        return java.util.Objects.requireNonNull(view, "Sliver viewport not initialized");
    }

    /// Leaves the collapsed toolbar visible above a section jump.
    private WidgetSpec jump(String key, String label) {
        return ActionButton.of(label, () -> requireView().scrollToSection(key, requireView().pinnedHeaderExtent()))
                .size(ControlSize.S).controlStyle(ControlStyle.QUIET).testTag("sliver-jump-" + key);
    }

    /// Changes the same banner from either the toolbar or its own card.
    private WidgetSpec resize(String tag) {
        return ActionButton.of(
                Signal.computed(() -> expanded.get() ? messages.coSliverCollapse() : messages.coSliverExpand()),
                () -> {
                    expanded.set(!expanded.peek());
                    banner.height(expanded.peek() ? 180 : 72);
                }).controlStyle(ControlStyle.OUTLINE).size(ControlSize.S).testTag(tag);
    }

    /// Demonstrates how changing an earlier section preserves the current reading position.
    private Widget announcement() {
        var title = GalleryComponents.text(state.theme, messages.coSliverAnnouncement(), 16, 650, false).maxLines(1);
        var heading = Flex.row(Flex.grow(1, title), resize("sliver-card-resize"))
                .crossAxisAlignment(CrossAxisAlignment.CENTER).gap(8);
        var body = Switch.of(Signal.computed(expanded::get), open -> open
                ? GalleryComponents.text(state.theme, messages.coSliverExplanation(), 14, 400, true).maxLines(4)
                : Box.create());
        var card = BoxWidget.create().child(Flex.column(heading, body).gap(10)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH).materialize());
        card.style(s -> s.paddingInline(16).paddingBlock(14).rounded(10).bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Theme.from(card.environment()).palette().selectionFill())));
        return BoxWidget.create().style(s -> s.paddingInline(12).paddingBlock(5)).child(card);
    }

    /// Opaque section labels slide out underneath the main toolbar.
    private SliverSpec label(String name, int count) {
        var bar = BoxWidget.create().child(Flex.row(
                GalleryComponents.text(state.theme, name, 14, 650, false),
                GalleryComponents.staticBadge(Integer.toString(count), GalleryComponents.Tone.INFORMATIVE))
                .gap(10).crossAxisAlignment(CrossAxisAlignment.CENTER).materialize());
        bar.style(s -> s.paddingInline(16).bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Theme.from(bar.environment()).palette().surfaceSubtle())));
        return SliverSpec.pinnedHeader(WidgetSpec.fromFactory(() -> bar), 36);
    }

    /// Alternates concise and detailed records while retaining favorites by catalog identity.
    private WidgetSpec card(GalleryState.CatalogEntry entry) {
        var title = GalleryComponents.text(state.theme, entry.name(), 14, 600, false).maxLines(1);
        var module = GalleryComponents.text(state.theme, entry.module(), 12, 400, true).maxLines(1);
        var copy = entry.id() % 3 == 1
                ? Flex.column(title, module, GalleryComponents.text(state.theme, entry.folder(), 12, 400, true).maxLines(1))
                : Flex.column(title, module);
        var star = ActionButton.of(
                Signal.computed(() -> state.starredIds.get().contains(entry.id()) ? messages.coStarred() : messages.coStar()),
                () -> state.toggleStar(entry.id()))
                .size(ControlSize.S).controlStyle(ControlStyle.QUIET)
                .testTag("sliver-star-" + entry.id());
        var row = Flex.row(Flex.grow(1, copy.gap(4).crossAxisAlignment(CrossAxisAlignment.STRETCH)),
                GalleryComponents.staticBadge(entry.category(), GalleryComponents.Tone.INFORMATIVE), star)
                .gap(14).crossAxisAlignment(CrossAxisAlignment.CENTER);
        var box = BoxWidget.create().child(row.materialize());
        box.style(s -> s.paddingInline(16).paddingBlock(12).rounded(10).borderWidth(1)
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(box.environment()).palette().borderSubtle()));
        return WidgetSpec.fromFactory(() -> BoxWidget.create().style(s -> s.paddingInline(12).paddingBlock(4)).child(box));
    }

    /// A scalable illustration and its catalog caption share each adaptive tile.
    private WidgetSpec tile(GalleryState.CatalogEntry entry) {
        var art = Flex.grow(1, Box.of(WidgetSpec.fromFactory(() -> new Artwork(entry.id())))
                .clipContent(true).cornerRadii(org.glavo.oruto.base.geometry.CornerRadii.all(10)));
        var caption = GalleryComponents.text(state.theme, entry.name(), 12, 550, false).maxLines(1);
        return Box.of(Flex.column(art, caption).gap(6).crossAxisAlignment(CrossAxisAlignment.STRETCH))
                .paddingInline(6).paddingBlock(6);
    }

    /// Returns through both groups using the normal animation clock.
    private WidgetSpec footer() {
        var back = ActionButton.of(messages.coSliverTop(),
                () -> controller.animateTo(0, java.time.Duration.ofMillis(300)))
                .size(ControlSize.S).testTag("sliver-top");
        return Box.of(Flex.row(
                Flex.grow(1, GalleryComponents.fieldLabel(state.theme, messages.coSliverSummary())), back)
                .crossAxisAlignment(CrossAxisAlignment.CENTER))
                .height(72).paddingInline(16);
    }

    /// Deterministic geometric studies keep media tiles independent of network assets.
    @NotNullByDefault
    private static final class Artwork extends Widget implements OverlayPainter {
        /// Catalog identity controls palette and composition.
        private final int id;

        /// Captures a stable tile variation.
        Artwork(int id) { this.id = id; }

        /// Layers translucent arcs and a small sun within the rounded tile.
        @Override public void paintOverlay(Canvas canvas, Rect area) {
            float width = area.width(), height = area.height();
            int color = switch (id % 4) {
                case 0 -> 0xff234785;
                case 1 -> 0xff007b74;
                case 2 -> 0xff86498a;
                default -> 0xffb45239;
            };
            canvas.fillRect(area, Brush.solid(Color.argb8(color)));
            canvas.fillCircle(width * (0.22f + id % 5 * 0.14f), height * 0.35f, height * 0.17f,
                    Brush.solid(Color.argb8(0xffffe3a8)));
            canvas.fillCircle(width * 0.22f, height * 1.45f, height * (0.78f + id % 3 * 0.1f),
                    Brush.solid(Color.argb8(0x55ffffff)));
            canvas.fillCircle(width * 0.88f, height * 1.5f, height * (0.95f + id % 4 * 0.06f),
                    Brush.solid(Color.argb8(0x60081635)));
        }
    }
}
