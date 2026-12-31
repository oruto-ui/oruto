package org.glavo.oruto.example.gallery;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ReadableStage;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.Tabs;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Unified Hybrid & Platform showcase room hosting WebView, Terminal, Media, and desktop-only integration.
@NotNullByDefault
final class PlatformWorkspacePage {
    /// Utility container only.
    private PlatformWorkspacePage() {}

    /// Builds the pinned tabbed Hybrid & Platform workspace, omitting desktop-only tabs on browser builds.
    static WidgetSpec build(GalleryState state, PlatformHost host, WindowHostSession session, WindowSurface window,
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
            var stage = ReadableStage.of(1160f, () -> page).compact(false);
            return state.vertical() ? ScrollView.horizontal(stage) : ScrollView.vertical(stage);
        }));
        if (desktop != null) {
            items.add(TabItem.of(GalleryState.PLATFORM_TAB_DESKTOP, m.navDesktop(), () -> {
                var page = DesktopPage.embed(state, utility, window);
                var stage = ReadableStage.of(1160f, page).compact(false);
                return state.vertical() ? ScrollView.horizontal(stage) : ScrollView.vertical(stage);
            }));
        } else if (state.platformTab.peek() >= items.size()) {
            state.platformTab.set(GalleryState.PLATFORM_TAB_WEBVIEW);
        }

        var tabs = Tabs.controlled(List.copyOf(items), state.platformTab, state.platformTab::set)
                .barTestTag("gallery.platform.tabs");

        return Box.of(
                Flex.block(
                        GalleryComponents.pageHeader(state.theme, m.navPlatform(), null, null),
                        Flex.grow(1f, tabs))
                        .gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH))
                .padding(22f, 16f);
    }
}
