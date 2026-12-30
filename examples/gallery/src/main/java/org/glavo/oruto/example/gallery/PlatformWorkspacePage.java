package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.widgets.ReadableStageWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexItemWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.TabsWidget;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Unified Hybrid & Platform showcase room hosting WebView, Terminal, Media, and desktop-only integration.
@NotNullByDefault
final class PlatformWorkspacePage {
    /// Utility container only.
    private PlatformWorkspacePage() {}

    /// Builds the pinned tabbed Hybrid & Platform workspace, omitting desktop-only tabs on browser builds.
    static Widget build(GalleryState state, PlatformHost host, WindowHostSession session, WindowSurface window,
                        DemoFonts fonts, CaptureUtility utility, @Nullable GalleryShell.DesktopActions desktop) {
        var m = state.messages();
        var items = new ArrayList<TabItem<Integer>>();
        items.add(TabItem.of(GalleryState.PLATFORM_TAB_WEBVIEW, m.navWebview(),
                () -> WebViewPage.embed(state, host, session, fonts)));
        items.add(TabItem.of(GalleryState.PLATFORM_TAB_TERMINAL, m.navTerminal(),
                () -> new TerminalPage(state, desktop == null ? null : desktop.terminal())));
        items.add(TabItem.of(GalleryState.PLATFORM_TAB_MEDIA, m.navMedia(), () -> {
            var page = new MediaPage(state, host, window,
                    desktop == null || "web".equals(host.name()) ? null : desktop.probe());
            var scroll = ScrollViewWidget.of(ReadableStageWidget.of(1160f, page).compact(false));
            return state.vertical() ? scroll.fitHeight(true) : scroll.fitWidth(true);
        }));
        if (desktop != null) {
            items.add(TabItem.of(GalleryState.PLATFORM_TAB_DESKTOP, m.navDesktop(), () -> {
                var page = DesktopPage.embed(state, utility, window);
                var scroll = ScrollViewWidget.of(ReadableStageWidget.of(1160f, page).compact(false));
                return state.vertical() ? scroll.fitHeight(true) : scroll.fitWidth(true);
            }));
        } else if (state.platformTab.peek() >= items.size()) {
            state.platformTab.set(GalleryState.PLATFORM_TAB_WEBVIEW);
        }

        var tabs = TabsWidget.controlled(List.copyOf(items), state.platformTab, state.platformTab::set);
        tabs.bar().testTag("gallery.platform.tabs");

        return BoxWidget.create().style(s -> s.paddingInline(22f).paddingBlock(16f)).child(
                FlexWidget.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(GalleryComponents.pageHeader(m.navPlatform(), null, null),
                                FlexItemWidget.grow(1).applyTo(tabs)));
    }
}
