package org.glavo.oruto.example.gallery;

import java.util.List;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.widgets.Accordion;
import org.glavo.oruto.widgets.AccordionItem;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.Breadcrumb;
import org.glavo.oruto.widgets.BreadcrumbItem;
import org.glavo.oruto.widgets.Disclosure;
import org.glavo.oruto.widgets.Divider;
import org.glavo.oruto.widgets.FlipView;
import org.glavo.oruto.widgets.InspectorPane;
import org.glavo.oruto.widgets.ListDetailPane;
import org.glavo.oruto.widgets.NavigationPath;
import org.glavo.oruto.widgets.NavigationStack;
import org.glavo.oruto.widgets.PipsPager;
import org.glavo.oruto.widgets.SplitOrientation;
import org.glavo.oruto.widgets.SplitPane;
import org.glavo.oruto.widgets.SplitPaneItem;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.Tabs;
import org.glavo.oruto.widgets.Tone;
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
}
