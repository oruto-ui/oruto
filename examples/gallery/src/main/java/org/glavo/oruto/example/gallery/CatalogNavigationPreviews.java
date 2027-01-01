package org.glavo.oruto.example.gallery;

import java.util.List;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.widgets.AspectRatio;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.ClipPath;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.FractionallySizedBox;
import org.glavo.oruto.core.widgets.IndexedStack;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.Wrap;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.widgets.Accordion;
import org.glavo.oruto.widgets.AccordionItem;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.Breadcrumb;
import org.glavo.oruto.widgets.BreadcrumbItem;
import org.glavo.oruto.widgets.Card;
import org.glavo.oruto.widgets.Carousel;
import org.glavo.oruto.widgets.CarouselController;
import org.glavo.oruto.widgets.CarouselStrategy;
import org.glavo.oruto.widgets.Disclosure;
import org.glavo.oruto.widgets.Divider;
import org.glavo.oruto.widgets.FlipView;
import org.glavo.oruto.widgets.InspectorPane;
import org.glavo.oruto.widgets.InteractiveViewer;
import org.glavo.oruto.widgets.ListDetailPane;
import org.glavo.oruto.widgets.ListItem;
import org.glavo.oruto.widgets.NavigationPath;
import org.glavo.oruto.widgets.NavigationStack;
import org.glavo.oruto.widgets.Pagination;
import org.glavo.oruto.widgets.PipsPager;
import org.glavo.oruto.widgets.ReorderableList;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.SplitOrientation;
import org.glavo.oruto.widgets.SplitPane;
import org.glavo.oruto.widgets.SplitPaneItem;
import org.glavo.oruto.widgets.StepItem;
import org.glavo.oruto.widgets.StepState;
import org.glavo.oruto.widgets.Stepper;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.Tabs;
import org.glavo.oruto.widgets.Tag;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.icon.Icon;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.example.gallery.WidgetCatalogRegistry.CatalogPreviewContext;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.caption;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.col;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.envText;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.frame;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.mutedText;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.wrapRow;

/// Navigation control previews for the widget catalog.
@NotNullByDefault
final class CatalogNavigationPreviews {
    /// Static helpers only.
    private CatalogNavigationPreviews() {}

    /// Sample routes used inside the embedded NavigationStack preview.
    @NotNullByDefault
    private sealed interface DemoRoute {
        /// Detail screen pushed from the stack root.
        @NotNullByDefault
        record Detail(String title, int depth) implements DemoRoute {}
    }

    /// Card preview for Tabs.
    static WidgetSpec tabsCard(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.of("general");
        return Tabs.controlled(List.of(
                TabItem.of("general", "General", mutedText("General settings content.")),
                TabItem.of("display", "Display", mutedText("Display scale and theme.")),
                TabItem.of("about", "About", mutedText("Oruto UI 1.0."))),
                selected, key -> {
                    selected.set(key);
                    ctx.onEvent().accept("Tab: " + key);
                });
    }

    /// Detail preview for Tabs.
    static WidgetSpec tabsDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.of("overview");
        return frame(Tabs.controlled(List.of(
                TabItem.of("overview", "Overview", Box.of(envText("Overview tab panel.", 13f, 400f)).padding(8f, 12f)),
                TabItem.closable("notes", "Notes", Box.of(envText("Closable tab body.", 13f, 400f)).padding(8f, 12f)),
                TabItem.of("metrics", "Metrics", Box.of(envText("Metrics tab body.", 13f, 400f)).padding(8f, 12f))),
                selected, key -> {
                    selected.set(key);
                    ctx.onEvent().accept("Tab: " + key);
                }));
    }

    /// Card preview for Breadcrumb.
    static WidgetSpec breadcrumbCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Breadcrumb.of(
                BreadcrumbItem.of("Home", () -> ctx.onEvent().accept("Breadcrumb: Home")),
                BreadcrumbItem.of("Catalog", () -> ctx.onEvent().accept("Breadcrumb: Catalog")),
                BreadcrumbItem.current("Button"));
    }

    /// Detail preview for Breadcrumb with overflow truncation.
    static WidgetSpec breadcrumbDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Full Path"),
                Breadcrumb.of(
                        BreadcrumbItem.of("Root", StandardIcon.INFO, () -> ctx.onEvent().accept("Root")),
                        BreadcrumbItem.of("Modules", () -> ctx.onEvent().accept("Modules")),
                        BreadcrumbItem.of("Widgets", () -> ctx.onEvent().accept("Widgets")),
                        BreadcrumbItem.current("Breadcrumb")),
                caption("Collapsed Overflow (maxVisible = 3)"),
                Breadcrumb.of(
                        BreadcrumbItem.of("Root", () -> ctx.onEvent().accept("Root")),
                        BreadcrumbItem.of("A", () -> ctx.onEvent().accept("A")),
                        BreadcrumbItem.of("B", () -> ctx.onEvent().accept("B")),
                        BreadcrumbItem.of("C", () -> ctx.onEvent().accept("C")),
                        BreadcrumbItem.current("Leaf")).maxVisible(3));
    }

    /// Card preview for Accordion.
    static WidgetSpec accordionCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Accordion.of(List.of(
                        AccordionItem.of("a", "Section A", mutedText("Expanded content inside Accordion.")),
                        AccordionItem.of("b", "Section B", mutedText("Collapsed secondary section."))))
                .initiallyExpanded("a");
    }

    /// Detail preview for Accordion with multi-expand support.
    static WidgetSpec accordionDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return Accordion.of(List.of(
                        AccordionItem.of("layout", "Layout", mutedText("Intrinsic measure and constraint rules.")),
                        AccordionItem.of("theme", "Theming", mutedText("Local ThemeScope isolation and skins.")),
                        AccordionItem.of("a11y", "Accessibility", mutedText("Keyboard navigation and semantics."))))
                .allowMultiple(true)
                .initiallyExpanded("layout", "theme");
    }

    /// Card preview for Disclosure.
    static WidgetSpec disclosureCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Disclosure.of("Advanced details", mutedText("Subtree-themed expandable content."))
                .initiallyExpanded(false);
    }

    /// Detail preview for Disclosure.
    static WidgetSpec disclosureDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var expanded = Signal.ofBoolean(true);
        return col(
                Disclosure.controlled(expanded, v -> {
                    expanded.set(v);
                    ctx.onEvent().accept("Disclosure expanded=" + v);
                }, "Diagnostics", () -> mutedText("Detailed diagnostics stay mounted when keepMounted is enabled."))
                        .keepMounted(true)
                        .trailing(Badge.of("Beta", Tone.INFORMATIVE)));
    }

    /// Card preview for Divider.
    static WidgetSpec dividerCard(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                Divider.horizontal(),
                Divider.horizontal().label("OR"),
                Divider.horizontal().inset(24f));
    }

    /// Detail preview for Divider orientations and labels.
    static WidgetSpec dividerDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Horizontal / Labeled / Inset"),
                Divider.horizontal(),
                Divider.horizontal().label("Section Break"),
                Divider.horizontal().inset(32f),
                caption("Vertical"),
                Box.of(Flex.inline(
                        envText("Left", 12.5f, 500f),
                        Divider.vertical(),
                        envText("Right", 12.5f, 500f)).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER))
                        .height(36f));
    }

    /// Card preview for SplitPane.
    static WidgetSpec splitPaneCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Box.of(SplitPane.horizontal(
                        frame(envText("Pane A", 12f, 500f)),
                        frame(envText("Pane B", 12f, 500f))).ratio(0.45f))
                .height(84f);
    }

    /// Detail preview for SplitPane horizontal and vertical.
    static WidgetSpec splitPaneDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Horizontal Draggable Split"),
                Box.of(SplitPane.of(SplitOrientation.HORIZONTAL, List.of(
                        SplitPaneItem.of(frame(envText("Left", 12.5f, 500f))).minExtent(80f),
                        SplitPaneItem.of(frame(envText("Right", 12.5f, 500f))).minExtent(80f)))).height(110f),
                caption("Vertical Draggable Split"),
                Box.of(SplitPane.vertical(
                        frame(envText("Top", 12.5f, 500f)),
                        frame(envText("Bottom", 12.5f, 500f)))).height(140f));
    }

    /// Card preview for ListDetailPane.
    static WidgetSpec listDetailPaneCard(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.of((@Nullable String) "Item 1");
        return Box.of(ListDetailPane.controlled(
                Signal.computedBoolean(() -> selected.get() != null),
                () -> selected.set(null),
                () -> frame(envText("List", 12f, 600f)),
                () -> frame(envText(Signal.computed(() -> "Detail: " + selected.get()), 12f, 400f)))
                .breakpoint(260f).listWidth(96f)).height(96f).clipContent(true);
    }

    /// Detail preview for ListDetailPane.
    static WidgetSpec listDetailPaneDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var items = List.of("Alpha", "Beta", "Gamma");
        var selected = Signal.of((@Nullable String) "Alpha");
        return Box.of(ListDetailPane.controlled(
                Signal.computedBoolean(() -> selected.get() != null),
                () -> selected.set(null),
                () -> frame(col(items.stream().<WidgetSpec>map(name ->
                        ActionButton.of(name, () -> {
                            selected.set(name);
                            ctx.onEvent().accept("Selected: " + name);
                        }).controlStyle(ControlStyle.QUIET)).toArray(WidgetSpec[]::new))),
                () -> frame(col(
                        envText(Signal.computed(() -> "Inspecting " + selected.get()), 14f, 600f),
                        mutedText("Select another item from the leading pane."))))
                .breakpoint(360f).listWidth(140f).resizable(true)).height(190f).clipContent(true);
    }

    /// Card preview for InspectorPane.
    static WidgetSpec inspectorPaneCard(CatalogPreviewContext ctx, StudioMessages m) {
        var open = Signal.ofBoolean(true);
        return Box.of(InspectorPane.controlled(open, open::set,
                () -> frame(envText("Canvas", 12f, 500f)),
                () -> frame(envText("Inspector", 12f, 500f)))
                .breakpoint(260f).inspectorWidth(100f)).height(96f).clipContent(true);
    }

    /// Detail preview for InspectorPane with toggle button.
    static WidgetSpec inspectorPaneDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var open = Signal.ofBoolean(true);
        return col(
                ActionButton.of("Toggle Inspector", () -> open.set(!open.peek())).controlStyle(ControlStyle.OUTLINE),
                Box.of(InspectorPane.controlled(open, open::set,
                        () -> frame(col(envText("Primary Workspace", 13.5f, 600f),
                                mutedText("Resizes cleanly when the inspector opens or collapses."))),
                        () -> frame(col(envText("Properties", 13f, 600f), mutedText("Theme-aware trailing pane."))))
                        .title("Properties").breakpoint(400f).inspectorWidth(180f).resizable(true))
                        .height(170f).clipContent(true));
    }

    /// Card preview for NavigationStack.
    static WidgetSpec navigationStackCard(CatalogPreviewContext ctx, StudioMessages m) {
        var path = NavigationPath.<DemoRoute>empty();
        return Box.of(NavigationStack.of(path,
                () -> frame(Flex.inline(
                        Flex.grow(1f, envText("Root", 12.5f, 600f)),
                        ActionButton.of("Push", () -> path.push(new DemoRoute.Detail("Page 2", 1)))
                                .size(ControlSize.S)).crossAxisAlignment(CrossAxisAlignment.CENTER)),
                route -> frame(Flex.inline(
                        Flex.grow(1f, envText(((DemoRoute.Detail) route).title(), 12.5f, 600f)),
                        ActionButton.of("Pop", path::pop).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE))
                        .crossAxisAlignment(CrossAxisAlignment.CENTER)))).height(76f).clipContent(true);
    }

    /// Detail preview for NavigationStack with push/pop/popToRoot.
    static WidgetSpec navigationStackDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var path = NavigationPath.<DemoRoute>empty();
        return Box.of(NavigationStack.of(path,
                () -> frame(col(
                        envText("Home Route", 14f, 600f),
                        mutedText("Push routes onto the type-safe navigation stack."),
                        ActionButton.of("Open Details", () -> {
                            path.push(new DemoRoute.Detail("Details", 1));
                            ctx.onEvent().accept("Push Details");
                        }))),
                route -> {
                    var detail = (DemoRoute.Detail) route;
                    return frame(col(
                            envText(detail.title() + " (depth " + detail.depth() + ")", 14f, 600f),
                            wrapRow(
                                    ActionButton.of("Push Next", () ->
                                            path.push(new DemoRoute.Detail("Level " + (detail.depth() + 1), detail.depth() + 1))),
                                    ActionButton.of("Pop", path::pop).controlStyle(ControlStyle.OUTLINE),
                                    ActionButton.of("Root", path::popToRoot).controlStyle(ControlStyle.QUIET))));
                })).height(150f).clipContent(true);
    }

    /// Card preview for PipsPager.
    static WidgetSpec pipsPagerCard(CatalogPreviewContext ctx, StudioMessages m) {
        var page = Signal.ofInt(2);
        return PipsPager.of(7, page, p -> {
            page.set(p);
            ctx.onEvent().accept("PipsPager page=" + p);
        }).maxVisiblePips(5).showNavigationButtons(true).disabled(ctx.disabled());
    }

    /// Detail preview for horizontal and vertical PipsPager modes.
    static WidgetSpec pipsPagerDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var page = Signal.ofInt(3);
        return col(
                caption("Horizontal with Overflow Window"),
                PipsPager.of(9, page, p -> {
                    page.set(p);
                    ctx.onEvent().accept("PipsPager page=" + p);
                }).maxVisiblePips(5).showNavigationButtons(true).disabled(ctx.disabled()),
                caption("Vertical"),
                PipsPager.of(5, page, page::set).orientation(ScrollAxis.VERTICAL)
                        .showNavigationButtons(true).disabled(ctx.disabled()));
    }

    /// Card preview for FlipView.
    static WidgetSpec flipViewCard(CatalogPreviewContext ctx, StudioMessages m) {
        var idx = Signal.ofInt(0);
        return Box.of(FlipView.of(List.of(
                frame(envText("Slide 1", 13f, 600f)),
                frame(envText("Slide 2", 13f, 600f)),
                frame(envText("Slide 3", 13f, 600f))), idx, idx::set)
                .showPipsPager(true)).height(82f);
    }

    /// Detail preview for FlipView with integrated PipsPager and wrap-around.
    static WidgetSpec flipViewDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var idx = Signal.ofInt(0);
        return col(
                mutedText("Drag horizontally, click floating chevrons, or use Left/Right arrows."),
                Box.of(FlipView.of(5, idx, i -> {
                    idx.set(i);
                    ctx.onEvent().accept("FlipView page=" + i);
                }, i -> frame(col(
                        envText("Banner Page " + (i + 1), 15f, 600f),
                        mutedText("Lazy page retained via Activity hibernation."))))
                        .showNavigationButtons(true)
                        .showPipsPager(true)
                        .wrapAround(true)).height(136f));
    }

    /// Card preview for generic theme-neutral Carousel.
    static WidgetSpec carouselCard(CatalogPreviewContext ctx, StudioMessages m) {
        var items = Signal.of(List.of("One", "Two", "Three", "Four", "Five"));
        return Carousel.of(items, s -> s, (itemSig, _) -> frame(envText(itemSig.peek(), 12.5f, 600f)))
                .strategy(CarouselStrategy.MULTI_BROWSE)
                .viewportHeight(84f);
    }

    /// Detail preview for generic theme-neutral Carousel with strategy switching.
    static WidgetSpec carouselDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var items = Signal.of(List.of("Design", "Layout", "Motion", "Color", "Type", "Input"));
        var strategy = Signal.of(CarouselStrategy.MULTI_BROWSE);
        var controller = new CarouselController();
        return col(
                SegmentedControl.controlled(List.of(
                        SegmentOption.of(CarouselStrategy.MULTI_BROWSE, "Multi-browse"),
                        SegmentOption.of(CarouselStrategy.HERO, "Hero"),
                        SegmentOption.of(CarouselStrategy.UNCONTAINED, "Uncontained")),
                        strategy, strategy::set),
                Switch.of(strategy, active -> Carousel.of(items, s -> s, (itemSig, _) -> frame(col(
                        envText(itemSig.peek(), 14f, 600f),
                        mutedText("Keyline-masked item"))))
                        .controller(controller)
                        .strategy(active)
                        .viewportHeight(140f)));
    }

    /// Card preview for AspectRatio.
    static WidgetSpec aspectRatioCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Box.of(AspectRatio.of(16f / 9f, frame(envText("16 : 9", 12f, 600f)))).width(160f);
    }

    /// Detail preview for AspectRatio across 16:9, 4:3, and 1:1 boxes.
    static WidgetSpec aspectRatioDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Proportional Sizing"),
                wrapRow(
                        Box.of(AspectRatio.of(16f / 9f, frame(envText("16:9", 12f, 600f)))).width(140f),
                        Box.of(AspectRatio.of(4f / 3f, frame(envText("4:3", 12f, 600f)))).width(120f),
                        Box.of(AspectRatio.of(1f, frame(envText("1:1", 12f, 600f)))).width(84f)));
    }

    /// Card preview for FractionallySizedBox.
    static WidgetSpec fractionallySizedBoxCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Box.of(FractionallySizedBox.width(0.65f, frame(envText("65% width", 11f, 600f)))).width(200f);
    }

    /// Detail preview for FractionallySizedBox width fractions.
    static WidgetSpec fractionallySizedBoxDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Relative Width Factors"),
                FractionallySizedBox.width(0.4f, frame(envText("40%", 12f, 600f))),
                FractionallySizedBox.width(0.7f, frame(envText("70%", 12f, 600f))),
                FractionallySizedBox.width(1.0f, frame(envText("100%", 12f, 600f))));
    }

    /// Card preview for IndexedStack.
    static WidgetSpec indexedStackCard(CatalogPreviewContext ctx, StudioMessages m) {
        var idx = Signal.ofInt(0);
        return col(
                wrapRow(
                        ActionButton.of("Tab 1", () -> idx.set(0)).size(ControlSize.S),
                        ActionButton.of("Tab 2", () -> idx.set(1)).size(ControlSize.S)),
                IndexedStack.of(idx, List.of(
                        frame(envText("View A (state preserved)", 12f, 500f)),
                        frame(envText("View B (hibernated when hidden)", 12f, 500f)))));
    }

    /// Detail preview for IndexedStack switching preserved views.
    static WidgetSpec indexedStackDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var idx = Signal.ofInt(0);
        return col(
                SegmentedControl.controlled(List.of(
                        SegmentOption.of(0, "Summary"),
                        SegmentOption.of(1, "Metrics"),
                        SegmentOption.of(2, "Logs")), Signal.computed(idx::get), idx::set).size(ControlSize.S),
                IndexedStack.of(idx, List.of(
                        frame(col(envText("Summary", 13f, 600f), mutedText("All panels remain mounted in place."))),
                        frame(col(envText("Metrics", 13f, 600f), mutedText("Frame budget: 1.2 ms avg."))),
                        frame(col(envText("Logs", 13f, 600f), mutedText("0 errors · 0 warnings."))))));
    }

    /// Card preview for Wrap with maxLines overflow indicator.
    static WidgetSpec wrapOverflowCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Box.of(Wrap.of(
                Tag.of("Java"), Tag.of("Vulkan"), Tag.of("Metal"),
                Tag.of("Direct3D"), Tag.of("Wayland"), Tag.of("Wasm"))
                .spacing(6f).runSpacing(6f).maxLines(1)
                .overflowLabel(n -> "+" + n + " more")).width(220f);
    }

    /// Detail preview for Wrap maxLines overflow.
    static WidgetSpec wrapOverflowDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var tags = new WidgetSpec[]{
                Tag.of("Graphics"), Tag.of("Typography"), Tag.of("Layout"),
                Tag.of("Accessibility"), Tag.of("Shaders"), Tag.of("PDF"),
                Tag.of("SVG"), Tag.of("Audio"), Tag.of("Wasm")
        };
        return col(
                caption("Max 1 Line with Reactive Overflow Counter"),
                Box.of(Wrap.of(tags).spacing(6f).runSpacing(6f).maxLines(1)
                        .overflowLabel(n -> "+" + n + " more")).width(260f),
                caption("Max 2 Lines"),
                Box.of(Wrap.of(tags).spacing(6f).runSpacing(6f).maxLines(2)
                        .overflowLabel(n -> "+" + n + " more")).width(260f));
    }

    /// Card preview for ClipPath.
    static WidgetSpec clipPathCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                ClipPath.circle(Box.of(Text.of("")).width(42f).height(42f)
                        .background(org.glavo.oruto.base.color.Color.argb8(0xFF4F46E5))),
                ClipPath.polygon(6, Box.of(Text.of("")).width(42f).height(42f)
                        .background(org.glavo.oruto.base.color.Color.argb8(0xFF0EA5E9))),
                ClipPath.star(5, Box.of(Text.of("")).width(42f).height(42f)
                        .background(org.glavo.oruto.base.color.Color.argb8(0xFFF59E0B))));
    }

    /// Detail preview for ClipPath geometric silhouettes.
    static WidgetSpec clipPathDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Exact Vector Path Clipping & Hit Testing"),
                wrapRow(
                        ClipPath.circle(Box.of(envText("Circle", 11f, 600f)).width(64f).height(64f)
                                .background(org.glavo.oruto.base.color.Color.argb8(0x284F46E5))),
                        ClipPath.oval(Box.of(envText("Oval", 11f, 600f)).width(84f).height(56f)
                                .background(org.glavo.oruto.base.color.Color.argb8(0x280EA5E9))),
                        ClipPath.polygon(6, Box.of(envText("Hex", 11f, 600f)).width(64f).height(64f)
                                .background(org.glavo.oruto.base.color.Color.argb8(0x2810B981))),
                        ClipPath.star(5, Box.of(envText("Star", 11f, 600f)).width(64f).height(64f)
                                .background(org.glavo.oruto.base.color.Color.argb8(0x28F59E0B)))));
    }

    /// Card preview for Card.
    static WidgetSpec cardCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                Card.elevated(Box.of(envText("Elevated", 12f, 600f)).padding(10f, 14f)),
                Card.filled(Box.of(envText("Filled", 12f, 600f)).padding(10f, 14f)),
                Card.outlined(Box.of(envText("Outlined", 12f, 600f)).padding(10f, 14f)));
    }

    /// Detail preview for Card variants and interactive clicks.
    static WidgetSpec cardDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                Card.elevated(Box.of(col(
                        envText("Elevated Card", 13f, 600f),
                        mutedText("Subtle tonal lift adapting cleanly to the active theme.")))
                        .padding(12f, 16f))
                        .onClick(() -> ctx.onEvent().accept("Elevated card clicked")),
                Card.filled(Box.of(col(
                        envText("Filled Card", 13f, 600f),
                        mutedText("Tonal surface fill for grouped secondary content.")))
                        .padding(12f, 16f)),
                Card.outlined(Box.of(col(
                        envText("Outlined Card", 13f, 600f),
                        mutedText("Crisp hairline stroke across light, dark, and high contrast.")))
                        .padding(12f, 16f)));
    }

    /// Card preview for ListItem.
    static WidgetSpec listItemCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ListItem.of("Display Settings")
                .supportingText("Scale, color profile, and refresh rate")
                .leading(Icon.of(StandardIcon.SETTINGS).size(16f))
                .trailing(Icon.of(StandardIcon.CHEVRON_RIGHT).size(14f))
                .onClick(() -> ctx.onEvent().accept("ListItem clicked"));
    }

    /// Detail preview for ListItem density, checkable, switchable, and selectable modes.
    static WidgetSpec listItemDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var checked = Signal.ofBoolean(true);
        var enabled = Signal.ofBoolean(false);
        return col(
                ListItem.of("Hardware Rendering")
                        .overline("GRAPHICS")
                        .supportingText("Vulkan / Metal / Direct3D 11")
                        .leading(Icon.of(StandardIcon.INFO).size(16f))
                        .trailing(Badge.of("AUTO", Tone.POSITIVE)),
                ListItem.checkable("Include debug symbols", checked, checked::set)
                        .supportingText("Useful for crash diagnostics"),
                ListItem.switchable("Reduced motion", enabled, enabled::set)
                        .supportingText("Snap layout transitions immediately"));
    }

    /// Card preview for InteractiveViewer.
    static WidgetSpec interactiveViewerCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Box.of(InteractiveViewer.of(frame(col(
                envText("Pan & Zoom Canvas", 12f, 600f),
                mutedText("Drag or wheel zoom (1x – 4x)."))))
                .minScale(0.5f).maxScale(4f)).height(96f);
    }

    /// Detail preview for InteractiveViewer.
    static WidgetSpec interactiveViewerDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                mutedText("Drag to pan, scroll wheel to zoom around cursor, or press +/-/0."),
                Box.of(InteractiveViewer.of(frame(col(
                        envText("Oruto Vector Surface", 15f, 600f),
                        mutedText("Resolution-independent zoom & inertial pan with zero commit jitter."))))
                        .minScale(0.5f).maxScale(5f)).height(160f));
    }

    /// Card preview for ReorderableList.
    static WidgetSpec reorderableListCard(CatalogPreviewContext ctx, StudioMessages m) {
        var items = Signal.<@org.jetbrains.annotations.Unmodifiable List<String>>of(
                List.of("Typography", "Layout", "Rendering"));
        return ReorderableList.of(items, k -> k, (label, scope) -> frame(Flex.inline(
                scope.dragHandle(), envText(label, 12f, 500f)).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)),
                (from, to) -> {
                    var next = new java.util.ArrayList<>(items.peek());
                    var moved = next.remove(from.intValue());
                    next.add(to, moved);
                    items.set(List.copyOf(next));
                    ctx.onEvent().accept("Reordered " + from + " -> " + to);
                }).gap(4f);
    }

    /// Detail preview for ReorderableList supporting pointer drag and Alt+Up/Down keyboard reordering.
    static WidgetSpec reorderableListDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var items = Signal.<@org.jetbrains.annotations.Unmodifiable List<String>>of(
                List.of("1. Core Signals", "2. Layout Engine", "3. Scene Graph", "4. Control Skins"));
        return col(
                mutedText("Drag handles or press Alt+Up / Alt+Down on a focused row (Escape cancels drag)."),
                ReorderableList.of(items, k -> k, (label, scope) -> Card.outlined(Box.of(Flex.inline(
                        scope.dragHandle(),
                        envText(label, 13f, 500f),
                        Badge.of("#" + (scope.index() + 1), Tone.NEUTRAL))
                        .gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)).padding(8f, 10f)),
                        (from, to) -> {
                            var next = new java.util.ArrayList<>(items.peek());
                            var moved = next.remove(from.intValue());
                            next.add(to, moved);
                            items.set(List.copyOf(next));
                            ctx.onEvent().accept("Reordered " + from + " -> " + to);
                        }).gap(6f));
    }

    /// Card preview for Stepper.
    static WidgetSpec stepperCard(CatalogPreviewContext ctx, StudioMessages m) {
        var step = Signal.ofInt(1);
        var steps = List.of(
                StepItem.of("Account", null, StepState.COMPLETE, null),
                StepItem.of("Profile", null, StepState.EDITING, null),
                StepItem.of("Review", null, StepState.INDEXED, null));
        return Stepper.of(steps, step, step::set).axis(ScrollAxis.HORIZONTAL);
    }

    /// Detail preview for horizontal and vertical Stepper modes.
    static WidgetSpec stepperDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var step = Signal.ofInt(0);
        var steps = List.of(
                StepItem.of("Project", "Choose template", StepState.COMPLETE,
                        mutedText("Select a Java 25 desktop or WebAssembly target.")),
                StepItem.of("Theme", "Design system", StepState.EDITING,
                        mutedText("Pick Spectrum 2, Material 3, or Fluent 2 defaults.")),
                StepItem.of("Verify", "Locked step", StepState.DISABLED,
                        mutedText("Unavailable until prerequisites finish.")),
                StepItem.of("Launch", "Ready to build", StepState.INDEXED,
                        mutedText("Run ./gradlew check to validate your workspace.")));
        return col(
                caption("Vertical Accordion with Controls"),
                Stepper.of(steps, step, step::set)
                        .axis(ScrollAxis.VERTICAL)
                        .showDefaultControls(true),
                caption("Horizontal Header Rail"),
                Stepper.of(steps, step, step::set).axis(ScrollAxis.HORIZONTAL));
    }

    /// Card preview for Pagination.
    static WidgetSpec paginationCard(CatalogPreviewContext ctx, StudioMessages m) {
        var page = Signal.ofInt(5);
        return Pagination.of(12, page, p -> {
            page.set(p);
            ctx.onEvent().accept("Page " + p);
        }).siblingCount(1).boundaryCount(1);
    }

    /// Detail preview for Pagination with First/Last, compact mode, and page-size selector.
    static WidgetSpec paginationDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var page = Signal.ofInt(8);
        var pageSize = Signal.ofInt(25);
        return col(
                caption("Full Bar with First/Last & Page Size"),
                Pagination.of(24, page, p -> {
                    page.set(p);
                    ctx.onEvent().accept("Page " + p);
                }).showFirstLast(true).pageSizeOptions(List.of(10, 25, 50, 100), pageSize, pageSize::set),
                caption("Compact Narrow Mode"),
                Pagination.of(24, page, page::set).compact(true));
    }
}
