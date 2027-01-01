package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Image;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlVariant;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Image import and export controls for the codec tab.
@NotNullByDefault
final class GraphicsImageCard {
    /// Static helpers only.
    private GraphicsImageCard() {}

    /// Shows QOI while an asynchronous PNG sample is pending.
    static WidgetSpec build(GalleryState state, DemoImageStore imageStore,
                            ReadableSignal<DemoImageStore.@Nullable CodecAsset> png,
                            GraphicsPage.@Nullable ImageActions actions) {
        var m = state.messages();
        var qoi = imageStore.qoiAsset();
        var selected = Signal.computed(() -> {
            @Nullable var local = imageStore.imported.get();
            if (local != null) return local;
            @Nullable var sample = png.get();
            return sample != null && state.imageFormat.get().equals(ImageFormat.PNG) ? sample : qoi;
        });
        var metaBadge = GalleryComponents.badge(() -> {
            var asset = selected.get();
            return m.grImgMeta(asset.format().id().toUpperCase(java.util.Locale.ROOT),
                    asset.encodedBytes(), asset.decodeMicros());
        }, GalleryComponents.Tone.INFORMATIVE);

        var preview = Switch.of(
                Signal.computed(() -> selected.get().id() + ":"
                        + state.imageFit.get().name() + ":" + state.imageSampling.get().name()),
                ignored -> {
                    var asset = selected.peek();
                    var image = Image.of(asset.id(), new Size(asset.width(), asset.height()))
                            .fit(state.imageFit.peek())
                            .sampling(state.imageSampling.peek());
                    return Box.of(image).height(118f).clipContent(true);
                });

        var frame = GalleryComponents.subtlePanel(state.theme, preview);

        java.util.function.Consumer<ImageFormat> showSample = format -> {
            state.imageFormat.set(format);
            if (actions != null) actions.reset();
        };
        var samples = Flex.inline(
                new GalleryComponents.FilterChip(Signal.computed(() -> selected.get().id().equals(DemoImageStore.PNG_ARTWORK_ID)),
                        "PNG", () -> showSample.accept(ImageFormat.PNG)),
                new GalleryComponents.FilterChip(Signal.computed(() -> selected.get().id().equals(DemoImageStore.QOI_ARTWORK_ID)),
                        "QOI", () -> showSample.accept(ImageFormat.QOI)))
                .gap(6f);

        WidgetSpec formats = actions == null ? samples : Flex.inline(
                samples,
                ActionButton.of(m.edOpen(), actions::open).size(ControlSize.S).variant(ControlVariant.SECONDARY),
                ActionButton.of(m.pdfExportDlg(), () -> actions.export(selected.peek()))
                        .size(ControlSize.S).variant(ControlVariant.SECONDARY))
                .gap(8f);

        var fitSelect = ComboBox.controlled(List.of(ImageFit.values()), ImageFit::name, state.imageFit, state.imageFit::set);
        var nearest = ToggleSwitch.controlled(m.grImgNearest(),
                Signal.computedBoolean(() -> state.imageSampling.get() == ImageSampling.NEAREST),
                on -> state.imageSampling.set(on ? ImageSampling.NEAREST : ImageSampling.LINEAR));

        var controls = Flex.inline(fitSelect, nearest).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER);

        return GalleryComponents.surfaceCard(
                Flex.block(
                        GalleryComponents.sectionHeader(state.theme, m.grImageTitle(), null, metaBadge),
                        EnvironmentScope.with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB, frame),
                        formats, controls)
                        .gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }
}
