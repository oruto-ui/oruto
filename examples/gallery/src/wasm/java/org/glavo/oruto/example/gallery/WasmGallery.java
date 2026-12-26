package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Switch;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Column;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexItem;
import org.glavo.oruto.core.widgets.Row;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ToastHost;
import org.glavo.oruto.widgets.ToastRequest;
import org.glavo.oruto.widgets.theme.ControlStyle;
import org.glavo.oruto.widgets.theme.ControlVariant;
import org.glavo.oruto.widgets.theme.Theme;
import org.glavo.oruto.widgets.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;

import java.util.Locale;

/// Single-canvas presentation of gallery rooms with an application-supplied font chain.
@NotNullByDefault
public final class WasmGallery {
    /// No instances.
    private WasmGallery() {}

    /// Leaves input and paint scheduling to the browser.
    public static void main(String[] args) {
        WasmLauncher.launch();
    }

    /// Mounts the gallery on an existing inline session and leaves scheduling to the host.
    static void mount(WindowHostSession session, FontFallbackChain fonts, WasmPresenter presenter) {
        var state = new GalleryState();
        state.selectLanguage(Locale.ENGLISH);
        state.page.set(GalleryState.PAGE_CONTROLS);
        var environment = Environment.empty().with(TextWidget.FONTS, fonts)
                .with(Environment.LOCALE, state.messages().locale())
                .with(Theme.KEY, Theme.dynamic(state.theme));
        session.setBackgroundColor(state.theme.peek().palette().canvas());
        session.mount(ToastHost.of(state.toasts, content(state, fonts, presenter)), environment);
    }

    /// Keeps transient controls within the window and retains model state across room changes.
    private static Widget content(GalleryState state, FontFallbackChain fonts, WasmPresenter presenter) {
        var overlays = ControlsPage.overlays(state);
        var workspace = Switch.of(state.page, page -> {
            if (page == GalleryState.PAGE_COLLECTIONS) return CollectionsPage.build(state);
            var room = switch (page) {
                case GalleryState.PAGE_CONTROLS -> ControlsPage.build(state, overlays, null,
                        owner -> overlays.preview().open());
                case GalleryState.PAGE_CHARTS -> ChartsPage.build(state, scene ->
                        WasmChartExport.download(scene, fonts, state));
                case GalleryState.PAGE_GRAPHICS -> GraphicsPage.browser(state);
                default -> OverviewPage.browser(state);
            };
            return ScrollView.of(Box.create().style(s -> s.paddingInline(24).paddingBlock(20)).child(room))
                    .fitWidth(true);
        });
        var body = Row.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(rail(state, presenter), GalleryComponents.divider(true), FlexItem.grow(1).applyTo(workspace));
        var canvas = Box.create().child(body)
                .style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(state.theme.get().palette().canvas())));
        return Stack.create().children(canvas, overlays.reset(), overlays.apply(), overlays.drawer(), overlays.preview());
    }

    /// Navigation stays mounted when the room changes.
    private static Widget rail(GalleryState state, WasmPresenter presenter) {
        var m = state.messages();
        var title = Row.create().gap(10).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(GalleryIcons.brandEmblem(26), GalleryComponents.text(m.appTitle(), 17, 700, false));
        var theme = ActionButton.of(m.menuTheme(), () -> state.setAppearance(
                state.theme.peek().appearance() == ThemeAppearance.DARK ? ThemeAppearance.LIGHT : ThemeAppearance.DARK))
                .bindLabel(() -> state.theme.get().appearance() == ThemeAppearance.DARK ? m.light() : m.dark());
        theme.testTag("gallery.theme");
        var renderer = ActionButton.of("Use WebGPU", () -> {
            if (presenter.backend() == WasmPresenter.Backend.WEBGPU) {
                presenter.useCpu();
            } else {
                presenter.requestWebGpu(() -> {
                    if (presenter.backend() == WasmPresenter.Backend.CPU) {
                        state.toasts.show(ToastRequest.warning("WebGPU unavailable. Using CPU rendering."));
                    }
                });
            }
        }).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE)
                .bindLabel(() -> switch (presenter.backend()) {
                    case WEBGPU -> "Use CPU";
                    case REQUESTING -> "Starting WebGPU…";
                    case CPU -> "Use WebGPU";
                });
        renderer.testTag("gallery.renderer");
        var items = Column.create().gap(4).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                Box.create().height(48).child(title),
                navigation(state, GalleryState.PAGE_CONTROLS, GalleryIcons.Icon.CONTROLS, m.navControls()),
                navigation(state, GalleryState.PAGE_COLLECTIONS, GalleryIcons.Icon.COLLECTIONS, m.navCollections()),
                navigation(state, GalleryState.PAGE_CHARTS, GalleryIcons.Icon.CHARTS, m.navCharts()),
                navigation(state, GalleryState.PAGE_GRAPHICS, GalleryIcons.Icon.GRAPHICS, m.navGraphics()),
                navigation(state, GalleryState.PAGE_OVERVIEW, GalleryIcons.Icon.OVERVIEW, m.navOverview()),
                Box.create().height(40).child(theme),
                FlexItem.grow(1).applyTo(Box.create()),
                Box.create().height(40).child(renderer),
                GalleryComponents.badge(() -> presenter.backend() == WasmPresenter.Backend.WEBGPU
                        ? "WasmGC · WebGPU" : "WasmGC · CPU", GalleryComponents.Tone.INFORMATIVE));
        return Box.create().width(218).child(items).style(s -> s.paddingInline(12).paddingBlock(16)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(state.theme.get().palette().surface())));
    }

    /// Uses the same selected state and navigation skin as the desktop gallery.
    private static Widget navigation(GalleryState state, int page, GalleryIcons.Icon icon, String label) {
        var selected = Signal.computed(() -> state.page.get() == page);
        return Box.create().height(40).child(new GalleryComponents.NavItem(selected, icon, label,
                () -> state.page.set(page), "gallery.page." + page));
    }
}
