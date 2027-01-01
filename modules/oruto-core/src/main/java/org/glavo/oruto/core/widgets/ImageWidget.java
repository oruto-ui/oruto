package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.NinePatch;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A logical image reference. The intrinsic size also defines the coordinate space for source crops.
@NotNullByDefault
public final class ImageWidget extends Widget {
    /// Resource resolved by the renderer.
    private final ImageResourceId imageId;
    /// Unconstrained dimensions in logical units.
    private final Size intrinsicSize;
    /// Presentation inside the allocated box.
    private ImageFit fit = ImageFit.CONTAIN;
    /// Reconstruction filter.
    private ImageSampling sampling = ImageSampling.LINEAR;
    /// Optional 9-patch border-slice specification sharing {@link #imageId}.
    private @Nullable NinePatch ninePatch;

    /// Creates a centered, aspect-preserving image.
    public ImageWidget(ImageResourceId imageId, Size intrinsicSize) {
        this.imageId = Objects.requireNonNull(imageId);
        this.intrinsicSize = Objects.requireNonNull(intrinsicSize);
    }

    /// Creates an image without reading its backing resource.
    public static ImageWidget of(ImageResourceId id, Size size) {
        return new ImageWidget(id, size);
    }

    /// Creates a 9-patch border-slice image widget using the patch's scaled intrinsic size.
    public static ImageWidget ofNinePatch(NinePatch patch) {
        Objects.requireNonNull(patch, "patch");
        var widget = new ImageWidget(patch.imageId(), patch.intrinsicLogicalSize());
        widget.ninePatch = patch;
        return widget;
    }

    /// Returns the active 9-patch specification, or `null` for standard image fitting.
    public @Nullable NinePatch ninePatch() {
        return ninePatch;
    }

    /// Attaches or clears a 9-patch specification referencing the same {@link #imageId()}.
    public ImageWidget ninePatch(@Nullable NinePatch value) {
        checkMutation();
        if (value != null && !value.imageId().equals(imageId)) {
            throw new IllegalArgumentException("NinePatch imageId must match ImageWidget imageId");
        }
        if (!Objects.equals(ninePatch, value)) {
            ninePatch = value;
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Renderer resource identity.
    public ImageResourceId imageId() {
        return imageId;
    }

    /// Unscaled logical dimensions.
    public Size intrinsicSize() {
        return intrinsicSize;
    }

    /// Current crop and scaling policy.
    public ImageFit fit() {
        return fit;
    }

    /// Selects the presentation without changing the allocated size.
    public ImageWidget fit(ImageFit value) {
        checkMutation();
        if (fit != value) {
            fit = Objects.requireNonNull(value);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Image reconstruction filter.
    public ImageSampling sampling() {
        return sampling;
    }

    /// Selects a reconstruction filter.
    public ImageWidget sampling(ImageSampling value) {
        checkMutation();
        if (sampling != value) {
            sampling = Objects.requireNonNull(value);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Preserves aspect ratio under loose constraints whenever possible; 9-patch widgets stretch freely.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        if (ninePatch != null) {
            Size size = constraints.constrain(intrinsicSize);
            return LayoutMetrics.of(size.width(), size.height());
        }
        Size preferred = intrinsicSize;
        if (!preferred.isEmpty()) {
            float w = preferred.width(), h = preferred.height();
            float min = Math.max(constraints.minWidth() / w, constraints.minHeight() / h);
            float max = Math.min(constraints.maxWidth() / w, constraints.maxHeight() / h);
            float ratio = Math.min(max, Math.max(min, 1));
            preferred = new Size(w * ratio, h * ratio);
        }
        Size size = constraints.constrain(preferred);
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Intrinsic dimensions follow the current logical axes.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        return inline == cx.writingMode().isVertical() ? intrinsicSize.height() : intrinsicSize.width();
    }

    /// Records the image, 9-patch, or redaction placeholder directly into this widget's base display list.
    @Override
    public java.util.function.Consumer<org.glavo.oruto.scene.Canvas> recordPrimaryPaint(
            org.glavo.oruto.base.geometry.Rect localArea, float scale, boolean ePaper) {
        @Nullable var redaction = org.glavo.oruto.core.internal.PrimaryPainters.effectiveRedaction(this);
        if (redaction != null) {
            return org.glavo.oruto.core.internal.PrimaryPainters.redactedImage(localArea, redaction);
        }
        return ninePatch != null
                ? org.glavo.oruto.core.internal.PrimaryPainters.ninePatchImage(localArea, ninePatch, sampling)
                : org.glavo.oruto.core.internal.PrimaryPainters.image(localArea, imageId, intrinsicSize, fit, sampling);
    }
}
