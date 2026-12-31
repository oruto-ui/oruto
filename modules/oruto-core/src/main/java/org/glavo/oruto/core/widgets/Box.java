package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.BooleanProp;
import org.glavo.oruto.core.spec.FloatProp;
import org.glavo.oruto.core.spec.Prop;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.MeshGradient;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.scene.NinePatch;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link BoxWidget}.
@NotNullByDefault
public final class Box extends AbstractWidgetSpec<Box> {
    /// Empty default box spec singleton.
    public static final Box EMPTY = new Box(
            WidgetModifiers.EMPTY, null, null, null, null, null, null, null, null,
            null, null, null, null, null, null, false, null
    );

    /// Returns an empty box spec (alias of {@link #EMPTY}).
    public static Box create() {
        return EMPTY;
    }

    /// Optional single child spec.
    private final @Nullable WidgetSpec child;
    /// Optional explicit width slot.
    private final @Nullable FloatProp width;
    /// Optional explicit height slot.
    private final @Nullable FloatProp height;
    /// Optional background brush slot.
    private final @Nullable Prop<Brush> background;
    /// Optional corner radii slot.
    private final @Nullable Prop<CornerRadii> cornerRadii;
    /// Optional concentric corner inheritance flag.
    private final @Nullable BooleanProp concentricCorners;
    /// Optional inline padding slot.
    private final @Nullable FloatProp paddingInline;
    /// Optional block padding slot.
    private final @Nullable FloatProp paddingBlock;
    /// Optional border width slot.
    private final @Nullable Prop<BorderWidth> borderWidth;
    /// Optional border color slot.
    private final @Nullable Prop<Color> borderColor;
    /// Optional exterior shadow slot.
    private final @Nullable Prop<Shadow> shadow;
    /// Optional optical glass backdrop slot.
    private final @Nullable Prop<@Nullable OpticalGlassSpec> opticalGlass;
    /// Optional 9-patch background slot.
    private final @Nullable Prop<@Nullable NinePatch> ninePatchBackground;
    /// Optional mesh gradient background slot.
    private final @Nullable Prop<@Nullable MeshGradient> meshGradientBackground;
    /// Whether child painting is clipped to the box outline.
    private final boolean clipContent;
    /// Optional raw style builder escape hatch.
    private final @Nullable Consumer<StyleBuilder> styleConfigurer;

    /// Full immutable constructor.
    private Box(
            WidgetModifiers modifiers,
            @Nullable WidgetSpec child,
            @Nullable FloatProp width,
            @Nullable FloatProp height,
            @Nullable Prop<Brush> background,
            @Nullable Prop<CornerRadii> cornerRadii,
            @Nullable BooleanProp concentricCorners,
            @Nullable FloatProp paddingInline,
            @Nullable FloatProp paddingBlock,
            @Nullable Prop<BorderWidth> borderWidth,
            @Nullable Prop<Color> borderColor,
            @Nullable Prop<Shadow> shadow,
            @Nullable Prop<@Nullable OpticalGlassSpec> opticalGlass,
            @Nullable Prop<@Nullable NinePatch> ninePatchBackground,
            @Nullable Prop<@Nullable MeshGradient> meshGradientBackground,
            boolean clipContent,
            @Nullable Consumer<StyleBuilder> styleConfigurer
    ) {
        super(modifiers);
        this.child = child;
        this.width = width;
        this.height = height;
        this.background = background;
        this.cornerRadii = cornerRadii;
        this.concentricCorners = concentricCorners;
        this.paddingInline = paddingInline;
        this.paddingBlock = paddingBlock;
        this.borderWidth = borderWidth;
        this.borderColor = borderColor;
        this.shadow = shadow;
        this.opticalGlass = opticalGlass;
        this.ninePatchBackground = ninePatchBackground;
        this.meshGradientBackground = meshGradientBackground;
        this.clipContent = clipContent;
        this.styleConfigurer = styleConfigurer;
    }

    /// Returns an empty box specification.
    public static Box empty() { return EMPTY; }

    /// Returns a box specification wrapping {@code child}.
    public static Box of(WidgetSpec child) { return EMPTY.child(child); }

    @Override
    protected Box withModifiers(WidgetModifiers next) {
        return new Box(next, child, width, height, background, cornerRadii, concentricCorners,
                paddingInline, paddingBlock, borderWidth, borderColor, shadow, opticalGlass,
                ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy containing {@code child}.
    public Box child(@Nullable WidgetSpec child) {
        return new Box(modifiers, child, width, height, background, cornerRadii, concentricCorners,
                paddingInline, paddingBlock, borderWidth, borderColor, shadow, opticalGlass,
                ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy with explicit logical width.
    public Box width(float value) {
        return new Box(modifiers, child, FloatProp.of(value), height, background, cornerRadii,
                concentricCorners, paddingInline, paddingBlock, borderWidth, borderColor, shadow,
                opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy binding reactive width.
    public Box width(ReadableFloatSignal signal) {
        return new Box(modifiers, child, FloatProp.bind(signal), height, background, cornerRadii,
                concentricCorners, paddingInline, paddingBlock, borderWidth, borderColor, shadow,
                opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy with explicit logical height.
    public Box height(float value) {
        return new Box(modifiers, child, width, FloatProp.of(value), background, cornerRadii,
                concentricCorners, paddingInline, paddingBlock, borderWidth, borderColor, shadow,
                opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy binding reactive height.
    public Box height(ReadableFloatSignal signal) {
        return new Box(modifiers, child, width, FloatProp.bind(signal), background, cornerRadii,
                concentricCorners, paddingInline, paddingBlock, borderWidth, borderColor, shadow,
                opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy with explicit width and height.
    public Box size(float width, float height) {
        return width(width).height(height);
    }

    /// Returns a copy with solid background color.
    public Box background(Color color) {
        return background(Brush.solid(Objects.requireNonNull(color, "color")));
    }

    /// Returns a copy with background brush.
    public Box background(Brush brush) {
        Objects.requireNonNull(brush, "brush");
        return new Box(modifiers, child, width, height, Prop.of(brush), cornerRadii,
                concentricCorners, paddingInline, paddingBlock, borderWidth, borderColor, shadow,
                opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy binding a reactive background brush.
    public Box background(ReadableSignal<Brush> signal) {
        return new Box(modifiers, child, width, height, Prop.bind(signal), cornerRadii,
                concentricCorners, paddingInline, paddingBlock, borderWidth, borderColor, shadow,
                opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy with uniform corner radius.
    public Box cornerRadius(float radius) {
        return cornerRadii(CornerRadii.all(radius));
    }

    /// Returns a copy with explicit corner radii.
    public Box cornerRadii(CornerRadii radii) {
        Objects.requireNonNull(radii, "radii");
        return new Box(modifiers, child, width, height, background, Prop.of(radii),
                concentricCorners, paddingInline, paddingBlock, borderWidth, borderColor, shadow,
                opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy binding reactive corner radii.
    public Box cornerRadii(ReadableSignal<CornerRadii> signal) {
        return new Box(modifiers, child, width, height, background, Prop.bind(signal),
                concentricCorners, paddingInline, paddingBlock, borderWidth, borderColor, shadow,
                opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy toggling concentric corner radius inheritance.
    public Box concentricCorners(boolean enabled) {
        return new Box(modifiers, child, width, height, background, cornerRadii,
                BooleanProp.of(enabled), paddingInline, paddingBlock, borderWidth, borderColor, shadow,
                opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy binding concentric corner radius inheritance.
    public Box concentricCorners(ReadableBooleanSignal signal) {
        return new Box(modifiers, child, width, height, background, cornerRadii,
                BooleanProp.bind(signal), paddingInline, paddingBlock, borderWidth, borderColor, shadow,
                opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy with uniform padding on both axes.
    public Box padding(float all) {
        return padding(all, all);
    }

    /// Returns a copy with inline and block padding.
    public Box padding(float inline, float block) {
        return new Box(modifiers, child, width, height, background, cornerRadii,
                concentricCorners, FloatProp.of(inline), FloatProp.of(block), borderWidth, borderColor,
                shadow, opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy with inline padding.
    public Box paddingInline(float value) {
        return new Box(modifiers, child, width, height, background, cornerRadii,
                concentricCorners, FloatProp.of(value), paddingBlock, borderWidth, borderColor,
                shadow, opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy binding inline padding.
    public Box paddingInline(ReadableFloatSignal signal) {
        return new Box(modifiers, child, width, height, background, cornerRadii,
                concentricCorners, FloatProp.bind(signal), paddingBlock, borderWidth, borderColor,
                shadow, opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy with block padding.
    public Box paddingBlock(float value) {
        return new Box(modifiers, child, width, height, background, cornerRadii,
                concentricCorners, paddingInline, FloatProp.of(value), borderWidth, borderColor,
                shadow, opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy binding block padding.
    public Box paddingBlock(ReadableFloatSignal signal) {
        return new Box(modifiers, child, width, height, background, cornerRadii,
                concentricCorners, paddingInline, FloatProp.bind(signal), borderWidth, borderColor,
                shadow, opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy with explicit border width.
    public Box borderWidth(BorderWidth width) {
        Objects.requireNonNull(width, "width");
        return new Box(modifiers, child, this.width, height, background, cornerRadii,
                concentricCorners, paddingInline, paddingBlock, Prop.of(width), borderColor, shadow,
                opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy binding reactive border width.
    public Box borderWidth(ReadableSignal<BorderWidth> signal) {
        return new Box(modifiers, child, width, height, background, cornerRadii,
                concentricCorners, paddingInline, paddingBlock, Prop.bind(signal), borderColor, shadow,
                opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy with border color.
    public Box borderColor(Color color) {
        Objects.requireNonNull(color, "color");
        return new Box(modifiers, child, width, height, background, cornerRadii,
                concentricCorners, paddingInline, paddingBlock, borderWidth, Prop.of(color), shadow,
                opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy binding reactive border color.
    public Box borderColor(ReadableSignal<Color> signal) {
        return new Box(modifiers, child, width, height, background, cornerRadii,
                concentricCorners, paddingInline, paddingBlock, borderWidth, Prop.bind(signal), shadow,
                opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy with exterior shadow.
    public Box shadow(Shadow shadow) {
        Objects.requireNonNull(shadow, "shadow");
        return new Box(modifiers, child, width, height, background, cornerRadii,
                concentricCorners, paddingInline, paddingBlock, borderWidth, borderColor, Prop.of(shadow),
                opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy binding reactive exterior shadow.
    public Box shadow(ReadableSignal<Shadow> signal) {
        return new Box(modifiers, child, width, height, background, cornerRadii,
                concentricCorners, paddingInline, paddingBlock, borderWidth, borderColor, Prop.bind(signal),
                opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy with optional optical glass backdrop.
    public Box opticalGlass(@Nullable OpticalGlassSpec spec) {
        return new Box(modifiers, child, width, height, background, cornerRadii,
                concentricCorners, paddingInline, paddingBlock, borderWidth, borderColor, shadow,
                Prop.of(spec), ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy binding optional optical glass backdrop.
    public Box opticalGlass(ReadableSignal<@Nullable OpticalGlassSpec> signal) {
        return new Box(modifiers, child, width, height, background, cornerRadii,
                concentricCorners, paddingInline, paddingBlock, borderWidth, borderColor, shadow,
                Prop.bind(signal), ninePatchBackground, meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy with optional 9-patch background.
    public Box ninePatchBackground(@Nullable NinePatch patch) {
        return new Box(modifiers, child, width, height, background, cornerRadii,
                concentricCorners, paddingInline, paddingBlock, borderWidth, borderColor, shadow,
                opticalGlass, Prop.of(patch), meshGradientBackground, clipContent, styleConfigurer);
    }

    /// Returns a copy with optional mesh gradient background.
    public Box meshGradientBackground(@Nullable MeshGradient gradient) {
        return new Box(modifiers, child, width, height, background, cornerRadii,
                concentricCorners, paddingInline, paddingBlock, borderWidth, borderColor, shadow,
                opticalGlass, ninePatchBackground, Prop.of(gradient), clipContent, styleConfigurer);
    }

    /// Returns a copy enabling or disabling child content clipping.
    public Box clipContent(boolean enabled) {
        return new Box(modifiers, child, width, height, background, cornerRadii,
                concentricCorners, paddingInline, paddingBlock, borderWidth, borderColor, shadow,
                opticalGlass, ninePatchBackground, meshGradientBackground, enabled, styleConfigurer);
    }

    /// Returns a copy with an additional style builder escape hatch.
    public Box styleConfigurer(Consumer<StyleBuilder> configurer) {
        Objects.requireNonNull(configurer, "configurer");
        Consumer<StyleBuilder> combined = styleConfigurer == null ? configurer : styleConfigurer.andThen(configurer);
        return new Box(modifiers, child, width, height, background, cornerRadii,
                concentricCorners, paddingInline, paddingBlock, borderWidth, borderColor, shadow,
                opticalGlass, ninePatchBackground, meshGradientBackground, clipContent, combined);
    }

    @Override
    protected Widget createWidget() {
        var box = BoxWidget.create();
        boolean hasStyle = styleConfigurer != null || background != null || cornerRadii != null
                || paddingInline != null || paddingBlock != null || borderColor != null
                || shadow != null || opticalGlass != null;
        if (hasStyle) {
            box.style(b -> {
                if (styleConfigurer != null) styleConfigurer.accept(b);
                if (background != null) background.bindStyle(b, StyleKey.BACKGROUND);
                if (cornerRadii != null) cornerRadii.bindStyle(b, StyleKey.CORNER_RADII);
                if (paddingInline != null) paddingInline.bindStyle(b, StyleKey.PADDING_INLINE);
                if (paddingBlock != null) paddingBlock.bindStyle(b, StyleKey.PADDING_BLOCK);
                if (borderColor != null) borderColor.bindStyle(b, StyleKey.BORDER_COLOR);
                if (shadow != null) shadow.bindStyle(b, StyleKey.SHADOW);
                if (opticalGlass != null) {
                    if (opticalGlass.isDynamic()) {
                        b.bind(StyleKey.OPTICAL_GLASS, () -> Optional.ofNullable(opticalGlass.peek()));
                    } else {
                        b.set(StyleKey.OPTICAL_GLASS, Optional.ofNullable(opticalGlass.peek()));
                    }
                }
            });
        }
        if (width != null) width.apply(box, box::width);
        if (height != null) height.apply(box, box::height);
        if (concentricCorners != null) concentricCorners.apply(box, box::concentricCorners);
        if (borderWidth != null) {
            borderWidth.apply(box, value -> {
                if (value != null) box.borderWidth(value);
            });
        }
        if (opticalGlass != null) opticalGlass.apply(box, box::opticalGlass);
        if (ninePatchBackground != null) ninePatchBackground.apply(box, box::ninePatchBackground);
        if (meshGradientBackground != null) meshGradientBackground.apply(box, box::meshGradientBackground);
        if (clipContent) box.clipContent(true);
        if (child != null) box.child(child.materialize());
        return box;
    }
}
