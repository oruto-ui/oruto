package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.svg.SvgAspectFit;
import org.glavo.oruto.svg.SvgDocument;
import org.glavo.oruto.svg.SvgRenderOptions;
import org.glavo.oruto.widgets.theme.Theme;
import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reactive, DisplayList-cached vector widget backed by an immutable {@link SvgDocument}.
@SuppressWarnings("exports")
@NotNullByDefault
public final class SvgWidget extends Widget implements OverlayPainter {
    /// Reactive document source.
    private final ReadableSignal<@Nullable SvgDocument> documentSignal;
    /// Invalidates paint tracking when the color source switches between static, reactive, and theme modes.
    private final IntSignal colorRevision = Signal.ofInt(0);
    /// Optional explicit preferred width (`<= 0` falls back to intrinsic width).
    private float preferredWidth = -1f;
    /// Optional explicit preferred height (`<= 0` falls back to intrinsic height).
    private float preferredHeight = -1f;
    /// Aspect-ratio fitting mode inside the allocated box.
    private SvgAspectFit fit = SvgAspectFit.CONTAIN;
    /// Optional static `currentColor` override.
    private @Nullable Color staticColor;
    /// Optional reactive `currentColor` supplier.
    private @Nullable Supplier<Color> reactiveColor;
    /// Optional solid tint override for monochrome recoloring.
    private @Nullable Color tintOverride;
    /// Cached DisplayList input fields (avoid per-paint key allocation).
    private @Nullable SvgDocument cachedDoc;
    /// Cached DisplayList dimensions.
    private float cachedWidth, cachedHeight;
    /// Cached DisplayList `currentColor`.
    private @Nullable Color cachedColor;
    /// Cached DisplayList tint override.
    private @Nullable Color cachedTint;
    /// Cached DisplayList aspect fit.
    private @Nullable SvgAspectFit cachedFit;
    /// Cached compiled DisplayList.
    private @Nullable DisplayList cachedList;

    /// Constructs a widget bound to a reactive document signal.
    private SvgWidget(ReadableSignal<@Nullable SvgDocument> documentSignal) {
        this.documentSignal = Objects.requireNonNull(documentSignal, "documentSignal");
    }

    /// Creates an {@link SvgWidget} displaying a fixed {@link SvgDocument}.
    public static SvgWidget of(SvgDocument document) {
        return new SvgWidget(Signal.of(Objects.requireNonNull(document, "document")));
    }

    /// Creates an {@link SvgWidget} bound to a reactive document signal (accepts `null` for empty state).
    public static SvgWidget controlled(ReadableSignal<@Nullable SvgDocument> document) {
        return new SvgWidget(document);
    }

    /// Sets explicit preferred dimensions in logical units.
    public SvgWidget size(float width, float height) {
        checkMutation();
        if (!Float.isFinite(width) || !Float.isFinite(height) || width <= 0f || height <= 0f) {
            throw new IllegalArgumentException("SVG widget size must be positive and finite");
        }
        preferredWidth = width;
        preferredHeight = height;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets a square preferred size in logical units.
    public SvgWidget size(float square) {
        return size(square, square);
    }

    /// Sets the viewport fitting policy (defaults to {@link SvgAspectFit#CONTAIN}).
    public SvgWidget fit(SvgAspectFit value) {
        checkMutation();
        fit = Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets a static `currentColor` override, or `null` to track the active theme's primary text color.
    public SvgWidget color(@Nullable Color value) {
        checkMutation();
        staticColor = value;
        reactiveColor = null;
        colorRevision.inc();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets a reactive `currentColor` supplier, or `null` to revert to the active theme's primary text color.
    public SvgWidget color(@Nullable Supplier<Color> value) {
        checkMutation();
        reactiveColor = value;
        staticColor = null;
        colorRevision.inc();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets a monochrome solid tint override preserving original alpha, or `null` to disable tinting.
    public SvgWidget tint(@Nullable Color value) {
        checkMutation();
        tintOverride = value;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Subscribes to document, color, and theme changes cleanly without idle wakeups.
    @Override
    protected void onMount() {
        watchLayout(documentSignal::get);
        watchPaint(() -> {
            colorRevision.get();
            SvgDocument doc = documentSignal.get();
            if (reactiveColor != null) {
                reactiveColor.get();
            } else if (staticColor == null && (doc == null || doc.usesCurrentColor())) {
                Theme.from(environment());
            }
        });
    }

    /// Resolves the preferred size from explicit dimensions or the document's intrinsic size.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        SvgDocument doc = documentSignal.peek();
        Size intrinsic = doc != null ? doc.intrinsicSize() : Size.ZERO;
        float w = preferredWidth > 0f ? preferredWidth : intrinsic.width();
        float h = preferredHeight > 0f ? preferredHeight : intrinsic.height();
        Size chosen = constraints.constrain(new Size(w, h));
        return LayoutMetrics.of(chosen.width(), chosen.height());
    }

    /// Paints the cached DisplayList snapshot, rebuilding only when inputs change.
    @Override
    public void paintOverlay(Canvas canvas, Rect localBounds) {
        SvgDocument doc = documentSignal.peek();
        if (doc == null || localBounds.isEmpty()) {
            return;
        }
        Color currentColor = resolveCurrentColor();
        float w = localBounds.width(), h = localBounds.height();
        DisplayList list = cachedList;
        if (list == null || cachedDoc != doc || cachedWidth != w || cachedHeight != h
                || !currentColor.equals(cachedColor)
                || !Objects.equals(tintOverride, cachedTint)
                || fit != cachedFit) {
            SvgRenderOptions opts = new SvgRenderOptions(currentColor, tintOverride, fit);
            list = doc.toDisplayList(localBounds.size(), opts);
            cachedDoc = doc;
            cachedWidth = w;
            cachedHeight = h;
            cachedColor = currentColor;
            cachedTint = tintOverride;
            cachedFit = fit;
            cachedList = list;
        }
        if (localBounds.x() == 0f && localBounds.y() == 0f) {
            canvas.drawDisplayList(list);
        } else {
            DisplayList finalList = list;
            canvas.withTransform(
                    org.glavo.oruto.base.geometry.Affine.translate(localBounds.x(), localBounds.y()),
                    c -> c.drawDisplayList(finalList));
        }
    }

    /// Resolves the active `currentColor` from reactive supplier, static override, or theme palette.
    private Color resolveCurrentColor() {
        if (reactiveColor != null) {
            return reactiveColor.get();
        }
        if (staticColor != null) {
            return staticColor;
        }
        return Theme.from(environment()).palette().textPrimary();
    }
}
