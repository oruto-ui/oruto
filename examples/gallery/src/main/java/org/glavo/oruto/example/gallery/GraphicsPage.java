package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.widgets.ReadableStage;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.widgets.FormField;
import org.glavo.oruto.widgets.Slider;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.Tabs;
import org.glavo.oruto.print.PDFExportOptions;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Graphics, optical glass, interactive Bezier vectors, stress benchmark, springs, and image codecs page.
@NotNullByDefault
final class GraphicsPage {
    /// Utility container only.
    private GraphicsPage() {}

    /// Creates a labeled graphics parameter slider.
    static WidgetSpec sliderField(GalleryState state, String label, Signal<Float> value, float min, float max, float step,
                                  java.util.function.Function<Float, String> format) {
        var slider = Slider.controlled(min, max, step,
                Signal.computedDouble(() -> value.get().doubleValue()),
                next -> value.set((float) next))
                .showValueBubble(true)
                .formatValue(v -> format.apply((float) v));
        return FormField.of(label, slider)
                .trailing(GalleryComponents.boundText(state.theme, () -> format.apply(value.get()), 12, 600, true));
    }

    /// Adds the desktop image codec demo.
    static WidgetSpec build(GalleryState state, WindowHostSession session, DemoImageStore imageStore) {
        return build(state, session, imageStore, GraphicsPage::blockUIThread, PDFExportOptions.DEFAULT,
                () -> GraphicsImageCard.build(state, imageStore, Signal.of(imageStore.pngAsset()), null));
    }

    /// Stalls only the JVM event loop during an explicit stress test.
    private static void blockUIThread() {
        try {
            Thread.sleep(500);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /// File operations offered by the browser image preview.
    @NotNullByDefault
    interface ImageActions {
        /// Starts an asynchronous local image selection.
        void open();

        /// Cancels pending imports and releases any local image.
        void reset();

        /// Downloads the current snapshot at its intrinsic resolution.
        void export(DemoImageStore.CodecAsset asset);
    }

    /// Uses browser PNG decoding and exports without native zlib.
    static WidgetSpec browser(GalleryState state, WindowHostSession session, Runnable blockUiThread, DemoImageStore images,
                              ReadableSignal<DemoImageStore.@Nullable CodecAsset> png, @Nullable ImageActions actions) {
        return build(state, session, images, blockUiThread, new PDFExportOptions(false, true, false),
                () -> GraphicsImageCard.build(state, images, png, actions));
    }

    /// Shares the four-tab Graphics & 3D workspace across desktop and browser renderers.
    private static WidgetSpec build(GalleryState state, WindowHostSession session, DemoImageStore imageStore,
                                    Runnable blockUiThread, PDFExportOptions pdfOptions,
                                    java.util.function.Supplier<WidgetSpec> codecCard) {
        var m = state.messages();
        var tabs = Tabs.controlled(List.of(
                TabItem.of(GalleryState.GRAPHICS_TAB_MOTION, m.grTabMotion(), () -> wrapTab(state,
                        GraphicsMotionTab.build(state, session, blockUiThread, imageStore))),
                TabItem.of(GalleryState.GRAPHICS_TAB_STUDIO, m.grTabStudio(),
                        () -> wrapTab(state, GraphicsStudioTabs.studioTab(state, pdfOptions))),
                TabItem.of(GalleryState.GRAPHICS_TAB_GLASS, m.grTabGlass(), () -> wrapTab(state,
                        GraphicsGlassTab.build(state, imageStore))),
                TabItem.of(GalleryState.GRAPHICS_TAB_CODECS, m.grTabCodecs(),
                        () -> wrapTab(state, GraphicsStudioTabs.codecsTab(state, codecCard.get())))),
                state.graphicsTab, state.graphicsTab::set)
                .barTestTag("gallery.graphics.tabs");

        return Box.of(Flex.block(
                GalleryComponents.pageHeader(state.theme, m.grTitle(), null, null),
                Flex.grow(1f, tabs))
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH))
                .padding(22f, 16f);
    }

    /// Wraps one graphics tab body in a centered ContentStage inside a scrolling viewport.
    private static WidgetSpec wrapTab(GalleryState state, WidgetSpec body) {
        var stage = ReadableStage.of(1160f, body).compact(false);
        var scroll = state.vertical() ? ScrollView.horizontal(stage) : ScrollView.vertical(stage);
        return scroll.testTag("gallery.workspaceScroll");
    }
}
