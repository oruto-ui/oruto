package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollPhysics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;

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
    private final SliverViewport view = SliverViewport.vertical().controller(controller);
    /// Persistent controls remain visible at the minimum extent.
    private final SliverHeader toolbar = SliverHeader.create().minExtent(48).maxExtent(104).floating(true).snap(true);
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
        var feed = SliverList.of(Signal.of(catalog.subList(0, 500)), GalleryState.CatalogEntry::id,
                (entry, index) -> card(entry.peek()), 78).key("cards");
        var media = SliverGrid.extent(Signal.of(catalog.subList(500, 740)), GalleryState.CatalogEntry::id,
                (entry, index) -> tile(entry.peek()), 180, 126).key("tiles");
        toolbar.child(controls());
        banner.child(announcement());
        banner.testTag("sliver-banner");
        view.testTag("sliver-view");
        return view.slivers(toolbar, SliverBox.of("banner", banner),
                SliverSection.of("feed", label(messages.coSliverFeed(), 500), feed),
                SliverSection.of("media", label(messages.coSliverMedia(), 240), media),
                Sliver.of(footer()));
    }

    /// Keeps the control row at full height while the subtitle fades and clips away.
    private Widget controls() {
        var physics = ActionButtonWidget.of(messages.coSliverClamp(), () -> {
            bouncing.set(!bouncing.peek());
            view.physics(bouncing.peek() ? ScrollPhysics.bouncing() : ScrollPhysics.clamping());
        }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE)
                .bindLabel(() -> bouncing.get() ? messages.coSliverBounce() : messages.coSliverClamp());
        physics.testTag("sliver-physics");
        var progress = toolbar.shrinkProgressSignal();
        var metrics = controller.metricsSignal();
        var readout = GalleryComponents.boundText(state.theme, () -> messages.coSliverStats(
                Math.round(metrics.get().offset()), Math.round(progress.get() * 100)), 12, 600, true).maxLines(1).materialize();
        var row = RowWidget.create().gap(6).crossAxisAlignment(CrossAxisAlignment.CENTER).children(physics,
                jump("banner", messages.coSliverBanner()), jump("feed", messages.coSliverFeed()),
                jump("media", messages.coSliverMedia()), resize("sliver-resize"),
                FlexLayoutData.grow(1).applyTo(BoxWidget.create()), readout);
        var subtitle = GalleryComponents.text(state.theme, messages.coSliverHint(), 14, 500, true).maxLines(2).materialize();
        var detail = BoxWidget.create().clipContent(true).child(subtitle);
        detail.style(s -> s.paddingBlock(6).bind(StyleKey.OPACITY, () -> 1f - progress.get()));
        var background = BoxWidget.create().clipContent(true).child(column(0).children(
                BoxWidget.create().height(48).child(row), FlexLayoutData.grow(1).applyTo(detail)));
        background.style(s -> s.paddingInline(14).bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Theme.from(background.environment()).palette().surfaceElevated())));
        return background;
    }

    /// Leaves the collapsed toolbar visible above a section jump.
    private Widget jump(String key, String label) {
        return ActionButtonWidget.of(label, () -> view.scrollToSection(key, view.pinnedHeaderExtent()))
                .size(ControlSize.S).controlStyle(ControlStyle.QUIET).testTag("sliver-jump-" + key);
    }

    /// Changes the same banner from either the toolbar or its own card.
    private Widget resize(String tag) {
        return ActionButtonWidget.of(messages.coSliverExpand(), () -> {
            expanded.set(!expanded.peek());
            banner.height(expanded.peek() ? 180 : 72);
        }).bindLabel(() -> expanded.get() ? messages.coSliverCollapse() : messages.coSliverExpand())
                .controlStyle(ControlStyle.OUTLINE).size(ControlSize.S).testTag(tag);
    }

    /// Demonstrates how changing an earlier section preserves the current reading position.
    private Widget announcement() {
        var title = GalleryComponents.text(state.theme, messages.coSliverAnnouncement(), 16, 650, false).maxLines(1).materialize();
        var heading = RowWidget.create().crossAxisAlignment(CrossAxisAlignment.CENTER).gap(8).children(
                FlexLayoutData.grow(1).applyTo(title), resize("sliver-card-resize"));
        var body = SwitchWidget.of(Signal.computed(expanded::get), open -> open
                ? GalleryComponents.text(state.theme, messages.coSliverExplanation(), 14, 400, true).maxLines(4).materialize() : BoxWidget.create());
        var card = BoxWidget.create().child(column(10).children(heading, body));
        card.style(s -> s.paddingInline(16).paddingBlock(14).rounded(10).bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Theme.from(card.environment()).palette().selectionFill())));
        return BoxWidget.create().style(s -> s.paddingInline(12).paddingBlock(5)).child(card);
    }

    /// Opaque section labels slide out underneath the main toolbar.
    private SliverHeader label(String name, int count) {
        var bar = BoxWidget.create().child(RowWidget.create().gap(10).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                GalleryComponents.text(state.theme, name, 14, 650, false).materialize(),
                GalleryComponents.staticBadge(Integer.toString(count), GalleryComponents.Tone.INFORMATIVE).materialize()));
        bar.style(s -> s.paddingInline(16).bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Theme.from(bar.environment()).palette().surfaceSubtle())));
        return SliverHeader.pinned(bar, 36);
    }

    /// Alternates concise and detailed records while retaining favorites by catalog identity.
    private Widget card(GalleryState.CatalogEntry entry) {
        var title = GalleryComponents.text(state.theme, entry.name(), 14, 600, false).maxLines(1).materialize();
        var module = GalleryComponents.text(state.theme, entry.module(), 12, 400, true).maxLines(1).materialize();
        var copy = column(4);
        if (entry.id() % 3 == 1) {
            copy.children(title, module, GalleryComponents.text(state.theme, entry.folder(), 12, 400, true).maxLines(1).materialize());
        } else {
            copy.children(title, module);
        }
        var star = ActionButtonWidget.of(messages.coStar(), () -> state.toggleStar(entry.id()))
                .bindLabel(() -> state.starredIds.get().contains(entry.id()) ? messages.coStarred() : messages.coStar())
                .size(ControlSize.S).controlStyle(ControlStyle.QUIET);
        star.testTag("sliver-star-" + entry.id());
        var row = RowWidget.create().gap(14).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexLayoutData.grow(1).applyTo(copy), GalleryComponents.staticBadge(entry.category(),
                        GalleryComponents.Tone.INFORMATIVE).materialize(), star);
        var box = BoxWidget.create().child(row);
        box.style(s -> s.paddingInline(16).paddingBlock(12).rounded(10).borderWidth(1)
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(box.environment()).palette().borderSubtle()));
        return BoxWidget.create().style(s -> s.paddingInline(12).paddingBlock(4)).child(box);
    }

    /// A scalable illustration and its catalog caption share each adaptive tile.
    private Widget tile(GalleryState.CatalogEntry entry) {
        var art = BoxWidget.create().style(s -> s.rounded(10)).clipContent(true).child(new Artwork(entry.id()));
        var caption = GalleryComponents.text(state.theme, entry.name(), 12, 550, false).maxLines(1).materialize();
        return BoxWidget.create().style(s -> s.paddingInline(6).paddingBlock(6))
                .child(column(6).children(FlexLayoutData.grow(1).applyTo(art), caption));
    }

    /// Returns through both groups using the normal animation clock.
    private Widget footer() {
        var back = ActionButtonWidget.of(messages.coSliverTop(),
                () -> controller.animateTo(0, java.time.Duration.ofMillis(300))).size(ControlSize.S);
        back.testTag("sliver-top");
        return BoxWidget.create().height(72).style(s -> s.paddingInline(16)).child(
                RowWidget.create().crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        FlexLayoutData.grow(1).applyTo(GalleryComponents.fieldLabel(state.theme, messages.coSliverSummary()).materialize()), back));
    }

    /// Stretches children across the available inline extent.
    private static FlexWidget column(float gap) {
        return FlexWidget.create(FlexDirection.BLOCK).gap(gap).crossAxisAlignment(CrossAxisAlignment.STRETCH);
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
