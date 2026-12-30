package org.glavo.oruto.core.spec;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.core.widgets.ImageWidget;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.NinePatch;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ImageWidget}.
@NotNullByDefault
public final class ImageSpec extends AbstractWidgetSpec<ImageSpec> {
    /// Image resource identifier when not a 9-patch.
    private final @Nullable ImageResourceId imageId;
    /// Intrinsic logical dimensions.
    private final @Nullable Size intrinsicSize;
    /// Optional 9-patch specification.
    private final @Nullable NinePatch ninePatch;
    /// Optional image fit mode.
    private final @Nullable ImageFit fit;
    /// Optional image sampling mode.
    private final @Nullable ImageSampling sampling;

    /// Full immutable constructor.
    private ImageSpec(WidgetModifiers modifiers, @Nullable ImageResourceId imageId,
                      @Nullable Size intrinsicSize, @Nullable NinePatch ninePatch,
                      @Nullable ImageFit fit, @Nullable ImageSampling sampling) {
        super(modifiers);
        this.imageId = imageId;
        this.intrinsicSize = intrinsicSize;
        this.ninePatch = ninePatch;
        this.fit = fit;
        this.sampling = sampling;
    }

    /// Creates a standard image specification.
    public static ImageSpec of(ImageResourceId imageId, Size intrinsicSize) {
        return new ImageSpec(WidgetModifiers.EMPTY, Objects.requireNonNull(imageId, "imageId"),
                Objects.requireNonNull(intrinsicSize, "intrinsicSize"), null, null, null);
    }

    /// Creates a 9-patch border-slice image specification.
    public static ImageSpec ninePatch(NinePatch patch) {
        return new ImageSpec(WidgetModifiers.EMPTY, null, null,
                Objects.requireNonNull(patch, "patch"), null, null);
    }

    @Override
    protected ImageSpec withModifiers(WidgetModifiers next) {
        return new ImageSpec(next, imageId, intrinsicSize, ninePatch, fit, sampling);
    }

    /// Returns a copy with updated {@link ImageFit}.
    public ImageSpec fit(ImageFit fit) {
        return new ImageSpec(modifiers, imageId, intrinsicSize, ninePatch,
                Objects.requireNonNull(fit, "fit"), sampling);
    }

    /// Returns a copy with updated {@link ImageSampling}.
    public ImageSpec sampling(ImageSampling sampling) {
        return new ImageSpec(modifiers, imageId, intrinsicSize, ninePatch, fit,
                Objects.requireNonNull(sampling, "sampling"));
    }

    @Override
    protected Widget createWidget() {
        var widget = ninePatch != null
                ? ImageWidget.ofNinePatch(ninePatch)
                : ImageWidget.of(Objects.requireNonNull(imageId), Objects.requireNonNull(intrinsicSize));
        if (fit != null) widget.fit(fit);
        if (sampling != null) widget.sampling(sampling);
        return widget;
    }
}
