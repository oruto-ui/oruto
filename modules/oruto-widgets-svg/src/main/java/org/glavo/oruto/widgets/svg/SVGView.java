package org.glavo.oruto.widgets.svg;

import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.svg.SVGAspectFit;
import org.glavo.oruto.svg.SVGDocument;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link SVGWidget}.
///
/// Materializes an independent {@link SVGWidget} on every {@link #materialize()} invocation.
@NotNullByDefault
public final class SVGView extends AbstractWidgetSpec<SVGView> {
    /// Static SVG document when {@link #documentSignal} is null.
    private final @Nullable SVGDocument document;
    /// Optional reactive SVG document signal.
    private final @Nullable ReadableSignal<@Nullable SVGDocument> documentSignal;
    /// Optional explicit preferred width.
    private final @Nullable Float width;
    /// Optional explicit preferred height.
    private final @Nullable Float height;
    /// Optional aspect fit policy.
    private final @Nullable SVGAspectFit fit;
    /// Optional static `currentColor` override.
    private final @Nullable Color color;
    /// Optional reactive `currentColor` supplier.
    private final @Nullable Supplier<Color> reactiveColor;
    /// Optional tint color override.
    private final @Nullable Color tint;

    /// Full immutable constructor.
    private SVGView(
            WidgetModifiers modifiers,
            @Nullable SVGDocument document,
            @Nullable ReadableSignal<@Nullable SVGDocument> documentSignal,
            @Nullable Float width,
            @Nullable Float height,
            @Nullable SVGAspectFit fit,
            @Nullable Color color,
            @Nullable Supplier<Color> reactiveColor,
            @Nullable Color tint
    ) {
        super(modifiers);
        this.document = document;
        this.documentSignal = documentSignal;
        this.width = width;
        this.height = height;
        this.fit = fit;
        this.color = color;
        this.reactiveColor = reactiveColor;
        this.tint = tint;
    }

    /// Creates a static SVG view displaying {@code document}.
    public static SVGView of(SVGDocument document) {
        return new SVGView(WidgetModifiers.EMPTY, Objects.requireNonNull(document, "document"),
                null, null, null, null, null, null, null);
    }

    /// Creates a reactive SVG view bound to {@code documentSignal}.
    public static SVGView of(ReadableSignal<@Nullable SVGDocument> documentSignal) {
        return new SVGView(WidgetModifiers.EMPTY, null,
                Objects.requireNonNull(documentSignal, "documentSignal"), null, null, null, null, null, null);
    }

    @Override
    protected SVGView withModifiers(WidgetModifiers next) {
        return new SVGView(next, document, documentSignal, width, height, fit, color, reactiveColor, tint);
    }

    /// Returns a copy setting a square preferred logical size.
    public SVGView size(float square) {
        return size(square, square);
    }

    /// Returns a copy setting preferred logical dimensions.
    public SVGView size(float width, float height) {
        return new SVGView(modifiers, document, documentSignal, width, height, fit, color, reactiveColor, tint);
    }

    /// Returns a copy setting aspect-ratio fitting mode.
    public SVGView fit(SVGAspectFit fit) {
        return new SVGView(modifiers, document, documentSignal, width, height,
                Objects.requireNonNull(fit, "fit"), color, reactiveColor, tint);
    }

    /// Returns a copy setting a static {@code currentColor} override.
    public SVGView color(@Nullable Color color) {
        return new SVGView(modifiers, document, documentSignal, width, height, fit, color, null, tint);
    }

    /// Returns a copy setting a reactive {@code currentColor} supplier.
    public SVGView color(@Nullable Supplier<Color> color) {
        return new SVGView(modifiers, document, documentSignal, width, height, fit, null, color, tint);
    }

    /// Returns a copy applying a solid monochrome tint override.
    public SVGView tint(@Nullable Color tint) {
        return new SVGView(modifiers, document, documentSignal, width, height, fit, color, reactiveColor, tint);
    }

    @Override
    protected Widget createWidget() {
        var widget = documentSignal != null
                ? SVGWidget.controlled(documentSignal)
                : SVGWidget.of(Objects.requireNonNull(document));
        if (width != null && height != null) widget.size(width, height);
        if (fit != null) widget.fit(fit);
        if (reactiveColor != null) widget.color(reactiveColor);
        else if (color != null) widget.color(color);
        if (tint != null) widget.tint(tint);
        return widget;
    }
}
